package top.niunaijun.blackbox.fake.service;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Standalone source test. Fails when guest Brave can still abort on the
 * Bluetooth getProfileConnectionState, RoleManager isRoleHeld, or Chromium
 * TSYNC sandbox install.
 */
public final class GuestBraveIdentityCrashSourceTest {
    public static void main(String[] args) throws Exception {
        Path root = repoRoot();
        String bluetooth = read(root,
                "third_party/engine-blackbox/Bcore/src/main/java/top/niunaijun/blackbox/fake/service/IBluetoothManagerProxy.java");
        String role = read(root,
                "third_party/engine-blackbox/Bcore/src/main/java/top/niunaijun/blackbox/fake/service/IRoleManagerProxy.java");
        String hooks = read(root,
                "third_party/engine-blackbox/Bcore/src/main/java/top/niunaijun/blackbox/fake/hook/HookManager.java");
        String guard = read(root, "network-runtime/src/main/cpp/gateway_transport.cpp");

        bluetoothAdapterCallIsGuestSafe(bluetooth);
        registerAdapterReturnsWrappedBluetooth(bluetooth);
        roleHeldCallIsGuestSafe(role);
        bothProxiesAreRegistered(hooks);
        protectionStaysEnabled(bluetooth, role);
        guestListenerInstallUsesTsync(guard);
        System.out.println("PASS GuestBraveIdentityCrashSourceTest");
    }

    private static void bluetoothAdapterCallIsGuestSafe(String bluetooth) {
        check(bluetooth.contains("@ProxyMethod(\"getAdapter\")"),
                "IBluetooth adapter must still be wrapped from getAdapter");
        check(bluetooth.contains("getProfileConnectionState"),
                "IBluetooth.getProfileConnectionState must be guest-safe");
        check(bluetooth.contains("PROFILE_STATE_DISCONNECTED"),
                "Bluetooth identity failure must answer disconnected");
        check(bluetooth.contains("fixAttributionSourceInArgs"),
                "IBluetooth calls must rewrite AttributionSource to the host identity");
        check(bluetooth.contains("cause instanceof SecurityException"),
                "Bluetooth guest path must catch the logged SecurityException");
        check(bluetooth.contains("bluetooth_manager"),
                "Bluetooth manager proxy must bind bluetooth_manager");
        check(!bluetooth.contains("BLUETOOTH_CONNECT"),
                "guest Bluetooth wrap must not grant BLUETOOTH_CONNECT");
    }

    private static void registerAdapterReturnsWrappedBluetooth(String bluetooth) {
        check(bluetooth.contains("@ProxyMethod(\"registerAdapter\")"),
                "Samsung IBluetoothManager has no getAdapter; registerAdapter must be hooked");
        int register = bluetooth.indexOf("@ProxyMethod(\"registerAdapter\")");
        check(register >= 0, "registerAdapter hook is missing");
        String hook = bluetooth.substring(register, Math.min(bluetooth.length(), register + 900));
        check(hook.contains("wrapAdapterBinder"),
                "registerAdapter must return a wrapped IBluetooth binder");
        check(bluetooth.contains("Guest IBluetooth adapter wrap registerAdapter"),
                "registerAdapter wrap must log when it runs");
        check(bluetooth.contains("onBluetoothServiceUp"),
                "onBluetoothServiceUp must wrap the IBluetooth binder before asInterface");
        check(bluetooth.contains("GuestBluetoothBinder"),
                "wrapped IBluetooth must be exposed through a local binder asInterface can see");
        check(hook.contains("return wrapAdapterBinder(result)"),
                "registerAdapter must return wrapAdapterBinder, not the original IBluetooth binder");
        check(!hook.contains("return result"),
                "registerAdapter must not return the unwrapped IBluetooth binder");
        check(bluetooth.contains("binder instanceof GuestBluetoothBinder"),
                "wrapAdapterBinder must hand back the GuestBluetoothBinder asInterface sees");
        check(bluetooth.contains("return new GuestBluetoothBinder"),
                "wrapAdapterBinder must still wrap when the Java proxy binder is missing");
    }

