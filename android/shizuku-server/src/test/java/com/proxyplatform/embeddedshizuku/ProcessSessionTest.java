package com.proxyplatform.embeddedshizuku;

import static org.junit.Assert.*;
import org.junit.Test;

public class ProcessSessionTest {
    @Test public void readsSessionRatherThanParentOrProcessGroup() {
        assertEquals(321, ProcessSession.fromStat("321 (app_process) S 1 320 321 0 -1 4194304"));
    }
    @Test public void permitsSpacesAndParenthesesInProcessName() {
        assertEquals(456, ProcessSession.fromStat("456 (daemon (worker)) S 1 455 456 0 -1"));
    }
    @Test public void rejectsMalformedOrIncompleteStatus() {
        for (String stat : new String[]{"", "123", "1 (daemon)", "1 (daemon) S 1", "1 (daemon) S 1 1 0"}) {
            assertThrows(IllegalArgumentException.class, () -> ProcessSession.fromStat(stat));
        }
    }
}
