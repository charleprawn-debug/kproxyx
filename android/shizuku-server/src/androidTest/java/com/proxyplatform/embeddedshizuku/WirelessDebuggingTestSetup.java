package com.proxyplatform.embeddedshizuku;

import android.os.IBinder;
import android.os.Process;
import org.lsposed.hiddenapibypass.HiddenApiBypass;

/** Test APK only. The adb service cannot be looked up from an untrusted-app domain. */
public final class WirelessDebuggingTestSetup {
    public static void main(String[] args) throws Exception {
        if (Process.myUid() != 2000 && Process.myUid() != 0) {
            throw new SecurityException("Network setup must run as shell");
        }
        if (args.length != 1 || !args[0].matches("(?i)([0-9a-f]{2}:){5}[0-9a-f]{2}")) {
            throw new IllegalArgumentException("Invalid virtual-network BSSID");
        }
        HiddenApiBypass.addHiddenApiExemptions("L");
        IBinder binder = (IBinder) Class.forName("android.os.ServiceManager")
                .getMethod("getService", String.class).invoke(null, "adb");
        if (binder == null) throw new IllegalStateException("ADB service not available to shell");
        Object manager = Class.forName("android.debug.IAdbManager$Stub")
                .getMethod("asInterface", IBinder.class).invoke(null, binder);
        Class.forName("android.debug.IAdbManager")
                .getMethod("allowWirelessDebugging", boolean.class, String.class)
                .invoke(manager, true, args[0]);
        System.out.println("virtual-network-authorized");
    }
}
