package top.niunaijun.blackbox.core.system.tls;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

public class StubGuestReattachTest {
    @Test
    public void virtualizedTaxiStubIsTheGuestForItsOwnSlot() {
        StubGuestReattach.Identity identity = new StubGuestReattach.Identity(
                "ru.yandex.taxi", "ru.yandex.taxi", 0, 0);
        StubGuestReattach.Identity accepted = StubGuestReattach.accept(
                "com.blacktwin:p0", "com.blacktwin", identity, 24800, 17914);
        assertSame(identity, accepted);
        assertEquals(0, StubGuestReattach.stubBpid("com.blacktwin:p0", "com.blacktwin"));
    }

    @Test
    public void mainProcessAndMismatchedSlotStayUnauthorized() {
        StubGuestReattach.Identity taxi = new StubGuestReattach.Identity(
                "ru.yandex.taxi", "ru.yandex.taxi", 0, 0);
        assertNull(StubGuestReattach.accept("com.blacktwin", "com.blacktwin", taxi, 17914, 17914));
        assertNull(StubGuestReattach.accept("com.blacktwin:p0", "com.blacktwin", taxi, 17914, 17914));
        assertNull(StubGuestReattach.accept(
                "com.blacktwin:p1",
                "com.blacktwin",
                taxi,
                24800,
                17914));
        assertNull(StubGuestReattach.accept(
                "com.blacktwin:p0",
                "com.blacktwin",
                new StubGuestReattach.Identity("com.blacktwin", "com.blacktwin", 0, 0),
                24800,
                17914));
        assertNull(StubGuestReattach.accept("com.blacktwin:p0", "com.blacktwin", null, 24800, 17914));
        assertEquals(-1, StubGuestReattach.stubBpid("com.blacktwin:p", "com.blacktwin"));
    }
}
