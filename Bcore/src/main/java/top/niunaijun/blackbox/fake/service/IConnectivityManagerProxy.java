package top.niunaijun.blackbox.fake.service;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.net.Network;
import android.net.LinkProperties;

import java.lang.reflect.Method;
import java.lang.reflect.Constructor;
import java.lang.reflect.Array;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.InterfaceAddress;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;

import black.android.net.BRIConnectivityManagerStub;
import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.ScanClass;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.utils.Slog;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.utils.MethodParameterUtils;
import top.niunaijun.blackbox.utils.AttributionSourceUtils;


@ScanClass(VpnCommonProxy.class)
public class IConnectivityManagerProxy extends BinderInvocationStub {
    public static final String TAG = "IConnectivityManagerProxy";
    private static final ThreadLocal<Boolean> IN_HOST_FALLBACK = new ThreadLocal<>();

    private static boolean enterHostFallback() {
        if (Boolean.TRUE.equals(IN_HOST_FALLBACK.get())) {
            return false;
        }
        IN_HOST_FALLBACK.set(Boolean.TRUE);
        return true;
    }

    private static void exitHostFallback() {
        IN_HOST_FALLBACK.remove();
    }

    public IConnectivityManagerProxy() {
        super(BRServiceManager.get().getService(Context.CONNECTIVITY_SERVICE));
    }

