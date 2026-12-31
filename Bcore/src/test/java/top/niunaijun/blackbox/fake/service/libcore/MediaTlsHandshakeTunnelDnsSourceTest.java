package top.niunaijun.blackbox.fake.service.libcore;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Standalone source test. Fails when the TLS media handshake can re-resolve
 * stage8media.test outside the tunnel DNS path.
 */
public final class MediaTlsHandshakeTunnelDnsSourceTest {
    public static void main(String[] args) throws Exception {
        Path root = repoRoot();
        String osStub = read(root, "third_party/engine-blackbox/Bcore/src/main/java/top/niunaijun/blackbox/fake/service/libcore/OsStub.java");
        String networkView = read(root, "third_party/engine-blackbox/Bcore/src/main/java/top/niunaijun/blackbox/fake/service/GuestNetworkView.java");
        String resolver = read(root, "third_party/engine-blackbox/Bcore/src/main/java/top/niunaijun/blackbox/fake/service/IDnsResolverProxy.java");
        String agent = read(root, "network-runtime/src/main/kotlin/com/blacktwin/network/runtime/GuestNetworkAgent.kt");
        String failClosed = read(root, "network-runtime/src/main/kotlin/com/blacktwin/network/runtime/GuestUnhookedFailClosed.kt");
        String bootstrap = read(root, "network-runtime/src/main/kotlin/com/blacktwin/network/runtime/NetHookBootstrap.kt");
        String nativeRuntime = read(root, "network-runtime/src/main/cpp/network_runtime.cpp");
        String fixture = read(root, "stage6-guest-fixture/src/main/kotlin/com/blacktwin/stage6fixture/Stage6GuestActivity.kt");

        handshakeStillResolvesMediaHostname(fixture);
        osStubResolvesTunnelDnsBeforeRefuse(osStub);
        networkViewUsesAgentTunnelResolve(networkView);
        agentResolvesThroughNativeTunnelEvenWhenUnhookedLookupsMustBeRefused(agent);
        failClosedTriesTunnelDnsAndStillRefusesUnhooked(failClosed);
        resolverDoesNotOpenPublicDns(resolver);
        nativeTunnelResolveJniExists(bootstrap, nativeRuntime);
        System.out.println("PASS MediaTlsHandshakeTunnelDnsSourceTest");
    }

    private static void handshakeStillResolvesMediaHostname(String fixture) {
        check(fixture.contains("createSocket(raw, host, port, true)"),
                "H2 media handshake still names the TLS peer host");
        check(fixture.contains("readHttp2(\"stage8media.test\""),
                "inspector-off H2 still uses hostname stage8media.test");
        check(fixture.contains("readHttps(\"stage8media.test\""),
                "inspector-on HTTPS still uses hostname stage8media.test");
        check(fixture.contains("tls.startHandshake()"),
                "TLS media path still starts a handshake that re-resolves the hostname");
    }

    private static void osStubResolvesTunnelDnsBeforeRefuse(String osStub) {
        int tunnel = osStub.indexOf("resolveTunnelOs(method, args)");
        int refuseDns = osStub.indexOf("mustRefuseUnhookedLookups()");
        int superInvoke = osStub.indexOf("super.invoke(proxy, method, args)");
        check(tunnel >= 0, "OsStub must resolve tunnel DNS during android_getaddrinfo");
        check(refuseDns >= 0, "OsStub still fail-closes unhooked lookups");
        check(tunnel < refuseDns,
                "handshake DNS must use tunnel resolve before unhooked refuse EAGAIN");
        check(tunnel < superInvoke,
                "handshake DNS must not fall through to unhooked Os lookup first");
        check(osStub.contains("isTunnelRequired()") && osStub.contains("android_getaddrinfo"),
                "OsStub intercepts android_getaddrinfo on a required guest");
        int dnsBlock = osStub.indexOf("isDnsMethod(method.getName())");
        check(dnsBlock >= 0 && dnsBlock < refuseDns,
                "required-guest DNS is handled before the unhooked refuse gate");
    }

