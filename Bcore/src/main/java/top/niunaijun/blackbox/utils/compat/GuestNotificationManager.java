package top.niunaijun.blackbox.utils.compat;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.drawable.Icon;
import android.os.Build;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Manages an ongoing status notification displaying the guest app's genuine icon
 * badged with the BlackTwin watermark indicator dot.
 *
 * Provides a guaranteed, universal visual indicator for any application on systems
 * (such as Samsung One UI) whose Recents launcher strictly ignores dynamic TaskDescription bitmaps.
 */
public final class GuestNotificationManager {
    private static final String TAG = "GuestNotification";
    public static final String CHANNEL_ID = "blacktwin_guest_status";
    private static final int BASE_NOTIFICATION_ID = 50000;

    private static final Set<Activity> sActiveActivities = Collections.synchronizedSet(
            Collections.newSetFromMap(new WeakHashMap<Activity, Boolean>()));

    private GuestNotificationManager() {
    }

    public static void onActivityCreate(Activity activity) {
        if (activity == null || !TaskDescriptionCompat.isGuest()) {
            return;
        }
        sActiveActivities.add(activity);
        updateNotification(activity);
    }

    public static void onActivityResume(Activity activity) {
        if (activity == null || !TaskDescriptionCompat.isGuest()) {
            return;
        }
        sActiveActivities.add(activity);
        updateNotification(activity);
    }

    public static void onActivityDestroy(Activity activity) {
        if (activity == null) {
            return;
        }
        sActiveActivities.remove(activity);
        if (sActiveActivities.isEmpty()) {
            cancelNotification();
        }
    }

    public static void updateNotification(Activity activity) {
        try {
            Context context = BlackBoxCore.getContext();
            if (context == null) {
                return;
            }
            NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) {
                return;
            }

            int userId = BlackBoxCore.getUserId();
            String packageName = BlackBoxCore.getAppPackageName();
            if (packageName == null || packageName.length() == 0) {
                return;
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                NotificationChannel channel = nm.getNotificationChannel(CHANNEL_ID);
                if (channel == null) {
                    channel = new NotificationChannel(
                            CHANNEL_ID,
                            "Активные приложения BlackTwin",
                            NotificationManager.IMPORTANCE_LOW
                    );
                    channel.setDescription("Индикатор запущенного приложения в контейнере BlackTwin");
                    channel.setShowBadge(false);
                    nm.createNotificationChannel(channel);
                }
            }

            CharSequence appLabel = GuestIconLoader.loadLabel(packageName, userId);
            if (appLabel == null || appLabel.length() == 0) {
                appLabel = packageName;
            }
            Bitmap badgedIcon = GuestIconLoader.load(packageName, userId, activity);

            // Tapping the notification brings the guest app directly to the front
            Intent launchIntent = new Intent();
            launchIntent.setComponent(new ComponentName(context, "com.blacktwin.ui.ShortcutTrampolineActivity"));
            launchIntent.putExtra("com.blacktwin.extra.PACKAGE_NAME", packageName);
            launchIntent.putExtra("com.blacktwin.extra.PROFILE_ID", userId);
            launchIntent.putExtra("com.blacktwin.extra.APP_LABEL", appLabel.toString());
            launchIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);

            int notificationId = BASE_NOTIFICATION_ID + (userId * 1000) + Math.abs(packageName.hashCode() % 1000);
            PendingIntent pendingIntent = PendingIntent.getActivity(
                    context,
                    notificationId,
                    launchIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
            );

            Notification.Builder builder;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                builder = new Notification.Builder(context, CHANNEL_ID);
            } else {
                builder = new Notification.Builder(context);
            }

            int hostIcon = 0;
            try {
                if (context.getApplicationInfo() != null) {
                    hostIcon = context.getApplicationInfo().icon;
                }
            } catch (Throwable ignored) {
            }
            if (hostIcon == 0) {
                hostIcon = android.R.drawable.stat_notify_sync;
            }

            builder.setContentTitle("[B" + userId + "] " + appLabel)
                    .setContentText("Запущено в контейнере BlackTwin")
                    .setSmallIcon(hostIcon)
                    .setContentIntent(pendingIntent)
                    .setOngoing(true)
                    .setAutoCancel(false);

            if (badgedIcon != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    builder.setLargeIcon(Icon.createWithBitmap(badgedIcon));
                } else {
                    builder.setLargeIcon(badgedIcon);
                }
            }

            nm.notify(notificationId, builder.build());
            Slog.d(TAG, "Posted guest status notification for " + packageName + " (id=" + notificationId + ")");
        } catch (Throwable t) {
            Slog.w(TAG, "Failed to post guest status notification: " + t.getMessage());
        }
    }

    public static void cancelNotification() {
        try {
            Context context = BlackBoxCore.getContext();
            if (context == null) {
                return;
            }
            NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) {
                return;
            }

            int userId = BlackBoxCore.getUserId();
            String packageName = BlackBoxCore.getAppPackageName();
            if (packageName != null) {
                int notificationId = BASE_NOTIFICATION_ID + (userId * 1000) + Math.abs(packageName.hashCode() % 1000);
                nm.cancel(notificationId);
                Slog.d(TAG, "Cancelled guest status notification for " + packageName);
            }
        } catch (Throwable t) {
            Slog.w(TAG, "Failed to cancel notification: " + t.getMessage());
        }
    }
}
