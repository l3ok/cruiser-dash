package za.lc79.dash

import org.junit.Assert.assertTrue
import org.junit.Test
import za.lc79.dash.util.Heartbeat
import za.lc79.dash.util.StartupJournal

class StartupJournalTest {
    @Test fun killedWhenTheBootCounterIsUnchanged() {
        val t = StartupJournal.describePrevious(Heartbeat(1_000_000, 500_000, 42, true), 1_090_000, 600_000, 42)
        assertTrue(t, "KILLED" in t && "90s" in t && "service was running" in t)
    }

    @Test fun rebootedWhenTheBootCounterChanged() {
        val t = StartupJournal.describePrevious(Heartbeat(1_000_000, 5_000_000, 42, false), 9_000_000, 60_000, 43)
        assertTrue(t, "REBOOTED" in t && "not running" in t)
    }

    @Test fun fallsBackToUptimeWhenTheBootCounterIsUnreadable() {
        assertTrue("REBOOTED" in StartupJournal.describePrevious(Heartbeat(1_000, 900_000, -1, true), 2_000_000, 60_000, -1))
        assertTrue("KILLED" in StartupJournal.describePrevious(Heartbeat(1_000, 100_000, -1, true), 2_000_000, 900_000, -1))
    }

    @Test fun noRecordIsExplained() {
        assertTrue("no earlier process" in StartupJournal.describePrevious(null, 1, 1, 1))
    }
}
