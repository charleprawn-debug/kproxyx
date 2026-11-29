package com.proxyplatform.embeddedshizuku;

import static org.junit.Assert.*;

import java.nio.charset.StandardCharsets;
import org.junit.Test;

public class EmbeddedServerCommandTest {
    private static final String PACKAGE = "com.example.offline";

    @Test public void detachesAndIgnoresHangupBeforeStartingArt() {
        String command = EmbeddedServerCommand.start(PACKAGE);
        int detach = command.indexOf("/system/bin/setsid ");
        int ignoreHangup = command.indexOf("trap \"\" HUP;");
        int art = command.indexOf("exec /system/bin/app_process ");
        assertTrue(detach >= 0 && detach < ignoreHangup && ignoreHangup < art);
        assertTrue(command.contains("</dev/null >'"));
        assertTrue(command.contains("2>&1 &"));
    }

    @Test public void usesDaemonPidRatherThanPotentiallyForkedWrapperPid() {
        String command = EmbeddedServerCommand.start(PACKAGE);
        assertFalse(command.contains("P=$!"));
        assertTrue(command.contains(EmbeddedServerCommand.pidPath(PACKAGE)));
        assertTrue(command.contains("kill -0 \"$P\""));
        assertTrue(command.contains("\"$I\" -ge 50"));
        assertTrue(command.contains("umask 077"));
    }

    @Test public void startupAndStopScriptsParseAsPosixShell() throws Exception {
        for (String command : new String[]{EmbeddedServerCommand.start(PACKAGE), EmbeddedServerCommand.stop(PACKAGE)}) {
            Process process = new ProcessBuilder("sh", "-n").redirectErrorStream(true).start();
            try (java.io.OutputStream input = process.getOutputStream()) {
                input.write(command.getBytes(StandardCharsets.UTF_8));
            }
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertEquals(output, 0, process.waitFor());
        }
    }

    @Test public void refusesPackageNameInjection() {
        for (String name : new String[]{null, "", "a;id", "a.b'c", "../a.b", "a b.c", "a.b\nid"}) {
            assertThrows(IllegalArgumentException.class, () -> EmbeddedServerCommand.start(name));
            assertThrows(IllegalArgumentException.class, () -> EmbeddedServerCommand.stop(name));
        }
    }

    @Test public void stopChecksProcessIdentityBeforeSignallingPid() {
        String command = EmbeddedServerCommand.stop(PACKAGE);
        assertTrue(command.contains("/proc/$P/cmdline"));
        assertTrue(command.contains("[ \"$NAME\" = '" + EmbeddedServerCommand.processName(PACKAGE) + "' ]"));
        assertFalse(command.contains("killall"));
    }
}
