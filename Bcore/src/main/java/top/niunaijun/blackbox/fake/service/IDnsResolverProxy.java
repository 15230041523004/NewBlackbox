package top.niunaijun.blackbox.fake.service;

import android.os.Build;
import android.os.IBinder;
import android.os.IInterface;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Map;

import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.utils.Slog;


public class IDnsResolverProxy extends BinderInvocationStub {
    public static final String TAG = "IDnsResolverProxy";
    public static final String DNS_RESOLVER_SERVICE = "dnsresolver";
    private boolean injected;

    public IDnsResolverProxy() {
        super(BRServiceManager.get().getService(DNS_RESOLVER_SERVICE));
    }

    @Override
    protected Object getWho() {
        IBinder binder = BRServiceManager.get().getService(DNS_RESOLVER_SERVICE);
        if (binder == this) {
            binder = getBaseBinder();
        }
        if (binder == null) {
            Slog.w(TAG, "IDnsResolverProxy: dnsresolver service is unavailable");
            return null;
        }
        setBaseBinder(binder);
        try {
            Class<?> stub = loadDnsResolverClass("android.net.IDnsResolver$Stub");
            Object iface = stub.getMethod("asInterface", IBinder.class).invoke(null, binder);
            if (iface != null) {
                return iface;
            }
        } catch (Throwable t) {
            Slog.w(TAG, "IDnsResolverProxy: asInterface failed: " + t.getMessage());
        }
        IInterface local = binder.queryLocalInterface("android.net.IDnsResolver");
        if (local != null) {
            return local;
        }
        Slog.w(TAG, "IDnsResolverProxy: IDnsResolver interface was not resolved");
        return null;
    }

    @Override
    public void injectHook() {
        injected = false;
        try {
            super.injectHook();
            if (getBase() != null && getProxyInvocation() != null && !isBadEnv()) {
                injected = true;
                GuestDnsView.noteResolverProxyReady();
                return;
            }
        } catch (Throwable t) {
            Slog.w(TAG, "IDnsResolverProxy: inject failed: " + t.getMessage());
        }
        if (GuestNetworkView.isTunnelRequired()) {
            installFailClosedStub();
        } else {
            GuestDnsView.noteResolverProxyFailed();
        }
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        try {
            replaceSystemService(DNS_RESOLVER_SERVICE);
            injected = true;
            Slog.d(TAG, "IDnsResolverProxy: Successfully injected DNS resolver service");
        } catch (Exception e) {
            injected = false;
            Slog.w(TAG, "IDnsResolverProxy: Failed to inject service: " + e.getMessage());
        }
    }

    @Override
    public boolean isBadEnv() {
        try {
            Map<String, IBinder> cache = BRServiceManager.get().sCache();
            return cache == null || cache.get(DNS_RESOLVER_SERVICE) != this;
        } catch (Throwable t) {
            return true;
        }
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        Object tunneled = resolveTunnelLookup(method, args);
        if (tunneled != null) {
            return tunneled;
        }
        if (GuestNetworkView.isTunnelRequired() && isResolverLookup(method)) {
            return failClosedResult(method);
        }
        if (refuseResolverLookup(method)) {
            return failClosedResult(method);
        }
        if (getBase() instanceof FailClosedMarker) {
            return failClosedResult(method);
        }
        return super.invoke(proxy, method, args);
    }

    private static boolean isResolverLookup(Method method) {
        if (method == null) return false;
        String name = method.getName();
        return "resolveDns".equals(name) || "getAddrInfo".equals(name) || "query".equals(name);
    }

