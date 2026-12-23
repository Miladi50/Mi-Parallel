package top.niunaijun.blackbox.core.env;

import android.content.Context;
import android.content.res.Configuration;
import android.os.Build;
import android.os.LocaleList;

import java.util.Locale;

import top.niunaijun.blackbox.utils.SpaceLog;

/**
 * Mi Parallel 1.7: give the guest the default locale it would have had in its own process, before any of its code runs.
 *
 * A space process is first started (bound) as Mi Parallel, and the framework sets {@link Locale#getDefault()} to the
 * best match between the device's locale list and MI PARALLEL's own translations. The guest is loaded afterwards; the
 * framework only recomputes the default from the guest's resources at the next configuration pass
 * (ConfigurationController.updateLocaleListFromAppContext). Chromium freezes the locale during early native start-up
 * and kills itself when the default later differs ("Killing process because of OS locale change",
 * ProcessInitializationHandler.maybeTerminateForLocaleChange) — that was Chrome Dev sitting on its splash in the space
 * (device report 2026-12-14). Any app that caches the locale at start-up sees the same flip.
 *
 * This applies the framework's own rule (best locale = first locale of the guest's resource configuration, kept in
 * the process locale list) once, right after the guest's package context exists and before its Application is
 * created. It changes nothing the framework would not set itself a moment later.
 */
public final class GuestLocale {
    private GuestLocale() {
    }

    public static void align(Context guestContext, String pkg, int userId) {
        if (guestContext == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return;
        try {
            String forcedTag = SpaceUiConfig.getSpaceLang(userId);
            if (forcedTag != null && !forcedTag.isEmpty()) {
                Locale forced = Locale.forLanguageTag(forcedTag);
                if (forced != null && !forced.getLanguage().isEmpty()) {
                    LocaleList forcedList = new LocaleList(forced);
                    LocaleList.setDefault(forcedList);
                    android.content.res.Resources res = guestContext.getResources();
                    Configuration c = new Configuration(res.getConfiguration());
                    c.setLocales(forcedList);
                    res.updateConfiguration(c, res.getDisplayMetrics());
                    SpaceLog.i("locale", pkg, userId, "forced space language -> " + forced.toLanguageTag());
                    return;
                }
            }
            Configuration cfg = guestContext.getResources().getConfiguration();
            LocaleList guestList = cfg.getLocales();
            if (guestList == null || guestList.isEmpty()) return;
            Locale best = guestList.get(0);
            LocaleList processList = processLocales();
            if (processList == null || processList.isEmpty()) processList = guestList;
            Locale before = Locale.getDefault();
            if (best.equals(before)) return;
            int idx = -1;
            for (int i = 0; i < processList.size(); i++) {
                if (best.equals(processList.get(i))) {
                    idx = i;
                    break;
                }
            }
            if (idx >= 0) {
                LocaleList.class.getMethod("setDefault", LocaleList.class, int.class).invoke(null, processList, idx);
            } else {
                LocaleList.setDefault(new LocaleList(best));
            }
            SpaceLog.i("locale", pkg, userId, "default " + before.toLanguageTag() + " -> " + Locale.getDefault().toLanguageTag()
                    + " (guest resources; process list " + processList.toLanguageTags() + ")");
        } catch (Throwable t) {
            try {
                SpaceLog.w("locale", pkg, userId, "align failed: " + t, null);
            } catch (Throwable ignored) {
            }
        }
    }

    /** The process-wide configuration locale list (ResourcesManager), as the framework uses it. */
    private static LocaleList processLocales() {
        try {
            Class<?> rm = Class.forName("android.app.ResourcesManager");
            Object inst = rm.getMethod("getInstance").invoke(null);
            Configuration c = (Configuration) rm.getMethod("getConfiguration").invoke(inst);
            return c == null ? null : c.getLocales();
        } catch (Throwable t) {
            return null;
        }
    }
}
