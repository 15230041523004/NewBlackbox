package top.niunaijun.blackbox.core.system;

import android.app.ActivityManager;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Process;
import android.os.RemoteException;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.core.IBActivityThread;
import top.niunaijun.blackbox.core.env.BEnvironment;
import top.niunaijun.blackbox.core.system.notification.BNotificationManagerService;
import top.niunaijun.blackbox.core.system.pm.BPackageManagerService;
import top.niunaijun.blackbox.core.system.user.BUserHandle;
import top.niunaijun.blackbox.entity.AppConfig;
import top.niunaijun.blackbox.proxy.ProxyManifest;
import top.niunaijun.blackbox.utils.FileUtils;
import top.niunaijun.blackbox.utils.provider.ProviderCall;
import top.niunaijun.blackbox.utils.Slog;
import top.niunaijun.blackbox.utils.compat.ApplicationThreadCompat;
import top.niunaijun.blackbox.utils.compat.BundleCompat;


public class BProcessManagerService implements ISystemService {
    public static final String TAG = "BProcessManager";

    public static BProcessManagerService sBProcessManagerService = new BProcessManagerService();
    private final Map<Integer, Map<String, ProcessRecord>> mProcessMap = new HashMap<>();
    private final List<ProcessRecord> mPidsSelfLocked = new ArrayList<>();
    private final Map<Integer, Integer> mDyingStubPids = new HashMap<>();
    private final Object mProcessLock = new Object();

    public static BProcessManagerService get() {
        return sBProcessManagerService;
    }

    public ProcessRecord startProcessLocked(String packageName, String processName, int userId, int bpid, int callingPid) {
        ApplicationInfo info = BPackageManagerService.get().getApplicationInfo(packageName, 0, userId);
        if (info == null)
            return null;
        ProcessRecord app;
        int buid = BUserHandle.getUid(userId, BPackageManagerService.get().getAppId(packageName));
        synchronized (mProcessLock) {
            Map<String, ProcessRecord> bProcess = mProcessMap.get(buid);

            if (bProcess == null) {
                bProcess = new HashMap<>();
            }
            if (bpid == -1) {
                app = bProcess.get(processName);
                if (app != null) {
                    if (app.initLock != null) {
                        app.initLock.block();
                    }
                    if (app.bActivityThread != null) {
                        return app;
                    }
                }
                bpid = getUsingBPidL();
                Slog.d(TAG, "init bUid = " + buid + ", bPid = " + bpid);
            }
            if (bpid == -1) {
                throw new RuntimeException("No processes available");
            }
            app = startStubProcessLocked(info, processName, userId, buid, bpid, callingPid, bProcess);
            if (app == null) {
                waitForDyingStubSlotsL();
                int retryBpid = getUsingBPidL();
                if (retryBpid >= 0 && retryBpid != bpid) {
                    Slog.d(TAG, "retry init bUid = " + buid + ", bPid = " + retryBpid);
                    bProcess = mProcessMap.get(buid);
                    if (bProcess == null) {
                        bProcess = new HashMap<>();
                    }
                    app = startStubProcessLocked(info, processName, userId, buid, retryBpid, callingPid, bProcess);
                } else if (retryBpid >= 0) {
                    app = startStubProcessLocked(info, processName, userId, buid, retryBpid, callingPid, bProcess);
                }
            }
        }
        return app;
    }

    private ProcessRecord startStubProcessLocked(ApplicationInfo info, String processName, int userId,
                                                 int buid, int bpid, int callingPid,
                                                 Map<String, ProcessRecord> bProcess) {
        ProcessRecord app = new ProcessRecord(info, processName);
        app.uid = Process.myUid();
        app.bpid = bpid;
        app.buid = BPackageManagerService.get().getAppId(info.packageName);
        app.callingBUid = getBUidByPidOrPackageName(callingPid, info.packageName);
        app.userId = userId;

        bProcess.put(processName, app);
        mPidsSelfLocked.add(app);

        synchronized (mProcessMap) {
            mProcessMap.put(buid, bProcess);
        }
        if (!initAppProcessL(app)) {
            bProcess.remove(processName);
            mPidsSelfLocked.remove(app);
            markDyingStubSlotL(app.bpid, app.pid);
            return null;
        }
        if (app.pid <= 0) {
            if (callingPid > 0 && callingPid != Process.myPid()) {
                app.pid = callingPid;
            } else {
                app.pid = getPid(BlackBoxCore.getContext(), ProxyManifest.getProcessName(app.bpid));
            }
        }
        mDyingStubPids.remove(app.bpid);
        return app;
    }

