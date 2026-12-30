package top.niunaijun.blackbox.fake.service;

import android.os.Binder;
import android.os.IBinder;
import android.os.IInterface;
import android.os.Parcel;
import android.os.RemoteException;
import android.text.TextUtils;

import java.io.FileDescriptor;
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
    private static final String IBLUETOOTH_DESCRIPTOR = "android.bluetooth.IBluetooth";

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
        replaceSystemService("bluetooth_manager");
        replaceSystemService("bluetooth");
        Slog.d(TAG, "Hooked bluetooth_manager and bluetooth");
    }

    @Override
    public boolean isBadEnv() {
        IBinder manager = BRServiceManager.get().getService("bluetooth_manager");
        if (manager != null && manager != this) {
            return true;
        }
        IBinder bluetooth = BRServiceManager.get().getService("bluetooth");
        return bluetooth != null && bluetooth != this && manager == null;
    }

    static IBinder bluetoothManagerBinder() {
        IBinder service = BRServiceManager.get().getService("bluetooth_manager");
        if (service != null) {
            return service;
        }
        return BRServiceManager.get().getService("bluetooth");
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
        if (result instanceof GuestBluetoothBinder) {
            return ((GuestBluetoothBinder) result).bluetooth();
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
        if (raw instanceof GuestBluetoothBinder) {
            Slog.w(TAG, "Guest IBluetooth adapter wrap already applied");
            return ((GuestBluetoothBinder) raw).bluetooth();
        }
        final Object result = asBluetoothAdapter(raw);
        if (result == null) {
            return null;
        }
        if (Proxy.isProxyClass(result.getClass())
                && Proxy.getInvocationHandler(result) instanceof GuestBluetoothHandler) {
            Slog.w(TAG, "Guest IBluetooth adapter wrap already applied");
            return result;
        }
        try {
            ClassLoader cl = result.getClass().getClassLoader();
            Class<?>[] interfaces = MethodParameterUtils.getAllInterface(result.getClass());
            if (interfaces == null || interfaces.length == 0) {
                Class<?> iBluetooth = Class.forName(IBLUETOOTH_DESCRIPTOR);
                interfaces = new Class<?>[]{iBluetooth};
            }
            final IBinder baseBinder = raw instanceof IBinder
                    ? (IBinder) raw
                    : binderFromAdapter(result);
            final GuestBluetoothHandler handler = new GuestBluetoothHandler(result, baseBinder);
            Object proxy = Proxy.newProxyInstance(cl, interfaces, handler);
            handler.attachProxy(proxy);
            Slog.w(TAG, "Guest IBluetooth adapter wrap");
            return proxy;
        } catch (Throwable t) {
            Slog.w(TAG, "Failed to wrap IBluetooth adapter: " + t.getMessage());
            try {
                Class<?> iBluetooth = Class.forName(IBLUETOOTH_DESCRIPTOR);
                Class<?>[] interfaces = new Class<?>[]{iBluetooth};
                final IBinder baseBinder = raw instanceof IBinder
                        ? (IBinder) raw
                        : binderFromAdapter(result);
                final GuestBluetoothHandler handler = new GuestBluetoothHandler(result, baseBinder);
                Object proxy = Proxy.newProxyInstance(
                        iBluetooth.getClassLoader(), interfaces, handler);
                handler.attachProxy(proxy);
                Slog.w(TAG, "Guest IBluetooth adapter wrap");
                return proxy;
            } catch (Throwable retry) {
                Slog.w(TAG, "Failed to wrap IBluetooth adapter retry: " + retry.getMessage());
                return result;
            }
        }
    }

    static IBinder wrapAdapterBinder(Object raw) {
        if (raw == null) {
            return null;
        }
        if (raw instanceof GuestBluetoothBinder) {
            Slog.w(TAG, "Guest IBluetooth adapter wrap already applied");
            return (IBinder) raw;
        }
        Object wrapped = wrapAdapter(raw);
        if (wrapped instanceof IInterface) {
            try {
                IBinder binder = ((IInterface) wrapped).asBinder();
                if (binder instanceof GuestBluetoothBinder) {
                    return binder;
                }
            } catch (Throwable t) {
                Slog.w(TAG, "Failed to read wrapped IBluetooth binder: " + t.getMessage());
            }
        }
        if (raw instanceof IBinder && wrapped != null) {
            Slog.w(TAG, "Guest IBluetooth adapter wrap binder fallback");
            return new GuestBluetoothBinder((IBinder) raw, wrapped);
        }
        return null;
    }

    static Object wrapManagerCallback(final Object callback) {
        if (callback == null) {
            return null;
        }
        if (Proxy.isProxyClass(callback.getClass())
                && Proxy.getInvocationHandler(callback) instanceof GuestBluetoothCallbackHandler) {
            return callback;
        }
        try {
            Class<?>[] interfaces = MethodParameterUtils.getAllInterface(callback.getClass());
            if (interfaces == null || interfaces.length == 0) {
                Class<?> callbackClass = Class.forName("android.bluetooth.IBluetoothManagerCallback");
                interfaces = new Class<?>[]{callbackClass};
            }
            return Proxy.newProxyInstance(
                    callback.getClass().getClassLoader(),
                    interfaces,
                    new GuestBluetoothCallbackHandler(callback));
        } catch (Throwable t) {
            Slog.w(TAG, "Failed to wrap Bluetooth manager callback: " + t.getMessage());
            return callback;
        }
    }

    static IBinder binderFromAdapter(Object adapter) {
        if (adapter instanceof IInterface) {
            try {
                return ((IInterface) adapter).asBinder();
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    static Throwable unwrap(Throwable thrown) {
        if (thrown instanceof InvocationTargetException && thrown.getCause() != null) {
            return thrown.getCause();
        }
        return thrown;
    }

    static final class GuestBluetoothHandler implements InvocationHandler {
        private final Object mBase;
        private final IBinder mBaseBinder;
        private GuestBluetoothBinder mBinder;
        private Object mProxy;

        GuestBluetoothHandler(Object base, IBinder baseBinder) {
            mBase = base;
            mBaseBinder = baseBinder;
        }

        void attachProxy(Object proxy) {
            mProxy = proxy;
            mBinder = new GuestBluetoothBinder(mBaseBinder, proxy);
        }

        @Override
        public Object invoke(Object proxy, Method m, Object[] mArgs) throws Throwable {
            if ("asBinder".equals(m.getName())) {
                return mBinder;
            }
            if ("getName".equals(m.getName())) {
                String name = getEffectiveBluetoothName();
                if (name != null) return name;
            }
            AttributionSourceUtils.fixAttributionSourceInArgs(mArgs);
            try {
                return m.invoke(mBase, mArgs);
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
    }

    static final class GuestBluetoothCallbackHandler implements InvocationHandler {
        private final Object mBase;

        GuestBluetoothCallbackHandler(Object base) {
            mBase = base;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            if ("onBluetoothServiceUp".equals(method.getName()) && args != null) {
                for (int i = 0; i < args.length; i++) {
                    if (args[i] instanceof IBinder) {
                        Slog.w(TAG, "Guest IBluetooth adapter wrap onBluetoothServiceUp");
                        args[i] = wrapAdapterBinder(args[i]);
                    }
                }
            }
            try {
                return method.invoke(mBase, args);
            } catch (Throwable thrown) {
                throw unwrap(thrown);
            }
        }
    }

    static final class GuestBluetoothBinder extends Binder {
        private final IBinder mBase;
        private final Object mBluetooth;

        GuestBluetoothBinder(IBinder base, Object bluetooth) {
            mBase = base;
            mBluetooth = bluetooth;
        }

        Object bluetooth() {
            return mBluetooth;
        }

        @Override
        public IInterface queryLocalInterface(String descriptor) {
            if (IBLUETOOTH_DESCRIPTOR.equals(descriptor) && mBluetooth instanceof IInterface) {
                return (IInterface) mBluetooth;
            }
            return null;
        }

        @Override
        public String getInterfaceDescriptor() {
            try {
                return mBase != null ? mBase.getInterfaceDescriptor() : IBLUETOOTH_DESCRIPTOR;
            } catch (RemoteException e) {
                return IBLUETOOTH_DESCRIPTOR;
            }
        }

        @Override
        public boolean pingBinder() {
            return mBase != null && mBase.pingBinder();
        }

        @Override
        public boolean isBinderAlive() {
            return mBase != null && mBase.isBinderAlive();
        }

        @Override
        protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
            if (mBase == null) {
                return false;
            }
            return mBase.transact(code, data, reply, flags);
        }

        @Override
        public void dump(FileDescriptor fd, String[] args) {
            if (mBase != null) {
                try {
                    mBase.dump(fd, args);
                } catch (RemoteException ignored) {
                }
            }
        }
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

    @ProxyMethod("registerAdapter")
    public static class RegisterAdapter extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (args != null) {
                for (int i = 0; i < args.length; i++) {
                    if (args[i] != null && !(args[i] instanceof IBinder)
                            && args[i].getClass().getName().contains("Callback")) {
                        args[i] = wrapManagerCallback(args[i]);
                    }
                }
            }
            Object result = method.invoke(who, args);
            if (result == null) {
                return null;
            }
            Slog.w(TAG, "Guest IBluetooth adapter wrap registerAdapter");
            return wrapAdapterBinder(result);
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
