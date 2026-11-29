package com.proxyplatform.embeddedshizuku;

import static org.junit.Assert.*;

import android.content.ComponentName;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.ServiceConnection;
import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.ParcelFileDescriptor;
import android.os.RemoteException;
import android.util.Log;
import android.util.Base64;
import android.app.UiAutomation;
import org.lsposed.hiddenapibypass.HiddenApiBypass;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.FileInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import rikka.shizuku.Shizuku;
import rikka.shizuku.ShizukuApiConstants;
import moe.shizuku.server.IShizukuService;

/** Real shell UID, app_process, provider, and UserService; no external Shizuku. */
@RunWith(AndroidJUnit4.class)
@SuppressLint("RestrictedApi")
public class EmbeddedServerIntegrationTest {
    @Test(timeout = 180_000)
    public void shellServerDeliversBinderAndStartsUserService() throws Exception {
        runOfflineScenario(false);
        runOfflineScenario(true);
    }

    private void runOfflineScenario(boolean wifiFirst) throws Exception {
        Log.i("KProxyXShizukuTest", wifiFirst ? "Scenario: Wi-Fi OFF first" : "Scenario: Wireless debugging OFF first");
        Log.i("KProxyXShizukuTest", "test entered");
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String pkg = context.getPackageName();
        String originalWifi = shell("settings get global wifi_on").trim();
        String originalWirelessAdb = shell("settings get global adb_wifi_enabled").trim();
        assertNotNull(context.getPackageManager().resolveContentProvider(pkg + ".embedded-shizuku", 0));
        Log.i("KProxyXShizukuTest", "cleaning previous process");
        shell(EmbeddedServerCommand.stop(pkg));
        Log.i("KProxyXShizukuTest", "starting shell server");
        CountDownLatch ready = new CountDownLatch(1);
        Shizuku.OnBinderReceivedListener listener = ready::countDown;
        Shizuku.addBinderReceivedListenerSticky(listener);
        Shizuku.UserServiceArgs args = new Shizuku.UserServiceArgs(new ComponentName(pkg, EchoService.class.getName()))
                .tag("embedded-integration").processNameSuffix("integration")
                .daemon(false).debuggable(false).version(1);
        CountDownLatch bound = new CountDownLatch(1);
        AtomicReference<IBinder> remote = new AtomicReference<>();
        ServiceConnection connection = new ServiceConnection() {
            @Override public void onServiceConnected(ComponentName name, IBinder service) {
                remote.set(service);
                bound.countDown();
            }
            @Override public void onServiceDisconnected(ComponentName name) {}
        };
        String transport = "/data/local/tmp/kproxyx-transport-test";
        shell("rm -f " + transport + ".ready " + transport + ".closed");
        String encodedCommand = Base64.encodeToString(
                EmbeddedServerCommand.start(pkg).getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
        try {
            shell("svc wifi enable");
            long enableDeadline = android.os.SystemClock.elapsedRealtime() + 10_000;
            while (!"1".equals(shell("settings get global wifi_on").trim())
                    && android.os.SystemClock.elapsedRealtime() < enableDeadline) Thread.sleep(200);
            assertEquals("Test must start with Wi-Fi ON", "1", shell("settings get global wifi_on").trim());
            enableWirelessDebugging();
            // The host runs this exact production command through a real adbd
            // PTY, then disconnects that channel while both Binders are live.
            shell("echo '" + encodedCommand + "' | base64 -d > " + transport + ".tmp && mv "
                    + transport + ".tmp " + transport + ".command");
            Log.i("KProxyXShizukuTest", "waiting for server Binder");
            assertTrue("Server startup failed", await(ready, pkg, false));
            Log.i("KProxyXShizukuTest", "server Binder received");
            assertEquals(2000, Shizuku.getUid());
            assertTrue(Shizuku.getVersion() >= 13);
            assertEquals(android.content.pm.PackageManager.PERMISSION_GRANTED, Shizuku.checkSelfPermission());
            shell("touch " + transport + ".ready");
            long deadline = android.os.SystemClock.elapsedRealtime() + 20_000;
            while (!shell("test -f " + transport + ".closed && echo closed").contains("closed")
                    && android.os.SystemClock.elapsedRealtime() < deadline) {
                Thread.sleep(250);
            }
            assertTrue("Host did not disconnect the startup ADB channel",
                    shell("test -f " + transport + ".closed && echo closed").contains("closed"));
            Thread.sleep(1_500); // Allow adbd's terminal teardown/death notification to propagate.
            assertTrue("Server died when the startup ADB channel closed", Shizuku.pingBinder());
            if (wifiFirst) {
                // Independently reproduce Wi-Fi loss while Wireless debugging
                // is still enabled; do not mask it by disabling ADB first.
                assertEquals("1", EmbeddedShellExecutor.execute("settings get global adb_wifi_enabled", 3_000).trim());
                EmbeddedShellExecutor.execute("svc wifi disable", 5_000);
                long offDeadline = android.os.SystemClock.elapsedRealtime() + 10_000;
                while (!"0".equals(EmbeddedShellExecutor.execute("settings get global wifi_on", 3_000).trim())
                        && android.os.SystemClock.elapsedRealtime() < offDeadline) Thread.sleep(200);
                assertEquals("0", EmbeddedShellExecutor.execute("settings get global wifi_on", 3_000).trim());
                Thread.sleep(1_500);
                assertTrue("Wi-Fi loss while Wireless debugging was ON killed production readiness",
                        EmbeddedServiceStatus.isReady());
                assertEquals("2000", EmbeddedShellExecutor.execute("id -u", 3_000).trim());
                Log.i("KProxyXShizukuTest", "Wi-Fi OFF first: production readiness and shell RPC survived");
            }
            // This is NOT the same operation as disabling Wi-Fi. The user's
            // reported sequence switches Wireless debugging off in Developer
            // options, which changes adb_wifi_enabled and stops its transport.
            EmbeddedShellExecutor.execute("settings put global adb_wifi_enabled 0", 3_000);
            Thread.sleep(1_500);
            assertEquals("Wireless debugging must actually be OFF", "0",
                    EmbeddedShellExecutor.execute("settings get global adb_wifi_enabled", 3_000).trim());
            assertTrue("Production readiness must ignore the disabled bootstrap transport",
                    EmbeddedServiceStatus.isReady());
            assertEquals("2000", EmbeddedShellExecutor.execute("id -u", 3_000).trim());
            Log.i("KProxyXShizukuTest", "Wireless debugging switch OFF: production readiness and shell RPC survived");
            // Start a NEW feature after disabling Wireless debugging, not only
            // an already-bound service whose Binder might still be cached.
            Shizuku.bindUserService(args, connection);
            Log.i("KProxyXShizukuTest", "waiting for UserService Binder with wireless debugging off");
            assertTrue("UserService handshake failed", await(bound, pkg, true));
            assertNotNull(remote.get());
            assertEquals("kproxyx.integration", remote.get().getInterfaceDescriptor());
            assertEcho(remote.get());
            // Same permission-checked path as offline diagnostics in the app.
            moe.shizuku.server.IRemoteProcess diagnostic = IShizukuService.Stub.asInterface(Shizuku.getBinder())
                    .newProcess(new String[]{"/system/bin/sh", "-c", "echo binder-diagnostics-ok"}, null, null);
            try (FileInputStream input = new ParcelFileDescriptor.AutoCloseInputStream(diagnostic.getInputStream())) {
                ByteArrayOutputStream output = new ByteArrayOutputStream();
                byte[] buffer = new byte[256];
                int count;
                while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
                assertTrue(output.toString("UTF-8").contains("binder-diagnostics-ok"));
            } finally {
                diagnostic.destroy();
            }
            Log.i("KProxyXShizukuTest", "Server and UserService RPC survived ADB channel disconnect");
            // Use the same executor as every production feature, not a
            // diagnostic-only RPC. Disable Wi-Fi after closing the ADB PTY.
            try {
                EmbeddedShellExecutor.execute("svc wifi disable", 5_000);
                long wifiDeadline = android.os.SystemClock.elapsedRealtime() + 10_000;
                while (!EmbeddedShellExecutor.execute("settings get global wifi_on", 3_000).trim().equals("0")
                        && android.os.SystemClock.elapsedRealtime() < wifiDeadline) {
                    Thread.sleep(200);
                }
                assertEquals("Wi-Fi must actually be off", "0",
                        EmbeddedShellExecutor.execute("settings get global wifi_on", 3_000).trim());
                assertTrue("Server must remain available without Wi-Fi", Shizuku.pingBinder());
                assertTrue("Production readiness must remain true with both switches OFF", EmbeddedServiceStatus.isReady());
                assertEquals("2000", EmbeddedShellExecutor.execute("id -u", 3_000).trim());
                assertEcho(remote.get());
                String proxy = EmbeddedShellExecutor.execute("settings get global http_proxy", 3_000).trim();
                // Exercise the feature's read/write/verify path, preserving its value.
                EmbeddedShellExecutor.execute("settings put global kproxyx_offline_test 1", 3_000);
                try {
                    assertEquals("1", EmbeddedShellExecutor.execute(
                            "settings get global kproxyx_offline_test", 3_000).trim());
                } finally {
                    EmbeddedShellExecutor.execute("settings delete global kproxyx_offline_test", 3_000);
                }
                assertEquals(proxy, EmbeddedShellExecutor.execute("settings get global http_proxy", 3_000).trim());
                assertTrue(EmbeddedShellExecutor.execute("echo stdout; echo stderr >&2", 3_000).contains("stderr"));
                try {
                    EmbeddedShellExecutor.execute("exit 7", 3_000);
                    fail("A rejected shell command must not be reported as successful");
                } catch (java.io.IOException expected) {
                    assertTrue(expected.getMessage().contains("code 7"));
                }
                try {
                    EmbeddedShellExecutor.execute("exec sleep 10", 200);
                    fail("A hung command must time out");
                } catch (java.io.IOException expected) {
                    assertTrue(expected.getMessage().contains("timed out"));
                }
                assertEquals("ok", EmbeddedShellExecutor.execute("echo ok", 3_000).trim());
                // Broadcast shutdown must not remove the shared privileged server.
                Shizuku.unbindUserService(args, connection, true);
                assertEquals("2000", EmbeddedShellExecutor.execute("id -u", 3_000).trim());
                Log.i("KProxyXShizukuTest", "Production shell commands and UserService survived Wi-Fi off");
            } finally {
                if ("1".equals(originalWifi)) shell("svc wifi enable");
            }
            try { Shizuku.exit(); } catch (Throwable ignored) {}
            long stopDeadline = android.os.SystemClock.elapsedRealtime() + 5_000;
            while (Shizuku.pingBinder() && android.os.SystemClock.elapsedRealtime() < stopDeadline) {
                Thread.sleep(100);
            }
            assertFalse("Server must stop over Binder without the startup ADB channel", Shizuku.pingBinder());
            assertFalse("Readiness must not retain a stale successful connection", EmbeddedServiceStatus.isReady());
            Log.i("KProxyXShizukuTest", "Explicit Binder stop verified after ADB channel disconnect");
        } finally {
            shell("settings " + ("null".equals(originalWirelessAdb) ? "delete global adb_wifi_enabled"
                    : "put global adb_wifi_enabled " + originalWirelessAdb));
            shell("svc wifi " + ("1".equals(originalWifi) ? "enable" : "disable"));
            Shizuku.removeBinderReceivedListener(listener);
            try { Shizuku.unbindUserService(args, connection, true); } catch (Throwable ignored) {}
            try { Shizuku.exit(); } catch (Throwable ignored) {}
            shell(EmbeddedServerCommand.stop(pkg));
            shell("rm -f " + transport + ".command " + transport + ".ready " + transport + ".closed");
        }
    }

    private static void enableWirelessDebugging() throws Exception {
        // A fresh emulator has no trusted network. Merely writing the setting
        // gets reverted to zero. Authorize the emulator's virtual network using
        // the same framework API as Settings, under test-only shell permission.
        // Drop the identity BEFORE exercising ordinary application Binder RPC.
        UiAutomation automation = InstrumentationRegistry.getInstrumentation().getUiAutomation();
        long networkDeadline = android.os.SystemClock.elapsedRealtime() + 15_000;
        while (!shell("cmd wifi status").toLowerCase(java.util.Locale.ROOT).contains("wifi is connected")
                && android.os.SystemClock.elapsedRealtime() < networkDeadline) Thread.sleep(250);
        assertTrue("Emulator must be connected to its Wi-Fi network before enabling Wireless debugging",
                shell("cmd wifi status").toLowerCase(java.util.Locale.ROOT).contains("wifi is connected"));
        java.util.regex.Matcher bssid = java.util.regex.Pattern.compile(
                "(?i)BSSID:\\s*([0-9a-f:]{17})").matcher(shell("cmd wifi status"));
        assertTrue("Virtual Wi-Fi network must expose a BSSID", bssid.find());
        HiddenApiBypass.addHiddenApiExemptions("L");
        automation.adoptShellPermissionIdentity("android.permission.MANAGE_DEBUGGING");
        try {
            IBinder binder = (IBinder) Class.forName("android.os.ServiceManager")
                    .getMethod("getService", String.class).invoke(null, "adb");
            Object manager = Class.forName("android.debug.IAdbManager$Stub")
                    .getMethod("asInterface", IBinder.class).invoke(null, binder);
            Class.forName("android.debug.IAdbManager")
                    .getMethod("allowWirelessDebugging", boolean.class, String.class)
                    .invoke(manager, true, bssid.group(1));
        } finally {
            automation.dropShellPermissionIdentity();
        }
        long deadline = android.os.SystemClock.elapsedRealtime() + 20_000;
        while (android.os.SystemClock.elapsedRealtime() < deadline) {
            String port = shell("getprop service.adb.tls.port").trim();
            if ("1".equals(shell("settings get global adb_wifi_enabled").trim())
                    && port.matches("[0-9]+") && Integer.parseInt(port) > 0) {
                Log.i("KProxyXShizukuTest", "Wireless debugging consent accepted and TLS server is listening");
                return;
            }
            Thread.sleep(250);
        }
        fail("Wireless debugging did not enable TLS after network consent; enabled="
                + shell("settings get global adb_wifi_enabled").trim()
                + ", tlsPort=" + shell("getprop service.adb.tls.port").trim()
                + ", secure=" + shell("getprop ro.adb.secure").trim());
    }

    private static void assertEcho(IBinder service) throws Exception {
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            assertTrue(service.transact(IBinder.FIRST_CALL_TRANSACTION, data, reply, 0));
            assertEquals("UserService must still execute as shell", 2000, reply.readInt());
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    private static boolean await(CountDownLatch latch, String pkg, boolean userService) throws Exception {
        if (latch.await(25, TimeUnit.SECONDS)) return true;
        fail(shell("cat '" + EmbeddedServerCommand.logPath(pkg) + "'; "
                + (userService ? "cat '/data/local/tmp/kproxyx-" + pkg + "-userservice.log'; " : "")
                + "logcat -d -t 200 -s KProxyXShizuku:V Service:V ShizukuServiceStarter:V AndroidRuntime:E '*:S'"));
        return false;
    }

    private static String shell(String command) throws Exception {
        try (ParcelFileDescriptor fd = InstrumentationRegistry.getInstrumentation()
                .getUiAutomation().executeShellCommand(shellScript(command));
             FileInputStream input = new FileInputStream(fd.getFileDescriptor())) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
            return output.toString(StandardCharsets.UTF_8.name());
        }
    }

    private static String shellScript(String command) {
        // UiAutomation uses Runtime.exec(String), not adb shell: it tokenizes
        // whitespace and does not interpret quotes/redirections. Carry the
        // exact script in one whitespace-free sh -c argument instead.
        String encoded = Base64.encodeToString(command.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
        return "sh -c echo${IFS}" + encoded + "|base64${IFS}-d|sh";
    }

    public static class EchoService extends Binder {
        public EchoService() { attachInterface(null, "kproxyx.integration"); }

        @Override
        protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
            if (code == IBinder.FIRST_CALL_TRANSACTION) {
                reply.writeInt(android.os.Process.myUid());
                return true;
            }
            if (code == ShizukuApiConstants.USER_SERVICE_TRANSACTION_destroy) {
                System.exit(0);
                return true;
            }
            return super.onTransact(code, data, reply, flags);
        }
    }
}
