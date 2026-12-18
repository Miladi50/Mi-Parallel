package top.niunaijun.blackbox.fake.service;

import android.app.Notification;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.Bundle;
import android.os.Parcelable;
import android.widget.RemoteViews;

import java.lang.reflect.Field;
import java.util.Locale;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.core.env.SpaceUiConfig;
import top.niunaijun.blackbox.utils.SpaceLog;

/**
 * Mi Parallel 1.12: makes a notification posted by an app in the space render on the phone.
 *
 * The notification is posted by Mi Parallel (the system only knows Mi Parallel's package), but its icons are resource
 * Icons that name the guest's package and its custom RemoteViews point at the guest's APK. SystemUI then loads them from
 * the PHONE's copy of that app: wrong or missing icons when the phone's version differs, and "Bad notification posted"
 * (which the system answers by crashing the posting process) when the app is not installed on the phone at all - e.g.
 * an app added from an APK file. Here, in the guest process (which has the app's own Resources), before the notification
 * leaves it:
 * <ul>
 *   <li>small icon, large icon and action icons that are resources of the guest become bitmap Icons;</li>
 *   <li>custom content views whose APK SystemUI cannot read (the engine's private copy) are dropped, so the system
 *       draws its standard template from the title/text instead of failing;</li>
 *   <li>the sub-text gets "‹App› · ‹Space›" (Settings: show the space in notifications), because the header can only
 *       ever say "Mi Parallel".</li>
 * </ul>
 * Substitution only: nothing is hidden from the app and the app's own calls see what they passed.
 */
public final class GuestNotificationFixer {
    private static final String TAG = "GuestNotifFixer";
    private static String sLabel;
    private static long sLastMuteLog;

    private GuestNotificationFixer() {
    }

    /** False when the user muted this app's notifications in this space (the caller drops the post). */
    public static boolean allowed(String pkg, int userId) {
        if (!SpaceUiConfig.isMuted(pkg, userId)) return true;
        long now = System.currentTimeMillis();
        if (now - sLastMuteLog > 10 * 60_000L) {
            sLastMuteLog = now;
            try {
                SpaceLog.i("notif_muted", pkg, userId, "notification not shown: notifications are off for this app in Mi Parallel");
            } catch (Throwable ignored) {
            }
        }
        return false;
    }

