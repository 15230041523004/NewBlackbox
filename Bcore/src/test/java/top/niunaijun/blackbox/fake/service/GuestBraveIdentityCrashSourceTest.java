package top.niunaijun.blackbox.fake.service;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Standalone source test. Fails when guest Brave can still abort on the
 * Bluetooth getProfileConnectionState or RoleManager isRoleHeld identity checks.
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

        bluetoothAdapterCallIsGuestSafe(bluetooth);
        roleHeldCallIsGuestSafe(role);
        bothProxiesAreRegistered(hooks);
        protectionStaysEnabled(bluetooth, role);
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