    private static void roleHeldCallIsGuestSafe(String role) {
        check(role.contains("@ProxyMethod(\"isRoleHeld\")"),
                "RoleManager.isRoleHeld must be hooked");
        check(role.contains("@ProxyMethod(\"isRoleHeldAsUser\")"),
                "IRoleManager.isRoleHeldAsUser must be hooked");
        check(role.contains("ROLE_SERVICE"),
                "RoleManager proxy must bind the role system service");
        check(role.contains("Boolean.FALSE"),
                "Role identity failure must answer role not held");
        check(role.contains("cause instanceof SecurityException"),
                "RoleManager guest path must catch the logged SecurityException");
    }

    private static void bothProxiesAreRegistered(String hooks) {
        check(hooks.contains("addInjector(new IBluetoothManagerProxy())"),
                "Bluetooth manager proxy must stay registered");
        check(hooks.contains("addInjector(new IRoleManagerProxy())"),
                "RoleManager proxy must be registered");
    }

    private static void protectionStaysEnabled(String bluetooth, String role) {
        check(!bluetooth.contains("setTrusted") && !role.contains("setTrusted"),
                "guest identity hooks must not disable signature checks");
        check(!bluetooth.contains("failClosed") && !role.contains("fail-closed"),
                "guest identity hooks must not touch fail-closed policy");
        check(!role.contains("return Boolean.TRUE"),
                "RoleManager guest path must not grant a held role");
    }

    private static void guestListenerInstallUsesTsync(String guard) {
        check(guard.contains("SECCOMP_FILTER_FLAG_TSYNC"),
                "guest seccomp install must restore TSYNC so Chromium can install its sandbox");
        check(guard.contains("SECCOMP_FILTER_FLAG_TSYNC_ESRCH"),
                "guest TSYNC install must keep TSYNC_ESRCH from the previously working path");
        check(guard.contains("g_filter_tsync"),
                "guest guard must remember a successful TSYNC install");
        check(guard.contains("raw socket guard installed listeners=%d"),
                "raw socket guard must stay installed");
        check(guard.contains("required guest stays fail-closed")
                        || guard.contains("raw socket guard left an unfiltered thread"),
                "raw socket guard must stay fail-closed");
        int install = guard.indexOf("bool install_listener_here()");
        check(install >= 0, "install_listener_here is missing");
        int installEnd = guard.indexOf("\nvoid guard_signal", install);
        check(installEnd > install, "install_listener_here body end is missing");
        String body = guard.substring(install, installEnd);
        check(body.contains("SECCOMP_FILTER_FLAG_TSYNC"),
                "install_listener_here must not stay per-thread NEW_LISTENER only");
        check(body.contains("flags |= SECCOMP_FILTER_FLAG_TSYNC | SECCOMP_FILTER_FLAG_TSYNC_ESRCH"),
                "first guest listener install must restore flags=25 TSYNC");
        check(body.contains("const bool first = g_listener_count.load() == 0"),
                "TSYNC must apply on the first guest listener install");
        check(!isPerThreadNewListenerOnly(body),
                "guest listener install is still per-thread NEW_LISTENER only");
        check(guard.contains("if (g_filter_tsync.load())"),
                "successful TSYNC must skip per-thread NEW_LISTENER cover");
        check(!guard.contains("PR_SET_SECCOMP, SECCOMP_MODE_DISABLED"),
                "Chromium sandbox must stay enabled");
    }

    private static boolean isPerThreadNewListenerOnly(String body) {
        boolean newListener = body.contains("SECCOMP_FILTER_FLAG_NEW_LISTENER");
        boolean tsync = body.contains("SECCOMP_FILTER_FLAG_TSYNC");
        return newListener && !tsync;
    }

    private static Path repoRoot() {
        Path cursor = Paths.get("").toAbsolutePath();
        for (int i = 0; i < 8 && cursor != null; i++) {
            if (Files.isRegularFile(cursor.resolve(
                    "third_party/engine-blackbox/Bcore/src/main/java/top/niunaijun/blackbox/fake/hook/HookManager.java"))) {
                return cursor;
            }
            cursor = cursor.getParent();
        }
        throw new AssertionError("cannot find BlackTwin worktree root from " + Paths.get("").toAbsolutePath());
    }

    private static String read(Path root, String relative) throws Exception {
        Path path = root.resolve(relative);
        check(Files.isRegularFile(path), "missing source " + relative);
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