    private int getUsingBPidL() {
        ActivityManager manager = (ActivityManager) BlackBoxCore.getContext().getSystemService(Context.ACTIVITY_SERVICE);
        List<ActivityManager.RunningAppProcessInfo> runningAppProcesses = manager.getRunningAppProcesses();
        Set<Integer> usingPs = new HashSet<>();
        // Guests can rename their Linux process (for example Yandex Passport).
        // Keep slots reserved from our records even when Android no longer reports :pN.
        for (ProcessRecord record : mPidsSelfLocked) {
            usingPs.add(record.bpid);
        }
        if (runningAppProcesses != null) {
            for (ActivityManager.RunningAppProcessInfo runningAppProcess : runningAppProcesses) {
                int i = parseBPid(runningAppProcess.processName);
                usingPs.add(i);
            }
        }
        reapDyingStubSlotsL();
        usingPs.addAll(mDyingStubPids.keySet());
        for (int i = 0; i < ProxyManifest.FREE_COUNT; i++) {
            boolean dyingPidAlive = dyingStubPidAliveL(i);
            if (!top.niunaijun.blackbox.core.system.am.GuestRelaunchPolicy.stubSlotFree(
                    usingPs.contains(i), false, mDyingStubPids.containsKey(i), dyingPidAlive)) {
                continue;
            }
            return i;
        }
        return -1;
    }

    private void markDyingStubSlotL(int bpid, int pid) {
        if (bpid < 0) {
            return;
        }
        mDyingStubPids.put(bpid, pid);
    }