    private static Object resolveTunnelLookup(Method method, Object[] args) {
        if (!GuestNetworkView.isTunnelRequired() || !isResolverLookup(method) || args == null) {
            return null;
        }
        String node = null;
        for (Object arg : args) {
            if (arg instanceof String && !((String) arg).isEmpty()) {
                node = (String) arg;
                break;
            }
        }
        long started = System.nanoTime();
        String cid = GuestDnsView.newDnsCid();
        String resolver = GuestDnsAdvertisement.TUNNEL;
        String route = "tunnel";
        GuestDnsView.emitDnsEvent(cid, "dns_query", "out", "ok", "-",
                node == null ? "-" : node, resolver, route, "-");
        if (node == null) {
            GuestDnsView.emitDnsEvent(cid, "dns_reply", "in", "deny", GuestDnsView.elapsedMs(started),
                    "-", resolver, route, "fail_closed");
            return failClosedResult(method);
        }
        try {
            java.net.InetAddress[] resolved = GuestNetworkView.resolveTunnelHost(node, 0);
            if (resolved == null || resolved.length == 0) {
                GuestDnsView.emitDnsEvent(cid, "dns_reply", "in", "fail", GuestDnsView.elapsedMs(started),
                        node, resolver, route, "fail_closed");
                return failClosedResult(method);
            }
            GuestDnsView.emitDnsEvent(cid, "dns_reply", "in", "ok", GuestDnsView.elapsedMs(started),
                    node, resolver, route, "-");
            if (method.getReturnType().isArray()) return resolved;
            if (java.util.List.class.isAssignableFrom(method.getReturnType())) {
                return java.util.Arrays.asList(resolved);
            }
            return resolved;
        } catch (Throwable ignored) {
            GuestDnsView.emitDnsEvent(cid, "dns_reply", "in", "fail", GuestDnsView.elapsedMs(started),
                    node, resolver, route, "fail_closed");
            return failClosedResult(method);
        }
    }

    private void installFailClosedStub() {
        try {
            Class<?> iface = loadDnsResolverClass("android.net.IDnsResolver");
            Object who = new FailClosedDnsResolver();
            Object proxy = Proxy.newProxyInstance(
                    iface.getClassLoader(),
                    new Class<?>[] { iface },
                    this);
            setBase(who);
            setProxyInvocation(proxy);
            replaceSystemService(DNS_RESOLVER_SERVICE);
            injected = !isBadEnv();
            if (injected) {
                Slog.w(TAG, "IDnsResolverProxy: installed fail-closed resolver stub");
                GuestDnsView.noteResolverProxyReady();
                return;
            }
        } catch (Throwable t) {
            injected = false;
            Slog.w(TAG, "IDnsResolverProxy: fail-closed stub was not installed: " + t.getMessage());
            try {
                setBase(new FailClosedDnsResolver());
                setBaseBinder(null);
                replaceSystemService(DNS_RESOLVER_SERVICE);
            } catch (Throwable ignored) {
            }
        }
        GuestDnsView.noteResolverProxyFailed();
    }

    private static Class<?> loadDnsResolverClass(String name) throws ClassNotFoundException {
        try {
            return Class.forName(name);
        } catch (ClassNotFoundException first) {
            ClassLoader boot = Object.class.getClassLoader();
            if (boot != null) {
                return Class.forName(name, false, boot);
            }
            throw first;
        }
    }

    private static boolean refuseUnhookedLookup() {
        return GuestNetworkView.mustRefuseUnhookedLookups()
                || GuestDnsView.mustRefuseResolverLookups();
    }

    private static boolean refuseResolverLookup(Method method) {
        if (!refuseUnhookedLookup() || method == null) return false;
        String name = method.getName();
        return "resolveDns".equals(name) || "getAddrInfo".equals(name)
                || "query".equals(name) || name.toLowerCase().contains("dns");
    }

    private static Object failClosedResult(Method method) {
        if (method != null && method.getReturnType() == boolean.class) return Boolean.FALSE;
        if (method != null && method.getReturnType() == int.class) return 0;
        return new ArrayList<>();
    }

    private static void rewriteResolverServers(Object[] args) {
        if ((!GuestNetworkView.isTunnelRequired() && !refuseUnhookedLookup()) || args == null || args.length < 2) {
            return;
        }
        if (args[1] instanceof String[]) {
            String[] servers = (String[]) args[1];
            String[] advertised = GuestDnsAdvertisement.servers(true);
            for (int i = 0; i < servers.length; i++) {
                servers[i] = i < advertised.length ? advertised[i] : null;
            }
        }
        if (args.length > 3 && args[3] instanceof String[]) {
            String[] tlsServers = (String[]) args[3];
            for (int i = 0; i < tlsServers.length; i++) {
                tlsServers[i] = null;
            }
        }
    }