    public static void fix(Notification n) {
        if (n == null) return;
        Context ctx;
        String pkg;
        int userId;
        try {
            ctx = BActivityThread.getApplication();
            pkg = BActivityThread.getAppPackageName();
            userId = BActivityThread.getUserId();
        } catch (Throwable t) {
            return;
        }
        if (ctx == null || pkg == null) return;
        String host = BlackBoxCore.getHostPkg();
        int px = (int) (24 * ctx.getResources().getDisplayMetrics().density + 0.5f);
        px = Math.max(24, Math.min(px, 96));
        try {
            Icon small = n.getSmallIcon();
            if (small == null && n.icon != 0) {
                // only the legacy int was set: Mi Parallel's NotificationManager would read that id from ITS resources
                small = Icon.createWithResource(ctx, n.icon);
                setField(n, "mSmallIcon", small);
            }
            Icon fixed = toBitmapIcon(ctx, small, host, px);
            if (fixed != small && fixed != null) setField(n, "mSmallIcon", fixed);
        } catch (Throwable t) {
            log(pkg, userId, "small icon not converted: " + t);
        }
        int largePx = Math.max(64, Math.min((int) (64 * ctx.getResources().getDisplayMetrics().density + 0.5f), 256));
        try {
            Icon large = n.getLargeIcon();
            Icon fixed = toBitmapIcon(ctx, large, host, largePx);
            if (fixed != large && fixed != null) {
                setField(n, "mLargeIcon", fixed);
                if (n.extras != null && n.extras.get(Notification.EXTRA_LARGE_ICON) instanceof Icon) {
                    n.extras.putParcelable(Notification.EXTRA_LARGE_ICON, fixed);
                }
            }
        } catch (Throwable t) {
            log(pkg, userId, "large icon not converted: " + t);
        }
        if (n.actions != null) {
            for (Notification.Action a : n.actions) {
                try {
                    Icon i = a.getIcon();
                    Icon fixed = toBitmapIcon(ctx, i, host, px);
                    if (fixed != i && fixed != null) setField(a, "mIcon", fixed);
                } catch (Throwable ignored) {
                }
            }
        }
        // Custom layouts: SystemUI inflates them from the APK the RemoteViews names. The phone's /data/app and the
        // system partitions are readable by SystemUI; the engine's own copy (inside Mi Parallel's private data) is not.
        try {
            ApplicationInfo ai = ctx.getApplicationInfo();
            String src = ai != null ? ai.sourceDir : null;
            boolean readable = src != null && (src.startsWith("/data/app/") || src.startsWith("/system/")
                    || src.startsWith("/product/") || src.startsWith("/vendor/") || src.startsWith("/system_ext/"));
            if (!readable) {
                int dropped = 0;
                if (n.contentView != null && !isHostViews(n.contentView, host)) { n.contentView = null; dropped++; }
                if (n.bigContentView != null && !isHostViews(n.bigContentView, host)) { n.bigContentView = null; dropped++; }
                if (n.headsUpContentView != null && !isHostViews(n.headsUpContentView, host)) { n.headsUpContentView = null; dropped++; }
                if (dropped > 0) log(pkg, userId, "custom notification layout not shown (app's file is private to Mi Parallel); standard layout used");
            }
        } catch (Throwable ignored) {
        }
        try {
            if (SpaceUiConfig.isLabelOn()) {
                if (n.extras == null) n.extras = new Bundle();
                String tag = appLabel(ctx) + " · " + SpaceUiConfig.displayName(userId, isPersian());
                CharSequence sub = n.extras.getCharSequence(Notification.EXTRA_SUB_TEXT);
                if (sub == null || !sub.toString().startsWith(tag)) {
                    n.extras.putCharSequence(Notification.EXTRA_SUB_TEXT, sub == null || sub.length() == 0 ? tag : tag + " · " + sub);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static boolean isHostViews(RemoteViews v, String host) {
        return host.equals(v.getPackage());
    }

    private static boolean isPersian() {
        try {
            return "fa".equals(Locale.getDefault().getLanguage());
        } catch (Throwable t) {
            return false;
        }
    }

    private static String appLabel(Context ctx) {
        String l = sLabel;
        if (l != null) return l;
        try {
            CharSequence cs = ctx.getApplicationInfo().loadLabel(ctx.getPackageManager());
            l = cs != null ? cs.toString() : ctx.getPackageName();
        } catch (Throwable t) {
            l = ctx.getPackageName();
        }
        sLabel = l;
        return l;
    }

    /** A resource Icon of any package but Mi Parallel's, drawn into a bitmap with the guest's own resources. */
    static Icon toBitmapIcon(Context ctx, Icon icon, String host, int px) {
        if (icon == null || Build.VERSION.SDK_INT < 23) return icon;
        int type;
        try {
            type = (int) Icon.class.getMethod("getType").invoke(icon);
        } catch (Throwable t) {
            return icon;
        }
        if (type != 2 /* TYPE_RESOURCE */) return icon;
        String resPkg;
        try {
            resPkg = (String) Icon.class.getMethod("getResPackage").invoke(icon);
        } catch (Throwable t) {
            resPkg = null;
        }
        if (host.equals(resPkg)) return icon;
        Drawable d = icon.loadDrawable(ctx);
        if (d == null) return icon;
        Bitmap bmp;
        if (d instanceof BitmapDrawable && ((BitmapDrawable) d).getBitmap() != null
                && ((BitmapDrawable) d).getBitmap().getWidth() <= px * 2) {
            bmp = ((BitmapDrawable) d).getBitmap();
        } else {
            int w = d.getIntrinsicWidth() > 0 ? d.getIntrinsicWidth() : px;
            int h = d.getIntrinsicHeight() > 0 ? d.getIntrinsicHeight() : px;
            float s = Math.min(1f, (float) px * 2 / Math.max(w, h));
            w = Math.max(1, (int) (w * s));
            h = Math.max(1, (int) (h * s));
            bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bmp);
            d.setBounds(0, 0, w, h);
            d.draw(c);
        }
        return Icon.createWithBitmap(bmp);
    }

    private static void setField(Object o, String name, Object value) throws Exception {
        Field f = o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        f.set(o, value);
    }

    private static void log(String pkg, int userId, String msg) {
        try {
            SpaceLog.i("notif_fix", pkg, userId, msg);
        } catch (Throwable ignored) {
        }
    }
}
