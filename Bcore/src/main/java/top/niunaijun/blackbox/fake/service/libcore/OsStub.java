package top.niunaijun.blackbox.fake.service.libcore;

import android.os.Process;

import java.lang.reflect.Method;

import black.libcore.io.BRLibcore;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.core.IOCore;
import top.niunaijun.blackbox.fake.hook.ClassInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.utils.Reflector;


public class OsStub extends ClassInvocationStub {
    public static final String TAG = "OsStub";
    private Object mBase;

    public OsStub() {
        mBase = BRLibcore.get().os();
    }

    @Override
    protected Object getWho() {
        return mBase;
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        BRLibcore.get()._set_os(proxyInvocation);
    }

    @Override
    protected void onBindMethod() {
    }

    @Override
    public boolean isBadEnv() {
        return BRLibcore.get().os() != getProxyInvocation();
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        if (args != null) {
            for (int i = 0; i < args.length; i++) {
                if (args[i] == null)
                    continue;
                if (args[i] instanceof String && ((String) args[i]).startsWith("/")) {
                    String orig = (String) args[i];
                    args[i] = IOCore.get().redirectPath(orig);
                    if (top.niunaijun.blackbox.fake.service.GuestDnsAdvertisement.isResolvConf(orig)
                            && orig.equals(args[i])
                            && top.niunaijun.blackbox.fake.service.GuestNetworkView.isTunnelRequired()) {
                        throw new android.system.ErrnoException(method.getName(),
                                android.system.OsConstants.ENOENT);
                    }



                }
            }
        }
        if (isDnsMethod(method.getName())
                && top.niunaijun.blackbox.fake.service.GuestNetworkView.isTunnelRequired()) {
            Object tunneled = top.niunaijun.blackbox.fake.service.GuestNetworkView.resolveTunnelOs(method, args);
            if (tunneled != null) return tunneled;
            String node = firstDnsNode(args);
            if (node != null && !isNumericAddress(node)) {
                throw new android.system.ErrnoException(method.getName(),
                        android.system.OsConstants.EAGAIN);
            }
        }
        if (isDnsMethod(method.getName())
                && top.niunaijun.blackbox.fake.service.GuestNetworkView.mustRefuseUnhookedLookups()) {
            throw new android.system.ErrnoException(method.getName(),
                    android.system.OsConstants.EAGAIN);
        }
        if (top.niunaijun.blackbox.fake.service.GuestNetworkView.mustRefuseUnhookedLookups()
                && refuseUnhookedNetwork(method, args)
                && !isDnsMethod(method.getName())) {
            throw new android.system.ErrnoException(method.getName(),
                    android.system.OsConstants.EACCES);
        }
        Object result = super.invoke(proxy, method, args);
        if ("getifaddrs".equals(method.getName()) && result != null
                && top.niunaijun.blackbox.fake.service.GuestNetworkView.isGuest()) {
            java.util.ArrayList<Object> visible = new java.util.ArrayList<>();
            for (int i = 0; i < java.lang.reflect.Array.getLength(result); i++) {
                Object address = java.lang.reflect.Array.get(result, i);
                String name = (String) address.getClass().getField("ifa_name").get(address);
                if (!top.niunaijun.blackbox.fake.service.GuestNetworkView.isTunnel(name)) visible.add(address);
            }
            Object copy = java.lang.reflect.Array.newInstance(result.getClass().getComponentType(), visible.size());
            for (int i = 0; i < visible.size(); i++) java.lang.reflect.Array.set(copy, i, visible.get(i));
            return copy;
        }
        return result;
    }

    @ProxyMethod("getuid")
    public static class getuid extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            int callUid = (int) method.invoke(who, args);
            return getFakeUid(callUid);
        }
    }

    @ProxyMethod("stat")
    public static class stat extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Object invoke = null;
            try {
                invoke = method.invoke(who, args);
            } catch (Throwable e) {
                throw e.getCause();
            }
            Reflector.with(invoke).field("st_uid").set(getFakeUid(-1));
            return invoke;
        }
    }

    private static boolean isDnsMethod(String name) {
        return "android_getaddrinfo".equals(name)
                || "getaddrinfo".equals(name)
                || "android_getaddrinfofornet".equals(name)
                || "gethostbyname".equals(name)
                || "gethostbyaddr".equals(name);
    }

    private static String firstDnsNode(Object[] args) {
        if (args == null) return null;
        for (Object arg : args) {
            if (arg instanceof String && !((String) arg).isEmpty()) return (String) arg;
        }
        return null;
    }

    private static boolean isNumericAddress(String node) {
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

    private static boolean refuseUnhookedNetwork(Method method, Object[] args) {
        String name = method.getName();
        if (isDnsMethod(name)) return true;
        if (!"connect".equals(name) && !"sendto".equals(name) && !"sendmsg".equals(name)) {
            return false;
        }
        if (args == null) return false;
        boolean sawInet = false;
        for (Object arg : args) {
            if (arg instanceof String) {
                return false;
            }
            if (arg instanceof java.net.InetSocketAddress) {
                sawInet = true;
                java.net.InetAddress address = ((java.net.InetSocketAddress) arg).getAddress();
                if (address != null && (address.isLoopbackAddress() || address.isAnyLocalAddress())) {
                    return false;
                }
            }
            if (arg instanceof java.net.InetAddress) {
                sawInet = true;
                java.net.InetAddress address = (java.net.InetAddress) arg;
                if (address.isLoopbackAddress() || address.isAnyLocalAddress()) {
                    return false;
                }
            }
        }
        return sawInet;
    }

    private static int getFakeUid(int callUid) {
        if (callUid > 0 && callUid <= Process.FIRST_APPLICATION_UID)
            return callUid;

        if (BActivityThread.isThreadInit() && BActivityThread.currentActivityThread().isInit()) {
            return BActivityThread.getBAppId();
        } else {
            return BlackBoxCore.getHostUid();
        }
    }
}
