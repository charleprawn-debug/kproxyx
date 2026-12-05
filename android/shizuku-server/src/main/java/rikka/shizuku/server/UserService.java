package rikka.shizuku.server;

import android.app.ActivityThread;
import android.app.Application;
import android.app.Instrumentation;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.ddm.DdmHandleAppName;
import android.os.IBinder;
import android.os.UserHandle;
import android.util.Log;
import android.util.Pair;

import androidx.annotation.Nullable;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;


public class UserService {

    private static String TAG;

    public static void setTag(String tag) {
        UserService.TAG = tag;
    }

    @Nullable
    public static Pair<IBinder, String> create(String[] args) {
        String name = null;
        String token = null;
        String pkg = null;
        String cls = null;
        int uid = -1;

        for (String arg : args) {
            if (arg.startsWith("--debug-name=")) {
                name = arg.substring(13);
            } else if (arg.startsWith("--token=")) {
                token = arg.substring(8);
            } else if (arg.startsWith("--package=")) {
                pkg = arg.substring(10);
            } else if (arg.startsWith("--class=")) {
                cls = arg.substring(8);
            } else if (arg.startsWith("--uid=")) {
                uid = Integer.parseInt(arg.substring(6));
            }
        }

        int userId = uid / 100000;

        Log.i(TAG, String.format("starting service %s/%s...", pkg, cls));

        IBinder service;

        try {
            ActivityThread activityThread = ActivityThread.systemMain();
            Context systemContext = activityThread.getSystemContext();

            DdmHandleAppName.setAppName(name != null ? name : pkg + ":user_service", userId);

            // This module does not apply the Refine bytecode transform. Hidden
            // *Hidden stub names must never be referenced at runtime: those
            // compileOnly classes are not present on an Android device.
            UserHandle userHandle = (UserHandle) UserHandle.class
                    .getDeclaredMethod("of", int.class).invoke(null, userId);
            Context context = (Context) Context.class.getDeclaredMethod(
                    "createPackageContextAsUser", String.class, int.class, UserHandle.class)
                    .invoke(systemContext, pkg,
                            Context.CONTEXT_INCLUDE_CODE | Context.CONTEXT_IGNORE_SECURITY, userHandle);
            Field mPackageInfo = context.getClass().getDeclaredField("mPackageInfo");
            mPackageInfo.setAccessible(true);
            Object loadedApk = mPackageInfo.get(context);

            // Some OEMs patch LoadedApk.makeApplicationInner() to call
            // Application.getProcessName().equals(packageName). A Shizuku
            // UserService is started by app_process, without bindApplication(),
            // so ActivityThread.mBoundApplication is normally null and
            // getProcessName() returns null. Seed only the missing process
            // metadata before makeApplication; keep processName distinct from
            // the app package so OEM main-process-only optimizations are skipped.
            initializeBoundApplication(activityThread, name, pkg);

            Method makeApplication = loadedApk.getClass().getDeclaredMethod("makeApplication", boolean.class, Instrumentation.class);
            Application application = (Application) makeApplication.invoke(loadedApk, true, null);
            Field mInitialApplication = activityThread.getClass().getDeclaredField("mInitialApplication");
            mInitialApplication.setAccessible(true);
            mInitialApplication.set(activityThread, application);

            ClassLoader classLoader = application.getClassLoader();
            Class<?> serviceClass = classLoader.loadClass(cls);
            Constructor<?> constructorWithContext = null;
            try {
                constructorWithContext = serviceClass.getConstructor(Context.class);
            } catch (NoSuchMethodException | SecurityException ignored) {
            }
            if (constructorWithContext != null) {
                service = (IBinder) constructorWithContext.newInstance(application);
            } else {
                service = (IBinder) serviceClass.newInstance();
            }
        } catch (Throwable tr) {
            Log.w(TAG, String.format("unable to start service %s/%s...", pkg, cls), tr);
            return null;
        }

        return new Pair<>(service, token);
    }

    private static void initializeBoundApplication(ActivityThread activityThread, String name, String packageName) {
        try {
            Field boundApplication = ActivityThread.class.getDeclaredField("mBoundApplication");
            boundApplication.setAccessible(true);
            if (boundApplication.get(activityThread) != null) return;

            Class<?> appBindDataClass = Class.forName("android.app.ActivityThread$AppBindData");
            Constructor<?> constructor = appBindDataClass.getDeclaredConstructor();
            constructor.setAccessible(true);
            Object appBindData = constructor.newInstance();

            Field processName = appBindDataClass.getDeclaredField("processName");
            processName.setAccessible(true);
            String userServiceProcess = name;
            if (userServiceProcess == null || userServiceProcess.equals(packageName)) {
                userServiceProcess = packageName + ":user_service";
            }
            processName.set(appBindData, userServiceProcess);

            // currentPackageName() expects appInfo when mBoundApplication is set.
            // An empty ApplicationInfo preserves its previous null package result.
            Field appInfo = appBindDataClass.getDeclaredField("appInfo");
            appInfo.setAccessible(true);
            appInfo.set(appBindData, new ApplicationInfo());

            boundApplication.set(activityThread, appBindData);
        } catch (Throwable failure) {
            // Keep the standard Shizuku bootstrap available on Android versions
            // whose ActivityThread internals do not expose these fields.
            Log.w(TAG, "Unable to seed ActivityThread UserService process metadata", failure);
        }
    }
}
