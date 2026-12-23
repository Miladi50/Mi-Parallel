package top.niunaijun.blackbox.fake.service;

import android.os.IBinder;
import android.os.LocaleList;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import black.android.app.BRILocaleManagerStub;
import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Proxy for the system "locale" service (android.app.ILocaleManager), API 33+.
 *
 * AndroidX AppCompat per-app language (LocaleManager.setApplicationLocales) calls the real
 * LocaleManagerService with the guest's package name but the HOST uid. The service then rejects
 * it: "setApplicationLocales: Neither user <uid> nor current process has CHANGE_CONFIGURATION",
 * which crashes any guest that sets a per-app locale (e.g. com.banyac.midrive.app.na / 70mai).
 *
 * The engine does not run its own LocaleManagerService, so we keep the guest's per-app locale
 * inside the engine process: setApplicationLocales stores it and no-ops the real IPC;
 * getApplicationLocales returns what was stored (empty otherwise). Every other method
 * (e.g. getSystemLocales) passes through unchanged. Substitution only; nothing is denied.
 */
public class ILocaleManagerProxy extends BinderInvocationStub {
    public static final String TAG = "ILocaleManagerProxy";
    private static final String NAME = "locale"; // Context.LOCALE_SERVICE

    // Per-app locale kept in the engine, keyed by package name. All of a guest package's
    // activities run in the same stub process, so an in-process store is sufficient for the
    // AppCompat read-back that decides whether to recreate the activity.
    private static final Map<String, LocaleList> sAppLocales = new ConcurrentHashMap<>();

    public ILocaleManagerProxy() {
        super(BRServiceManager.get().getService(NAME));
    }

    @Override
    protected Object getWho() {
        return BRILocaleManagerStub.get().asInterface(BRServiceManager.get().getService(NAME));
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService(NAME);
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    private static String findPackage(Object[] args) {
        if (args == null) return null;
        for (Object a : args) {
            if (a instanceof String) {
                return (String) a;
            }
        }
        return null;
    }

    private static LocaleList findLocales(Object[] args) {
        if (args == null) return null;
        for (Object a : args) {
            if (a instanceof LocaleList) {
                return (LocaleList) a;
            }
        }
        return null;
    }

    @ProxyMethod("setApplicationLocales")
    public static class SetApplicationLocales extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            String pkg = findPackage(args);
            LocaleList locales = findLocales(args);
            if (pkg != null) {
                if (locales != null) {
                    sAppLocales.put(pkg, locales);
                } else {
                    sAppLocales.remove(pkg);
                }
                Slog.d(TAG, "stored per-app locales for " + pkg + " = " + locales + " (no-op to real service)");
            }
            // Swallow the real IPC: never reaches LocaleManagerService, so no SecurityException.
            return null;
        }
    }

    @ProxyMethod("getApplicationLocales")
    public static class GetApplicationLocales extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            String pkg = findPackage(args);
            LocaleList stored = pkg == null ? null : sAppLocales.get(pkg);
            if (stored != null) return stored;
            if (android.os.Build.VERSION.SDK_INT >= 24) {
                String spaceLang = top.niunaijun.blackbox.core.env.SpaceUiConfig.getSpaceLang(
                        top.niunaijun.blackbox.app.BActivityThread.getUserId());
                if (spaceLang != null && !spaceLang.isEmpty()) {
                    java.util.Locale loc = java.util.Locale.forLanguageTag(spaceLang);
                    if (loc != null && !loc.getLanguage().isEmpty()) {
                        return new LocaleList(loc);
                    }
                }
            }
            return LocaleList.getEmptyLocaleList();
        }
    }
}
