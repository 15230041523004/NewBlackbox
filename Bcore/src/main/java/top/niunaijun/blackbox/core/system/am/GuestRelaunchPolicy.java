package top.niunaijun.blackbox.core.system.am;

/**
 * Host relaunch of a finished guest must reuse a still-live process.
 * Recents dropping that finished task is not a user swipe-kill.
 */
public final class GuestRelaunchPolicy {
    private GuestRelaunchPolicy() {}

    public static boolean shouldStopRemovedGuest(boolean unfinishedActivityProcessAlive,
                                                 boolean packageProcessAlive) {
        return !unfinishedActivityProcessAlive && !packageProcessAlive;
    }

    public static boolean stubSlotFree(boolean recorded,
                                       boolean runningProcess,
                                       boolean dyingSlot,
                                       boolean dyingPidAlive) {
        return !(recorded || runningProcess || dyingSlot || dyingPidAlive);
    }

    public static boolean initClientReady(boolean bundlePresent,
                                          boolean binderPresent,
                                          boolean binderAlive) {
        return bundlePresent && binderPresent && binderAlive;
    }
}
