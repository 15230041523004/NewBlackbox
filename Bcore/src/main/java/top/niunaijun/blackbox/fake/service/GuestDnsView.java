package top.niunaijun.blackbox.fake.service;

import android.os.Process;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.core.IOCore;
import top.niunaijun.blackbox.core.NativeCore;
import top.niunaijun.blackbox.core.env.BEnvironment;
import top.niunaijun.blackbox.utils.FileUtils;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Guest-visible DNS besides LinkProperties: net.dns*, resolv.conf, and the
 * IDnsResolver inject state. Required or unknown guests see 172.19.0.1 only.
 */
public final class GuestDnsView {
    private static final String TAG = "GuestDnsView";
    private static volatile boolean resolverProxyFailed;
    private static volatile boolean resolvFileHooksFailed;
    private static volatile String fakeResolvPath;
    private static final SecureRandom DNS_CID_RANDOM = new SecureRandom();

    private GuestDnsView() {}

    static String newDnsCid() {
        byte[] bytes = new byte[16];
        DNS_CID_RANDOM.nextBytes(bytes);
        boolean zero = true;
        for (byte value : bytes) {
            if (value != 0) {
                zero = false;
                break;
            }
        }
        if (zero) bytes[15] = 1;
        StringBuilder cid = new StringBuilder(32);
        for (byte value : bytes) {
            cid.append(String.format("%02x", value & 0xff));
        }
        return cid.toString();
    }

    static void emitDnsEvent(String cid, String op, String dir, String result, String durMs,
                             String name, String resolver, String route, String close) {
        try {
            int profile = -1;
            String pkg = "-";
            try {
                profile = BActivityThread.getUserId();
                String appPkg = BActivityThread.getAppPackageName();
                if (appPkg != null && !appPkg.isEmpty()) pkg = appPkg;
            } catch (Throwable ignored) {
            }
            String line = "ts=" + isoNow()
                    + " cid=" + token(cid)
                    + " pid=" + Process.myPid()
                    + " tid=" + Process.myTid()
                    + " profile=" + (profile < 0 ? "-" : Integer.toString(profile))
                    + " pkg=" + token(pkg)
                    + " rev=-"
                    + " op=" + token(op)
                    + " dir=" + token(dir)
                    + " result=" + token(result)
                    + " tx=0 rx=0"
                    + " dur_ms=" + token(durMs)
                    + " timeout_ms=-"
                    + " close=" + token(close)
                    + " rc=- errno=-"
                    + " name=" + token(name)
                    + " resolver=" + token(resolver)
                    + " route=" + token(route);
            Slog.i(TAG, line);
        } catch (Throwable ignored) {
        }
    }

    static String elapsedMs(long startedNs) {
        return Long.toString((System.nanoTime() - startedNs) / 1_000_000L);
    }

    private static String isoNow() {
        long now = System.currentTimeMillis();
        TimeZone zone = TimeZone.getDefault();
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS", Locale.US);
        format.setTimeZone(zone);
        int offsetMs = zone.getOffset(now);
        char sign = offsetMs >= 0 ? '+' : '-';
        int abs = Math.abs(offsetMs);
        int hours = abs / 3_600_000;
        int minutes = (abs / 60_000) % 60;
        return format.format(new Date(now)) + String.format(Locale.US, "%c%02d:%02d", sign, hours, minutes);
    }

    private static String token(String value) {
        if (value == null) return "-";
        String raw = value.trim();
        if (raw.isEmpty()) return "-";
        return raw.replace(' ', '_').replace('\n', '_').replace('\r', '_');
    }

    public static void install() {
        refresh();
    }

    public static synchronized void refresh() {
        long started = System.nanoTime();
        boolean tunnel = GuestNetworkView.isTunnelRequired();
        String cid = newDnsCid();
        String resolver = tunnel ? GuestDnsAdvertisement.TUNNEL : "-";
        String route = tunnel ? "tunnel" : "host";
        emitDnsEvent(cid, "dns_query", "int", "ok", "-", "-", resolver, route, "-");
        if (tunnel) {
            publishResolvGuardOverlay();
        }
        try {
            NativeCore.setGuestTunnelDns(tunnel);
        } catch (Throwable ignored) {
        }
        rewriteNativeProperties(tunnel);
        noteResolvFileHooks();
        if (tunnel) {
            ensureFakeResolv();
            installUnhookedResolvGuard();
        }
        emitDnsEvent(cid, "dns_reply", "int", "ok", elapsedMs(started), "-", resolver, route, "-");
    }

    public static String rewriteProperty(String key, String original) {
        refreshNativeFlag();
        return GuestDnsAdvertisement.rewriteProperty(
                key, original, GuestNetworkView.isTunnelRequired());
    }

