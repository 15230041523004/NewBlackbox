package top.niunaijun.blackbox.fake.service;

import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.net.ConnectivityManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Message;
import android.os.Messenger;
import android.os.RemoteException;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.utils.Slog;

/** Guest-visible network metadata only. Network handles and socket routing stay real. */
public final class GuestNetworkView {
    private static final String TAG = "GuestNetworkView";
    private static HandlerThread callbacks;

    private GuestNetworkView() {}

    public static boolean isGuest() {
        return BActivityThread.isThreadInit() && BActivityThread.getAppConfig() != null;
    }

    private static boolean isGuestProcess() {
        try {
            if (BlackBoxCore.get().isBlackProcess()) return true;
        } catch (Throwable ignored) {
        }
        return isGuest();
    }

    public static boolean isTunnelRequired() {
        boolean guest = isGuestProcess();
        if (!guest) return false;
        Boolean knownRequired = queryKnownRequired();
        boolean stateKnown = knownRequired != null;
        boolean required = Boolean.TRUE.equals(knownRequired);
        return GuestDnsAdvertisement.useTunnelDns(guest, stateKnown, required, hooksReady());
    }

    public static Object resolveTunnelOs(Method method, Object[] args) throws android.system.ErrnoException {
        if (!isTunnelRequired() || method == null || args == null) return null;
        String node = null;
        int family = 0;
        for (Object arg : args) {
            if (node == null && arg instanceof String) node = (String) arg;
            if (arg != null && arg.getClass().getName().endsWith("StructAddrinfo")) {
                try {
                    family = arg.getClass().getField("ai_family").getInt(arg);
                } catch (Throwable ignored) {
                }
            }
        }
        if (node == null || node.isEmpty()) return null;
        long started = System.nanoTime();
        String cid = GuestDnsView.newDnsCid();
        String resolver = GuestDnsAdvertisement.TUNNEL;
        String route = "tunnel";
        GuestDnsView.emitDnsEvent(cid, "dns_query", "out", "ok", "-", node, resolver, route, "-");
        try {
            Class<?> agent = Class.forName("com.blacktwin.network.runtime.GuestNetworkAgent");
            Object instance = agent.getField("INSTANCE").get(null);
            Object resolved = agent.getMethod("resolveTunnel", String.class, int.class)
                    .invoke(instance, node, family);
            if (resolved == null) {
                if (!isNumericNode(node)) {
                    GuestDnsView.emitDnsEvent(cid, "dns_reply", "in", "fail", GuestDnsView.elapsedMs(started),
                            node, resolver, route, "fail_closed");
                    throw new android.system.ErrnoException(method.getName(), android.system.OsConstants.EAGAIN);
                }
                GuestDnsView.emitDnsEvent(cid, "dns_reply", "in", "ok", GuestDnsView.elapsedMs(started),
                        node, resolver, route, "-");
                return null;
            }
            String[] addresses = (String[]) resolved;
            if (addresses.length == 0) {
                GuestDnsView.emitDnsEvent(cid, "dns_reply", "in", "fail", GuestDnsView.elapsedMs(started),
                        node, resolver, route, "fail_closed");
                throw new android.system.ErrnoException(method.getName(), android.system.OsConstants.EAGAIN);
            }
            java.net.InetAddress[] out = new java.net.InetAddress[addresses.length];
            for (int i = 0; i < addresses.length; i++) {
                out[i] = java.net.InetAddress.getByAddress(node, parseAddress(addresses[i]));
            }
            GuestDnsView.emitDnsEvent(cid, "dns_reply", "in", "ok", GuestDnsView.elapsedMs(started),
                    node, resolver, route, "-");
            if ("gethostbyname".equals(method.getName()) || "gethostbyaddr".equals(method.getName())) {
                return out[0];
            }
            return out;
        } catch (android.system.ErrnoException refused) {
            throw refused;
        } catch (Throwable ignored) {
            GuestDnsView.emitDnsEvent(cid, "dns_reply", "in", "fail", GuestDnsView.elapsedMs(started),
                    node, resolver, route, "fail_closed");
            throw new android.system.ErrnoException(method.getName(), android.system.OsConstants.EAGAIN);
        }
    }

