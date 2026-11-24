package top.niunaijun.blackbox.fake.service;

import android.content.ClipData;
import android.content.ClipDescription;
import android.content.Context;
import android.os.IBinder;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.utils.AppSpoofConfig;
import top.niunaijun.blackbox.utils.Slog;
import top.niunaijun.blackbox.utils.VirtualResourceManager;

public class IClipboardManagerProxy extends BinderInvocationStub {
    public static final String TAG = "IClipboardManagerProxy";
    private static final Map<Integer, ClipData> sVirtualClipboards = new ConcurrentHashMap<>();

    public IClipboardManagerProxy() {
        super(BRServiceManager.get().getService(Context.CLIPBOARD_SERVICE));
    }

    @Override
    protected Object getWho() {
        IBinder service = BRServiceManager.get().getService(Context.CLIPBOARD_SERVICE);
        if (service == null) return null;
        try {
            Class<?> stubClass = Class.forName("android.content.IClipboard$Stub");
            Method asInterface = stubClass.getMethod("asInterface", IBinder.class);
            return asInterface.invoke(null, service);
        } catch (Throwable t) {
            Slog.w(TAG, "Failed to get IClipboard who: " + t.getMessage());
            return null;
        }
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService(Context.CLIPBOARD_SERVICE);
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    private static int getCurrentUserId() {
        return BActivityThread.getUserId();
    }

    private static boolean isIsolationEnabled() {
        try {
            String pkg = BActivityThread.getAppPackageName();
            AppSpoofConfig cfg = VirtualResourceManager.getSpoofConfig(pkg);
            return cfg == null || cfg.clipboardIsolation;
        } catch (Throwable t) {
            return true;
        }
    }

    @ProxyMethod("getPrimaryClip")
    public static class GetPrimaryClip extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (!isIsolationEnabled()) {
                return method.invoke(who, args);
            }
            int userId = getCurrentUserId();
            ClipData data = sVirtualClipboards.get(userId);
            return data;
        }
    }

    @ProxyMethod("setPrimaryClip")
    public static class SetPrimaryClip extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (!isIsolationEnabled()) {
                return method.invoke(who, args);
            }
            if (args != null && args.length > 0 && args[0] instanceof ClipData) {
                int userId = getCurrentUserId();
                sVirtualClipboards.put(userId, (ClipData) args[0]);
            }
            return null;
        }
    }

    @ProxyMethod("hasPrimaryClip")
    public static class HasPrimaryClip extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (!isIsolationEnabled()) {
                return method.invoke(who, args);
            }
            int userId = getCurrentUserId();
            return sVirtualClipboards.containsKey(userId);
        }
    }

    @ProxyMethod("getPrimaryClipDescription")
    public static class GetPrimaryClipDescription extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (!isIsolationEnabled()) {
                return method.invoke(who, args);
            }
            int userId = getCurrentUserId();
            ClipData data = sVirtualClipboards.get(userId);
            if (data != null) {
                return data.getDescription();
            }
            return null;
        }
    }

    @ProxyMethod("hasClipboardText")
    public static class HasClipboardText extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (!isIsolationEnabled()) {
                return method.invoke(who, args);
            }
            int userId = getCurrentUserId();
            ClipData data = sVirtualClipboards.get(userId);
            if (data != null && data.getItemCount() > 0) {
                return data.getItemAt(0).getText() != null;
            }
            return false;
        }
    }
}
