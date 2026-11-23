package top.niunaijun.blackbox.core.system.pm;


public interface PackageMonitor {
    void onPackageUninstalled(String packageName, boolean isRemove, int userId);

    void onPackageInstalled(String packageName, int userId);

    default void onPackageCleared(String packageName, int userId) {}
}
