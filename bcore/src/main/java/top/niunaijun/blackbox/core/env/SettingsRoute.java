package top.niunaijun.blackbox.core.env;

import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.utils.SpaceLog;

/**
 * Mi Parallel 1.12: the "settings of this app" screens an app in the space opens for itself.
 *
 * An app's "App info" / "Notification settings" buttons name the app's own package. The phone does not know the app in
 * the space under that name, so these screens opened the phone's copy of the app (with the phone's data, storage and
 * permissions), or "App not found". They now open Mi Parallel's own page for that app in that space (storage, clear
 * data, notifications on/off, lock, logs). A single notification channel opens the phone's settings of that channel
 * as Mi Parallel posts it (where sound/importance of the channel really live).
 */
public final class SettingsRoute {
    private static final String EXTRA_APP_PACKAGE_LEGACY = "app_package";
    private static final String EXTRA_CHANNEL_ID = "android.provider.extra.CHANNEL_ID";
    private static final String EXTRA_APP_PACKAGE = "android.provider.extra.APP_PACKAGE";
    private static final String MIUI_PERM_EDITOR = "miui.intent.action.APP_PERM_EDITOR";

    private SettingsRoute() {
    }

    /**
     * Rewrites (in place) an intent that asks for the settings of an app in this space. Returns true when it was
     * rewritten; the caller then starts it as a normal system start.
     */
    public static boolean route(Intent intent) {
        if (intent == null) return false;
        String action = intent.getAction();
        if (action == null) return false;
        final String self;
        final int user;
        try {
            self = BActivityThread.getAppPackageName();
            user = BActivityThread.getUserId();
        } catch (Throwable t) {
            return false;
        }
        if (self == null) return false;
        String host = BlackBoxCore.getHostPkg();
        switch (action) {
            case Settings.ACTION_APPLICATION_DETAILS_SETTINGS:
            case "android.settings.APP_NOTIFICATION_SETTINGS": {
                String target = packageOf(intent);
                if (target == null || target.equals(host)) return false;
                if (!target.equals(self) && !installedInSpace(target, user)) return false;
                toAppPage(intent, host, target, user);
                log(self, user, action + " for " + target + " -> Mi Parallel's page for the app in this space");
                return true;
            }
            case "android.settings.CHANNEL_NOTIFICATION_SETTINGS": {
                String target = packageOf(intent);
                if (target == null || target.equals(host)) return false;
                if (!target.equals(self) && !installedInSpace(target, user)) return false;
                String ch = intent.getStringExtra(EXTRA_CHANNEL_ID);
                if (ch != null && Build.VERSION.SDK_INT >= 26) {
                    intent.putExtra(EXTRA_APP_PACKAGE, host);
                    intent.putExtra(EXTRA_CHANNEL_ID, ch.contains("@black-") ? ch : ch + "@black-" + user);
                    log(self, user, "channel settings " + ch + " -> the phone's settings of that channel (Mi Parallel)");
                } else {
                    toAppPage(intent, host, target, user);
                    log(self, user, "channel settings -> Mi Parallel's page for the app in this space");
                }
                return true;
            }
            case MIUI_PERM_EDITOR: {
                String p = intent.getStringExtra("extra_pkgname");
                if (p != null && !p.equals(host) && (p.equals(self) || installedInSpace(p, user))) {
                    intent.putExtra("extra_pkgname", host);
                    log(self, user, "Xiaomi permission editor for " + p + " -> Mi Parallel's permissions");
                    return true;
                }
                return false;
            }
            default:
                return false;
        }
    }

    private static String packageOf(Intent intent) {
        Uri data = intent.getData();
        if (data != null && "package".equals(data.getScheme())) return data.getSchemeSpecificPart();
        String p = intent.getStringExtra(EXTRA_APP_PACKAGE);
        if (p == null) p = intent.getStringExtra(EXTRA_APP_PACKAGE_LEGACY);
        return p;
    }

    private static boolean installedInSpace(String pkg, int user) {
        try {
            return BlackBoxCore.getBPackageManager().getPackageInfo(pkg, 0, user) != null;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Mi Parallel's MainActivity: "open=app", the package and the space (handled by MainActivity.openRequestOf). */
    private static void toAppPage(Intent intent, String host, String pkg, int user) {
        if (intent.getCategories() != null) {
            for (String c : new java.util.ArrayList<>(intent.getCategories())) intent.removeCategory(c);
        }
        intent.setAction(host + ".action.OPEN_PAGE");
        intent.setDataAndType(null, null);
        intent.setComponent(null);
        intent.setPackage(host);
        intent.replaceExtras((android.os.Bundle) null);
        intent.putExtra("open", "app");
        intent.putExtra("log_pkg", pkg);
        intent.putExtra("space_user", user);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    private static void log(String pkg, int user, String msg) {
        try {
            SpaceLog.i("settings_route", pkg, user, msg);
        } catch (Throwable ignored) {
        }
    }
}
