package top.niunaijun.blackbox.fake.service;

/**
 * DNS servers visible to a BCore guest. Required guests see the internal
 * tunnel resolver. Unselected guests keep the historical public fallback.
 * Unknown required state fails closed onto the tunnel resolver.
 */
public final class GuestDnsAdvertisement {
    public static final String TUNNEL = "172.19.0.1";
    public static final String PUBLIC_PRIMARY = "8.8.8.8";
    public static final String PUBLIC_SECONDARY = "8.8.4.4";

    private GuestDnsAdvertisement() {}

    public static boolean useTunnelDns(boolean guest, boolean stateKnown, boolean required) {
        return useTunnelDns(guest, stateKnown, required, true);
    }

    public static boolean useTunnelDns(boolean guest, boolean stateKnown, boolean required, boolean hooksReady) {
        if (!guest) return false;
        if (!hooksReady && (!stateKnown || required)) return true;
        if (!stateKnown) return true;
        return required;
    }

    public static String[] servers(boolean tunnelRequired) {
        if (tunnelRequired) {
            return new String[] { TUNNEL };
        }
        return new String[] { PUBLIC_PRIMARY, PUBLIC_SECONDARY };
    }

    public static boolean isPublicDns(String host) {
        return PUBLIC_PRIMARY.equals(host) || PUBLIC_SECONDARY.equals(host);
    }

    public static boolean isDnsProperty(String key) {
        return "net.dns1".equals(key) || "net.dns2".equals(key)
                || "net.dns3".equals(key) || "net.dns4".equals(key);
    }

    public static String rewriteProperty(String key, String original, boolean tunnelRequired) {
        if (!tunnelRequired || !isDnsProperty(key)) return original;
        if ("net.dns1".equals(key)) return TUNNEL;
        return "";
    }

    public static String resolvConf(boolean tunnelRequired) {
        if (!tunnelRequired) return null;
        return "nameserver " + TUNNEL + "\n";
    }

    public static boolean isResolvConf(String path) {
        return "/etc/resolv.conf".equals(path) || "/system/etc/resolv.conf".equals(path);
    }

    public static String deniedResolvPath() {
        return "/blackbox-dns-denied/resolv.conf";
    }
}
