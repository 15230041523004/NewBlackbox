package top.niunaijun.blackbox.fake.service;

import android.content.Context;
import android.location.LocationManager;
import android.os.IInterface;
import android.util.Log;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Objects;

import black.android.location.BRILocationListener;
import black.android.location.BRILocationManagerStub;
import black.android.location.provider.BRProviderProperties;
import black.android.location.provider.ProviderProperties;
import black.android.os.BRServiceManager;
import android.location.Location;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Parcel;
import android.os.SystemClock;
import java.util.Collections;
import java.util.List;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.entity.location.BLocation;
import top.niunaijun.blackbox.fake.frameworks.BLocationManager;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.utils.MethodParameterUtils;


public class ILocationManagerProxy extends BinderInvocationStub {
    public static final String TAG = "ILocationManagerProxy";

    public ILocationManagerProxy() {
        super(BRServiceManager.get().getService(Context.LOCATION_SERVICE));
    }

    @Override
    protected Object getWho() {
        return BRILocationManagerStub.get().asInterface(BRServiceManager.get().getService(Context.LOCATION_SERVICE));
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService(Context.LOCATION_SERVICE);
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        if (isLocationRead(method.getName())) {
            Object spoofed = spoofedLocationResult(method, args);
            if (spoofed != NO_SPOOF) return spoofed;
        }
        MethodParameterUtils.replaceFirstAppPkg(args);
        top.niunaijun.blackbox.utils.AttributionSourceUtils.fixAttributionSourceInArgs(args);

        String packageName = BActivityThread.getAppPackageName();
        if (packageName != null && packageName.equals("com.google.android.gms")) {
            if (method.getName().equals("getLastLocation") ||
                method.getName().equals("getLastKnownLocation") ||
                method.getName().equals("requestLocationUpdates")) {
                Log.w(TAG, "Blocking location request from Google Play Services to prevent crash");
                return null;
            }
        }

        return super.invoke(proxy, method, args);
    }

    private static final Object NO_SPOOF = new Object();

    private static boolean isLocationRead(String name) {
        return "getLastLocation".equals(name)
                || "getLastKnownLocation".equals(name)
                || "getCurrentLocation".equals(name)
                || "requestLocationUpdates".equals(name)
                || "registerLocationListener".equals(name);
    }

    /** Client package from the request, before it is rewritten to the host package. */
    private static String clientPackage(Object[] args) {
        String process = BActivityThread.getAppPackageName();
        if (process != null && !process.isEmpty()) {
            return process;
        }
        if (args != null) {
            for (Object arg : args) {
                if (arg == null || !arg.getClass().getName().contains("AttributionSource")) continue;
                String name = attributionPackage(arg);
                if (name != null) return name;
            }
        }
        return null;
    }

    private static String attributionPackage(Object attributionSource) {
        try {
            Method getter = attributionSource.getClass().getMethod("getPackageName");
            Object name = getter.invoke(attributionSource);
            return name instanceof String ? (String) name : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean isGuestPackage(String name) {
        if (name == null || !name.contains(".") || name.contains(" ") || name.contains("/")) return false;
        String host = BlackBoxCore.getHostPkg();
        return host == null || !host.equals(name);
    }

    private static Object spoofedLocationResult(Method method, Object[] args) {
        String pkg = clientPackage(args);
        if (pkg == null) return NO_SPOOF;
        int userId = BActivityThread.getUserId();
        int pattern = BLocationManager.get().getPattern(userId, pkg);
        if (pattern == BLocationManager.CLOSE_MODE) {
            Log.d(TAG, "spoofedLocationResult: CLOSE_MODE for " + pkg);
            return NO_SPOOF;
        }
        BLocation loc = BLocationManager.get().getLocation(userId, pkg);
        if (loc == null || loc.isEmpty()) {
            Log.d(TAG, "spoofedLocationResult: loc is empty for " + pkg);
            return NO_SPOOF;
        }
        String name = method.getName();
        Log.d(TAG, "spoofedLocationResult: method=" + name + " pkg=" + pkg + " loc=" + loc.getLatitude() + "," + loc.getLongitude());
        if ("getCurrentLocation".equals(name)) {
            IBinder listener = listenerBinder(args);
            if (listener != null) {
                Location fix = loc.convert2SystemLocation();
                notifyListener(listener, fix);
            }
            return null;
        }
        if (name.startsWith("request") || name.startsWith("register")) {
            IBinder listener = listenerBinder(args);
            if (listener != null) {
                BLocationManager.get().requestLocationUpdates(listener, pkg);
                Location fix = loc.convert2SystemLocation();
                notifyListener(listener, fix);
            }
            Class<?> type = method.getReturnType();
            if (type == boolean.class || type == Boolean.class) return Boolean.TRUE;
            if (type == int.class || type == Integer.class) return 0;
            if (Location.class.isAssignableFrom(type)) return loc.convert2SystemLocation();
            return null;
        }
        if (Location.class.isAssignableFrom(method.getReturnType()) || method.getReturnType() == Object.class) {
            return loc.convert2SystemLocation();
        }
        return NO_SPOOF;
    }

    private static IBinder listenerBinder(Object[] args) {
        if (args == null) return null;
        IBinder fallback = null;
        for (Object arg : args) {
            IBinder b = null;
            if (arg instanceof IBinder) {
                b = (IBinder) arg;
            } else if (arg instanceof IInterface) {
                b = ((IInterface) arg).asBinder();
            }
            if (b != null) {
                try {
                    String desc = b.getInterfaceDescriptor();
                    if ("android.location.ILocationListener".equals(desc) || "android.location.ILocationCallback".equals(desc)) {
                        return b;
                    }
                    if (desc != null && desc.contains("CancellationSignal")) {
                        continue;
                    }
                } catch (Throwable ignored) {
                }
                if (fallback == null) {
                    fallback = b;
                }
            }
        }
        return fallback;
    }

    @ProxyMethod("registerGnssStatusCallback")
    public static class RegisterGnssStatusCallback extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return true;
        }
    }

