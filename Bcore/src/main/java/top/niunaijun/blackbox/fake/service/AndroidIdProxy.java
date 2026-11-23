package top.niunaijun.blackbox.fake.service;

import java.lang.reflect.Method;

import top.niunaijun.blackbox.fake.hook.ClassInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.utils.Slog;


public class AndroidIdProxy extends ClassInvocationStub {
    public static final String TAG = "AndroidIdProxy";

    public AndroidIdProxy() {
        super();
    }

    @Override
    protected Object getWho() {
        return null;
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    @ProxyMethod("getAndroidId")
    public static class GetAndroidId extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return getIsolatedAndroidId();
        }
    }

    @ProxyMethod("getString")
    public static class GetString extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                if (args != null && args.length > 0 && args[0] instanceof String) {
                    String key = (String) args[0];
                    if (key.contains("android_id") || key.contains("ANDROID_ID") || 
                        key.contains("secure_id") || key.contains("device_id")) {
                        return getIsolatedAndroidId();
                    }
                }
                return method.invoke(who, args);
            } catch (Exception e) {
                return method.invoke(who, args);
            }
        }
    }

    @ProxyMethod("getLong")
    public static class GetLong extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                if (args != null && args.length > 0 && args[0] instanceof String) {
                    String key = (String) args[0];
                    if (key.contains("android_id") || key.contains("ANDROID_ID") || 
                        key.contains("secure_id") || key.contains("device_id")) {
                        return getIsolatedAndroidIdLong();
                    }
                }
                return method.invoke(who, args);
            } catch (Exception e) {
                return method.invoke(who, args);
            }
        }
    }

    @ProxyMethod("get")
    public static class Get extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                if (args != null && args.length > 0 && args[0] instanceof String) {
                    String key = (String) args[0];
                    if (key.contains("android_id") || key.contains("ANDROID_ID") || 
                        key.contains("secure_id") || key.contains("device_id")) {
                        return getIsolatedAndroidId();
                    }
                }
                return method.invoke(who, args);
            } catch (Exception e) {
                return method.invoke(who, args);
            }
        }
    }

    @ProxyMethod("read")
    public static class Read extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                if (args != null && args.length > 0 && args[0] instanceof String) {
                    String key = (String) args[0];
                    if (key.contains("android_id") || key.contains("ANDROID_ID") || 
                        key.contains("secure_id") || key.contains("device_id")) {
                        return getIsolatedAndroidId();
                    }
                }
                return method.invoke(who, args);
            } catch (Exception e) {
                return method.invoke(who, args);
            }
        }
    }

    public static String getIsolatedAndroidId() {
        try {
            top.niunaijun.blackbox.utils.GuestFingerprint fp = top.niunaijun.blackbox.utils.GuestFingerprint.get();
            if (fp != null && fp.active && fp.androidId != null && !fp.androidId.isEmpty()) {
                return fp.androidId;
            }
        } catch (Throwable ignored) {
        }
        int userId = top.niunaijun.blackbox.app.BActivityThread.getUserId();
        String pkg = top.niunaijun.blackbox.app.BActivityThread.getAppPackageName();
        if (pkg == null) pkg = "guest";
        long hash = 0xcbf29ce484222325L;
        String seed = "btwin_aid_" + userId + "_" + pkg;
        for (byte b : seed.getBytes()) {
            hash ^= (b & 0xff);
            hash *= 0x100000001b3L;
        }
        return String.format("%016x", hash);
    }

    public static Long getIsolatedAndroidIdLong() {
        try {
            String hex = getIsolatedAndroidId();
            return Long.parseUnsignedLong(hex, 16);
        } catch (Throwable t) {
            return 1234567890123456789L;
        }
    }
}