    @Override
    protected Object getWho() {
        return BRIConnectivityManagerStub.get().asInterface(BRServiceManager.get().getService(Context.CONNECTIVITY_SERVICE));
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService(Context.CONNECTIVITY_SERVICE);
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        MethodParameterUtils.replaceAllAppPkg(args);
        AttributionSourceUtils.fixAttributionSourceInArgs(args);
        rewriteCallingPackage(args);
        try {
            boolean guest = GuestNetworkView.isGuest();
            if (guest) GuestNetworkView.wrapCallbacks(getBase(), args);
            Object result = super.invoke(proxy, method, args);
            return guest ? GuestNetworkView.result(getBase(), result) : result;
        } catch (Throwable t) {
            Throwable cause = t;
            if (cause instanceof java.lang.reflect.InvocationTargetException && cause.getCause() != null) {
                cause = cause.getCause();
            }
            if (cause instanceof SecurityException) {
                Slog.w(TAG, "Suppressed SecurityException in Connectivity." + method.getName() + ": " + cause.getMessage());
                Class<?> returnType = method.getReturnType();
                if (returnType == boolean.class || returnType == Boolean.class) {
                    return false;
                } else if (returnType == int.class || returnType == Integer.class) {
                    return 0;
                }
                return null;
            }
            throw t;
        }
    }

    
    private static Object createNetworkInfo(int type, int subType, String typeName, String subTypeName) {
        try {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                
                NetworkInfo networkInfo = new NetworkInfo(type, subType, typeName, subTypeName);
                networkInfo.setDetailedState(NetworkInfo.DetailedState.CONNECTED, null, null);
                return networkInfo;
            } else {
                
                try {
                    Class<?> networkInfoClass = Class.forName("android.net.NetworkInfo");
                    Constructor<?> constructor = networkInfoClass.getDeclaredConstructor(int.class, int.class, String.class, String.class);
                    constructor.setAccessible(true);
                    
                    Object networkInfo = constructor.newInstance(type, subType, typeName, subTypeName);
                    
                    
                    Method setDetailedStateMethod = networkInfoClass.getDeclaredMethod("setDetailedState", 
                        NetworkInfo.DetailedState.class, String.class, String.class);
                    setDetailedStateMethod.invoke(networkInfo, NetworkInfo.DetailedState.CONNECTED, null, null);
                    
                    return networkInfo;
                } catch (Exception e) {
                    Slog.w(TAG, "Failed to create NetworkInfo via reflection: " + e.getMessage());
                    return null;
                }
            }
        } catch (Exception e) {
            Slog.e(TAG, "Failed to create NetworkInfo: " + e.getMessage());
            return null;
        }
    }

    
    private static Object createNetworkInfoArray() {
        try {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                
                NetworkInfo wifi = new NetworkInfo(ConnectivityManager.TYPE_WIFI, 0, "WIFI", "");
                wifi.setDetailedState(NetworkInfo.DetailedState.CONNECTED, null, null);
                NetworkInfo mobile = new NetworkInfo(ConnectivityManager.TYPE_MOBILE, 0, "MOBILE", "");
                mobile.setDetailedState(NetworkInfo.DetailedState.CONNECTED, null, null);
                return new NetworkInfo[] { wifi, mobile };
            } else {
                
                try {
                    Class<?> networkInfoClass = Class.forName("android.net.NetworkInfo");
                    Constructor<?> constructor = networkInfoClass.getDeclaredConstructor(int.class, int.class, String.class, String.class);
                    constructor.setAccessible(true);
                    
                    
                    Object wifi = constructor.newInstance(ConnectivityManager.TYPE_WIFI, 0, "WIFI", "");
                    Method setDetailedStateMethod = networkInfoClass.getDeclaredMethod("setDetailedState", 
                        NetworkInfo.DetailedState.class, String.class, String.class);
                    setDetailedStateMethod.invoke(wifi, NetworkInfo.DetailedState.CONNECTED, null, null);
                    
                    
                    Object mobile = constructor.newInstance(ConnectivityManager.TYPE_MOBILE, 0, "MOBILE", "");
                    setDetailedStateMethod.invoke(mobile, NetworkInfo.DetailedState.CONNECTED, null, null);
                    
                    
                    Object[] networkInfoArray = (Object[]) java.lang.reflect.Array.newInstance(networkInfoClass, 2);
                    java.lang.reflect.Array.set(networkInfoArray, 0, wifi);
                    java.lang.reflect.Array.set(networkInfoArray, 1, mobile);
                    
                    return networkInfoArray;
                } catch (Exception e) {
                    Slog.w(TAG, "Failed to create NetworkInfo array via reflection: " + e.getMessage());
                    return new Object[0];
                }
            }
        } catch (Exception e) {
            Slog.e(TAG, "Failed to create fallback NetworkInfo array: " + e.getMessage());
            return new Object[0];
        }
    }

    
    private static Object createNetworkCapabilities() {
        try {
            Object builder = newCapabilityBuilder(null);
            builderAddTransport(builder, NetworkCapabilities.TRANSPORT_WIFI);
            builderAddTransport(builder, NetworkCapabilities.TRANSPORT_CELLULAR);
            builderAddCapability(builder, NetworkCapabilities.NET_CAPABILITY_INTERNET);
            builderAddCapability(builder, NetworkCapabilities.NET_CAPABILITY_VALIDATED);
            builderAddCapability(builder, NetworkCapabilities.NET_CAPABILITY_TRUSTED);
            builderAddCapability(builder, NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED);
            builderAddCapability(builder, NetworkCapabilities.NET_CAPABILITY_NOT_VPN);
            builderAddCapability(builder, NetworkCapabilities.NET_CAPABILITY_NOT_CONGESTED);
            return buildCapabilities(builder);
        } catch (Throwable builderError) {
            Slog.w(TAG, "Capability builder unavailable: " + builderError.getMessage());
        }
        try {
            Class<?> networkCapabilitiesClass = Class.forName("android.net.NetworkCapabilities");
            Constructor<?> constructor = networkCapabilitiesClass.getDeclaredConstructor();
            constructor.setAccessible(true);
            Object nc = constructor.newInstance();
            addHiddenCapabilities(nc,
                    NetworkCapabilities.NET_CAPABILITY_INTERNET,
                    NetworkCapabilities.NET_CAPABILITY_VALIDATED,
                    NetworkCapabilities.NET_CAPABILITY_TRUSTED,
                    NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED,
                    NetworkCapabilities.NET_CAPABILITY_NOT_VPN,
                    NetworkCapabilities.NET_CAPABILITY_NOT_CONGESTED);
            return nc;
        } catch (Exception e) {
            Slog.w(TAG, "Failed to create NetworkCapabilities: " + e.getMessage());
            return null;
        }
    }

    /**
     * {@code NetworkCapabilities.addCapability} is a hidden API. Android 16
     * rejects the reflective call. {@code NetworkCapabilities.Builder} is public
     * since API 31 and is loaded by name because the engine stub does not export it.
     */
    static Object markValidatedInternet(Object capabilities) {
        if (!(capabilities instanceof NetworkCapabilities)) {
            return capabilities;
        }
        try {
            Object builder = newCapabilityBuilder(capabilities);
            builderAddCapability(builder, NetworkCapabilities.NET_CAPABILITY_INTERNET);
            builderAddCapability(builder, NetworkCapabilities.NET_CAPABILITY_VALIDATED);
            return buildCapabilities(builder);
        } catch (Throwable t) {
            Slog.w(TAG, "Could not mark network validated: " + t.getMessage());
            addHiddenCapabilities(capabilities,
                    NetworkCapabilities.NET_CAPABILITY_INTERNET,
                    NetworkCapabilities.NET_CAPABILITY_VALIDATED);
            return capabilities;
        }
    }

    private static Object newCapabilityBuilder(Object existing) throws Exception {
        Class<?> builderClass = Class.forName("android.net.NetworkCapabilities$Builder");
        if (existing == null) {
            return builderClass.getConstructor().newInstance();
        }
        return builderClass.getConstructor(NetworkCapabilities.class).newInstance(existing);
    }

    private static void builderAddCapability(Object builder, int capability) throws Exception {
        builder.getClass().getMethod("addCapability", int.class).invoke(builder, capability);
    }

    private static void builderAddTransport(Object builder, int transport) throws Exception {
        builder.getClass().getMethod("addTransportType", int.class).invoke(builder, transport);
    }

    private static Object buildCapabilities(Object builder) throws Exception {
        return builder.getClass().getMethod("build").invoke(builder);
    }

    private static void addHiddenCapabilities(Object capabilities, int... values) {
        try {
            Method addCapabilityMethod = capabilities.getClass().getDeclaredMethod("addCapability", int.class);
            addCapabilityMethod.setAccessible(true);
            for (int value : values) {
                addCapabilityMethod.invoke(capabilities, value);
            }
        } catch (Throwable t) {
            Slog.w(TAG, "Could not add capabilities: " + t.getMessage());
        }
    }

    
    public static Object createLinkProperties() {
        if (enterHostFallback()) {
            try {
                ConnectivityManager cm = (ConnectivityManager) BlackBoxCore.getContext().getSystemService(Context.CONNECTIVITY_SERVICE);
                if (cm != null) {
                    Network activeNet = cm.getActiveNetwork();
                    if (activeNet != null) {
                        LinkProperties lp = cm.getLinkProperties(activeNet);
                        if (lp != null && lp.getLinkAddresses() != null && !lp.getLinkAddresses().isEmpty()) {
                            return (LinkProperties) GuestNetworkView.advertiseDns(lp);
                        }
                    }
                    Network[] allNetworks = cm.getAllNetworks();
                    if (allNetworks != null) {
                        for (Network net : allNetworks) {
                            LinkProperties lp = cm.getLinkProperties(net);
                            if (lp != null && lp.getLinkAddresses() != null && !lp.getLinkAddresses().isEmpty()) {
                                return (LinkProperties) GuestNetworkView.advertiseDns(lp);
                            }
                        }
                    }
                }
            } catch (Throwable t) {
                Slog.w(TAG, "Failed to get host LinkProperties: " + t.getMessage());
            } finally {
                exitHostFallback();
            }
        }

        try {
            Class<?> linkPropertiesClass = Class.forName("android.net.LinkProperties");
            Constructor<?> constructor = linkPropertiesClass.getDeclaredConstructor();
            constructor.setAccessible(true);
            Object linkProperties = constructor.newInstance();

            Method setInterfaceNameMethod = linkPropertiesClass.getMethod("setInterfaceName", String.class);
            Method addLinkAddressMethod = null;
            Constructor<?> linkAddressConstructor = null;
            try {
                Class<?> linkAddressClass = Class.forName("android.net.LinkAddress");
                addLinkAddressMethod = linkPropertiesClass.getMethod("addLinkAddress", linkAddressClass);
                linkAddressConstructor = linkAddressClass.getDeclaredConstructor(InetAddress.class, int.class);
                linkAddressConstructor.setAccessible(true);
            } catch (Throwable ignored) {
            }

            boolean addedAddress = false;
            try {
                Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
                if (interfaces != null) {
                    while (interfaces.hasMoreElements()) {
                        NetworkInterface nif = interfaces.nextElement();
                        if (nif.isLoopback() || !nif.isUp()) continue;
                        String ifName = nif.getName();
                        if (ifName != null && (ifName.startsWith("wlan") || ifName.startsWith("rmnet") || ifName.startsWith("eth") || ifName.startsWith("dummy"))) {
                            setInterfaceNameMethod.invoke(linkProperties, ifName);
                            if (addLinkAddressMethod != null && linkAddressConstructor != null) {
                                for (InterfaceAddress ia : nif.getInterfaceAddresses()) {
                                    InetAddress addr = ia.getAddress();
                                    if (addr != null && !addr.isLoopbackAddress()) {
                                        Object linkAddr = linkAddressConstructor.newInstance(addr, (int) ia.getNetworkPrefixLength());
                                        addLinkAddressMethod.invoke(linkProperties, linkAddr);
                                        addedAddress = true;
                                    }
                                }
                            }
                            if (addedAddress) break;
                        }
                    }
                }
            } catch (Throwable t) {
                Slog.w(TAG, "Failed to enumerate network interfaces: " + t.getMessage());
            }

            if (!addedAddress) {
                setInterfaceNameMethod.invoke(linkProperties, "wlan0");
                if (addLinkAddressMethod != null && linkAddressConstructor != null) {
                    try {
                        InetAddress dummyAddr = InetAddress.getByName("192.168.1.100");
                        Object linkAddr = linkAddressConstructor.newInstance(dummyAddr, 24);
                        addLinkAddressMethod.invoke(linkProperties, linkAddr);
                    } catch (Throwable ignored) {
                    }
                }
            }

            try {
                Method setDnsServersMethod = linkProperties.getClass().getMethod("setDnsServers", List.class);
                setDnsServersMethod.invoke(linkProperties, GuestNetworkView.advertisedDnsServers());
            } catch (Exception ignored) {
            }

            return GuestNetworkView.advertiseDns((LinkProperties) linkProperties);
        } catch (Exception e) {
            Slog.w(TAG, "Failed to create LinkProperties via reflection: " + e.getMessage());
            return null;
        }
    }



    @ProxyMethod("getNetworkInfo")
    public static class GetNetworkInfo extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                
                Object result = method.invoke(who, args);
                if (result != null) {
                    return result;
                }
                
                
                Slog.d(TAG, "Creating fallback NetworkInfo for getNetworkInfo");
                return createNetworkInfo(ConnectivityManager.TYPE_WIFI, 0, "WIFI", "");
                
            } catch (Exception e) {
                Slog.w(TAG, "Error in getNetworkInfo, creating fallback: " + e.getMessage());
                return createNetworkInfo(ConnectivityManager.TYPE_WIFI, 0, "WIFI", "");
            }
        }
        
        private Object createBasicNetworkInfo() {
            try {
                
                return createNetworkInfo(ConnectivityManager.TYPE_WIFI, 0, "WIFI", "");
            } catch (Exception e) {
                Slog.e(TAG, "Failed to create fallback NetworkInfo: " + e.getMessage());
                return null;
            }
        }
    }

    @ProxyMethod("getAllNetworkInfo")
    public static class GetAllNetworkInfo extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                
                Object result = method.invoke(who, args);
                if (result != null) {
                    return result;
                }
                
                
                Slog.d(TAG, "Creating fallback NetworkInfo array for getAllNetworkInfo");
                return createNetworkInfoArray();
                
            } catch (Exception e) {
                Slog.w(TAG, "Error in getAllNetworkInfo, creating fallback: " + e.getMessage());
                return createNetworkInfoArray();
            }
        }
        
        private Object createNetworkInfoArray() {
            try {
                
                return IConnectivityManagerProxy.createNetworkInfoArray();
            } catch (Exception e) {
                Slog.e(TAG, "Failed to create fallback NetworkInfo array: " + e.getMessage());
                return new Object[0];
            }
        }
    }

    
    /** System connectivity rejects the guest package. The Binder uid is the host. */
    private static void rewriteCallingPackage(Object[] args) {
        if (args == null) return;
        String guest = BActivityThread.getAppPackageName();
        String host = BlackBoxCore.getHostPkg();
        for (int i = 0; i < args.length; i++) {
            if (guest != null && guest.equals(args[i])) {
                args[i] = host;
                if (i + 1 < args.length && args[i + 1] instanceof String) {
                    args[i + 1] = null;
                }
            } else if (args[i] instanceof String && ((String) args[i]).isEmpty()) {
                args[i] = null;
            }
        }
    }

    @ProxyMethod("getAllNetworks")
    public static class GetAllNetworks extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            rewriteCallingPackage(args);
            try {
                Object result = method.invoke(who, args);
                if (result != null && Array.getLength(result) > 0) {
                    return result;
                }
            } catch (Exception ignored) {
            }

            if (enterHostFallback()) {
                try {
                    ConnectivityManager cm = (ConnectivityManager) BlackBoxCore.getContext().getSystemService(Context.CONNECTIVITY_SERVICE);
                    if (cm != null) {
                        Network active = cm.getActiveNetwork();
                        if (active != null) {
                            return new Network[]{active};
                        }
                    }
                } catch (Throwable t) {
                    Slog.w(TAG, "Failed to get networks from host ConnectivityManager", t);
                } finally {
                    exitHostFallback();
                }
            }
            return new Network[0];
        }
    }

    @ProxyMethod("getNetworkCapabilities")
    public static class GetNetworkCapabilities extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // Modern signatures are (Network, callingPackageName, callingAttributionTag).
            // The system service validates the package against the real host Binder UID.
            rewriteCallingPackage(args);
            if (android.os.Build.VERSION.SDK_INT >= 21) {
                try {
                    Object result = method.invoke(who, args);
                    if (result != null) {
                        return markValidatedInternet(result);
                    }
                } catch (Exception ignored) {
                }

                if (args != null && args.length > 0 && args[0] instanceof Network && enterHostFallback()) {
                    try {
                        ConnectivityManager cm = (ConnectivityManager) BlackBoxCore.getContext().getSystemService(Context.CONNECTIVITY_SERVICE);
                        if (cm != null) {
                            NetworkCapabilities caps = cm.getNetworkCapabilities((Network) args[0]);
                            if (caps != null) {
                                return markValidatedInternet(caps);
                            }
                        }
                    } catch (Throwable ignored) {
                    } finally {
                        exitHostFallback();
                    }
                }

                try {
                    Object nc = IConnectivityManagerProxy.createNetworkCapabilities();
                    if (nc != null) {
                        Slog.d(TAG, "Created enhanced NetworkCapabilities for sandboxed app (fallback)");
                        return nc;
                    }
                } catch (Exception e) {
                    Slog.w(TAG, "Error creating NetworkCapabilities: " + e.getMessage());
                }
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getActiveNetwork")
    public static class GetActiveNetwork extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            rewriteCallingPackage(args);
            try {
                Object result = method.invoke(who, args);
                if (result != null) {
                    return result;
                }
            } catch (Throwable ignored) {
            }
            if (enterHostFallback()) {
                try {
                    ConnectivityManager cm = (ConnectivityManager) BlackBoxCore.getContext().getSystemService(Context.CONNECTIVITY_SERVICE);
                    if (cm != null) {
                        Network net = cm.getActiveNetwork();
                        if (net != null) {
                            return net;
                        }
                    }
                } catch (Throwable ignored) {
                } finally {
                    exitHostFallback();
                }
            }
            return null;
        }
    }

    @ProxyMethod("getActiveNetworkInfo")
    public static class GetActiveNetworkInfo extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            rewriteCallingPackage(args);
            try {
                Object result = method.invoke(who, args);
                if (result != null) {
                    try {
                        Method setDetailedState = result.getClass().getMethod("setDetailedState", 
                             android.net.NetworkInfo.DetailedState.class, String.class, String.class);
                        setDetailedState.setAccessible(true);
                        setDetailedState.invoke(result, android.net.NetworkInfo.DetailedState.CONNECTED, null, null);
                    } catch (Exception ignored) {
                    }
                    return result;
                }
            } catch (Exception ignored) {
            }
            Slog.d(TAG, "Creating fallback NetworkInfo for getActiveNetworkInfo");
            return createNetworkInfo(ConnectivityManager.TYPE_WIFI, 0, "WIFI", "");
        }
    }

    @ProxyMethod("getLinkProperties")
    public static class GetLinkProperties extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            rewriteCallingPackage(args);
            if (android.os.Build.VERSION.SDK_INT >= 21) {
                try {
                    Object result = method.invoke(who, args);
                    if (result != null) {
                        try {
                            List<?> addresses = (List<?>) result.getClass().getMethod("getLinkAddresses").invoke(result);
                            if (addresses != null && !addresses.isEmpty()) {
                                return result;
                            }
                        } catch (Throwable ignored) {
                            return result;
                        }
                    }

                    if (args != null && args.length > 0 && args[0] instanceof Network && enterHostFallback()) {
                        try {
                            ConnectivityManager cm = (ConnectivityManager) BlackBoxCore.getContext().getSystemService(Context.CONNECTIVITY_SERVICE);
                            if (cm != null) {
                                LinkProperties lp = cm.getLinkProperties((Network) args[0]);
                                if (lp != null && lp.getLinkAddresses() != null && !lp.getLinkAddresses().isEmpty()) {
                                    return GuestNetworkView.advertiseDns(lp);
                                }
                            }
                        } catch (Throwable ignored) {
                        } finally {
                            exitHostFallback();
                        }
                    }

                    Object linkProperties = IConnectivityManagerProxy.createLinkProperties();
                    if (linkProperties != null) {
                        Slog.d(TAG, "Created LinkProperties with DNS/IP configuration for sandboxed app (fallback)");
                        return linkProperties;
                    }
                } catch (Exception e) {
                    Slog.w(TAG, "Error in GetLinkProperties: " + e.getMessage());
                }
            }
            return IConnectivityManagerProxy.createLinkProperties();
        }
    }

    @ProxyMethod("getLinkPropertiesForType")
    public static class GetLinkPropertiesForType extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            rewriteCallingPackage(args);
            try {
                Object result = method.invoke(who, args);
                if (result != null) {
                    try {
                        List<?> addresses = (List<?>) result.getClass().getMethod("getLinkAddresses").invoke(result);
                        if (addresses != null && !addresses.isEmpty()) {
                            return result;
                        }
                    } catch (Throwable ignored) {
                        return result;
                    }
                }
            } catch (Throwable ignored) {
            }
            return IConnectivityManagerProxy.createLinkProperties();
        }
    }

        @ProxyMethod("getPrivateDnsServerName")
    public static class GetPrivateDnsServerName extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            
            Slog.d(TAG, "Disabling private DNS for sandboxed app");
            return null;
        }
    }

    
    @ProxyMethod("isPrivateDnsActive")
    public static class IsPrivateDnsActive extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            
            Slog.d(TAG, "Private DNS disabled for sandboxed app");
            return false;
        }
    }

    
    @ProxyMethod("getDnsServers")
    public static class GetDnsServers extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                java.util.List<java.net.InetAddress> dnsServers = GuestNetworkView.advertisedDnsServers();
                Slog.d(TAG, "Returning DNS servers for sandboxed app required="
                        + GuestNetworkView.isTunnelRequired());
                return dnsServers;
            } catch (Exception e) {
                Slog.w(TAG, "Error creating DNS servers list: " + e.getMessage());
                if (GuestNetworkView.isTunnelRequired() || GuestNetworkView.mustRefuseUnhookedLookups()) {
                    return GuestNetworkView.advertisedDnsServers();
                }
                return method.invoke(who, args);
            }
        }
    }

    
    @ProxyMethod("isNetworkValidated")
    public static class IsNetworkValidated extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            
            Slog.d(TAG, "Network validation enabled for sandboxed app");
            return true;
        }
    }

    
    @ProxyMethod("requestNetwork")
    public static class RequestNetwork extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Slog.d(TAG, "Intercepting requestNetwork call for internet access");
            rewriteCallingPackage(args);
            try {
                
                Object result = method.invoke(who, args);
                if (result != null) {
                    Slog.d(TAG, "requestNetwork succeeded via original method");
                    return result;
                }
                
                
                Slog.w(TAG, "requestNetwork failed, creating fallback result");
                return createMockNetworkRequestResult();
                
            } catch (Exception e) {
                Slog.w(TAG, "Error in requestNetwork, creating fallback: " + e.getMessage());
                return createMockNetworkRequestResult();
            }
        }
        
        private Object createMockNetworkRequestResult() {
            try {
                
                
                if (android.os.Build.VERSION.SDK_INT >= 21) {
                    
                    Class<?> networkRequestClass = Class.forName("android.net.NetworkRequest");
                    if (networkRequestClass != null) {
                        Slog.d(TAG, "Created fallback NetworkRequest for internet access");
                        return null; 
                    }
                }
            } catch (Exception e) {
                Slog.w(TAG, "Could not create NetworkRequest fallback: " + e.getMessage());
            }
            return null;
        }
    }

    
    @ProxyMethod("registerNetworkCallback")
    public static class RegisterNetworkCallback extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Slog.d(TAG, "Intercepting registerNetworkCallback for internet access");
            rewriteCallingPackage(args);
            try {
                
                Object result = method.invoke(who, args);
                Slog.d(TAG, "Network callback registration successful");
                return result;
            } catch (Exception e) {
                Slog.w(TAG, "Network callback registration failed: " + e.getMessage());
                
                return 0;
            }
        }
    }

    
    @ProxyMethod("registerDefaultNetworkCallback")
    public static class RegisterDefaultNetworkCallback extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Slog.d(TAG, "Intercepting registerDefaultNetworkCallback for internet access");
            rewriteCallingPackage(args);
            try {
                
                Object result = method.invoke(who, args);
                Slog.d(TAG, "Default network callback registration successful");
                return result;
            } catch (Exception e) {
                Slog.w(TAG, "Default network callback registration failed: " + e.getMessage());
                
                return 0;
            }
        }
    }

    
    @ProxyMethod("getActiveNetworkInfoForUid")
    public static class GetActiveNetworkInfoForUid extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Slog.d(TAG, "Intercepting getActiveNetworkInfoForUid for internet access");
            try {
                
                Object result = method.invoke(who, args);
                if (result != null) {
                    
                    try {
                        Method setDetailedState = result.getClass().getMethod("setDetailedState", 
                             android.net.NetworkInfo.DetailedState.class, String.class, String.class);
                        setDetailedState.setAccessible(true);
                        setDetailedState.invoke(result, android.net.NetworkInfo.DetailedState.CONNECTED, null, null);
                    } catch (Exception e) {
                         
                    }
                    return result;
                }
                
                
                Slog.d(TAG, "Creating fallback NetworkInfo for UID");
                return createBasicNetworkInfo();
                
            } catch (Exception e) {
                Slog.w(TAG, "Error in getActiveNetworkInfoForUid, creating fallback: " + e.getMessage());
                return createBasicNetworkInfo();
            }
        }
        
        private Object createBasicNetworkInfo() {
            try {
                
                return createNetworkInfo(ConnectivityManager.TYPE_WIFI, 0, "WIFI", "");
            } catch (Exception e) {
                Slog.e(TAG, "Failed to create fallback NetworkInfo for UID: " + e.getMessage());
                return null;
            }
        }
    }

    
    @ProxyMethod("addDefaultNetworkActiveListener")
    public static class AddDefaultNetworkActiveListener extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Slog.d(TAG, "Intercepting addDefaultNetworkActiveListener for internet access");
            try {
                
                Object result = method.invoke(who, args);
                Slog.d(TAG, "Default network active listener added successfully");
                return result;
            } catch (Exception e) {
                Slog.w(TAG, "Default network active listener failed: " + e.getMessage());
                
                return 0;
            }
        }
    }

    
    @ProxyMethod("removeDefaultNetworkActiveListener")
    public static class RemoveDefaultNetworkActiveListener extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Slog.d(TAG, "Intercepting removeDefaultNetworkActiveListener for internet access");
            try {
                
                Object result = method.invoke(who, args);
                Slog.d(TAG, "Default network active listener removed successfully");
                return result;
            } catch (Exception e) {
                Slog.w(TAG, "Default network active listener removal failed: " + e.getMessage());
                
                return 0;
            }
        }
    }

    
    @ProxyMethod("isActiveNetworkMetered")
    public static class IsActiveNetworkMetered extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Slog.d(TAG, "Intercepting isActiveNetworkMetered for internet access");
            try {
                
                Object result = method.invoke(who, args);
                if (result != null) {
                    return result;
                }
                
                
                Slog.d(TAG, "isActiveNetworkMetered failed, returning false for full access");
                return false;
                
            } catch (Exception e) {
                Slog.w(TAG, "Error in isActiveNetworkMetered, returning false: " + e.getMessage());
                return false;
            }
        }
    }

    
    @ProxyMethod("getNetworkForType")
    public static class GetNetworkForType extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Slog.d(TAG, "Intercepting getNetworkForType for internet access");
            try {
                
                Object result = method.invoke(who, args);
                if (result != null) {
                    return result;
                }
                
                
                if (android.os.Build.VERSION.SDK_INT >= 21) {
                    try {
                        
                        android.net.Network network;
                        try {
                            
                            Constructor<android.net.Network> constructor = android.net.Network.class.getConstructor(int.class);
                            network = constructor.newInstance(1);
                        } catch (Exception e) {
                            
                            try {
                                Constructor<android.net.Network> defaultConstructor = android.net.Network.class.getDeclaredConstructor();
                                defaultConstructor.setAccessible(true);
                                network = defaultConstructor.newInstance();
                            } catch (Exception e2) {
                                
                                Slog.w(TAG, "Could not create Network object, returning null");
                                return null;
                            }
                        }
                        Slog.d(TAG, "Created fallback Network for type");
                        return network;
                    } catch (Exception e) {
                        Slog.w(TAG, "Failed to create fallback Network: " + e.getMessage());
                    }
                }
                
                return null;
                
            } catch (Exception e) {
                Slog.w(TAG, "Error in getNetworkForType: " + e.getMessage());
                return null;
            }
        }
    }

    
    @ProxyMethod("listenForNetwork")
    public static class ListenForNetwork extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            rewriteCallingPackage(args);
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("registerNetworkCallback")
    public static class RegisterNetworkCallbackWithRequest extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Slog.d(TAG, "Intercepting registerNetworkCallback with NetworkRequest for internet access");
            rewriteCallingPackage(args);
            try {
                
                Object result = method.invoke(who, args);
                Slog.d(TAG, "Network callback registration with request successful");
                return result;
            } catch (Exception e) {
                Slog.w(TAG, "Network callback registration with request failed: " + e.getMessage());
                
                return 0;
            }
        }
    }

    
    @ProxyMethod("unregisterNetworkCallback")
    public static class UnregisterNetworkCallback extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Slog.d(TAG, "Intercepting unregisterNetworkCallback for internet access");
            try {
                
                Object result = method.invoke(who, args);
                Slog.d(TAG, "Network callback unregistration successful");
                return result;
            } catch (Exception e) {
                Slog.w(TAG, "Network callback unregistration failed: " + e.getMessage());
                
                return 0;
            }
        }
    }

    
    @ProxyMethod("getNetworkInfo")
    public static class GetNetworkInfoWithNetwork extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Slog.d(TAG, "Intercepting getNetworkInfo with Network parameter for internet access");
            try {
                
                Object result = method.invoke(who, args);
                if (result != null) {
                    
                    try {
                        Method setDetailedState = result.getClass().getMethod("setDetailedState", 
                             android.net.NetworkInfo.DetailedState.class, String.class, String.class);
                        setDetailedState.setAccessible(true);
                        setDetailedState.invoke(result, android.net.NetworkInfo.DetailedState.CONNECTED, null, null);
                    } catch (Exception e) {
                         
                    }
                    return result;
                }
                
                
                Slog.d(TAG, "Creating fallback NetworkInfo for Network parameter");
                return createBasicNetworkInfo();
                
            } catch (Exception e) {
                Slog.w(TAG, "Error in getNetworkInfo with Network, creating fallback: " + e.getMessage());
                return createBasicNetworkInfo();
            }
        }
        
        private Object createBasicNetworkInfo() {
            try {
                
                return createNetworkInfo(ConnectivityManager.TYPE_WIFI, 0, "WIFI", "");
            } catch (Exception e) {
                Slog.e(TAG, "Failed to create fallback NetworkInfo for Network: " + e.getMessage());
                return null;
            }
        }
    }

    
    @ProxyMethod("getNetworkInfo")
    public static class GetNetworkInfoWithInt extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Slog.d(TAG, "Intercepting getNetworkInfo with int parameter for internet access");
            try {
                
                Object result = method.invoke(who, args);
                if (result != null) {
                    
                    try {
                        Method setDetailedState = result.getClass().getMethod("setDetailedState", 
                             android.net.NetworkInfo.DetailedState.class, String.class, String.class);
                        setDetailedState.setAccessible(true);
                        setDetailedState.invoke(result, android.net.NetworkInfo.DetailedState.CONNECTED, null, null);
                    } catch (Exception e) {
                         
                    }
                    return result;
                }
                
                
                Slog.d(TAG, "Creating fallback NetworkInfo for int parameter");
                return createBasicNetworkInfo();
                
            } catch (Exception e) {
                Slog.w(TAG, "Error in getNetworkInfo with int, creating fallback: " + e.getMessage());
                return createBasicNetworkInfo();
            }
        }
        
        private Object createBasicNetworkInfo() {
            try {
                
                return createNetworkInfo(ConnectivityManager.TYPE_WIFI, 0, "WIFI", "");
            } catch (Exception e) {
                Slog.e(TAG, "Failed to create fallback NetworkInfo for int: " + e.getMessage());
                return null;
            }
        }
    }

    
    @ProxyMethod("getNetworkInfo")
    public static class GetNetworkInfoWithString extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Slog.d(TAG, "Intercepting getNetworkInfo with String parameter for internet access");
            try {
                
                Object result = method.invoke(who, args);
                if (result != null) {
                    return result;
                }
                
                
                Slog.d(TAG, "Creating fallback NetworkInfo for String parameter");
                return createBasicNetworkInfo();
                
            } catch (Exception e) {
                Slog.w(TAG, "Error in getNetworkInfo with String, creating fallback: " + e.getMessage());
                return createBasicNetworkInfo();
            }
        }
        
        private Object createBasicNetworkInfo() {
            try {
                
                return createNetworkInfo(ConnectivityManager.TYPE_WIFI, 0, "WIFI", "");
            } catch (Exception e) {
                Slog.e(TAG, "Failed to create fallback NetworkInfo for String: " + e.getMessage());
                return null;
            }
        }
    }

    
    @ProxyMethod("getNetworkInfo")
    public static class GetNetworkInfoWithString2 extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Slog.d(TAG, "Intercepting getNetworkInfo with String parameter (2) for internet access");
            try {
                
                Object result = method.invoke(who, args);
                if (result != null) {
                    return result;
                }
                
                
                Slog.d(TAG, "Creating fallback NetworkInfo for String parameter (2)");
                return createBasicNetworkInfo();
                
            } catch (Exception e) {
                Slog.w(TAG, "Error in getNetworkInfo with String (2), creating fallback: " + e.getMessage());
                return createBasicNetworkInfo();
            }
        }
        
        private Object createBasicNetworkInfo() {
            try {
                
                return createNetworkInfo(ConnectivityManager.TYPE_WIFI, 0, "WIFI", "");
            } catch (Exception e) {
                Slog.e(TAG, "Failed to create fallback NetworkInfo for String (2): " + e.getMessage());
                return null;
            }
        }
    }

    
    @ProxyMethod("getNetworkInfo")
    public static class GetNetworkInfoWithString3 extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Slog.d(TAG, "Intercepting getNetworkInfo with String parameter (3) for internet access");
            try {
                
                Object result = method.invoke(who, args);
                if (result != null) {
                    return result;
                }
                
                
                Slog.d(TAG, "Creating fallback NetworkInfo for String parameter (3)");
                return createBasicNetworkInfo();
                
            } catch (Exception e) {
                Slog.w(TAG, "Error in getNetworkInfo with String (3), creating fallback: " + e.getMessage());
                return createBasicNetworkInfo();
            }
        }
        
        private Object createBasicNetworkInfo() {
            try {
                
                return createNetworkInfo(ConnectivityManager.TYPE_WIFI, 0, "WIFI", "");
            } catch (Exception e) {
                Slog.e(TAG, "Failed to create fallback NetworkInfo for String (3): " + e.getMessage());
                return null;
            }
        }
    }

    
    @ProxyMethod("getNetworkInfo")
    public static class GetNetworkInfoWithString4 extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Slog.d(TAG, "Intercepting getNetworkInfo with String parameter (4) for internet access");
            try {
                
                Object result = method.invoke(who, args);
                if (result != null) {
                    return result;
                }
                
                
                Slog.d(TAG, "Creating fallback NetworkInfo for String parameter (4)");
                return createBasicNetworkInfo();
                
            } catch (Exception e) {
                Slog.w(TAG, "Error in getNetworkInfo with String (4), creating fallback: " + e.getMessage());
                return createBasicNetworkInfo();
            }
        }
        
        private Object createBasicNetworkInfo() {
            try {
                
                return createNetworkInfo(ConnectivityManager.TYPE_WIFI, 0, "WIFI", "");
            } catch (Exception e) {
                Slog.e(TAG, "Failed to create fallback NetworkInfo for String (4): " + e.getMessage());
                return null;
            }
        }
    }

    
    @ProxyMethod("getNetworkInfo")
    public static class GetNetworkInfoWithString5 extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Slog.d(TAG, "Intercepting getNetworkInfo with String parameter (5) for internet access");
            try {
                
                Object result = method.invoke(who, args);
                if (result != null) {
                    return result;
                }
                
                
                Slog.d(TAG, "Creating fallback NetworkInfo for String parameter (5)");
                return createBasicNetworkInfo();
                
            } catch (Exception e) {
                Slog.w(TAG, "Error in getNetworkInfo with String (5), creating fallback: " + e.getMessage());
                return createBasicNetworkInfo();
            }
        }
        
        private Object createBasicNetworkInfo() {
            try {
                
                return createNetworkInfo(ConnectivityManager.TYPE_WIFI, 0, "WIFI", "");
            } catch (Exception e) {
                Slog.e(TAG, "Failed to create fallback NetworkInfo for String (5): " + e.getMessage());
                return null;
            }
        }
    }

    
    @ProxyMethod("getNetworkInfo")
    public static class GetNetworkInfoWithString6 extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Slog.d(TAG, "Intercepting getNetworkInfo with String parameter (6) for internet access");
            try {
                
                Object result = method.invoke(who, args);
                if (result != null) {
                    return result;
                }
                
                
                Slog.d(TAG, "Creating fallback NetworkInfo for String parameter (6)");
                return createBasicNetworkInfo();
                
            } catch (Exception e) {
                Slog.w(TAG, "Error in getNetworkInfo with String (6), creating fallback: " + e.getMessage());
                return createBasicNetworkInfo();
            }
        }
        
        private Object createBasicNetworkInfo() {
            try {
                
                return createNetworkInfo(ConnectivityManager.TYPE_WIFI, 0, "WIFI", "");
            } catch (Exception e) {
                Slog.e(TAG, "Failed to create fallback NetworkInfo for String (6): " + e.getMessage());
                return null;
            }
        }
    }

    
    @ProxyMethod("getNetworkInfo")
    public static class GetNetworkInfoWithString7 extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Slog.d(TAG, "Intercepting getNetworkInfo with String parameter (7) for internet access");
            try {
                
                Object result = method.invoke(who, args);
                if (result != null) {
                    return result;
                }
                
                
                Slog.d(TAG, "Creating fallback NetworkInfo for String parameter (7)");
                return createBasicNetworkInfo();
                
            } catch (Exception e) {
                Slog.w(TAG, "Error in getNetworkInfo with String (7), creating fallback: " + e.getMessage());
                return createBasicNetworkInfo();
            }
        }
        
        private Object createBasicNetworkInfo() {
            try {
                
                return createNetworkInfo(ConnectivityManager.TYPE_WIFI, 0, "WIFI", "");
            } catch (Exception e) {
                Slog.e(TAG, "Failed to create fallback NetworkInfo for String (7): " + e.getMessage());
                return null;
            }
        }
    }

    
    @ProxyMethod("getNetworkInfo")
    public static class GetNetworkInfoWithString8 extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Slog.d(TAG, "Intercepting getNetworkInfo with String parameter (8) for internet access");
            try {
                
                Object result = method.invoke(who, args);
                if (result != null) {
                    return result;
                }
                
                
                Slog.d(TAG, "Creating fallback NetworkInfo for String parameter (8)");
                return createBasicNetworkInfo();
                
            } catch (Exception e) {
                Slog.w(TAG, "Error in getNetworkInfo with String (8), creating fallback: " + e.getMessage());
                return createBasicNetworkInfo();
            }
        }
        
        private Object createBasicNetworkInfo() {
            try {
                
                return createNetworkInfo(ConnectivityManager.TYPE_WIFI, 0, "WIFI", "");
            } catch (Exception e) {
                Slog.e(TAG, "Failed to create fallback NetworkInfo for String (8): " + e.getMessage());
                return null;
            }
        }
    }

    
    @ProxyMethod("getNetworkInfo")
    public static class GetNetworkInfoWithString9 extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Slog.d(TAG, "Intercepting getNetworkInfo with String parameter (9) for internet access");
            try {
                
                Object result = method.invoke(who, args);
                if (result != null) {
                    return result;
                }
                
                
                Slog.d(TAG, "Creating fallback NetworkInfo for String parameter (9)");
                return createBasicNetworkInfo();
                
            } catch (Exception e) {
                Slog.w(TAG, "Error in getNetworkInfo with String (9), creating fallback: " + e.getMessage());
                return createBasicNetworkInfo();
            }
        }
        
        private Object createBasicNetworkInfo() {
            try {
                
                return createNetworkInfo(ConnectivityManager.TYPE_WIFI, 0, "WIFI", "");
            } catch (Exception e) {
                Slog.e(TAG, "Failed to create fallback NetworkInfo for String (9): " + e.getMessage());
                return null;
            }
        }
    }

    
    @ProxyMethod("getNetworkInfo")
    public static class GetNetworkInfoWithString10 extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Slog.d(TAG, "Intercepting getNetworkInfo with String parameter (10) for internet access");
            try {
                
                Object result = method.invoke(who, args);
                if (result != null) {
                    return result;
                }
                
                
                Slog.d(TAG, "Creating fallback NetworkInfo for String parameter (10)");
                return createBasicNetworkInfo();
                
            } catch (Exception e) {
                Slog.w(TAG, "Error in getNetworkInfo with String (10), creating fallback: " + e.getMessage());
                return createBasicNetworkInfo();
            }
        }
        
        private Object createBasicNetworkInfo() {
            try {
                
                return createNetworkInfo(ConnectivityManager.TYPE_WIFI, 0, "WIFI", "");
            } catch (Exception e) {
                Slog.e(TAG, "Failed to create fallback NetworkInfo for String (10): " + e.getMessage());
                return null;
            }
        }
    }

    
    @ProxyMethod("getNetworkInfo")
    public static class GetNetworkInfoWithString11 extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Slog.d(TAG, "Intercepting getNetworkInfo with String parameter (11) for internet access");
            try {
                
                Object result = method.invoke(who, args);
                if (result != null) {
                    return result;
                }
                
                
                Slog.d(TAG, "Creating fallback NetworkInfo for String parameter (11)");
                return createBasicNetworkInfo();
                
            } catch (Exception e) {
                Slog.w(TAG, "Error in getNetworkInfo with String (11), creating fallback: " + e.getMessage());
                return createBasicNetworkInfo();
            }
        }
        
        private Object createBasicNetworkInfo() {
            try {
                
                return createNetworkInfo(ConnectivityManager.TYPE_WIFI, 0, "WIFI", "");
            } catch (Exception e) {
                Slog.e(TAG, "Failed to create fallback NetworkInfo for String (11): " + e.getMessage());
                return null;
            }
        }
    }

    
    @ProxyMethod("getNetworkInfo")
    public static class GetNetworkInfoWithString12 extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Slog.d(TAG, "Intercepting getNetworkInfo with String parameter (12) for internet access");
            try {
                
                Object result = method.invoke(who, args);
                if (result != null) {
                    return result;
                }
                
                
                Slog.d(TAG, "Creating fallback NetworkInfo for String parameter (12)");
                return createBasicNetworkInfo();
                
            } catch (Exception e) {
                Slog.w(TAG, "Error in getNetworkInfo with String (12), creating fallback: " + e.getMessage());
                return createBasicNetworkInfo();
            }
        }
        
        private Object createBasicNetworkInfo() {
            try {
                
                return createNetworkInfo(ConnectivityManager.TYPE_WIFI, 0, "WIFI", "");
            } catch (Exception e) {
                Slog.e(TAG, "Failed to create fallback NetworkInfo for String (12): " + e.getMessage());
                return null;
            }
        }
    }

    
    @ProxyMethod("getNetworkInfo")
    public static class GetNetworkInfoWithString13 extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Slog.d(TAG, "Intercepting getNetworkInfo with String parameter (13) for internet access");
            try {
                
                Object result = method.invoke(who, args);
                if (result != null) {
                    return result;
                }
                
                
                Slog.d(TAG, "Creating fallback NetworkInfo for String parameter (13)");
                return createBasicNetworkInfo();
                
            } catch (Exception e) {
                Slog.w(TAG, "Error in getNetworkInfo with String (13), creating fallback: " + e.getMessage());
                return createBasicNetworkInfo();
            }
        }
        
        private Object createBasicNetworkInfo() {
            try {
                
                return createNetworkInfo(ConnectivityManager.TYPE_WIFI, 0, "WIFI", "");
            } catch (Exception e) {
                Slog.e(TAG, "Failed to create fallback NetworkInfo for String (13): " + e.getMessage());
                return null;
            }
        }
    }

    
    @ProxyMethod("getNetworkInfo")
    public static class GetNetworkInfoWithString14 extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Slog.d(TAG, "Intercepting getNetworkInfo with String parameter (14) for internet access");
            try {
                
                Object result = method.invoke(who, args);
                if (result != null) {
                    return result;
                }
                
                
                Slog.d(TAG, "Creating fallback NetworkInfo for String parameter (14)");
                return createBasicNetworkInfo();
                
            } catch (Exception e) {
                Slog.w(TAG, "Error in getNetworkInfo with String (14), creating fallback: " + e.getMessage());
                return createBasicNetworkInfo();
            }
        }
        
        private Object createBasicNetworkInfo() {
            try {
                
                return createNetworkInfo(ConnectivityManager.TYPE_WIFI, 0, "WIFI", "");
            } catch (Exception e) {
                Slog.e(TAG, "Failed to create fallback NetworkInfo for String (14): " + e.getMessage());
                return null;
            }
        }
    }

    
    @ProxyMethod("getNetworkInfo")
    public static class GetNetworkInfoWithString15 extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Slog.d(TAG, "Intercepting getNetworkInfo with String parameter (15) for internet access");
            try {
                
                Object result = method.invoke(who, args);
                if (result != null) {
                    return result;
                }
                
                
                Slog.d(TAG, "Creating fallback NetworkInfo for String parameter (15)");
                return createBasicNetworkInfo();
                
            } catch (Exception e) {
                Slog.w(TAG, "Error in getNetworkInfo with String (15), creating fallback: " + e.getMessage());
                return createBasicNetworkInfo();
            }
        }
        
        private Object createBasicNetworkInfo() {
            try {
                
                return createNetworkInfo(ConnectivityManager.TYPE_WIFI, 0, "WIFI", "");
            } catch (Exception e) {
                Slog.e(TAG, "Failed to create fallback NetworkInfo for String (15): " + e.getMessage());
                return null;
            }
        }
    }

    
    @ProxyMethod("getNetworkInfo")
    public static class GetNetworkInfoWithString16 extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Slog.d(TAG, "Intercepting getNetworkInfo with String parameter (16) for internet access");
            try {
                
                Object result = method.invoke(who, args);
                if (result != null) {
                    return result;
                }
                
                
                Slog.d(TAG, "Creating fallback NetworkInfo for String parameter (16)");
                return createBasicNetworkInfo();
                
            } catch (Exception e) {
                Slog.w(TAG, "Error in getNetworkInfo with String (16), creating fallback: " + e.getMessage());
                return createBasicNetworkInfo();
            }
        }
        
        private Object createBasicNetworkInfo() {
            try {
                
                return createNetworkInfo(ConnectivityManager.TYPE_WIFI, 0, "WIFI", "");
            } catch (Exception e) {
                Slog.e(TAG, "Failed to create fallback NetworkInfo for String (16): " + e.getMessage());
                return null;
            }
        }
    }

    
    @ProxyMethod("getNetworkInfo")
    public static class GetNetworkInfoWithString17 extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Slog.d(TAG, "Intercepting getNetworkInfo with String parameter (17) for internet access");
            try {
                
                Object result = method.invoke(who, args);
                if (result != null) {
                    return result;
                }
                
                
                Slog.d(TAG, "Creating fallback NetworkInfo for String parameter (17)");
                return createBasicNetworkInfo();
                
            } catch (Exception e) {
                Slog.w(TAG, "Error in getNetworkInfo with String (17), creating fallback: " + e.getMessage());
                return createBasicNetworkInfo();
            }
        }
        
        private Object createBasicNetworkInfo() {
            try {
                
                return createNetworkInfo(ConnectivityManager.TYPE_WIFI, 0, "WIFI", "");
            } catch (Exception e) {
                Slog.e(TAG, "Failed to create fallback NetworkInfo for String (17): " + e.getMessage());
                return null;
            }
        }
    }

    
    @ProxyMethod("getNetworkInfo")
    public static class GetNetworkInfoWithString18 extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Slog.d(TAG, "Intercepting getNetworkInfo with String parameter (18) for internet access");
            try {
                
                Object result = method.invoke(who, args);
                if (result != null) {
                    return result;
                }
                
                
                Slog.d(TAG, "Creating fallback NetworkInfo for String parameter (18)");
                return createBasicNetworkInfo();
                
            } catch (Exception e) {
                Slog.w(TAG, "Error in getNetworkInfo with String (18), creating fallback: " + e.getMessage());
                return createBasicNetworkInfo();
            }
        }
        
        private Object createBasicNetworkInfo() {
            try {
                
                return createNetworkInfo(ConnectivityManager.TYPE_WIFI, 0, "WIFI", "");
            } catch (Exception e) {
                Slog.e(TAG, "Failed to create fallback NetworkInfo for String (18): " + e.getMessage());
                return null;
            }
        }
    }

    
    @ProxyMethod("getNetworkInfo")
    public static class GetNetworkInfoWithString19 extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Slog.d(TAG, "Intercepting getNetworkInfo with String parameter (19) for internet access");
            try {
                
                Object result = method.invoke(who, args);
                if (result != null) {
                    return result;
                }
                
                
                Slog.d(TAG, "Creating fallback NetworkInfo for String parameter (19)");
                return createBasicNetworkInfo();
                
            } catch (Exception e) {
                Slog.w(TAG, "Error in getNetworkInfo with String (19), creating fallback: " + e.getMessage());
                return createBasicNetworkInfo();
            }
        }
        
        private Object createBasicNetworkInfo() {
            try {
                
                return createNetworkInfo(ConnectivityManager.TYPE_WIFI, 0, "WIFI", "");
            } catch (Exception e) {
                Slog.e(TAG, "Failed to create fallback NetworkInfo for String (19): " + e.getMessage());
                return null;
            }
        }
    }
}