    /** Marker implemented only by the fail-closed stand-in. */
    public interface FailClosedMarker {}

    public static final class FailClosedDnsResolver implements FailClosedMarker {
    }

    @ProxyMethod("getResolverInfo")
    public static class GetResolverInfo extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                Object result = method.invoke(who, args);
                rewriteResolverServers(args);
                return result;
            } catch (Throwable t) {
                rewriteResolverServers(args);
                throw t;
            }
        }
    }

    @ProxyMethod("resolveDns")
    public static class ResolveDns extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Slog.d(TAG, "Intercepting DNS resolution request");
            Object tunneled = resolveTunnelLookup(method, args);
            if (tunneled != null) {
                return tunneled;
            }
            if (GuestNetworkView.isTunnelRequired() || refuseUnhookedLookup()
                    || who instanceof FailClosedMarker) {
                Slog.w(TAG, "Refusing unhooked DNS lookup while native resolver hooks are missing");
                return createFallbackDnsResult();
            }
            try {
                Object result = method.invoke(who, args);
                if (result != null) {
                    return result;
                }
                Slog.w(TAG, "DNS resolution failed, providing fallback");
                return createFallbackDnsResult();
            } catch (Exception e) {
                Slog.w(TAG, "DNS resolution error, providing fallback: " + e.getMessage());
                return createFallbackDnsResult();
            }
        }

        private Object createFallbackDnsResult() {
            return new ArrayList<>();
        }
    }

    @ProxyMethod("setPrivateDnsConfiguration")
    public static class SetPrivateDnsConfiguration extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (Build.VERSION.SDK_INT >= 28) {
                Slog.d(TAG, "Intercepting private DNS configuration");
                try {
                    if (args != null && args.length > 0) {
                        Slog.d(TAG, "Disabling private DNS for sandboxed app");
                    }
                    return method.invoke(who, args);
                } catch (Exception e) {
                    Slog.w(TAG, "Private DNS configuration failed: " + e.getMessage());
                    return null;
                }
            }
            return null;
        }
    }

    @ProxyMethod("setDnsServersForNetwork")
    public static class SetDnsServersForNetwork extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Slog.d(TAG, "Intercepting DNS server configuration");
            try {
                Object result = method.invoke(who, args);
                Slog.d(TAG, "DNS server configuration applied");
                return result;
            } catch (Exception e) {
                Slog.w(TAG, "DNS server configuration failed: " + e.getMessage());
                return null;
            }
        }
    }

    @ProxyMethod("isNetworkValidated")
    public static class IsNetworkValidated extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Slog.d(TAG, "Intercepting network validation check");
            return true;
        }
    }

    @ProxyMethod("setDnsQueryTimeout")
    public static class SetDnsQueryTimeout extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (Build.VERSION.SDK_INT >= 21) {
                Slog.d(TAG, "Intercepting DNS query timeout configuration");
                try {
                    if (args != null && args.length > 0 && args[0] instanceof Integer) {
                        int timeout = Math.min((Integer) args[0], 10000);
                        Slog.d(TAG, "Setting DNS query timeout to: " + timeout + "ms");
                        args[0] = timeout;
                    }
                    return method.invoke(who, args);
                } catch (Exception e) {
                    Slog.w(TAG, "DNS query timeout configuration failed: " + e.getMessage());
                    return null;
                }
            }
            return null;
        }
    }

    @ProxyMethod("getDnsResolverStats")
    public static class GetDnsResolverStats extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (Build.VERSION.SDK_INT >= 23) {
                Slog.d(TAG, "Intercepting DNS resolver stats request");
                try {
                    return method.invoke(who, args);
                } catch (Exception e) {
                    Slog.w(TAG, "DNS resolver stats failed: " + e.getMessage());
                    return null;
                }
            }
            return null;
        }
    }
}