    private static void networkViewUsesAgentTunnelResolve(String networkView) {
        check(networkView.contains("resolveTunnel"),
                "GuestNetworkView.resolveTunnelOs must call GuestNetworkAgent.resolveTunnel");
        check(networkView.contains("bt_gateway_resolve") || networkView.contains("resolveTunnel"),
                "tunnel Os resolve stays on the guest tunnel path");
        check(!networkView.contains("8.8.8.8"),
                "GuestNetworkView must not publish public DNS as a handshake fallback");
    }

    private static void agentResolvesThroughNativeTunnelEvenWhenUnhookedLookupsMustBeRefused(String agent) {
        int resolve = agent.indexOf("fun resolveTunnel");
        check(resolve >= 0, "GuestNetworkAgent.resolveTunnel is required for handshake DNS");
        String body = agent.substring(resolve, Math.min(agent.length(), resolve + 400));
        check(body.contains("NetHookBootstrap.resolveTunnel"),
                "handshake DNS must call native tunnel resolve");
        check(!body.contains("mustRefuseUnhookedLookups()) return emptyArray()"),
                "mustRefuse must not skip tunnel DNS and force handshake EAGAIN");
        check(!body.contains("return emptyArray()"),
                "resolveTunnel must not answer a required hostname with an empty fail that becomes EAGAIN before native resolve");
    }

    private static void failClosedTriesTunnelDnsAndStillRefusesUnhooked(String failClosed) {
        int invoke = failClosed.indexOf("override fun invoke");
        check(invoke >= 0, "GuestUnhookedFailClosed Os handler is present");
        String handler = failClosed.substring(invoke);
        int tunnel = handler.indexOf("resolveTunnelDns");
        int refuse = handler.indexOf("mustRefuseUnhookedLookups");
        int base = handler.indexOf("method.invoke(base");
        check(tunnel >= 0, "fail-closed Os proxy must try tunnel DNS for handshake lookups");
        check(tunnel < refuse, "fail-closed DNS must try tunnel resolve before refuse");
        check(tunnel < base, "fail-closed DNS must not call the unhooked base resolver first");
        check(failClosed.contains("OsConstants.EAGAIN"),
                "fail-closed DNS still refuses with EAGAIN when tunnel resolve cannot answer");
        check(failClosed.contains("OsConstants.EACCES"),
                "fail-closed connect refuse is unchanged");
        check(!failClosed.contains("8.8.8.8"),
                "fail-closed path must not open public DNS");
    }

    private static void resolverDoesNotOpenPublicDns(String resolver) {
        check(!resolver.contains("8.8.8.8") && !resolver.contains("8.8.4.4"),
                "IDnsResolver must not fall back to public DNS");
        check(resolver.contains("resolveTunnelLookup") || resolver.contains("resolveTunnelHost"),
                "IDnsResolver handshake lookups must try tunnel DNS");
        int tunnel = resolver.indexOf("resolveTunnelLookup");
        int refuse = resolver.indexOf("refuseResolverLookup(method)");
        check(tunnel >= 0 && refuse >= 0 && tunnel < refuse,
                "IDnsResolver must try tunnel DNS before fail-closed empty");
    }

    private static void nativeTunnelResolveJniExists(String bootstrap, String nativeRuntime) {
        check(bootstrap.contains("nativeResolveTunnel"),
                "NetHookBootstrap must expose native tunnel resolve");
        check(nativeRuntime.contains("Java_com_blacktwin_network_runtime_NetHookBootstrap_nativeResolveTunnel"),
                "nativeResolveTunnel JNI must call bt_gateway_resolve");
        check(nativeRuntime.contains("bt_gateway_resolve"),
                "handshake tunnel DNS must use bt_gateway_resolve");
    }

    private static Path repoRoot() {
        Path cursor = Paths.get("").toAbsolutePath();
        for (int i = 0; i < 8 && cursor != null; i++) {
            if (Files.isRegularFile(cursor.resolve("network-runtime/src/main/kotlin/com/blacktwin/network/runtime/GuestNetworkAgent.kt"))
                    && Files.isRegularFile(cursor.resolve("stage6-guest-fixture/src/main/kotlin/com/blacktwin/stage6fixture/Stage6GuestActivity.kt"))) {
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
