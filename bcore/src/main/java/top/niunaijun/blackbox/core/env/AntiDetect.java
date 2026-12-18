package top.niunaijun.blackbox.core.env;

import android.content.Context;
import android.os.Process;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.utils.FileUtils;
import top.niunaijun.blackbox.utils.Slog;
import top.niunaijun.blackbox.utils.SpaceLog;

/**
 * Mi Parallel 1.3 — "Bypass detection", done the safe way.
 *
 * <p>Background: 1.2 installed global libc hooks (open/openat/stat/readlink/opendir) and denied every path that
 * mentioned the host package. The guest's own redirected data directory lives *under* the host package directory
 * (/data/user/0/&lt;host&gt;/blackbox/data/user/0/&lt;guest&gt;), so that denial broke ordinary file access for every
 * guest: WorkManager's database, Firebase's lock file, SQLite — all ENOENT, and the app died. Hooking the generic
 * open() path also sat directly in front of dex/APK reads, which is the last place a virtualization engine should
 * put experimental code.
 *
 * <p>1.3 therefore does the hiding entirely on top of machinery the engine already relies on, and never touches the
 * APK/dex/IO path:
 * <ul>
 *   <li>The engine's existing path-redirect table ({@link top.niunaijun.blackbox.core.IOCore}) — the same mechanism
 *       that already points /proc/self/cmdline at a generated file in every guest since 1.1 — is given a handful of
 *       <em>exact</em> extra entries: /proc/self/maps, smaps, mounts and mountinfo, pointed at scrubbed copies in
 *       the guest's own directory. Nothing is ever denied, only substituted, and only for those four names.</li>
 *   <li>Root binaries (su, Superuser.apk, magisk) get the engine's existing hide-root redirects.</li>
 *   <li>Install source is reported as Google Play at the Java PackageManager proxy level; the app's real signature
 *       is returned (the engine already does that).</li>
 * </ul>
 *
 * <p>The scrubbed copies are refreshed by a short-lived daemon thread while the app starts, so a check that reads
 * maps after loading its own libraries still sees a current — just filtered — file.
 */
public class AntiDetect {
    private static final String TAG = "AntiDetect";
    /** The four /proc files that give a sandbox away; nothing else is intercepted. */
    private static final String[] PROC_FILES = {"maps", "smaps", "mounts", "mountinfo"};

    private static volatile boolean sActive = false;
    private static volatile File sDir;
    private static volatile List<String> sHide;

    /** True when this guest process is running with the bypass on. */
    public static boolean isActive() {
        return sActive;
    }

    /**
     * Builds the scrubbed /proc copies and returns the redirect rules to merge into the engine's table. Called from
     * IOCore before the rules are pushed down, so nothing new is hooked.
     */
    public static Map<String, String> rules(Context packageContext, String packageName) {
        Map<String, String> rule = new LinkedHashMap<>();
        try {
            List<String> hide = new ArrayList<>();
            String host = BlackBoxCore.getHostPkg();
            if (host != null) hide.add(host);
            hide.add("blackbox");
            hide.add("niunaijun");
            hide.add("miparallel");
            try {
                hide.add(BEnvironment.getVirtualRoot().getAbsolutePath());
            } catch (Throwable ignored) {
            }
            sHide = hide;

            File dir = new File(BEnvironment.getDataDir(packageName, BlackBoxCore.getUserId()), "mp_proc");
            FileUtils.mkdirs(dir.getAbsolutePath());
            sDir = dir;

            int pid = Process.myPid();
            for (String name : PROC_FILES) {
                File out = new File(dir, name);
                writeScrubbed(name, out);
                rule.put("/proc/self/" + name, out.getAbsolutePath());
                rule.put("/proc/" + pid + "/" + name, out.getAbsolutePath());
            }
            sActive = true;
            startRefresh();
            SpaceLog.i("hardening_on", packageName, BlackBoxCore.getUserId(), "bypass on: /proc filtered, root hidden, install source = Play");
        } catch (Throwable t) {
            Slog.w(TAG, "rules failed: " + t);
        }
        return rule;
    }

    /** Copies /proc/self/&lt;name&gt; minus every line that names the container. */
    private static void writeScrubbed(String name, File out) {
        StringBuilder sb = new StringBuilder();
        try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader("/proc/self/" + name))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (!mentionsContainer(line)) sb.append(line).append('\n');
            }
        } catch (Throwable t) {
            // /proc/self/smaps can be unreadable on some ROMs: leave whatever we have rather than an empty file.
            if (sb.length() == 0) return;
        }
        try {
            FileUtils.writeToFile(sb.toString().getBytes(), out);
        } catch (Throwable t) {
            Slog.w(TAG, "write " + name + " failed: " + t);
        }
    }

    private static boolean mentionsContainer(String line) {
        List<String> hide = sHide;
        if (hide == null) return false;
        for (String w : hide) {
            if (w != null && !w.isEmpty() && line.contains(w)) return true;
        }
        return false;
    }

    /** Keeps the copies current for the first half-minute, which covers app start and its integrity checks. */
    private static void startRefresh() {
        Thread t = new Thread(() -> {
            for (int i = 0; i < 15; i++) {
                try {
                    Thread.sleep(2000);
                } catch (InterruptedException e) {
                    return;
                }
                File dir = sDir;
                if (dir == null) return;
                for (String name : PROC_FILES) writeScrubbed(name, new File(dir, name));
            }
        }, "mp-proc-refresh");
        t.setDaemon(true);
        t.start();
    }
}
