package rikka.shizuku.server;

import android.app.ActivityThread;
import android.app.Application;
import android.app.Instrumentation;
import android.content.Context;
import android.ddm.DdmHandleAppName;
import android.os.IBinder;
import android.os.UserHandle;
import android.util.Log;
import android.util.Pair;

import androidx.annotation.Nullable;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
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
            // Upstream Shizuku (the server Shizzi runs on) hands the service this
            // package context and never calls LoadedApk.makeApplication(). Some
            // OEM ROMs patch makeApplicationInner() to compare a process name
            // that is null in an app_process-started helper, so the Application
            // bootstrap throws there. It stays the first choice for devices
            // where it already works; any failure falls back to the upstream
            // behaviour instead of aborting the whole UserService.
            Context serviceContext = context;
            ClassLoader classLoader = context.getClassLoader();
            try {
                Field mPackageInfo = context.getClass().getDeclaredField("mPackageInfo");
                mPackageInfo.setAccessible(true);
                Object loadedApk = mPackageInfo.get(context);
                Method makeApplication = loadedApk.getClass().getDeclaredMethod("makeApplication", boolean.class, Instrumentation.class);
                Application application = (Application) makeApplication.invoke(loadedApk, true, null);
                if (application == null) {
                    throw new IllegalStateException("makeApplication returned null");
                }
                Field mInitialApplication = activityThread.getClass().getDeclaredField("mInitialApplication");
                mInitialApplication.setAccessible(true);
                mInitialApplication.set(activityThread, application);
                serviceContext = application;
                if (application.getClassLoader() != null) {
                    classLoader = application.getClassLoader();
                }
            } catch (Throwable bootstrapFailure) {
                Throwable cause = bootstrapFailure instanceof InvocationTargetException
                        && bootstrapFailure.getCause() != null
                        ? bootstrapFailure.getCause() : bootstrapFailure;
                Log.w(TAG, "Application bootstrap unavailable on this ROM; "
                        + "continuing with the package context like upstream Shizuku: " + cause);
            }

            Class<?> serviceClass = classLoader.loadClass(cls);
            Constructor<?> constructorWithContext = null;
            try {
                constructorWithContext = serviceClass.getConstructor(Context.class);
            } catch (NoSuchMethodException | SecurityException ignored) {
            }
            if (constructorWithContext != null) {
                service = (IBinder) constructorWithContext.newInstance(serviceContext);
            } else {
                service = (IBinder) serviceClass.newInstance();
            }
        } catch (Throwable tr) {
            Log.w(TAG, String.format("unable to start service %s/%s...", pkg, cls), tr);
            return null;
        }

        return new Pair<>(service, token);
    }
}