    public static java.net.InetAddress[] resolveTunnelHost(String node, int family)
            throws android.system.ErrnoException {
        if (!isTunnelRequired() || node == null || node.isEmpty()) return null;
        long started = System.nanoTime();
        String cid = GuestDnsView.newDnsCid();
        String resolver = GuestDnsAdvertisement.TUNNEL;
        String route = "tunnel";
        GuestDnsView.emitDnsEvent(cid, "dns_query", "out", "ok", "-", node, resolver, route, "-");
        try {
            Class<?> agent = Class.forName("com.blacktwin.network.runtime.GuestNetworkAgent");
            Object instance = agent.getField("INSTANCE").get(null);
            Object resolved = agent.getMethod("resolveTunnel", String.class, int.class)
                    .invoke(instance, node, family);
            if (resolved == null) {
                if (!isNumericNode(node)) {
                    GuestDnsView.emitDnsEvent(cid, "dns_reply", "in", "fail", GuestDnsView.elapsedMs(started),
                            node, resolver, route, "fail_closed");
                    throw new android.system.ErrnoException("android_getaddrinfo",
                            android.system.OsConstants.EAGAIN);
                }
                GuestDnsView.emitDnsEvent(cid, "dns_reply", "in", "ok", GuestDnsView.elapsedMs(started),
                        node, resolver, route, "-");
                return null;
            }
            String[] addresses = (String[]) resolved;
            if (addresses.length == 0) {
                GuestDnsView.emitDnsEvent(cid, "dns_reply", "in", "fail", GuestDnsView.elapsedMs(started),
                        node, resolver, route, "fail_closed");
                throw new android.system.ErrnoException("android_getaddrinfo",
                        android.system.OsConstants.EAGAIN);
            }
            java.net.InetAddress[] out = new java.net.InetAddress[addresses.length];
            for (int i = 0; i < addresses.length; i++) {
                out[i] = java.net.InetAddress.getByAddress(node, parseAddress(addresses[i]));
            }
            GuestDnsView.emitDnsEvent(cid, "dns_reply", "in", "ok", GuestDnsView.elapsedMs(started),
                    node, resolver, route, "-");
            return out;
        } catch (android.system.ErrnoException refused) {
            throw refused;
        } catch (Throwable ignored) {
            GuestDnsView.emitDnsEvent(cid, "dns_reply", "in", "fail", GuestDnsView.elapsedMs(started),
                    node, resolver, route, "fail_closed");
            throw new android.system.ErrnoException("android_getaddrinfo",
                    android.system.OsConstants.EAGAIN);
        }
    }

    private static boolean isNumericNode(String node) {
        if (node == null || node.isEmpty()) return false;
        if (node.indexOf(':') >= 0) return true;
        String[] parts = node.split("\\.");
        if (parts.length != 4) return false;
        for (int i = 0; i < 4; i++) {
            try {
                int value = Integer.parseInt(parts[i]);
                if (value < 0 || value > 255) return false;
            } catch (NumberFormatException ignored) {
                return false;
            }
        }
        return true;
    }

    private static byte[] parseAddress(String address) throws java.net.UnknownHostException {
        if (address.indexOf(':') >= 0) {
            return java.net.InetAddress.getByName(address).getAddress();
        }
        String[] parts = address.split("\\.");
        if (parts.length != 4) throw new java.net.UnknownHostException(address);
        byte[] out = new byte[4];
        for (int i = 0; i < 4; i++) out[i] = (byte) Integer.parseInt(parts[i]);
        return out;
    }

