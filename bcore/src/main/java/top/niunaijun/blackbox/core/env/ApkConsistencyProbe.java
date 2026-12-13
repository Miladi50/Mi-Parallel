package top.niunaijun.blackbox.core.env;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.res.AssetManager;
import android.os.Build;
import android.system.Os;
import android.system.StructStat;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.utils.SpaceLog;

/**
 * Mi Parallel 1.4 — APK / asset consistency probe (diagnostics only, changes nothing).
 *
 * <p>Why this exists: 724 (ir.sep.sesoot) is packed with DexProtector, whose native loader refuses to initialise
 * inside the container and makes {@code JNI_OnLoad} return a negative status (we see -120 on both the user's arm64
 * phone and the x86_64 CI emulator). Public reversing of DexProtector's loader shows that the 108..123 band of
 * status codes all come from one function — an APK/source-path and AssetManager consistency check — which reads
 * {@code LoadedApk.mAppDir}, {@code LoadedApk.mPackageName} and the app's {@code AAssetManager}, and then verifies:
 *
 * <ol>
 *   <li>the source path starts with a known prefix (/data/app, /mnt/expand, /mnt/asec, /system, /vendor, /preload);</li>
 *   <li>a /data/app-style path contains "/&lt;packageName&gt;-";</li>
 *   <li>the path it was given is the real target of /proc/self/fd/&lt;apk fd&gt; (same string, same device+inode);</li>
 *   <li>the AssetManager serving the app is backed by that same APK file (same device+inode).</li>
 * </ol>
 *
 * <p>That is not a "virtual container detected" verdict: it is a fidelity check, and anything the engine gets wrong
 * about the guest's own paths or assets will fail it. This probe reads the same four things the protector reads and
 * writes one line to the Logs screen, so the next device or CI report says exactly which of them does not line up,
 * instead of leaving us to guess at an obfuscated status code. It opens nothing it does not close and never throws.
 */
public class ApkConsistencyProbe {
    private static final String[] PREFIXES = {"/data/app/", "/mnt/expand/", "/mnt/asec/", "/vendor/", "/system/", "/preload/"};

    /** Writes one apk_probe line for this guest. Never throws; never changes behaviour. */
    public static void run(Context packageContext, ApplicationInfo ai, Object loadedApk, String packageName, int userId) {
        StringBuilder sb = new StringBuilder();
        try {
            String appDir = loadedApkField(loadedApk, "mAppDir");
            String resDir = loadedApkField(loadedApk, "mResDir");
            String dataDir = loadedApkField(loadedApk, "mDataDir");
            String apk = appDir != null ? appDir : ai.sourceDir;

            sb.append("appDir=").append(appDir);
            sb.append(" resDir=").append(eq(resDir, appDir) ? "=appDir" : resDir);
            sb.append(" src=").append(eq(ai.sourceDir, appDir) ? "=appDir" : ai.sourceDir);
            sb.append(" dataDir=").append(dataDir);
            sb.append(" aiDataDir=").append(eq(ai.dataDir, dataDir) ? "=dataDir" : ai.dataDir);
            sb.append(" lib=").append(ai.nativeLibraryDir);

            // (1) + (2) the two string tests
            String prefix = null;
            if (apk != null) for (String p : PREFIXES) if (apk.startsWith(p)) { prefix = p; break; }
            sb.append(" prefix=").append(prefix == null ? "UNKNOWN" : prefix);
            boolean needle = apk != null && apk.contains("/" + packageName + "-");
            sb.append(" needle=").append(needle ? "ok" : "MISSING");

            // (3) the fd test: open the APK the way the protector does and compare what /proc/self/fd says
            String fdCheck = "skip";
            if (apk != null && Build.VERSION.SDK_INT >= 21) {
                java.io.FileDescriptor fd = null;
                try {
                    fd = Os.open(apk, android.system.OsConstants.O_RDONLY, 0);
                    StructStat byFd = Os.fstat(fd);
                    int num = fdNumber(fd);
                    String link = num >= 0 ? Os.readlink("/proc/self/fd/" + num) : null;
                    StructStat byPath = Os.stat(apk);
                    boolean sameInode = byFd.st_dev == byPath.st_dev && byFd.st_ino == byPath.st_ino;
                    boolean sameName = link != null && link.equals(apk);
                    fdCheck = (sameInode ? "inode-ok" : "INODE-MISMATCH") + "/" + (sameName ? "link-ok" : "LINK=" + link);
                } catch (Throwable t) {
                    fdCheck = "ERR " + t;
                } finally {
                    if (fd != null) try { Os.close(fd); } catch (Throwable ignored) { }
                }
            }
            sb.append(" fd=").append(fdCheck);

            // (4) the AssetManager test: which APKs is the guest's AssetManager actually serving?
            sb.append(" assets=").append(assetPaths(packageContext, apk));

            sb.append(" uid=").append(Os.getuid()).append("/ai=").append(ai.uid);
        } catch (Throwable t) {
            sb.append(" probe-failed=").append(t);
        }
        SpaceLog.i("apk_probe", packageName, userId, sb.toString());
    }

