package top.niunaijun.blackbox.core.system.tls;

import org.junit.Test;

import top.niunaijun.blackbox.core.system.BProcessManagerService;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

public class TlsConfigReadPolicyTest {
    @Test
    public void registeredGuestReadsOwnScopeOnly() {
        BProcessManagerService.NetworkCaller guest = new BProcessManagerService.NetworkCaller(
                0, "ru.yandex.taxi", "ru.yandex.taxi", 27685, 0);
        TlsConfigReadPolicy.authorize(guest, 0, "ru.yandex.taxi", false);
        try {
            TlsConfigReadPolicy.authorize(guest, 0, "com.other.app", false);
            fail("foreign package");
        } catch (SecurityException rejected) {
            assertEquals(true, rejected.getMessage().contains("com.other.app"));
        }
        try {
            TlsConfigReadPolicy.authorize(guest, 2, "ru.yandex.taxi", false);
            fail("foreign profile");
        } catch (SecurityException rejected) {
            assertEquals(true, rejected.getMessage().contains("requestedUser=2"));
        }
    }

    @Test
    public void unregisteredCallerIsRejectedUnlessMain() {
        try {
            TlsConfigReadPolicy.authorize(null, 0, "ru.yandex.taxi", false);
            fail("non-main");
        } catch (SecurityException rejected) {
            assertEquals("TLS control caller is not MAIN", rejected.getMessage());
        }
        TlsConfigReadPolicy.authorize(null, 0, "ru.yandex.taxi", true);
    }
}