    public static boolean mustRefuseUnhookedLookups() {
        if (!isGuestProcess()) return false;
        if (GuestDnsView.mustRefuseResolverLookups()) return true;
        try {
            Class<?> agent = Class.forName("com.blacktwin.network.runtime.GuestNetworkAgent");
            Object instance = agent.getField("INSTANCE").get(null);
            Object refuse = agent.getMethod("mustRefuseUnhookedLookups").invoke(instance);
            if (Boolean.TRUE.equals(refuse)) return true;
            if (Boolean.FALSE.equals(refuse)) return false;
        } catch (Throwable ignored) {
        }
        return isTunnelRequired() && !hooksReady();
    }

    private static boolean hooksReady() {
        try {
            Class<?> bootstrap = Class.forName("com.blacktwin.network.runtime.NetHookBootstrap");
            Object instance = bootstrap.getField("INSTANCE").get(null);
            Object ready = bootstrap.getMethod("hooksInstalled").invoke(instance);
            if (ready instanceof Boolean) return (Boolean) ready;
        } catch (Throwable ignored) {
        }
        try {
            Class<?> agent = Class.forName("com.blacktwin.network.runtime.GuestNetworkAgent");
            Object instance = agent.getField("INSTANCE").get(null);
            Object ready = agent.getMethod("hooksReady").invoke(instance);
            if (ready instanceof Boolean) return (Boolean) ready;
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static Boolean queryKnownRequired() {
        int profileId = BActivityThread.getUserId();
        String packageName = BActivityThread.getAppPackageName();
        try {
            Class<?> agent = Class.forName("com.blacktwin.network.runtime.GuestNetworkAgent");
            Object instance = agent.getField("INSTANCE").get(null);
            Object advertise = agent.getMethod("advertiseTunnelDns", int.class, String.class)
                    .invoke(instance, profileId, packageName == null ? "" : packageName);
            if (Boolean.TRUE.equals(advertise)) return Boolean.TRUE;
            if (Boolean.FALSE.equals(advertise)) return Boolean.FALSE;
        } catch (Throwable ignored) {
        }
        try {
            Class<?> agent = Class.forName("com.blacktwin.network.runtime.GuestNetworkAgent");
            Object instance = agent.getField("INSTANCE").get(null);
            Object required = agent.getMethod("isTunnelRequired").invoke(instance);
            if (Boolean.TRUE.equals(required)) return Boolean.TRUE;
        } catch (Throwable ignored) {
        }
        try {
            Class<?> bootstrap = Class.forName("com.blacktwin.network.runtime.NetHookBootstrap");
            Object instance = bootstrap.getField("INSTANCE").get(null);
            Object required = bootstrap.getMethod("gatewayRequired").invoke(instance);
            if (Boolean.TRUE.equals(required)) return Boolean.TRUE;
        } catch (Throwable ignored) {
        }
        try {
            Class<?> agent = Class.forName("com.blacktwin.network.runtime.GuestNetworkAgent");
            Object instance = agent.getField("INSTANCE").get(null);
            Object refuse = agent.getMethod("mustRefuseUnhookedLookups").invoke(instance);
            if (Boolean.TRUE.equals(refuse)) return Boolean.TRUE;
        } catch (Throwable ignored) {
        }
        Boolean broker = queryBrokerRequired(profileId, packageName);
        if (broker != null) return broker;
        return null;
    }

    private static Boolean queryBrokerRequired(int profileId, String packageName) {
        if (profileId < 0 || packageName == null || packageName.isEmpty()) return null;
        try {
            Class<?> broker = Class.forName("com.blacktwin.network.runtime.GuestTunnelBroker");
            Object instance = broker.getField("INSTANCE").get(null);
            Object reply = broker.getMethod("request", int.class, String.class)
                    .invoke(instance, profileId, packageName);
            if (reply == null) return null;
            boolean selected = Boolean.TRUE.equals(reply.getClass().getMethod("getSelected").invoke(reply));
            boolean required = Boolean.TRUE.equals(reply.getClass().getMethod("getRequired").invoke(reply));
            Object assignment = reply.getClass().getMethod("getAssignment").invoke(reply);
            if (!selected && !required && assignment == null) return Boolean.FALSE;
            return Boolean.TRUE;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static List<InetAddress> advertisedDnsServers() {
        List<InetAddress> servers = new ArrayList<>();
        for (String host : GuestDnsAdvertisement.servers(isTunnelRequired())) {
            try {
                servers.add(InetAddress.getByName(host));
            } catch (Throwable ignored) {
            }
        }
        return servers;
    }

    public static LinkProperties advertiseDns(LinkProperties source) {
        if (source == null || !isTunnelRequired()) return source;
        LinkProperties copy = cloneLinkProperties(source);
        try {
            copy.setDnsServers(advertisedDnsServers());
        } catch (Throwable first) {
            try {
                Method setDnsServers = LinkProperties.class.getMethod("setDnsServers", java.util.Collection.class);
                setDnsServers.invoke(copy, advertisedDnsServers());
            } catch (Throwable ignored) {
                Slog.w(TAG, "cannot advertise tunnel DNS: " + ignored.getMessage());
            }
        }
        try {
            Method setPrivateDns = LinkProperties.class.getMethod("setPrivateDnsServerName", String.class);
            setPrivateDns.invoke(copy, new Object[] { null });
        } catch (Throwable ignored) {
        }
        return copy;
    }

    private static LinkProperties cloneLinkProperties(LinkProperties source) {
        LinkProperties copy = new LinkProperties();
        copy.setInterfaceName(source.getInterfaceName());
        copy.setLinkAddresses(source.getLinkAddresses());
        for (android.net.RouteInfo route : source.getRoutes()) {
            copy.addRoute(route);
        }
        copy.setDnsServers(source.getDnsServers());
        copy.setDomains(source.getDomains());
        copy.setMtu(source.getMtu());
        copy.setHttpProxy(source.getHttpProxy());
        if (source.getDhcpServerAddress() != null) {
            copy.setDhcpServerAddress(source.getDhcpServerAddress());
        }
        if (source.getNat64Prefix() != null) {
            copy.setNat64Prefix(source.getNat64Prefix());
        }
        return copy;
    }

    public static boolean isTunnel(String name) {
        if (name == null) return false;
        return name.matches("(?i)(tun|tap|ppp|pptp|wg|ipsec|vpn)[0-9_.-]*")
                || name.startsWith("utun") || name.startsWith("wireguard");
    }

    public static NetworkCapabilities capabilities(NetworkCapabilities source) {
        return capabilities(null, source);
    }

    private static NetworkCapabilities capabilities(Object service, NetworkCapabilities source) {
        if (source == null || !source.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return source;
        long physicalTransports = transportBits(source)
                & ~(1L << NetworkCapabilities.TRANSPORT_VPN);
        if (physicalTransports == 0) {
            NetworkCapabilities physical = physicalCapabilities(service, source);
            physicalTransports = transportBits(physical)
                    & ~(1L << NetworkCapabilities.TRANSPORT_VPN);
        }
        NetworkCapabilities copy = new NetworkCapabilities(source);
        try {
            Class<?> type = Class.forName("android.net.NetworkCapabilities$Builder");
            Object builder = type.getConstructor(NetworkCapabilities.class).newInstance(source);
            type.getMethod("removeTransportType", int.class).invoke(builder, NetworkCapabilities.TRANSPORT_VPN);
            for (int transport = 0; transport < Long.SIZE; transport++) {
                if ((physicalTransports & (1L << transport)) != 0) {
                    type.getMethod("addTransportType", int.class).invoke(builder, transport);
                }
            }
            type.getMethod("addCapability", int.class).invoke(builder, NetworkCapabilities.NET_CAPABILITY_NOT_VPN);
            copy = (NetworkCapabilities) type.getMethod("build").invoke(builder);
        } catch (Throwable unavailable) {
            // Older Android versions do not have the public Builder.
            set(copy, "mTransportTypes", (number(copy, "mTransportTypes")
                    & ~(1L << NetworkCapabilities.TRANSPORT_VPN)) | physicalTransports);
            set(copy, "mNetworkCapabilities", number(copy, "mNetworkCapabilities") | (1L << NetworkCapabilities.NET_CAPABILITY_NOT_VPN));
        }
        // VpnTransportInfo/session name and underlying network list also identify the tunnel.
        set(copy, "mTransportInfo", null);
        set(copy, "mUnderlyingNetworks", null);
        set(copy, "mOwnerUid", -1);
        set(copy, "mAdministratorUids", new int[0]);
        set(copy, "mUids", null);
        if (copy.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                || !copy.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)) {
            throw new IllegalStateException("VPN capabilities were not redacted");
        }
        Slog.d(TAG, "redacted VPN capabilities; physical transports="
                + Long.toHexString(physicalTransports) + "; real network handle preserved");
        return copy;
    }

    private static long transportBits(NetworkCapabilities capabilities) {
        if (capabilities == null) return 0;
        long result = 0;
        for (int transport = 0; transport < Long.SIZE; transport++) {
            try {
                if (capabilities.hasTransport(transport)) result |= 1L << transport;
            } catch (IllegalArgumentException ignored) {
                // The platform rejects values above its highest known transport.
                break;
            }
        }
        return result;
    }

    private static NetworkCapabilities physicalCapabilities(Object service,
                                                              NetworkCapabilities vpn) {
        Object connectivity = service;
        if (connectivity == null) {
            connectivity = BlackBoxCore.getContext().getSystemService(ConnectivityManager.class);
        }
        try {
            Object underlying = null;
            try {
                Method getter = NetworkCapabilities.class.getMethod("getUnderlyingNetworks");
                underlying = getter.invoke(vpn);
            } catch (Throwable unavailable) {
                try {
                    Field field = NetworkCapabilities.class.getDeclaredField("mUnderlyingNetworks");
                    field.setAccessible(true);
                    underlying = field.get(vpn);
                } catch (Throwable ignored) {
                }
            }
            if (underlying instanceof List) {
                for (Object value : (List<?>) underlying) {
                    if (!(value instanceof Network)) continue;
                    NetworkCapabilities candidate = (NetworkCapabilities) query(
                            connectivity, "getNetworkCapabilities", value);
                    if (isPhysical(candidate)) return candidate;
                }
            }

            // Some VPN implementations omit the underlying list. In that case select the
            // validated non-VPN Internet network without changing the VPN Network handle.
            NetworkCapabilities fallback = null;
            for (Method method : connectivity.getClass().getMethods()) {
                if (!method.getName().equals("getAllNetworks")
                        || method.getParameterTypes().length != 0) continue;
                Network[] networks = (Network[]) method.invoke(connectivity);
                if (networks == null) break;
                for (Network network : networks) {
                    NetworkCapabilities candidate = (NetworkCapabilities) query(
                            connectivity, "getNetworkCapabilities", network);
                    if (!isPhysical(candidate)) continue;
                    if (candidate.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) {
                        return candidate;
                    }
                    if (fallback == null) fallback = candidate;
                }
                break;
            }
            return fallback;
        } catch (Throwable error) {
            Slog.w(TAG, "physical transport query: " + error.getMessage());
            return null;
        }
    }

    private static boolean isPhysical(NetworkCapabilities capabilities) {
        return capabilities != null
                && !capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                && transportBits(capabilities) != 0;
    }

    private static long number(Object target, String name) {
        try { Field field = target.getClass().getDeclaredField(name); field.setAccessible(true); return ((Number) field.get(target)).longValue(); }
        catch (ReflectiveOperationException e) { throw new IllegalStateException(name, e); }
    }

    private static void set(Object target, String name, Object value) {
        try { Field field = target.getClass().getDeclaredField(name); field.setAccessible(true); field.set(target, value); }
        catch (ReflectiveOperationException e) { Slog.w(TAG, "cannot redact " + name + ": " + e.getMessage()); }
    }

    private static Object query(Object service, String name, Object first) throws Exception {
        if (service == null) return null;
        for (Method method : service.getClass().getMethods()) {
            Class<?>[] types = method.getParameterTypes();
            if (!method.getName().equals(name) || types.length < 1 || !types[0].isInstance(first)) continue;
            Object[] args = new Object[types.length]; args[0] = first;
            for (int i = 1; i < types.length; i++) {
                if (types[i] == String.class) args[i] = i == 1 ? BlackBoxCore.getHostPkg() : null;
                else if (types[i] == boolean.class) args[i] = false;
                else if (types[i] == int.class) args[i] = BlackBoxCore.getHostUid();
            }
            return method.invoke(service, args);
        }
        return null;
    }

    public static LinkProperties linkProperties(Object service, LinkProperties source) {
        if (source == null || !isTunnel(source.getInterfaceName())) return source;
        // Use real physical link information, never a made-up Network that breaks binding/DNS.
        try {
            for (Method method : service.getClass().getMethods()) {
                if (!method.getName().equals("getAllNetworks") || method.getParameterTypes().length != 0) continue;
                Network[] networks = (Network[]) method.invoke(service);
                if (networks == null) break;
                for (Network network : networks) {
                    NetworkCapabilities caps = (NetworkCapabilities) query(service, "getNetworkCapabilities", network);
                    if (caps == null || caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                            || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) continue;
                    LinkProperties physical = (LinkProperties) query(service, "getLinkProperties", network);
                    if (physical != null && !isTunnel(physical.getInterfaceName())) return physical;
                }
                break;
            }
        } catch (Exception e) { Slog.w(TAG, "physical link query: " + e.getMessage()); }
        // No physical link available during a transition: expose an empty snapshot, not tun routes.
        return new LinkProperties();
    }

    public static Object result(Object service, Object result) {
        if (result instanceof NetworkCapabilities) return capabilities(service, (NetworkCapabilities) result);
        if (result instanceof LinkProperties) {
            return advertiseDns(linkProperties(service, (LinkProperties) result));
        }
        if (result instanceof NetworkInfo && ((NetworkInfo) result).getType() == 17) {
            NetworkInfo original = (NetworkInfo) result;
            NetworkInfo copy = new NetworkInfo(1, 0, "WIFI", "");
            set(copy, "mIsAvailable", original.isAvailable());
            copy.setDetailedState(original.getDetailedState(), null, null);
            return copy;
        }
        if (result instanceof NetworkInfo[]) {
            NetworkInfo[] copy = ((NetworkInfo[]) result).clone();
            for (int i = 0; i < copy.length; i++) copy[i] = (NetworkInfo) result(service, copy[i]);
            return copy;
        }
        return result;
    }

    public static Bundle callbackData(Object service, Bundle original) {
        Bundle copy = new Bundle(original);
        copy.setClassLoader(NetworkCapabilities.class.getClassLoader());
        for (String key : copy.keySet()) {
            Object value = copy.get(key);
            Object redacted = result(service, value);
            if (value != redacted && redacted instanceof android.os.Parcelable) {
                copy.putParcelable(key, (android.os.Parcelable) redacted);
            }
        }
        return copy;
    }

    public static void wrapCallbacks(Object service, Object[] args) {
        if (args == null) return;
        for (int i = 0; i < args.length; i++) {
            if (!(args[i] instanceof Messenger)) continue;
            final Messenger destination = (Messenger) args[i];
            synchronized (GuestNetworkView.class) {
                if (callbacks == null) {
                    callbacks = new HandlerThread("GuestNetworkCallbacks"); callbacks.start();
                }
            }
            args[i] = new Messenger(new Handler(callbacks.getLooper()) {
                @Override public void handleMessage(Message incoming) {
                    Message outgoing = Message.obtain(incoming);
                    try {
                        Bundle data = incoming.peekData();
                        if (data != null) outgoing.setData(callbackData(service, data));
                    } catch (Throwable e) {
                        Slog.w(TAG, "network callback redaction failed: " + e.getMessage());
                        outgoing.recycle();
                        outgoing = Message.obtain(incoming);
                    }
                    try {
                        destination.send(outgoing);
                    } catch (RemoteException e) {
                        Slog.d(TAG, "network callback receiver stopped");
                    }
                }
            });
        }
    }
}
