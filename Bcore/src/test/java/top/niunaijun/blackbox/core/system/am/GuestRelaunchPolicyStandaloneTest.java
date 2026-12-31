package top.niunaijun.blackbox.core.system.am;

/** Standalone deterministic test; run with javac/java without Android or Gradle. */
public final class GuestRelaunchPolicyStandaloneTest {
    public static void main(String[] args) {
        check(!GuestRelaunchPolicy.shouldStopRemovedGuest(false, true),
                "finished guest with a live process must not be swipe-killed");
        check(!GuestRelaunchPolicy.shouldStopRemovedGuest(true, false),
                "unfinished live activity must not be swipe-killed");
        check(GuestRelaunchPolicy.shouldStopRemovedGuest(false, false),
                "dead guest after task removal may stop");
        check(!GuestRelaunchPolicy.stubSlotFree(false, false, true, true),
                "dying stub pid must keep the slot occupied");
        check(GuestRelaunchPolicy.stubSlotFree(false, false, false, false),
                "idle slot is free");
        check(!GuestRelaunchPolicy.initClientReady(false, false, false),
                "null init bundle is not a ready client");
        check(GuestRelaunchPolicy.initClientReady(true, true, true),
                "live client binder is ready");
        System.out.println("PASS GuestRelaunchPolicyStandaloneTest (7 cases)");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
