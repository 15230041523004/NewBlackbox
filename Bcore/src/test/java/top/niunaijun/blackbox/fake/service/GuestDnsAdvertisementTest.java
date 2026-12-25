package top.niunaijun.blackbox.fake.service;

/** Standalone deterministic test; run with javac/java without Android or Gradle. */
public final class GuestDnsAdvertisementTest {
    public static void main(String[] args) {
        requiredGuestSeesTunnelDns();
        unselectedGuestKeepsPublicFallback();
        unknownGuestStateFailsClosed();
        hostProcessKeepsPublicFallback();
        unboundGuestProcessFailsClosed();
        missingHooksRefuseRequiredAndUnknown();
        missingHooksKeepConfirmedUnselected();
        publicDnsDetection();
        requiredGuestRewritesPropertyAndResolvViews();
        unselectedGuestKeepsPublicPropertyViews();
        System.out.println("PASS GuestDnsAdvertisementTest (10 cases)");
    }

    private static void requiredGuestSeesTunnelDns() {
        check(GuestDnsAdvertisement.useTunnelDns(true, true, true),
                "required guest must use tunnel DNS");
        String[] servers = GuestDnsAdvertisement.servers(true);
        check(servers.length == 1 && GuestDnsAdvertisement.TUNNEL.equals(servers[0]),
                "required guest must advertise tunnel DNS only");
        check(!GuestDnsAdvertisement.isPublicDns(servers[0]),
                "required guest advertisement must not include public DNS");
    }

    private static void unselectedGuestKeepsPublicFallback() {
        check(!GuestDnsAdvertisement.useTunnelDns(true, true, false),
                "confirmed unselected guest keeps public fallback");
        String[] servers = GuestDnsAdvertisement.servers(false);
        check(servers.length == 2
                        && GuestDnsAdvertisement.PUBLIC_PRIMARY.equals(servers[0])
                        && GuestDnsAdvertisement.PUBLIC_SECONDARY.equals(servers[1]),
                "unselected guest advertisement stays unchanged");
    }

    private static void unknownGuestStateFailsClosed() {
        check(GuestDnsAdvertisement.useTunnelDns(true, false, false),
                "unknown required state must not advertise public DNS");
        String[] servers = GuestDnsAdvertisement.servers(
                GuestDnsAdvertisement.useTunnelDns(true, false, false));
        check(servers.length == 1 && GuestDnsAdvertisement.TUNNEL.equals(servers[0]),
                "unknown guest state advertises tunnel DNS");
    }

    private static void hostProcessKeepsPublicFallback() {
        check(!GuestDnsAdvertisement.useTunnelDns(false, false, false),
                "non-guest process is unchanged");
    }

    private static void unboundGuestProcessFailsClosed() {
        check(GuestDnsAdvertisement.useTunnelDns(true, false, false),
                "guest process before required state is known must not use public DNS");
    }

    private static void missingHooksRefuseRequiredAndUnknown() {
        check(GuestDnsAdvertisement.useTunnelDns(true, false, false, false),
                "unknown guest with missing hooks must not use public DNS");
        check(GuestDnsAdvertisement.useTunnelDns(true, true, true, false),
                "required guest with missing hooks must not use public DNS");
        String[] servers = GuestDnsAdvertisement.servers(
                GuestDnsAdvertisement.useTunnelDns(true, true, true, false));
        check(servers.length == 1 && GuestDnsAdvertisement.TUNNEL.equals(servers[0]),
                "required guest with missing hooks advertises tunnel DNS");
    }

    private static void missingHooksKeepConfirmedUnselected() {
        check(!GuestDnsAdvertisement.useTunnelDns(true, true, false, false),
                "confirmed unselected guest keeps public fallback even if hooks are missing");
    }

    private static void publicDnsDetection() {
        check(GuestDnsAdvertisement.isPublicDns("8.8.8.8"), "8.8.8.8 is public DNS");
        check(GuestDnsAdvertisement.isPublicDns("8.8.4.4"), "8.8.4.4 is public DNS");
        check(!GuestDnsAdvertisement.isPublicDns("172.19.0.1"), "tunnel DNS is not public DNS");
    }

    private static void requiredGuestRewritesPropertyAndResolvViews() {
        check("172.19.0.1".equals(GuestDnsAdvertisement.rewriteProperty("net.dns1", "8.8.8.8", true)),
                "required guest net.dns1 must become tunnel DNS");
        check("".equals(GuestDnsAdvertisement.rewriteProperty("net.dns2", "8.8.4.4", true)),
                "required guest net.dns2 must hide public DNS");
        check("nameserver 172.19.0.1\n".equals(GuestDnsAdvertisement.resolvConf(true)),
                "required guest resolv.conf must advertise tunnel DNS");
        check(GuestDnsAdvertisement.isResolvConf("/etc/resolv.conf"),
                "/etc/resolv.conf is a guest DNS view");
        check(GuestDnsAdvertisement.isResolvConf("/system/etc/resolv.conf"),
                "/system/etc/resolv.conf is a guest DNS view");
        check(!GuestDnsAdvertisement.resolvConf(true).contains("8.8.8.8"),
                "required guest resolv.conf must not contain public DNS");
        check("/blackbox-dns-denied/resolv.conf".equals(GuestDnsAdvertisement.deniedResolvPath()),
                "missing tunnel resolv.conf must deny the real file");
        check(!GuestDnsAdvertisement.isResolvConf(GuestDnsAdvertisement.deniedResolvPath()),
                "denied path is not the host resolv.conf");
    }

    private static void unselectedGuestKeepsPublicPropertyViews() {
        check("8.8.8.8".equals(GuestDnsAdvertisement.rewriteProperty("net.dns1", "8.8.8.8", false)),
                "unselected guest keeps original net.dns1");
        check(GuestDnsAdvertisement.resolvConf(false) == null,
                "unselected guest keeps the historical resolv.conf");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