    @ProxyMethod("getLastLocation")
    public static class GetLastLocation extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (BLocationManager.isFakeLocationEnable()) {
                BLocation loc = BLocationManager.get().getLocation(BActivityThread.getUserId(), BActivityThread.getAppPackageName());
                if (loc != null) return loc.convert2SystemLocation();
            }
            top.niunaijun.blackbox.utils.AttributionSourceUtils.fixAttributionSourceInArgs(args);
            MethodParameterUtils.replaceFirstAppPkg(args);
            try {
                Object loc = method.invoke(who, args);
                if (loc != null) return loc;
            } catch (Throwable t) {
                Log.d(TAG, "getLastLocation fallback: " + t.getMessage());
            }
            return createSafeFallbackLocation();
        }
    }

    @ProxyMethod("getLastKnownLocation")
    public static class GetLastKnownLocation extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (BLocationManager.isFakeLocationEnable()) {
                BLocation loc = BLocationManager.get().getLocation(BActivityThread.getUserId(), BActivityThread.getAppPackageName());
                if (loc != null) return loc.convert2SystemLocation();
            }
            top.niunaijun.blackbox.utils.AttributionSourceUtils.fixAttributionSourceInArgs(args);
            MethodParameterUtils.replaceFirstAppPkg(args);
            try {
                Object loc = method.invoke(who, args);
                if (loc != null) return loc;
            } catch (Throwable t) {
                Log.d(TAG, "getLastKnownLocation fallback: " + t.getMessage());
            }
            return createSafeFallbackLocation();
        }
    }

    @ProxyMethod("getCurrentLocation")
    public static class GetCurrentLocation extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (BLocationManager.isFakeLocationEnable()) {
                BLocation loc = BLocationManager.get().getLocation(BActivityThread.getUserId(), BActivityThread.getAppPackageName());
                if (loc != null) {
                    IBinder binder = listenerBinder(args);
                    if (binder != null) {
                        notifyListener(binder, loc.convert2SystemLocation());
                    }
                    return null;
                }
            }
            top.niunaijun.blackbox.utils.AttributionSourceUtils.fixAttributionSourceInArgs(args);
            MethodParameterUtils.replaceFirstAppPkg(args);
            try {
                return method.invoke(who, args);
            } catch (Throwable t) {
                Log.d(TAG, "getCurrentLocation fallback: " + t.getMessage());
            }
            IBinder binder = listenerBinder(args);
            if (binder != null) {
                notifyListener(binder, createSafeFallbackLocation());
            }
            return null;
        }
    }

    @ProxyMethod("registerLocationListener")
    public static class RegisterLocationListener extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (BLocationManager.isFakeLocationEnable()) {
                IBinder listener = listenerBinder(args);
                if (listener != null) {
                    BLocationManager.get().requestLocationUpdates(listener);
                    notifyListener(listener, createSafeFallbackLocation());
                }
                return null;
            }
            top.niunaijun.blackbox.utils.AttributionSourceUtils.fixAttributionSourceInArgs(args);
            MethodParameterUtils.replaceFirstAppPkg(args);
            scheduleFallbackLocationCallback(args);
            try {
                return method.invoke(who, args);
            } catch (Throwable t) {
                Log.d(TAG, "registerLocationListener suppressed: " + t.getMessage());
                return null;
            }
        }
    }

    @ProxyMethod("requestLocationUpdates")
    public static class RequestLocationUpdates extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (BLocationManager.isFakeLocationEnable()) {
                IBinder listener = listenerBinder(args);
                if (listener != null) {
                    BLocationManager.get().requestLocationUpdates(listener);
                    notifyListener(listener, createSafeFallbackLocation());
                }
                return 0;
            }
            top.niunaijun.blackbox.utils.AttributionSourceUtils.fixAttributionSourceInArgs(args);
            MethodParameterUtils.replaceFirstAppPkg(args);
            scheduleFallbackLocationCallback(args);
            try {
                return method.invoke(who, args);
            } catch (Throwable t) {
                Log.d(TAG, "requestLocationUpdates suppressed: " + t.getMessage());
                return 0;
            }
        }
    }

    @ProxyMethod("unregisterLocationListener")
    public static class UnregisterLocationListener extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            IBinder binder = listenerBinder(args);
            if (binder != null) {
                BLocationManager.get().removeUpdates(binder);
            }
            return null;
        }
    }

    @ProxyMethod("removeUpdates")
    public static class RemoveUpdates extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            IBinder binder = listenerBinder(args);
            if (binder != null) {
                BLocationManager.get().removeUpdates(binder);
                return 0;
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getProviderProperties")
    public static class GetProviderProperties extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                Object providerProperties = method.invoke(who, args);
                if (providerProperties != null && BLocationManager.isFakeLocationEnable()) {
                    try {
                        BRProviderProperties.get(providerProperties)._set_mHasNetworkRequirement(false);
                    } catch (Throwable ignored) {
                    }
                    try {
                        if (BLocationManager.get().getCell(BActivityThread.getUserId(), BActivityThread.getAppPackageName()) == null) {
                            BRProviderProperties.get(providerProperties)._set_mHasCellRequirement(false);
                        }
                    } catch (Throwable ignored) {
                    }
                }
                if (providerProperties != null) return providerProperties;
            } catch (Throwable ignored) {
            }
            if (BLocationManager.isFakeLocationEnable()) {
                try {
                    Class<?> builderClass = Class.forName("android.location.provider.ProviderProperties$Builder");
                    Object builder = builderClass.getDeclaredConstructor().newInstance();
                    builderClass.getMethod("setHasNetworkRequirement", boolean.class).invoke(builder, false);
                    builderClass.getMethod("setHasCellRequirement", boolean.class).invoke(builder, false);
                    builderClass.getMethod("setHasSatelliteRequirement", boolean.class).invoke(builder, true);
                    builderClass.getMethod("setPowerUsage", int.class).invoke(builder, 1);
                    builderClass.getMethod("setAccuracy", int.class).invoke(builder, 1);
                    return builderClass.getMethod("build").invoke(builder);
                } catch (Throwable ignored) {
                }
            }
            return null;
        }
    }

    @ProxyMethod("removeGpsStatusListener")
    public static class RemoveGpsStatusListener extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return 0;
        }
    }

    @ProxyMethod("getBestProvider")
    public static class GetBestProvider extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return LocationManager.GPS_PROVIDER;
        }
    }

    @ProxyMethod("getAllProviders")
    public static class GetAllProviders extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return Arrays.asList(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER, "fused");
        }
    }

    @ProxyMethod("isProviderEnabledForUser")
    public static class isProviderEnabledForUser extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return true;
        }
    }

    @ProxyMethod("isProviderEnabled")
    public static class IsProviderEnabled extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return true;
        }
    }

    @ProxyMethod("isLocationEnabledForUser")
    public static class IsLocationEnabledForUser extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return true;
        }
    }

    @ProxyMethod("isLocationEnabled")
    public static class IsLocationEnabled extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return true;
        }
    }

    @ProxyMethod("setExtraLocationControllerPackageEnabled")
    public static class setExtraLocationControllerPackageEnabled extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return 0;
        }
    }

    public static Location createSafeFallbackLocation() {
        if (BLocationManager.isFakeLocationEnable()) {
            try {
                BLocation loc = BLocationManager.get().getLocation(BActivityThread.getUserId(), BActivityThread.getAppPackageName());
                if (loc != null && !loc.isEmpty()) {
                    return loc.convert2SystemLocation();
                }
            } catch (Throwable ignored) {
            }
        }
        Location location = new Location(LocationManager.GPS_PROVIDER);
        location.setLatitude(55.751244);
        location.setLongitude(37.618423);
        location.setAltitude(150.0);
        location.setSpeed(0.0f);
        location.setBearing(0.0f);
        location.setAccuracy(3.0f);
        location.setTime(System.currentTimeMillis());
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.JELLY_BEAN_MR1) {
            location.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos());
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            try {
                location.setSpeedAccuracyMetersPerSecond(0.1f);
                location.setBearingAccuracyDegrees(0.1f);
                location.setVerticalAccuracyMeters(1.0f);
            } catch (Throwable ignored) {
            }
        }
        try {
            Method setMock = Location.class.getMethod("setMock", boolean.class);
            setMock.invoke(location, false);
        } catch (Throwable ignored) {
        }
        try {
            Method setIsFromMock = Location.class.getMethod("setIsFromMockProvider", boolean.class);
            setIsFromMock.invoke(location, false);
        } catch (Throwable ignored) {
        }
        Bundle extras = new Bundle();
        extras.putInt("satellites", 12);
        location.setExtras(extras);
        return location;
    }

    private static void scheduleFallbackLocationCallback(final Object[] args) {
        if (args == null) return;
        final IBinder binder = listenerBinder(args);
        if (binder != null) {
            BlackBoxCore.get().getHandler().postDelayed(() -> {
                try {
                    notifyListener(binder, createSafeFallbackLocation());
                } catch (Throwable ignored) {
                }
            }, 150);
        }
    }

    public static void notifyListener(Object listener, Location location) {
        if (listener == null || location == null) return;
        List<Location> locationList = Collections.singletonList(location);

        IBinder binder = null;
        if (listener instanceof IBinder) {
            binder = (IBinder) listener;
        } else if (listener instanceof IInterface) {
            binder = ((IInterface) listener).asBinder();
        }

        String descriptor = null;
        if (binder != null) {
            try {
                descriptor = binder.getInterfaceDescriptor();
            } catch (Throwable ignored) {
            }
        }
        Log.d(TAG, "notifyListener: target=" + listener.getClass().getName() + " desc=" + descriptor + " loc=" + location.getLatitude() + "," + location.getLongitude());

        // 1. Direct Java method invocation if listener is a local object (not a BinderProxy)
        boolean isProxy = binder != null && binder.getClass().getName().contains("BinderProxy");
        if (!isProxy) {
            for (Method m : listener.getClass().getMethods()) {
                String mName = m.getName();
                Class<?>[] pTypes = m.getParameterTypes();
                if ("onLocationChanged".equals(mName)) {
                    try {
                        m.setAccessible(true);
                        if (pTypes.length == 2 && List.class.isAssignableFrom(pTypes[0])) {
                            m.invoke(listener, locationList, null);
                            return;
                        } else if (pTypes.length == 1 && List.class.isAssignableFrom(pTypes[0])) {
                            m.invoke(listener, locationList);
                            return;
                        } else if (pTypes.length == 2 && pTypes[0] == Location.class) {
                            m.invoke(listener, location, null);
                            return;
                        } else if (pTypes.length == 1 && pTypes[0] == Location.class) {
                            m.invoke(listener, location);
                            return;
                        }
                    } catch (Throwable t) {
                        Log.d(TAG, "Direct onLocationChanged failed: " + t);
                    }
                } else if ("onLocation".equals(mName)) {
                    try {
                        m.setAccessible(true);
                        if (pTypes.length == 1 && pTypes[0] == Location.class) {
                            m.invoke(listener, location);
                            return;
                        }
                    } catch (Throwable t) {
                        Log.d(TAG, "Direct onLocation failed: " + t);
                    }
                }
            }
        }

        // 2. Transact via IBinder
        if (binder != null) {
            if ("android.location.ILocationCallback".equals(descriptor)) {
                Parcel data = Parcel.obtain();
                try {
                    data.writeInterfaceToken("android.location.ILocationCallback");
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        data.writeTypedObject(location, 0);
                    } else {
                        location.writeToParcel(data, 0);
                    }
                    binder.transact(1 /* TRANSACTION_onLocation */, data, null, IBinder.FLAG_ONEWAY);
                    return;
                } catch (Throwable t) {
                    Log.w(TAG, "ILocationCallback transact failed: " + t);
                } finally {
                    data.recycle();
                }
            }

            // Default / ILocationListener transact
            Parcel data = Parcel.obtain();
            try {
                data.writeInterfaceToken("android.location.ILocationListener");
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S /* API 31+ */) {
                    data.writeTypedList(locationList);
                    data.writeStrongBinder(null);
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    data.writeTypedObject(location, 0);
                } else {
                    location.writeToParcel(data, 0);
                }
                binder.transact(1 /* TRANSACTION_onLocationChanged */, data, null, IBinder.FLAG_ONEWAY);
                return;
            } catch (Throwable t) {
                Log.w(TAG, "ILocationListener transact failed: " + t);
            } finally {
                data.recycle();
            }
        }
    }
}
