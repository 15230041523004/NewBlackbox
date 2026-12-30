package top.niunaijun.blackbox.fake.service;

import android.os.IBinder;
import android.text.TextUtils;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.utils.AppSpoofConfig;
import top.niunaijun.blackbox.utils.AttributionSourceUtils;
import top.niunaijun.blackbox.utils.GuestFingerprint;
import top.niunaijun.blackbox.utils.MethodParameterUtils;
import top.niunaijun.blackbox.utils.Slog;
import top.niunaijun.blackbox.utils.VirtualResourceManager;

public class IBluetoothManagerProxy extends BinderInvocationStub {
    public static final String TAG = "IBluetoothManagerProxy";
    static final int PROFILE_STATE_DISCONNECTED = 0;

    public IBluetoothManagerProxy() {
        super(bluetoothManagerBinder());
    }

    @Override
    protected Object getWho() {
        IBinder service = bluetoothManagerBinder();
        if (service == null) return null;
        try {
            Class<?> stubClass = Class.forName("android.bluetooth.IBluetoothManager$Stub");
            Method asInterface = stubClass.getMethod("asInterface", IBinder.class);
            return asInterface.invoke(null, service);
        } catch (Throwable t) {
            Slog.w(TAG, "Failed to get IBluetoothManager who: " + t.getMessage());
            return null;
        }
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService("bluetooth");
        if (BRServiceManager.get().getService("bluetooth_manager") != null) {
            replaceSystemService("bluetooth_manager");
        }
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    static IBinder bluetoothManagerBinder() {
        IBinder service = BRServiceManager.get().getService("bluetooth");
        if (service != null) {
            return service;
        }
        return BRServiceManager.get().getService("bluetooth_manager");
    }

    private static String getEffectiveBluetoothName() {
        try {
            String pkg = BActivityThread.getAppPackageName();
            AppSpoofConfig cfg = VirtualResourceManager.getSpoofConfig(pkg);
            if (cfg != null && cfg.bluetoothSpoof && !TextUtils.isEmpty(cfg.bluetoothName)) {
                return cfg.bluetoothName;
            }
            GuestFingerprint fp = GuestFingerprint.get();
            if (fp != null && fp.active && !TextUtils.isEmpty(fp.model)) {
                return fp.model;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    static Object asBluetoothAdapter(Object result) {
        if (result == null) {
            return null;
        }
        if (result instanceof IBinder) {
            try {
                Class<?> stubClass = Class.forName("android.bluetooth.IBluetooth$Stub");
                Method asInterface = stubClass.getMethod("asInterface", IBinder.class);
                Object adapted = asInterface.invoke(null, result);
                if (adapted != null) {
                    return adapted;
                }
            } catch (Throwable t) {
                Slog.w(TAG, "Failed to convert IBluetooth binder: " + t.getMessage());
            }
        }
        return result;
    }

    static Object wrapAdapter(final Object raw) {
        final Object result = asBluetoothAdapter(raw);
        if (result == null) {
            return null;
        }
        try {
            ClassLoader cl = result.getClass().getClassLoader();
            Class<?>[] interfaces = MethodParameterUtils.getAllInterface(result.getClass());
            if (interfaces == null || interfaces.length == 0) {
                Class<?> iBluetooth = Class.forName("android.bluetooth.IBluetooth");
                interfaces = new Class<?>[]{iBluetooth};
            }
            return Proxy.newProxyInstance(cl, interfaces, new InvocationHandler() {
                @Override
                public Object invoke(Object proxy, Method m, Object[] mArgs) throws Throwable {
                    if ("getName".equals(m.getName())) {
                        String name = getEffectiveBluetoothName();
                        if (name != null) return name;
                    }
                    AttributionSourceUtils.fixAttributionSourceInArgs(mArgs);
                    try {
                        return m.invoke(result, mArgs);
                    } catch (Throwable thrown) {
                        Throwable cause = unwrap(thrown);
                        if (cause instanceof SecurityException
                                && "getProfileConnectionState".equals(m.getName())) {
                            Slog.w(TAG, "Guest IBluetooth.getProfileConnectionState SecurityException, returning disconnected: "
                                    + cause.getMessage());
                            return PROFILE_STATE_DISCONNECTED;
                        }
                        throw cause;
                    }
                }
            });
        } catch (Throwable t) {
            Slog.w(TAG, "Failed to wrap IBluetooth adapter: " + t.getMessage());
            return result;
        }
    }

    static Throwable unwrap(Throwable thrown) {
        if (thrown instanceof InvocationTargetException && thrown.getCause() != null) {
            return thrown.getCause();
        }
        return thrown;
    }

    @ProxyMethod("getName")
    public static class GetName extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            String name = getEffectiveBluetoothName();
            if (name != null) {
                return name;
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getAdapter")
    public static class GetAdapter extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            final Object result = method.invoke(who, args);
            if (result == null) return null;
            return wrapAdapter(result);
        }
    }

    @ProxyMethod("getProfileConnectionState")
    public static class GetProfileConnectionState extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            AttributionSourceUtils.fixAttributionSourceInArgs(args);
            try {
                return method.invoke(who, args);
            } catch (Throwable thrown) {
                Throwable cause = unwrap(thrown);
                if (cause instanceof SecurityException) {
                    Slog.w(TAG, "Guest bluetooth manager getProfileConnectionState SecurityException, returning disconnected: "
                            + cause.getMessage());
                    return PROFILE_STATE_DISCONNECTED;
                }
                throw cause;
            }
        }
    }
}
