package top.niunaijun.blackbox.core.system.tls;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class TlsNetworkEpochUpdateTest {
    @Test
    public void appliedUpdateKeepsTheObserver() {
        assertEquals(TlsNetworkEpochUpdate.Effect.APPLY,
                TlsNetworkEpochUpdate.effect(TlsNetworkEpochUpdate.APPLIED, false, 0));
        assertEquals(TlsNetworkEpochUpdate.Effect.APPLY,
                TlsNetworkEpochUpdate.effect(TlsNetworkEpochUpdate.APPLIED, true, TlsNetworkEpochUpdate.RESTART_LIMIT));
    }

    @Test
    public void transportDropClearsTheProxyWithoutClosingTheObserver() {
        assertEquals(TlsNetworkEpochUpdate.Effect.DROP_PROXY,
                TlsNetworkEpochUpdate.effect(TlsNetworkEpochUpdate.TRANSPORT_DROPPED, false, 0));
        assertEquals(TlsNetworkEpochUpdate.Effect.DROP_PROXY,
                TlsNetworkEpochUpdate.effect(TlsNetworkEpochUpdate.TRANSPORT_DROPPED, true, TlsNetworkEpochUpdate.RESTART_LIMIT));
    }

    @Test
    public void rejectedUpdateRestartsUntilTheLimitAndDoesNotRecurse() {
        assertEquals(TlsNetworkEpochUpdate.Effect.RESTART_OBSERVER,
                TlsNetworkEpochUpdate.effect(TlsNetworkEpochUpdate.REJECTED, false, 0));
        assertEquals(TlsNetworkEpochUpdate.Effect.RESTART_OBSERVER,
                TlsNetworkEpochUpdate.effect(TlsNetworkEpochUpdate.REJECTED, false, TlsNetworkEpochUpdate.RESTART_LIMIT - 1));
        assertEquals(TlsNetworkEpochUpdate.Effect.STAY_CLOSED,
                TlsNetworkEpochUpdate.effect(TlsNetworkEpochUpdate.REJECTED, true, 0));
        assertEquals(TlsNetworkEpochUpdate.Effect.STAY_CLOSED,
                TlsNetworkEpochUpdate.effect(TlsNetworkEpochUpdate.REJECTED, false, TlsNetworkEpochUpdate.RESTART_LIMIT));
        assertEquals(TlsNetworkEpochUpdate.Effect.RESTART_OBSERVER,
                TlsNetworkEpochUpdate.effect(-1, false, 0));
    }
}
