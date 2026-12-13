package top.niunaijun.blackbox.core.env;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.os.Build;

import java.io.File;
import java.lang.reflect.Field;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.utils.SpaceLog;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Mi Parallel 1.4 — per-guest data-directory alias (opt-in, part of "Bypass detection").
 *
 * <p>The engine stores a guest's files under the host: /data/user/0/&lt;host&gt;/blackbox/data/user/0/&lt;guest&gt;.
 * Everything works, but the guest can read its own {@code ApplicationInfo.dataDir} and see the host package name in
 * it — which is exactly what an app-level anti-virtualization self-check looks for (com.dotin.wepod aborts in its
 * own Application.onCreate; a packer's loader caches LoadedApk.mDataDir before it decides whether to run).
 *
 * <p>The alias makes the guest see the path a real install would have, {@code /data/user/0/&lt;guest&gt;}, without
 * moving a single byte and without denying anything:
 * {@link top.niunaijun.blackbox.core.IOCore#enableRedirect} already registers that exact path as a redirect to the
 * real container directory, so every open/stat/mkdir the guest makes through it lands where the files really are.
 * This only rewrites the strings the guest reads back, after the redirect table is live.
 *
 * <p>Deliberately narrow, after the 1.2 regression: it runs inside the guest process only (never in the server,
 * which has no redirects and would create directories in the wrong place), only when the per-app bypass is on, and
 * only on the ApplicationInfo and LoadedApk fields. If any field is missing on a ROM, that field is left alone.
 */
public class GuestPathAlias {
    private static final String TAG = "GuestPathAlias";

    /**
     * Rewrites this guest's data-directory strings to the path a real install would have.
     * Must be called in the guest process after IOCore.enableRedirect and before the guest's Application is made.
     *
     * @return the alias that was applied, or null when nothing was changed.
     */
    public static String apply(Context packageContext, ApplicationInfo ai, Object loadedApk) {
        if (ai == null || ai.packageName == null) return null;
        String real = ai.dataDir;
        String alias = "/data/user/" + BlackBoxCore.getHostUserId() + "/" + ai.packageName;
        if (real == null || real.equals(alias)) return null;
        try {
            // Make sure the real directory exists before anything resolves the alias to it.
            File realDir = new File(real);
            if (!realDir.isDirectory() && !realDir.mkdirs()) {
                Slog.w(TAG, "real data dir missing, alias not applied: " + real);
                return null;
            }
            ai.dataDir = alias;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                if (ai.deviceProtectedDataDir != null) ai.deviceProtectedDataDir = alias;
                setField(ai, "credentialProtectedDataDir", alias);
            }
            if (loadedApk != null) {
                setField(loadedApk, "mDataDir", alias);
                setField(loadedApk, "mDataDirFile", new File(alias));
                setField(loadedApk, "mDeviceProtectedDataDirFile", new File(alias));
                setField(loadedApk, "mCredentialProtectedDataDirFile", new File(alias));
            }
            if (packageContext != null) {
                Object impl = baseContextImpl(packageContext);
                if (impl != null) {
                    setField(impl, "mDatabasesDir", null);
                    setField(impl, "mPreferencesDir", null);
                    setField(impl, "mFilesDir", null);
                    setField(impl, "mNoBackupFilesDir", null);
                    setField(impl, "mCacheDir", null);
                    setField(impl, "mCodeCacheDir", null);
                }
            }
            SpaceLog.i("datadir_alias", ai.packageName, BlackBoxCore.getUserId(), "guest sees " + alias + " (files stay in " + real + ")");
            return alias;
        } catch (Throwable t) {
            Slog.w(TAG, "alias failed: " + t);
            return null;
        }
    }

    private static Object baseContextImpl(Context context) {
        Context c = context;
        for (int i = 0; i < 8 && c instanceof android.content.ContextWrapper; i++) {
            Context base = ((android.content.ContextWrapper) c).getBaseContext();
            if (base == null) break;
            c = base;
        }
        return "android.app.ContextImpl".equals(c.getClass().getName()) ? c : null;
    }

    private static void setField(Object target, String name, Object value) {
        if (target == null) return;
        for (Class<?> k = target.getClass(); k != null; k = k.getSuperclass()) {
            try {
                Field f = k.getDeclaredField(name);
                f.setAccessible(true);
                f.set(target, value);
                return;
            } catch (NoSuchFieldException ignored) {
            } catch (Throwable t) {
                return;
            }
        }
    }
}
