package com.proxyplatform.embeddedshizuku;

/** Shared by the ADB launcher and device integration tests. */
public final class EmbeddedServerCommand {
    private EmbeddedServerCommand() {}

    public static String processName(String packageName) {
        requirePackageName(packageName);
        return "kproxyx_shizuku_" + packageName.replace('.', '_');
    }

    public static String logPath(String packageName) {
        requirePackageName(packageName);
        return "/data/local/tmp/kproxyx-" + packageName + "-server.log";
    }

    public static String pidPath(String packageName) {
        requirePackageName(packageName);
        return "/data/local/tmp/kproxyx-" + packageName + "-server.pid";
    }

    public static String start(String packageName) {
        requirePackageName(packageName);
        // Detach BEFORE starting ART, as upstream's native starter does.
        // Detaching only inside Java leaves VM bootstrap exposed to ADB's
        // terminal teardown. Ignore HUP before exec as well as redirecting FDs.
        // setsid may fork when its caller is a process-group leader, so use
        // the daemon's own PID marker, not the shell's background-job PID.
        return "set -eu\numask 077\n"
                + "APK=$(pm path '" + packageName + "' | sed -n 's/^package://p' | head -n 1)\n"
                + "test -n \"$APK\" && test -r \"$APK\"\n"
                + "rm -f '" + pidPath(packageName) + "'\n"
                + "export CLASSPATH=\"$APK\"\n"
                + "/system/bin/setsid /system/bin/sh -c 'trap \"\" HUP; cd / && exec /system/bin/app_process -Djava.class.path=\"$CLASSPATH\" "
                + "-Dshizuku.library.path=\"$(dirname \"$CLASSPATH\")/lib/arm64\" "
                + "-Dkproxyx.manager.package=" + packageName + " "
                + "/system/bin --nice-name=" + processName(packageName) + " "
                + "com.proxyplatform.embeddedshizuku.EmbeddedServerMain' "
                + "</dev/null >'" + logPath(packageName) + "' 2>&1 &\n"
                + "I=0\n"
                + "while :; do\n"
                + "  P=$(cat '" + pidPath(packageName) + "' 2>/dev/null || true)\n"
                + "  case \"$P\" in ''|*[!0-9]*) ;; *) if kill -0 \"$P\" 2>/dev/null; then break; fi;; esac\n"
                + "  if [ \"$I\" -ge 50 ]; then\n"
                + "    cat '" + logPath(packageName) + "' 2>/dev/null; exit 1\n"
                + "  fi\n"
                + "  I=$((I + 1)); sleep 0.2\n"
                + "done\n"
                + "echo \"Embedded server detached; pid=$P\"";
    }

    public static String stop(String packageName) {
        requirePackageName(packageName);
        // Never signal a reused/stale PID belonging to another process.
        return "P=$(cat '" + pidPath(packageName) + "' 2>/dev/null); "
                + "case \"$P\" in ''|*[!0-9]*) exit 0;; esac; "
                + "NAME=$(tr '\\000' '\\n' < /proc/$P/cmdline 2>/dev/null | head -n 1); "
                + "if [ \"$NAME\" = '" + processName(packageName) + "' ]; then "
                + "kill \"$P\" 2>/dev/null || true; fi; "
                + "rm -f '" + pidPath(packageName) + "'";
    }

    private static void requirePackageName(String packageName) {
        if (packageName == null || !packageName.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")) {
            throw new IllegalArgumentException("Invalid Android package name");
        }
    }
}