    /**
     * The APK paths behind the guest's AssetManager, each marked ok when it is the same file as the guest's own
     * APK and by its own path otherwise — a host APK or a stale copy in that list is what makes an asset-backed
     * integrity check fail.
     */
    private static String assetPaths(Context context, String apk) {
        try {
            AssetManager am = context.getAssets();
            List<String> paths = new ArrayList<>();
            if (Build.VERSION.SDK_INT >= 28) {
                Method getApkAssets = AssetManager.class.getDeclaredMethod("getApkAssets");
                getApkAssets.setAccessible(true);
                Object[] assets = (Object[]) getApkAssets.invoke(am);
                if (assets != null) {
                    for (Object a : assets) {
                        Method getAssetPath = a.getClass().getDeclaredMethod("getAssetPath");
                        getAssetPath.setAccessible(true);
                        paths.add(String.valueOf(getAssetPath.invoke(a)));
                    }
                }
            } else {
                Method getApkPaths = AssetManager.class.getDeclaredMethod("getApkPaths");
                getApkPaths.setAccessible(true);
                String[] p = (String[]) getApkPaths.invoke(am);
                if (p != null) for (String s : p) paths.add(s);
            }
            if (paths.isEmpty()) return "none";
            StringBuilder out = new StringBuilder();
            StructStat self = apk == null ? null : Os.stat(apk);
            for (String p : paths) {
                if (out.length() > 0) out.append(',');
                if (p == null) { out.append("null"); continue; }
                boolean framework = p.startsWith("/system/framework/") || p.startsWith("/apex/");
                if (framework) { out.append("fw"); continue; }
                try {
                    StructStat st = Os.stat(p);
                    out.append(self != null && st.st_dev == self.st_dev && st.st_ino == self.st_ino ? "own" : "OTHER:" + new File(p).getName());
                } catch (Throwable t) {
                    out.append("UNREADABLE:").append(new File(p).getName());
                }
            }
            return out.toString();
        } catch (Throwable t) {
            return "err " + t.getClass().getSimpleName();
        }
    }

    private static boolean eq(String a, String b) {
        return a != null && a.equals(b);
    }

    private static String loadedApkField(Object loadedApk, String name) {
        if (loadedApk == null) return null;
        for (Class<?> k = loadedApk.getClass(); k != null; k = k.getSuperclass()) {
            try {
                Field f = k.getDeclaredField(name);
                f.setAccessible(true);
                Object v = f.get(loadedApk);
                return v == null ? null : String.valueOf(v);
            } catch (NoSuchFieldException ignored) {
            } catch (Throwable t) {
                return "unreadable";
            }
        }
        return null;
    }

    private static int fdNumber(java.io.FileDescriptor fd) {
        try {
            Field f = java.io.FileDescriptor.class.getDeclaredField("descriptor");
            f.setAccessible(true);
            return f.getInt(fd);
        } catch (Throwable t) {
            return -1;
        }
    }

    /** Convenience for the bind path: the probe needs nothing the caller does not already hold. */
    public static void runQuietly(Context packageContext, ApplicationInfo ai, Object loadedApk) {
        try {
            run(packageContext, ai, loadedApk, ai.packageName, BActivityThread.getUserId());
        } catch (Throwable ignored) {
        }
    }
}
