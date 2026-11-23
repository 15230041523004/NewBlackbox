package top.niunaijun.blackbox.core.system.tls;

/**
 * A virtualized guest keeps running in {@code host:pN} after the engine process
 * loses its in-memory process table. The stub may be attached again only when
 * its own initialized identity names that same slot. The host main process and a
 * stub that reports a different slot stay unauthorized.
 */
public final class StubGuestReattach {
    private StubGuestReattach() {}

    public static final class Identity {
        public final String packageName;
        public final String processName;
        public final int userId;
        public final int bpid;

        public Identity(String packageName, String processName, int userId, int bpid) {
            this.packageName = packageName;
            this.processName = processName;
            this.userId = userId;
            this.bpid = bpid;
        }
    }

    public static int stubBpid(String processName, String hostPackage) {
        if (processName == null || hostPackage == null || hostPackage.isEmpty()) {
            return -1;
        }
        String prefix = hostPackage + ":p";
        if (!processName.startsWith(prefix)) {
            return -1;
        }
        try {
            return Integer.parseInt(processName.substring(prefix.length()));
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }

    public static Identity accept(String processName, String hostPackage, Identity reported,
                                  int callerPid, int serverPid) {
        if (callerPid <= 0 || callerPid == serverPid || reported == null) {
            return null;
        }
        int bpid = stubBpid(processName, hostPackage);
        if (bpid < 0 || reported.bpid != bpid || reported.userId < 0) {
            return null;
        }
        if (reported.packageName == null || reported.packageName.isEmpty()
                || reported.packageName.equals(hostPackage)) {
            return null;
        }
        if (reported.processName == null || reported.processName.isEmpty()) {
            return null;
        }
        return reported;
    }
}
