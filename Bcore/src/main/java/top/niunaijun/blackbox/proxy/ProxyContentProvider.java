package top.niunaijun.blackbox.proxy;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.entity.AppConfig;
import top.niunaijun.blackbox.utils.compat.BundleCompat;


public class ProxyContentProvider extends ContentProvider {
    public static int sCurrentBpid = -1;

    private int getSubclassBpid() {
        String name = getClass().getSimpleName();
        if (name.startsWith("P")) {
            try {
                return Integer.parseInt(name.substring(1));
            } catch (Throwable ignored) {
            }
        }
        return -1;
    }

    @Override
    public void attachInfo(android.content.Context context, android.content.pm.ProviderInfo info) {
        super.attachInfo(context, info);
        int bpid = getSubclassBpid();
        if (bpid >= 0) {
            sCurrentBpid = bpid;
        }
    }

    @Override
    public boolean onCreate() {
        int bpid = getSubclassBpid();
        if (bpid >= 0) {
            sCurrentBpid = bpid;
        }
        return false;
    }

    @Nullable
    @Override
    public Bundle call(@NonNull String method, @Nullable String arg, @Nullable Bundle extras) {
        if ("_Black_|_process_identity_".equals(method)) {
            AppConfig config = BActivityThread.getAppConfig();
            String packageName = config != null ? config.packageName : BActivityThread.getAppPackageName();
            String processName = config != null ? config.processName : BActivityThread.getAppProcessName();
            int userId = config != null ? config.userId : BActivityThread.getUserId();
            int bpid = config != null ? config.bpid : sCurrentBpid;
            if (bpid < 0) {
                bpid = getSubclassBpid();
            }
            if (packageName == null || processName == null || bpid < 0) {
                return null;
            }
            Bundle bundle = new Bundle();
            bundle.putString("packageName", packageName);
            bundle.putString("processName", processName);
            bundle.putInt("userId", userId);
            bundle.putInt("bpid", bpid);
            return bundle;
        }
        if (method.equals("_Black_|_init_process_")) {
            assert extras != null;
            extras.setClassLoader(AppConfig.class.getClassLoader());
            AppConfig appConfig = extras.getParcelable(AppConfig.KEY);
            if (appConfig != null) {
                sCurrentBpid = appConfig.bpid;
            }
            BlackBoxCore.currentActivityThread().initProcess(appConfig);

            Bundle bundle = new Bundle();
            int myPid = android.os.Process.myPid();
            bundle.putInt("_Black_|_pid_", myPid);
            long ticks = top.niunaijun.blackbox.core.system.tls.TlsServiceSecurity.readStartTicks(myPid);
            if (ticks <= 0) {
                ticks = android.os.SystemClock.elapsedRealtime();
            }
            bundle.putLong("_Black_|_start_ticks_", ticks);
            BundleCompat.putBinder(bundle, "_Black_|_client_", BlackBoxCore.currentActivityThread());
            return bundle;
        }
        return super.call(method, arg, extras);
    }

    @Nullable
    @Override
    public Cursor query(@NonNull Uri uri, @Nullable String[] projection, @Nullable String selection, @Nullable String[] selectionArgs, @Nullable String sortOrder) {
        return null;
    }

    @Nullable
    @Override
    public String getType(@NonNull Uri uri) {
        return null;
    }

    @Nullable
    @Override
    public Uri insert(@NonNull Uri uri, @Nullable ContentValues values) {
        return null;
    }

    @Override
    public int delete(@NonNull Uri uri, @Nullable String selection, @Nullable String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(@NonNull Uri uri, @Nullable ContentValues values, @Nullable String selection, @Nullable String[] selectionArgs) {
        return 0;
    }

    public static class P0 extends ProxyContentProvider {

    }

    public static class P1 extends ProxyContentProvider {

    }

    public static class P2 extends ProxyContentProvider {

    }

    public static class P3 extends ProxyContentProvider {

    }

    public static class P4 extends ProxyContentProvider {

    }

    public static class P5 extends ProxyContentProvider {

    }

    public static class P6 extends ProxyContentProvider {

    }

    public static class P7 extends ProxyContentProvider {

    }

    public static class P8 extends ProxyContentProvider {

    }

    public static class P9 extends ProxyContentProvider {

    }

    public static class P10 extends ProxyContentProvider {

    }

    public static class P11 extends ProxyContentProvider {

    }

    public static class P12 extends ProxyContentProvider {

    }

    public static class P13 extends ProxyContentProvider {

    }

    public static class P14 extends ProxyContentProvider {

    }

    public static class P15 extends ProxyContentProvider {

    }

    public static class P16 extends ProxyContentProvider {

    }

    public static class P17 extends ProxyContentProvider {

    }

    public static class P18 extends ProxyContentProvider {

    }

    public static class P19 extends ProxyContentProvider {

    }

    public static class P20 extends ProxyContentProvider {

    }

    public static class P21 extends ProxyContentProvider {

    }

    public static class P22 extends ProxyContentProvider {

    }

    public static class P23 extends ProxyContentProvider {

    }

    public static class P24 extends ProxyContentProvider {

    }

    public static class P25 extends ProxyContentProvider {

    }

    public static class P26 extends ProxyContentProvider {

    }

    public static class P27 extends ProxyContentProvider {

    }

    public static class P28 extends ProxyContentProvider {

    }

    public static class P29 extends ProxyContentProvider {

    }

    public static class P30 extends ProxyContentProvider {

    }

    public static class P31 extends ProxyContentProvider {

    }

    public static class P32 extends ProxyContentProvider {

    }

    public static class P33 extends ProxyContentProvider {

    }

    public static class P34 extends ProxyContentProvider {

    }

    public static class P35 extends ProxyContentProvider {

    }

    public static class P36 extends ProxyContentProvider {

    }

    public static class P37 extends ProxyContentProvider {

    }

    public static class P38 extends ProxyContentProvider {

    }

    public static class P39 extends ProxyContentProvider {

    }

    public static class P40 extends ProxyContentProvider {

    }

    public static class P41 extends ProxyContentProvider {

    }

    public static class P42 extends ProxyContentProvider {

    }

    public static class P43 extends ProxyContentProvider {

    }

    public static class P44 extends ProxyContentProvider {

    }

    public static class P45 extends ProxyContentProvider {

    }

    public static class P46 extends ProxyContentProvider {

    }

    public static class P47 extends ProxyContentProvider {

    }

    public static class P48 extends ProxyContentProvider {

    }

    public static class P49 extends ProxyContentProvider {

    }
}
