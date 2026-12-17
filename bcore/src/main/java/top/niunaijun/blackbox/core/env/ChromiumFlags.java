package top.niunaijun.blackbox.core.env;

import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.utils.SpaceLog;

/**
 * Mi Parallel 1.11 — Chromium browsers (Chrome, Chrome Beta/Dev/Canary, Brave, Cromite, Edge, Vivaldi...) in a space.
 *
 * <p>Device reports (1.6-1.10) showed the same thing for every Play-Store Chromium: the browser process lives, its
 * first-run screens show, but every renderer ("sandboxed_process0") exits ~0.1-0.4 s after its native library loads,
 * silently — no Java exception, no tombstone, no "Destroying ChildProcessService" — and the browser restarts it again
 * and again (11 deaths in 2 minutes for Chrome Beta 161 on Android 14 / HyperOS). The tab spinner never ends.
 *
 * <p>That silence is the signature of Chromium's renderer seccomp-bpf sandbox: RendererMain enables it right after
 * the library loads (content/renderer/renderer_main.cc, "need_sandbox"), with TSYNC on every thread of the process,
 * and a violation runs Chromium's SIGSYS handler which writes to stderr (= /dev/null on Android) and exits. In a
 * normal install the renderer is an isolated process with nothing but Chromium in it. In a parallel space the
 * renderer runs in an ordinary (non-isolated) stub process that also carries the engine and the phone vendor's
 * per-app framework threads, and Chrome 14x+ ships a stricter renderer policy (kUseRendererProcessPolicy /
 * kRestrictRendererPoliciesInBaseline) — some of those threads' system calls are outside it.
 *
 * <p>1.11.2: that diagnosis was wrong. The silent renderer exits were the shared-instance bug (every
 * bindIsolatedService instance in one process and one service object: the browser dropped its spare renderer and the
 * tab's renderer went with it), fixed in 1.11.1. With it fixed, Brave and Chromium render with the renderer sandbox ON
 * on API 30/34/35 (CI 1.11.1 sandbox-on runs), so --no-sandbox is no longer forced: the browser runs with its own
 * command line, and /data/local/chrome-command-line is substituted only when the adb-only test provider wrote extra
 * switches (CI diagnostics; "mp-no-sandbox" there brings back the old --no-sandbox for a comparison run).
 */
public final class ChromiumFlags {
    /**
     * Extra switches for every Chromium guest, one line (empty = none). Written only by the adb-only test provider
     * (CI diagnostics, e.g. verbose renderer logging); the app never writes it, so on a phone it does not exist.
     */
    public static File extraFile() {
        return new File(top.niunaijun.blackbox.core.env.BEnvironment.getSystemDir(), "chromium-extra-flags.conf");
    }

    /** The browser's command line, or null when there is nothing to add (then nothing is substituted). */
    static String flags() {
        String extra = "";
        try {
            File f = extraFile();
            if (f.isFile() && f.length() < 4096) {
                extra = new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).replace('\n', ' ').trim();
            }
        } catch (Throwable ignored) {
        }
        // adb-only test switch (CI): "mp-no-sandbox" turns Chromium's renderer sandbox off (the 1.11.0-1.11.1 default)
        if (extra.contains("mp-no-sandbox")) extra = ("--no-sandbox " + extra.replace("mp-no-sandbox", "")).trim();
        extra = extra.replace("mp-keep-sandbox", "").trim();   // the old CI switch: the sandbox is on by default now
        if (extra.isEmpty()) return null;
        return "_ " + extra + "\n";
    }
    private static final String[] FILES = {"chrome-command-line"};

    private ChromiumFlags() {
    }

    /** True when the app has Chromium renderer services (its child processes are Chromium's sandboxed services). */
    public static boolean isChromium(String pkg, int userId) {
        try {
            PackageInfo pi = BlackBoxCore.getBPackageManager().getPackageInfo(pkg, PackageManager.GET_SERVICES, userId);
            if (pi == null || pi.services == null) return false;
            for (ServiceInfo s : pi.services) {
                if (s.name != null && s.name.startsWith("org.chromium.content.app.SandboxedProcessService")) return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    public static void addRules(String pkg, int userId, String dataDir, Map<String, String> rule) {
        if (dataDir == null || !isChromium(pkg, userId)) return;
        try {
            File f = new File(dataDir, "mp_chromium_command_line");
            String line = flags();
            if (line == null) {
                if (f.isFile()) f.delete();
                return;
            }
            byte[] want = line.getBytes(StandardCharsets.UTF_8);
            byte[] have = null;
            try {
                if (f.isFile()) have = java.nio.file.Files.readAllBytes(f.toPath());
            } catch (Throwable ignored) {
            }
            if (have == null || !java.util.Arrays.equals(have, want)) {
                File parent = f.getParentFile();
                if (parent != null) parent.mkdirs();
                try (FileOutputStream out = new FileOutputStream(f)) {
                    out.write(want);
                }
            }
            for (String name : FILES) {
                rule.put("/data/local/" + name, f.getAbsolutePath());
                rule.put("/data/local/tmp/" + name, f.getAbsolutePath());
            }
            if (BlackBoxCore.getAppProcessName() == null || pkg.equals(BlackBoxCore.getAppProcessName())) {
                SpaceLog.i("chromium_flags", pkg, userId, "test command line: " + line.trim());
            }
        } catch (Throwable t) {
            SpaceLog.w("chromium_flags", pkg, userId, "could not prepare the command line file", t);
        }
    }
}