    private boolean dyingStubPidAliveL(int bpid) {
        Integer pid = mDyingStubPids.get(bpid);
        if (pid != null && pid > 0 && new File("/proc/" + pid).exists()) {
            return true;
        }
        try {
            int live = getPid(BlackBoxCore.getContext(), ProxyManifest.getProcessName(bpid));
            return live > 0 && new File("/proc/" + live).exists();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private void reapDyingStubSlotsL() {
        List<Integer> gone = new ArrayList<>();
        for (Map.Entry<Integer, Integer> entry : mDyingStubPids.entrySet()) {
            if (!dyingStubPidAliveL(entry.getKey())) {
                gone.add(entry.getKey());
            }
        }
        for (Integer bpid : gone) {
            mDyingStubPids.remove(bpid);
        }
    }

    private void waitForDyingStubSlotsL() {
        long deadline = System.currentTimeMillis() + 1500;
        while (System.currentTimeMillis() < deadline) {
            reapDyingStubSlotsL();
            if (mDyingStubPids.isEmpty()) {
                return;
            }
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
        reapDyingStubSlotsL();
    }

    public void restartAppProcess(String packageName, String processName, int userId) {
        synchronized (mProcessLock) {
            int callingUid = Binder.getCallingUid();
            int callingPid = Binder.getCallingPid();
            ProcessRecord app = findProcessByPid(callingPid);;
            if (app == null) {
                String stubProcessName = getProcessName(BlackBoxCore.getContext(), callingPid);
                int bpid = parseBPid(stubProcessName);
                startProcessLocked(packageName, processName, userId, bpid, callingPid);
            }
        }
    }

    private int parseBPid(String stubProcessName) {
        return top.niunaijun.blackbox.core.system.tls.StubGuestReattach.stubBpid(
                stubProcessName, BlackBoxCore.getHostPkg());
    }

    private boolean initAppProcessL(ProcessRecord record) {
        Log.d(TAG, "initProcess: " + record.processName);
        AppConfig appConfig = record.getClientConfig();
        Bundle bundle = new Bundle();
        bundle.putParcelable(AppConfig.KEY, appConfig);
        Bundle init = null;
        IBinder appThread = null;
        for (int attempt = 0; attempt < 8; attempt++) {
            init = ProviderCall.callSafely(record.getProviderAuthority(), "_Black_|_init_process_", null, bundle);
            appThread = BundleCompat.getBinder(init, "_Black_|_client_");
            boolean binderAlive = appThread != null && appThread.isBinderAlive();
            if (top.niunaijun.blackbox.core.system.am.GuestRelaunchPolicy.initClientReady(
                    init != null, appThread != null, binderAlive)) {
                break;
            }
            try {
                Thread.sleep(50L * (attempt + 1));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        if (!top.niunaijun.blackbox.core.system.am.GuestRelaunchPolicy.initClientReady(
                init != null, appThread != null, appThread != null && appThread.isBinderAlive())) {
            return false;
        }
        if (init != null) {
            int pid = init.getInt("_Black_|_pid_", -1);
            if (pid > 0) {
                record.pid = pid;
            }
            long ticks = init.getLong("_Black_|_start_ticks_", -1);
            if (ticks > 0) {
                record.startTicks = ticks;
            }
        }
        attachClientL(record, appThread);

        createProc(record);
        return true;
    }

    private void attachClientL(final ProcessRecord app, final IBinder appThread) {
        IBActivityThread activityThread = IBActivityThread.Stub.asInterface(appThread);
        if (activityThread == null) {
            app.kill();
            return;
        }
        try {
            appThread.linkToDeath(new IBinder.DeathRecipient() {
                @Override
                public void binderDied() {
                    Log.d(TAG, "App Died: " + app.processName);
                    appThread.unlinkToDeath(this, 0);
                    onProcessDie(app);
                }
            }, 0);
        } catch (RemoteException e) {
            e.printStackTrace();
        }
        app.bActivityThread = activityThread;
        try {
            app.appThread = ApplicationThreadCompat.asInterface(activityThread.getActivityThread());
        } catch (RemoteException e) {
            e.printStackTrace();
        }
        app.initLock.open();
    }

    public void onProcessDie(ProcessRecord record) {
        synchronized (mProcessLock) {
            top.niunaijun.blackbox.core.system.tls.BTlsRouteRegistryService.get().onGuestProcessDied(record.pid);
            record.kill();
            Map<String, ProcessRecord> process = mProcessMap.get(record.buid);
            if (process != null) {
                process.remove(record.processName);
                if (process.isEmpty()) {
                    mProcessMap.remove(record.buid);
                }
            }
            mPidsSelfLocked.remove(record);
            mDyingStubPids.remove(record.bpid);

            removeProc(record);
            BNotificationManagerService.get().deletePackageNotification(record.getPackageName(), record.userId);
        }
    }

    public ProcessRecord findProcessRecord(String packageName, String processName, int userId) {
        synchronized (mProcessMap) {
            int appId = BPackageManagerService.get().getAppId(packageName);
            int buid = BUserHandle.getUid(userId, appId);
            Map<String, ProcessRecord> processRecordMap = mProcessMap.get(buid);
            if (processRecordMap == null)
                return null;
            return processRecordMap.get(processName);
        }
    }

    public void killAllByPackageName(String packageName) {
        synchronized (mProcessLock) {
            synchronized (mPidsSelfLocked) {
                List<ProcessRecord> tmp = new ArrayList<>(mPidsSelfLocked);
                int appId = BPackageManagerService.get().getAppId(packageName);
                for (ProcessRecord processRecord : mPidsSelfLocked) {
                    int appId1 = BUserHandle.getAppId(processRecord.buid);
                    if (appId == appId1) {
                        mProcessMap.remove(processRecord.buid);
                        tmp.remove(processRecord);
                        processRecord.kill();
                    }
                }
                mPidsSelfLocked.clear();
                mPidsSelfLocked.addAll(tmp);
            }
        }
    }

    public void killPackageAsUser(String packageName, int userId) {
        synchronized (mProcessLock) {
            int buid = BUserHandle.getUid(userId, BPackageManagerService.get().getAppId(packageName));
            Map<String, ProcessRecord> process = mProcessMap.get(buid);
            if (process != null) {
                for (ProcessRecord value : process.values()) {
                    markDyingStubSlotL(value.bpid, value.pid);
                    value.kill();
                    mPidsSelfLocked.remove(value);
                }
                mProcessMap.remove(buid);
            }
            for (ProcessRecord record : new ArrayList<>(mPidsSelfLocked)) {
                if (record.userId == userId && packageName.equals(record.getPackageName())) {
                    markDyingStubSlotL(record.bpid, record.pid);
                    record.kill();
                    mPidsSelfLocked.remove(record);
                }
            }
        }
    }

    public List<ProcessRecord> getPackageProcessAsUser(String packageName, int userId) {
        synchronized (mProcessMap) {
            int buid = BUserHandle.getUid(userId, BPackageManagerService.get().getAppId(packageName));
            Map<String, ProcessRecord> process = mProcessMap.get(buid);
            if (process == null)
                return new ArrayList<>();
            return new ArrayList<>(process.values());
        }
    }

    public int getBUidByPidOrPackageName(int pid, String packageName) {
        ProcessRecord callingProcess = findProcessByPid(pid);
        if (callingProcess == null) {
            return BPackageManagerService.get().getAppId(packageName);
        }
        return BUserHandle.getAppId(callingProcess.buid);
    }

    public int getUserIdByCallingPid(int callingPid) {
        ProcessRecord callingProcess = findProcessByPid(callingPid);
        if (callingProcess == null) {
            return 0;
        }
        return callingProcess.userId;
    }

    public ProcessRecord findProcessByPid(int pid) {
        synchronized (mPidsSelfLocked) {
            for (ProcessRecord processRecord : mPidsSelfLocked) {
                if (processRecord.pid == pid)
                    return processRecord;
            }
            String procName = top.niunaijun.blackbox.core.system.tls.TlsServiceSecurity.readProcessName(pid);
            if (procName != null && !procName.isEmpty()) {
                int stubBpid = parseBPid(procName);
                if (stubBpid >= 0) {
                    for (ProcessRecord record : mPidsSelfLocked) {
                        if (record.bpid == stubBpid) {
                            record.pid = pid;
                            return record;
                        }
                    }
                }
                for (ProcessRecord record : mPidsSelfLocked) {
                    if (procName.equals(record.processName) ||
                        procName.equals(record.getPackageName()) ||
                        procName.startsWith(record.getPackageName() + ":")) {
                        record.pid = pid;
                        return record;
                    }
                }
            }
            return null;
        }
    }

    private static String getProcessName(Context context, int pid) {
        String processName = null;
        ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        for (ActivityManager.RunningAppProcessInfo info : am.getRunningAppProcesses()) {
            if (info.pid == pid) {
                processName = info.processName;
                break;
            }
        }
        if (processName == null) {
            throw new RuntimeException("processName = null");
        }
        return processName;
    }

    public static int getPid(Context context, String processName) {
        try {
            ActivityManager manager = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            List<ActivityManager.RunningAppProcessInfo> runningAppProcesses = manager.getRunningAppProcesses();
            for (ActivityManager.RunningAppProcessInfo runningAppProcess : runningAppProcesses) {
                if (runningAppProcess.processName.equals(processName)) {
                    return runningAppProcess.pid;
                }
            }
        } catch (Throwable e) {
            e.printStackTrace();
        }
        return -1;
    }

    private static void createProc(ProcessRecord record) {
        File cmdline = new File(BEnvironment.getProcDir(record.bpid), "cmdline");
        try {
            FileUtils.writeToFile(record.processName.getBytes(), cmdline);
        } catch (IOException ignored) {
        }
    }

    public static class NetworkCaller {
        public final int userId;
        public final String packageName;
        public final String processName;
        public final int pid;
        public final int bpid;

        public NetworkCaller(int userId, String packageName, String processName, int pid, int bpid) {
            this.userId = userId;
            this.packageName = packageName;
            this.processName = processName;
            this.pid = pid;
            this.bpid = bpid;
        }
    }

    public NetworkCaller resolveNetworkCaller(int pid) {
        NetworkCaller known = lookupNetworkCaller(pid);
        if (known != null) {
            return known;
        }
        return reattachStubGuest(pid);
    }

    private NetworkCaller lookupNetworkCaller(int pid) {
        synchronized (mPidsSelfLocked) {
            for (ProcessRecord record : mPidsSelfLocked) {
                if (record.pid == pid) {
                    return callerOf(record);
                }
            }
            String procName = top.niunaijun.blackbox.core.system.tls.TlsServiceSecurity.readProcessName(pid);
            if (procName != null && !procName.isEmpty()) {
                int stubBpid = parseBPid(procName);
                if (stubBpid >= 0) {
                    for (ProcessRecord record : mPidsSelfLocked) {
                        if (record.bpid == stubBpid) {
                            record.pid = pid;
                            return callerOf(record);
                        }
                    }
                }
                for (ProcessRecord record : mPidsSelfLocked) {
                    if (procName.equals(record.processName) ||
                        procName.equals(record.getPackageName()) ||
                        procName.startsWith(record.getPackageName() + ":")) {
                        record.pid = pid;
                        return callerOf(record);
                    }
                }
            }
        }
        return null;
    }

    /**
     * The engine process can restart and drop {@link #mPidsSelfLocked} while the
     * guest stub is still initialized. Ask that stub who it is and record the
     * answer. A stub that was never initialized, or that names another slot,
     * is left unresolved so {@code enforceMainCaller} still rejects it.
     */
    private NetworkCaller reattachStubGuest(int pid) {
        if (pid <= 0 || pid == Process.myPid()) {
            return null;
        }
        String procName = top.niunaijun.blackbox.core.system.tls.TlsServiceSecurity.readProcessName(pid);
        String hostPackage = BlackBoxCore.getHostPkg();
        int bpid = top.niunaijun.blackbox.core.system.tls.StubGuestReattach.stubBpid(procName, hostPackage);
        if (bpid < 0) {
            String sysProc = top.niunaijun.blackbox.core.system.tls.TlsServiceSecurity.getSystemProcessName(pid);
            bpid = top.niunaijun.blackbox.core.system.tls.StubGuestReattach.stubBpid(sysProc, hostPackage);
            if (bpid >= 0) {
                procName = sysProc;
            }
        }
        if (bpid < 0) {
            return null;
        }
        Bundle identity = ProviderCall.callSafely(
                ProxyManifest.getProxyAuthorities(bpid),
                "_Black_|_process_identity_",
                null,
                new Bundle());
        if (identity == null) {
            return null;
        }
        top.niunaijun.blackbox.core.system.tls.StubGuestReattach.Identity reported =
                new top.niunaijun.blackbox.core.system.tls.StubGuestReattach.Identity(
                        identity.getString("packageName"),
                        identity.getString("processName"),
                        identity.getInt("userId", -1),
                        identity.getInt("bpid", -1));
        if (top.niunaijun.blackbox.core.system.tls.StubGuestReattach.accept(
                procName, hostPackage, reported, pid, Process.myPid()) == null) {
            return null;
        }
        ApplicationInfo info = BPackageManagerService.get().getApplicationInfo(
                reported.packageName, 0, reported.userId);
        if (info == null) {
            return null;
        }
        synchronized (mProcessLock) {
            synchronized (mPidsSelfLocked) {
                for (ProcessRecord record : mPidsSelfLocked) {
                    if (record.pid == pid) {
                        return callerOf(record);
                    }
                }
                for (ProcessRecord record : new ArrayList<>(mPidsSelfLocked)) {
                    if (record.bpid != bpid || record.pid == pid) {
                        continue;
                    }
                    String owner = top.niunaijun.blackbox.core.system.tls.TlsServiceSecurity.readProcessName(record.pid);
                    if (owner != null && !owner.isEmpty()) {
                        return null;
                    }
                    mPidsSelfLocked.remove(record);
                    Map<String, ProcessRecord> owners = mProcessMap.get(record.buid);
                    if (owners != null && owners.get(record.processName) == record) {
                        owners.remove(record.processName);
                        if (owners.isEmpty()) {
                            mProcessMap.remove(record.buid);
                        }
                    }
                }
                int appId = BPackageManagerService.get().getAppId(reported.packageName);
                int buid = BUserHandle.getUid(reported.userId, appId);
                Map<String, ProcessRecord> processes = mProcessMap.get(buid);
                if (processes == null) {
                    processes = new HashMap<>();
                    mProcessMap.put(buid, processes);
                }
                ProcessRecord previous = processes.get(reported.processName);
                if (previous != null && previous.pid != pid) {
                    if (previous.bpid == bpid) {
                        mPidsSelfLocked.remove(previous);
                    } else {
                        String owner = top.niunaijun.blackbox.core.system.tls.TlsServiceSecurity.readProcessName(previous.pid);
                        if (owner == null || owner.isEmpty()) {
                            mPidsSelfLocked.remove(previous);
                        }
                    }
                }
                ProcessRecord app = new ProcessRecord(info, reported.processName);
                app.uid = Process.myUid();
                app.bpid = bpid;
                app.buid = appId;
                app.callingBUid = appId;
                app.userId = reported.userId;
                app.pid = pid;
                long ticks = top.niunaijun.blackbox.core.system.tls.TlsServiceSecurity.readStartTicks(pid);
                if (ticks > 0) {
                    app.startTicks = ticks;
                }
                processes.put(reported.processName, app);
                mPidsSelfLocked.add(app);
                Slog.d(TAG, "reattached stub guest pid=" + pid + " bpid=" + bpid
                        + " package=" + reported.packageName);
                return callerOf(app);
            }
        }
    }

    private static NetworkCaller callerOf(ProcessRecord record) {
        return new NetworkCaller(
                record.userId,
                record.getPackageName(),
                record.processName,
                record.pid,
                record.bpid
        );
    }

    private static void removeProc(ProcessRecord record) {
        FileUtils.deleteDir(BEnvironment.getProcDir(record.bpid));
    }

    @Override
    public void systemReady() {
        FileUtils.deleteDir(BEnvironment.getProcDir());
    }
}
