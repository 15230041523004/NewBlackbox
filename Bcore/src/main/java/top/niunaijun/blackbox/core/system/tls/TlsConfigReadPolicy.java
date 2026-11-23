package top.niunaijun.blackbox.core.system.tls;

import top.niunaijun.blackbox.core.system.BProcessManagerService;

/**
 * Decides whether a Binder caller may read one TLS publication.
 * Host MAIN may read any scope. A registered guest may read only its own profile and package.
 */
public final class TlsConfigReadPolicy {
    private TlsConfigReadPolicy() {}

    public static void authorize(BProcessManagerService.NetworkCaller guest,
                                 int scopeProfileId,
                                 String scopePackage,
                                 boolean mainCaller) {
        if (guest == null) {
            if (!mainCaller) {
                throw new SecurityException("TLS control caller is not MAIN");
            }
            return;
        }
        if (scopePackage == null || guest.packageName == null
                || guest.userId != scopeProfileId
                || !guest.packageName.equals(scopePackage)) {
            throw new SecurityException("Guest requested another TLS scope (guestPkg=" + guest.packageName
                    + ", guestUser=" + guest.userId
                    + ", requestedPkg=" + scopePackage
                    + ", requestedUser=" + scopeProfileId + ")");
        }
    }
}
