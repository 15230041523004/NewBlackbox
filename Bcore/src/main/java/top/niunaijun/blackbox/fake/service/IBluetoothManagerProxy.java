package top.niunaijun.blackbox.fake.service;

import android.os.IBinder;
import android.text.TextUtils;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.utils.AppSpoofConfig;
import top.niunaijun.blackbox.utils.GuestFingerprint;
import top.niunaijun.blackbox.utils.Slog;
import top.niunaijun.blackbox.utils.VirtualResourceManager;

public class IBluetoothManagerProxy extends BinderInvocationStub {
    public static final String TAG = "IBluetoothManagerProxy";

    public IBluetoothManagerProxy() {
        super(BRServiceManager.get().getService("bluetooth"));
    }

    @Override
    protected Object getWho() {
        IBinder service = BRServiceManager.get().getService("bluetooth");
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
    }

    @Override
    public boolean isBadEnv() {
        return false;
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
            try {
                ClassLoader cl = result.getClass().getClassLoader();
                Class<?>[] interfaces = result.getClass().getInterfaces();
                return Proxy.newProxyInstance(cl, interfaces, new InvocationHandler() {
                    @Override
                    public Object invoke(Object proxy, Method m, Object[] mArgs) throws Throwable {
                        if ("getName".equals(m.getName())) {
                            String name = getEffectiveBluetoothName();
                            if (name != null) return name;
                        }
                        return m.invoke(result, mArgs);
                    }
                });
            } catch (Throwable t) {
                return result;
            }
        }
    }
}
