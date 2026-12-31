package top.niunaijun.blackbox.core.system.am;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class GuestRelaunchPolicyTest {
    @Test
    public void finishedGuestWithLiveProcessIsNotASwipeKill() {
        assertFalse(GuestRelaunchPolicy.shouldStopRemovedGuest(false, true));
    }

    @Test
    public void unfinishedLiveActivityIsNotASwipeKill() {
        assertFalse(GuestRelaunchPolicy.shouldStopRemovedGuest(true, true));
        assertFalse(GuestRelaunchPolicy.shouldStopRemovedGuest(true, false));
    }

    @Test
    public void deadGuestAfterTaskRemovalMayStop() {
        assertTrue(GuestRelaunchPolicy.shouldStopRemovedGuest(false, false));
    }

    @Test
    public void dyingStubSlotStaysOccupiedUntilPidGone() {
        assertFalse(GuestRelaunchPolicy.stubSlotFree(false, false, true, true));
        assertFalse(GuestRelaunchPolicy.stubSlotFree(false, false, true, false));
        assertFalse(GuestRelaunchPolicy.stubSlotFree(false, true, false, false));
        assertFalse(GuestRelaunchPolicy.stubSlotFree(true, false, false, false));
        assertTrue(GuestRelaunchPolicy.stubSlotFree(false, false, false, false));
    }

    @Test
    public void missingInitBundleIsNotAReadyClient() {
        assertFalse(GuestRelaunchPolicy.initClientReady(false, false, false));
        assertFalse(GuestRelaunchPolicy.initClientReady(true, false, false));
        assertFalse(GuestRelaunchPolicy.initClientReady(true, true, false));
        assertTrue(GuestRelaunchPolicy.initClientReady(true, true, true));
    }
}
