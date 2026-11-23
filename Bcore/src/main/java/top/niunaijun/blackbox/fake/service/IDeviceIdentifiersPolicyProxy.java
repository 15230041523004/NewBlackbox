package top.niunaijun.blackbox.fake.service;


import java.lang.reflect.Method;

import black.android.os.BRIDeviceIdentifiersPolicyServiceStub;
import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.utils.GuestFingerprint;


public class IDeviceIdentifiersPolicyProxy extends BinderInvocationStub {

    public IDeviceIdentifiersPolicyProxy() {
        super(BRServiceManager.get().getService("device_identifiers"));
    }

    @Override
    protected Object getWho() {
        return BRIDeviceIdentifiersPolicyServiceStub.get().asInterface(BRServiceManager.get().getService("device_identifiers"));
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService("device_identifiers");
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    @ProxyMethod("getSerialForPackage")
    public static class x extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            GuestFingerprint fp = GuestFingerprint.get();
            if (fp != null && fp.active && fp.serial != null && fp.serial.length() > 0) return fp.serial;
            int userId = top.niunaijun.blackbox.app.BActivityThread.getUserId();
            String pkg = top.niunaijun.blackbox.app.BActivityThread.getAppPackageName();
            if (pkg == null) pkg = "guest";
            long hash = 0xcbf29ce484222325L;
            String seed = "btwin_serial_" + userId + "_" + pkg;
            for (byte b : seed.getBytes()) {
                hash ^= (b & 0xff);
                hash *= 0x100000001b3L;
            }
            return String.format("%012X", Math.abs(hash) % 0xFFFFFFFFFFFFL);
        }
    }
}