    public static String redirectResolvConf(String path) {
        if (!GuestDnsAdvertisement.isResolvConf(path) || !GuestNetworkView.isTunnelRequired()) {
            return path;
        }
        if (!resolvFileHooksReady()) {
            return GuestDnsAdvertisement.deniedResolvPath();
        }
        String fake = ensureFakeResolv();
        if (fake != null && new File(fake).isFile()) {
            return fake;
        }
        return GuestDnsAdvertisement.deniedResolvPath();
    }

    public static void noteResolverProxyFailed() {
        resolverProxyFailed = true;
        Slog.w(TAG, "IDnsResolver proxy is unavailable; required guests stay fail-closed");
    }

    public static void noteResolverProxyReady() {
        resolverProxyFailed = false;
    }

    public static boolean resolverProxyFailed() {
        return resolverProxyFailed;
    }

    public static boolean mustRefuseResolverLookups() {
        if (!GuestNetworkView.isTunnelRequired()) return false;
        // Missing IDnsResolver is covered by native getaddrinfo hooks plus the
        // resolv file guard. Refusing every Os lookup here turns a covered
        // tunnel DNS path into EAGAIN and never reaches bt_gateway_resolve.
        return resolvFileHooksFailed || !resolvFileGuardActive();
    }

    public static boolean resolvFileGuardActive() {
        try {
            return NativeCore.resolvFileGuardActive();
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean resolvFileHooksReady() {
        try {
            return NativeCore.resolvHooksReady();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void noteResolvFileHooks() {
        boolean ready = resolvFileHooksReady();
        resolvFileHooksFailed = !ready;
        if (ready || !GuestNetworkView.isTunnelRequired()) {
            return;
        }
        installUnhookedResolvGuard();
        Slog.w(TAG, "resolv file hooks are not ready; required guests stay fail-closed");
    }

    private static void installUnhookedResolvGuard() {
        if (!GuestNetworkView.isTunnelRequired()) {
            return;
        }
        publishResolvGuardOverlay();
        try {
            if (!NativeCore.installResolvFileGuard() && !NativeCore.resolvFileGuardActive()) {
                Slog.w(TAG, "unhooked resolv file guard did not install");
            }
        } catch (Throwable error) {
            Slog.w(TAG, "unhooked resolv file guard failed: " + error.getMessage());
        }
    }

    private static void publishResolvGuardOverlay() {
        try {
            File dir = new File(BEnvironment.getVirtualRoot(), "dns");
            FileUtils.mkdirs(dir);
            File overlay = new File(dir, "denied-resolv.conf");
            FileUtils.writeToFile(new byte[0], overlay);
            NativeCore.setResolvGuardOverlay(overlay.getAbsolutePath());
        } catch (Throwable error) {
            Slog.w(TAG, "unhooked resolv overlay was not published: " + error.getMessage());
        }
    }

    private static void refreshNativeFlag() {
        try {
            NativeCore.setGuestTunnelDns(GuestNetworkView.isTunnelRequired());
        } catch (Throwable ignored) {
        }
    }

    private static void rewriteNativeProperties(boolean tunnel) {
        try {
            if (tunnel) {
                NativeCore.updateSpoofedProperty("net.dns1", GuestDnsAdvertisement.TUNNEL);
                NativeCore.updateSpoofedProperty("net.dns2", "");
                NativeCore.updateSpoofedProperty("net.dns3", "");
                NativeCore.updateSpoofedProperty("net.dns4", "");
            } else {
                NativeCore.updateSpoofedProperty("net.dns1", "");
                NativeCore.updateSpoofedProperty("net.dns2", "");
                NativeCore.updateSpoofedProperty("net.dns3", "");
                NativeCore.updateSpoofedProperty("net.dns4", "");
            }
        } catch (Throwable ignored) {
        }
    }

    private static synchronized String ensureFakeResolv() {
        try {
            File dir = new File(BEnvironment.getVirtualRoot(), "dns");
            FileUtils.mkdirs(dir);
            File fake = new File(dir, "resolv.conf");
            String body = GuestDnsAdvertisement.resolvConf(true);
            FileUtils.writeToFile(body.getBytes(StandardCharsets.US_ASCII), fake);
            fakeResolvPath = fake.getAbsolutePath();
            IOCore.get().addRedirect("/etc/resolv.conf", fakeResolvPath);
            IOCore.get().addRedirect("/system/etc/resolv.conf", fakeResolvPath);
            try {
                NativeCore.setGuestResolvPath(fakeResolvPath);
            } catch (Throwable ignored) {
            }
            return fakeResolvPath;
        } catch (Throwable error) {
            Slog.w(TAG, "cannot publish tunnel resolv.conf: " + error.getMessage());
            fakeResolvPath = null;
            try {
                NativeCore.setGuestResolvPath("");
            } catch (Throwable ignored) {
            }
            return null;
        }
    }
}
