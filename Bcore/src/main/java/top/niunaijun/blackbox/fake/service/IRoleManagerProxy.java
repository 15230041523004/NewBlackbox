package top.niunaijun.blackbox.fake.service;

import android.content.Context;
import android.os.IBinder;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Guest RoleManager queries use the guest package name with the host uid.
 * The system rejects that identity check. Returning "role not held" keeps
 * Chromium from aborting and does not grant a host or guest role.
 */
public class IRoleManagerProxy extends BinderInvocationStub {
    public static final String TAG = "IRoleManagerProxy";

    public IRoleManagerProxy() {
        super(BRServiceManager.get().getService(Context.ROLE_SERVICE));
    }

    @Override
    protected Object getWho() {
        IBinder service = BRServiceManager.get().getService(Context.ROLE_SERVICE);
        if (service == null) {
            return null;
        }
        try {
            Class<?> stubClass = Class.forName("android.app.role.IRoleManager$Stub");
            Method asInterface = stubClass.getMethod("asInterface", IBinder.class);
            return asInterface.invoke(null, service);
        } catch (Throwable t) {
            Slog.w(TAG, "Failed to get IRoleManager who: " + t.getMessage());
            return null;
        }
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        if (BRServiceManager.get().getService(Context.ROLE_SERVICE) != null) {
            replaceSystemService(Context.ROLE_SERVICE);
        }
    }

    @Override
    public boolean isBadEnv() {
        IBinder binder = BRServiceManager.get().getService(Context.ROLE_SERVICE);
        return binder != null && binder != this;
    }

    static Object roleHeldGuestSafe(Object who, Method method, Object[] args) throws Throwable {
        try {
            return method.invoke(who, args);
        } catch (Throwable thrown) {
            Throwable cause = thrown;
            if (cause instanceof InvocationTargetException && cause.getCause() != null) {
                cause = cause.getCause();
            }
            if (cause instanceof SecurityException) {
                Slog.w(TAG, "Guest RoleManager." + method.getName()
                        + " SecurityException, returning role not held: " + cause.getMessage());
                return Boolean.FALSE;
            }
            throw cause;
        }
    }

    @ProxyMethod("isRoleHeld")
    public static class IsRoleHeld extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return roleHeldGuestSafe(who, method, args);
        }
    }

    @ProxyMethod("isRoleHeldAsUser")
    public static class IsRoleHeldAsUser extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return roleHeldGuestSafe(who, method, args);
        }
    }
}
