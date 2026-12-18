package top.niunaijun.blackbox.core.system.pm;

import android.content.pm.PackageParser;

import java.io.File;

import top.niunaijun.blackbox.core.env.BEnvironment;
import top.niunaijun.blackbox.utils.Slog;
import top.niunaijun.blackbox.utils.compat.PackageParserCompat;

/**
 * Mi Parallel 1.6 — parse an installed app the way the system does: base.apk together with its split APKs.
 *
 * <p>Chrome, Chrome Dev/Beta, Brave, Edge and other Chromium browsers from Play are app bundles whose activities,
 * services and the launcher entry are declared in the manifest of a <em>feature split</em> (split_chrome.apk), not in
 * base.apk. The engine used to parse base.apk alone, so for those apps it knew no launcher activity at all ("no launcher
 * activity found in the space"). The framework's own parser merges every split's components when it is handed the
 * package directory (a "cluster"), which is what the system PackageManager does at install time.
 *
 * <p>Only apps with a non-config split are parsed as a cluster: config splits (split_config.arm64_v8a.apk,
 * split_config.xxhdpi.apk, split_config.fa.apk) carry resources and native code but no components, so parsing them
 * buys nothing and costs time. If the cluster parse fails for any reason the caller falls back to base.apk alone, which
 * is exactly the 1.5 behaviour.
 */
final class ClusterParse {
    private static final String TAG = "ClusterParse";
    /** Marker written next to package.conf once a package has been parsed as a cluster. */
    private static final String MARKER = "cluster.v1";

    private ClusterParse() {
    }

    /** The package directory when the base APK has at least one feature (non-config) split beside it, else null. */
    static File featureClusterDir(String baseApkPath) {
        if (baseApkPath == null) return null;
        File base = new File(baseApkPath);
        File dir = base.getParentFile();
        if (dir == null || !dir.isDirectory() || !"base.apk".equals(base.getName())) return null;
        File[] files = dir.listFiles();
        if (files == null) return null;
        for (File f : files) {
            String n = f.getName();
            if (f.isFile() && n.startsWith("split_") && n.endsWith(".apk") && !n.startsWith("split_config.")) {
                return dir;
            }
        }
        return null;
    }

    static boolean hasMarker(String packageName) {
        return new File(BEnvironment.getAppDir(packageName), MARKER).exists();
    }

    static void setMarker(String packageName, boolean on) {
        File m = new File(BEnvironment.getAppDir(packageName), MARKER);
        try {
            if (on) {
                if (!m.exists()) m.createNewFile();
            } else if (m.exists()) {
                m.delete();
            }
        } catch (Throwable ignored) {
        }
    }

    /** True when the stored package was parsed from base.apk only although it has feature splits. */
    static boolean needsReparse(String packageName, String baseApkPath) {
        return featureClusterDir(baseApkPath) != null && !hasMarker(packageName);
    }

    /**
     * Parses {@code baseApkPath}; as a cluster when it has feature splits. {@code clustered[0]} is set when a cluster parse
     * was attempted, so the caller writes the marker and never retries it on every scan.
     */
    static PackageParser.Package parse(String baseApkPath, boolean[] clustered) {
        if (clustered != null) clustered[0] = false;
        File dir = featureClusterDir(baseApkPath);
        if (dir != null) {
            // Marked as tried even if it fails below, so a package the parser rejects is not re-parsed on every scan.
            if (clustered != null) clustered[0] = true;
            try {
                PackageParser parser = PackageParserCompat.createParser(dir);
                PackageParser.Package p = PackageParserCompat.parsePackage(parser, dir, 0);
                if (p != null) {
                    PackageParserCompat.collectCertificates(parser, p, 0);
                    Slog.d(TAG, "cluster parse " + p.packageName + ": activities=" + p.activities.size()
                            + " services=" + p.services.size() + " splits=" + (p.splitNames == null ? 0 : p.splitNames.length));
                    return p;
                }
            } catch (Throwable t) {
                Slog.w(TAG, "cluster parse failed for " + dir + ", falling back to base.apk: " + t);
            }
        }
        try {
            File f = new File(baseApkPath);
            PackageParser parser = PackageParserCompat.createParser(f);
            PackageParser.Package p = PackageParserCompat.parsePackage(parser, f, 0);
            PackageParserCompat.collectCertificates(parser, p, 0);
            return p;
        } catch (Throwable t) {
            t.printStackTrace();
        }
        return null;
    }
}
