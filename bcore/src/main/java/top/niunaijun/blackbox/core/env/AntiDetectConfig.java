package top.niunaijun.blackbox.core.env;

import java.io.File;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

import top.niunaijun.blackbox.utils.FileUtils;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Mi Parallel: per-app "Bypass detection" setting.
 *
 * 1.3: OFF by default. This file records only the packages the user turned it ON for (anti-detect-on.conf; the 1.2
 * off-list file is ignored). The bypass is Java-level only (install source reported as Google Play); it never hooks
 * libc, /proc, file IO or class loading. It lives in the engine's system dir, which every host-UID process can read,
 * so the guest decides at bind time without an IPC round-trip.
 */
public class AntiDetectConfig {
    private static final String TAG = "AntiDetect";
    private static volatile boolean sActiveInProcess = false;

    private static File file() {
        return new File(BEnvironment.getSystemDir(), "anti-detect-on.conf");
    }

    private static synchronized Set<String> enabledSet() {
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

    private static String key(String packageName, int userId) {
        return userId + "/" + packageName;
    }

    /** Per-space bypass check (falls back to legacy package-only entry when no per-space override exists). */
    public static synchronized boolean isEnabled(String packageName, int userId) {
        if (packageName == null) return false;
        Set<String> set = enabledSet();
        String k = key(packageName, userId);
        if (set.contains(k)) return true;
        if (set.contains("!" + k)) return false;
        return set.contains(packageName);
    }

    /** Legacy global check (kept for callers without a userId). */
    public static synchronized boolean isEnabled(String packageName) {
        if (packageName == null) return false;
        return enabledSet().contains(packageName);
    }

    /** Per-space bypass toggle; does not affect other spaces for the same package. */
    public static synchronized void setEnabled(String packageName, int userId, boolean enabled) {
        if (packageName == null) return;
        Set<String> set = enabledSet();
        String k = key(packageName, userId);
        String offK = "!" + k;
        boolean changed = set.remove(k) | set.remove(offK);
        if (enabled) {
            changed |= set.add(k);
        } else if (set.contains(packageName)) {
            changed |= set.add(offK);
        }
        if (!changed) return;
        writeSet(set);
    }

    public static synchronized void setEnabled(String packageName, boolean enabled) {
        if (packageName == null) return;
        Set<String> set = enabledSet();
        boolean changed = enabled ? set.add(packageName) : set.remove(packageName);
        if (!changed) return;
        writeSet(set);
    }

    public static synchronized void remove(String packageName, int userId) {
        if (packageName == null) return;
        Set<String> set = enabledSet();
        String k = key(packageName, userId);
        if (set.remove(k) | set.remove("!" + k)) {
            writeSet(set);
        }
    }

    private static void writeSet(Set<String> set) {
        try {
            StringBuilder sb = new StringBuilder();
            for (String p : set) sb.append(p).append('\n');
            FileUtils.mkdirs(BEnvironment.getSystemDir());
            FileUtils.writeToFile(sb.toString().getBytes(), file());
        } catch (Throwable t) {
            Slog.w(TAG, "write failed: " + t.getMessage());
        }
    }

    public static synchronized Set<String> enabledPackages() {
        return Collections.unmodifiableSet(enabledSet());
    }

    /** Set by the guest process at bind time when the bypass is on for it. */
    public static void markActiveInProcess(boolean active) {
        sActiveInProcess = active;
    }

    public static boolean isActiveInProcess() {
        return sActiveInProcess;
    }
}
