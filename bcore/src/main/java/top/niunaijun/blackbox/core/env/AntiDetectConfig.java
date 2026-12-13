package top.niunaijun.blackbox.core.env;

import java.io.File;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

import top.niunaijun.blackbox.utils.FileUtils;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Mi Parallel: per-app "Bypass detection" (anti-virtualization hardening) setting.
 *
 * Hardening is ON by default for every guest; this file records only the packages the user turned it OFF for. It lives
 * in the engine's system dir (host internal storage), which every host-UID process — the app UI, the :black server and
 * every guest :pN process — can read, so the guest can decide at bind time without an IPC round-trip.
 */
public class AntiDetectConfig {
    private static final String TAG = "AntiDetect";

    private static File file() {
        return new File(BEnvironment.getSystemDir(), "anti-detect-off.conf");
    }

    private static synchronized Set<String> disabled() {
        Set<String> set = new LinkedHashSet<>();
        try {
            File f = file();
            if (f.isFile()) {
                String data = new String(FileUtils.toByteArray(f));
                for (String line : data.split("\n")) {
                    String p = line.trim();
                    if (!p.isEmpty()) set.add(p);
                }
            }
        } catch (Throwable t) {
            Slog.w(TAG, "read failed: " + t.getMessage());
        }
        return set;
    }

    /** Hardening is on unless the package is explicitly in the off-list. */
    public static synchronized boolean isEnabled(String packageName) {
        if (packageName == null) return true;
        return !disabled().contains(packageName);
    }

    public static synchronized void setEnabled(String packageName, boolean enabled) {
        if (packageName == null) return;
        Set<String> set = disabled();
        boolean changed = enabled ? set.remove(packageName) : set.add(packageName);
        if (!changed) return;
        try {
            StringBuilder sb = new StringBuilder();
            for (String p : set) sb.append(p).append('\n');
            FileUtils.mkdirs(BEnvironment.getSystemDir());
            FileUtils.writeToFile(sb.toString().getBytes(), file());
        } catch (Throwable t) {
            Slog.w(TAG, "write failed: " + t.getMessage());
        }
    }

    public static synchronized Set<String> disabledPackages() {
        return Collections.unmodifiableSet(disabled());
    }
}
