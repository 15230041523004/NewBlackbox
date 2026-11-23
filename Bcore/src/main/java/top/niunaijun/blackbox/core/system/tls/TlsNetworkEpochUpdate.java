package top.niunaijun.blackbox.core.system.tls;

/**
 * Maps the native network-epoch update result onto the registry's next step.
 *
 * <p>Native codes, also returned by {@code nativeUpdateNetworkEpoch}:
 * {@link #APPLIED} is JNI true, {@link #REJECTED} is JNI false, and
 * {@link #TRANSPORT_DROPPED} means the epoch was committed but a control
 * frame could not be sent. A transport drop must not tear down the observer:
 * the proxy channel is already closed and can be opened again. A rejected
 * update restarts the observer once; a nested rejection stays closed so a
 * restart cannot recurse.
 */
public final class TlsNetworkEpochUpdate {
    public static final int REJECTED = 0;
    public static final int APPLIED = 1;
    public static final int TRANSPORT_DROPPED = 2;
    /** Nested and repeated rejected updates must not restart without a bound. */
    public static final int RESTART_LIMIT = 3;

    public enum Effect {
        APPLY,
        DROP_PROXY,
        RESTART_OBSERVER,
        STAY_CLOSED
    }

    private TlsNetworkEpochUpdate() {}

    public static Effect effect(int nativeResult, boolean restartInProgress, int restartsAlreadyUsed) {
        if (nativeResult == APPLIED) return Effect.APPLY;
        if (nativeResult == TRANSPORT_DROPPED) return Effect.DROP_PROXY;
        if (restartInProgress || restartsAlreadyUsed >= RESTART_LIMIT) return Effect.STAY_CLOSED;
        return Effect.RESTART_OBSERVER;
    }
}
