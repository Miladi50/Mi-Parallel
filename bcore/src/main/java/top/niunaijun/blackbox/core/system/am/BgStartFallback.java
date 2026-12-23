package top.niunaijun.blackbox.core.system.am;

import android.app.ActivityManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.Build;

import java.util.List;
import java.util.Locale;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.R;
import top.niunaijun.blackbox.app.LauncherActivity;
import top.niunaijun.blackbox.core.env.SpaceUiConfig;
import top.niunaijun.blackbox.utils.SpaceLog;

/**
 * Mi Parallel 1.12: an app in the space asked to open a screen while nothing of Mi Parallel was on screen (a call or
 * an alarm arriving, a link from a notification action, an app opening itself after a download). Android 10+ and,
 * much more strictly, HyperOS ("Display pop-up windows while running in the background") drop such starts without an
 * error, so the app never appeared. When the screen has not come up a few seconds later and Mi Parallel still has
 * nothing visible, post a heads-up "Tap to open ‹App›" notification; the tap is a foreground start the system allows.
 * Logged as bg_start_blocked in Reports. No full-screen intent: a false alarm must never wake the phone.
 */
final class BgStartFallback {
    static final String CHANNEL = "mp_bg_start";
    private static final String TAG = "BgStartFallback";

    private BgStartFallback() {
    }

    /** True when one of Mi Parallel's processes shows a window (then the start was not a background start). */
    static boolean hostVisible() {
        try {
            ActivityManager am = (ActivityManager) BlackBoxCore.getContext().getSystemService(Context.ACTIVITY_SERVICE);
            List<ActivityManager.RunningAppProcessInfo> list = am.getRunningAppProcesses();
            if (list == null) return false;
            for (ActivityManager.RunningAppProcessInfo p : list) {
                if (p.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
                        || p.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE) return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    static int notificationId(ActivityRecord r) {
        return 0x6B000000 | ((r.userId + "/" + r.info.packageName).hashCode() & 0xFFFFF);
    }

    static void post(ActivityRecord r) {
        if (!SpaceUiConfig.isBgStartAlerts()) return;
        Context ctx = BlackBoxCore.getContext();
        String pkg = r.info.packageName;
        int userId = r.userId;
        String label = pkg;
        Bitmap large = null;
        try {
            ApplicationInfo ai = r.info.applicationInfo;
            PackageManager pm = ctx.getPackageManager();
            CharSequence cs = pm.getApplicationLabel(ai);
            if (cs != null) label = cs.toString();
            Drawable d = pm.getApplicationIcon(ai);
            if (d != null) {
                int px = (int) (64 * ctx.getResources().getDisplayMetrics().density);
                large = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(large);
                d.setBounds(0, 0, px, px);
                d.draw(c);
            }
        } catch (Throwable ignored) {
        }
        boolean fa = "fa".equals(Locale.getDefault().getLanguage());
        String space = SpaceUiConfig.displayName(userId, fa);
        try {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
                NotificationChannel ch = new NotificationChannel(CHANNEL, ctx.getString(R.string.mp_bg_channel), NotificationManager.IMPORTANCE_HIGH);
                ch.setDescription(ctx.getString(R.string.mp_bg_channel_desc));
                nm.createNotificationChannel(ch);
            }
            // the tap reopens the same screen through Mi Parallel's launch splash, from the foreground
            Intent splash = new Intent(ctx, LauncherActivity.class)
                    .setAction("mp.bgstart." + userId + "." + pkg)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra(LauncherActivity.KEY_INTENT, new Intent(r.intent))
                    .putExtra(LauncherActivity.KEY_PKG, pkg)
                    .putExtra(LauncherActivity.KEY_USER_ID, userId);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
            PendingIntent open = PendingIntent.getActivity(ctx, notificationId(r), splash, flags);
            Intent perms = new Intent(BlackBoxCore.getHostPkg() + ".action.OPEN_PAGE").setPackage(BlackBoxCore.getHostPkg())
                    .putExtra("open", "permissions").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            PendingIntent fix = PendingIntent.getActivity(ctx, 0x6B0FFFFF, perms, flags);
            int small = ctx.getResources().getIdentifier("ic_notification", "drawable", BlackBoxCore.getHostPkg());
            Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(ctx, CHANNEL) : new Notification.Builder(ctx);
            b.setSmallIcon(small != 0 ? small : android.R.drawable.stat_notify_more)
                    .setContentTitle(ctx.getString(R.string.mp_bg_title, label))
                    .setContentText(ctx.getString(R.string.mp_bg_text, space))
                    .setStyle(new Notification.BigTextStyle().bigText(ctx.getString(R.string.mp_bg_text_long, label, space)))
                    .setSubText(label + " · " + space)
                    .setContentIntent(open)
                    .setAutoCancel(true)
                    .setOnlyAlertOnce(true)
                    .setCategory(Notification.CATEGORY_REMINDER)
                    .setPriority(Notification.PRIORITY_HIGH)
                    .setDefaults(Notification.DEFAULT_SOUND | Notification.DEFAULT_VIBRATE)
                    .addAction(new Notification.Action.Builder(null, ctx.getString(R.string.mp_bg_open), open).build())
                    .addAction(new Notification.Action.Builder(null, ctx.getString(R.string.mp_bg_fix), fix).build());
            if (large != null) b.setLargeIcon(large);
            nm.notify(notificationId(r), b.build());
            SpaceLog.i("bg_start_blocked", pkg, userId, r.info.name + " did not open from the background (nothing of Mi Parallel"
                    + " on screen); 'Tap to open' notification shown");
        } catch (Throwable t) {
            SpaceLog.e("bg_start_blocked", pkg, userId, r.info.name + " did not open from the background; notification failed", t);
        }
    }

    static void cancel(ActivityRecord r) {
        try {
            NotificationManager nm = (NotificationManager) BlackBoxCore.getContext().getSystemService(Context.NOTIFICATION_SERVICE);
            nm.cancel(notificationId(r));
        } catch (Throwable ignored) {
        }
    }
}
