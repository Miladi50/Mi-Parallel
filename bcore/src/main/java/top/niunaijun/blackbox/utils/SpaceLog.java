package top.niunaijun.blackbox.utils;

import android.app.Application;
import android.content.Context;
import android.os.Build;
import android.os.Process;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Mi Parallel 1.1: the parallel space's own event log, written by every process of the runtime (the app, the space
 * server ":black" and the guest processes ":p0".."p49") into Mi Parallel's private files:
 *
 * <pre>
 *   files/space_logs/events.log      one line per event (tab separated, see {@link #line})
 *   files/space_logs/events.1.log    previous file (rotated at 1.5 MB)
 *   files/space_logs/crashes/        one file per guest crash with the full stack trace
 *   files/space_logs/state/          last known state per app ("&lt;user&gt;_&lt;pkg&gt;.launch", "&lt;user&gt;_&lt;pkg&gt;.install")
 * </pre>
 *
 * Nothing leaves the phone: the app shows these files in Settings → Logs and only shares them when the user asks.
 * Every write is best effort and never throws.
 */
public final class SpaceLog {
    public static final String TAG = "MiParallel";
    private static final long MAX_SIZE = 1_500_000L;
    private static volatile File sRoot;
    private static volatile String sProcess = "?";
    private static final Object LOCK = new Object();

    private SpaceLog() {
    }

    /** Resolves the log directory from the HOST context (never a guest's). Called early in every process. */
    public static void init(Context hostContext) {
        try {
            String dataDir = hostContext.getApplicationInfo().dataDir;
            File root = new File(new File(dataDir, "files"), "space_logs");
            //noinspection ResultOfMethodCallIgnored
            root.mkdirs();
            sRoot = root;
            sProcess = currentProcessName(hostContext);
        } catch (Throwable t) {
            Log.w(TAG, "SpaceLog init failed: " + t);
        }
    }

    public static File root() {
        return sRoot;
    }

    private static volatile boolean sSecondary;

    /** 1.6: set in a guest process that is not the app's main process (renderer, :service, :iso, …). */
    public static void setSecondaryProcess(boolean secondary) {
        sSecondary = secondary;
    }

    public static boolean isSecondaryProcess() {
        return sSecondary;
    }

    public static String processName() {
        return sProcess;
    }

    private static String currentProcessName(Context ctx) {
        try {
            if (Build.VERSION.SDK_INT >= 28) {
                String p = Application.getProcessName();
                if (p != null) return p;
            }
        } catch (Throwable ignored) {
        }
        return ctx.getPackageName();
    }

    /**
     * One event. level: V/D/I/W/E. type: short machine key (install_stage, launch_request, process_start, activity_create,
     * crash, ...). pkg/user identify the guest app (null / -1 when not app specific).
     */
    public static void event(String level, String type, String pkg, int userId, String msg) {
        event(level, type, pkg, userId, msg, null);
    }

    public static void event(String level, String type, String pkg, int userId, String msg, Throwable t) {
        String full = msg == null ? "" : msg;
        if (t != null) full = full + "\n" + stackTrace(t);
        int prio = priority(level);
        try {
            Log.println(prio, TAG, "[" + type + "] " + (pkg == null ? "" : pkg + "#" + userId + " ") + full);
        } catch (Throwable ignored) {
        }
        append(line(level, type, pkg, userId, full));
    }

    public static void i(String type, String pkg, int userId, String msg) {
        event("I", type, pkg, userId, msg, null);
    }

    public static void w(String type, String pkg, int userId, String msg, Throwable t) {
        event("W", type, pkg, userId, msg, t);
    }

    public static void e(String type, String pkg, int userId, String msg, Throwable t) {
        event("E", type, pkg, userId, msg, t);
    }

    /** Records the latest state of an app ("install" or "launch" channel) for the progress / splash screens. */
    public static void state(String channel, String pkg, int userId, String state, String detail) {
        File root = sRoot;
        if (root == null || pkg == null) return;
        try {
            File dir = new File(root, "state");
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
            File f = new File(dir, userId + "_" + pkg + "." + channel);
            File tmp = new File(dir, f.getName() + "." + Process.myPid() + ".tmp");
            String body = System.currentTimeMillis() + "\n" + state + "\n" + (detail == null ? "" : detail.replace('\n', ' ')) + "\n" + sProcess + "\n";
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(body.getBytes(StandardCharsets.UTF_8));
            }
            if (!tmp.renameTo(f)) {
                try (FileOutputStream out = new FileOutputStream(f)) {
                    out.write(body.getBytes(StandardCharsets.UTF_8));
                }
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
            }
        } catch (Throwable ignored) {
        }
    }

    /** Writes a crash report file and returns it (null on failure). */
    public static File crashFile(String pkg, int userId, String kind, String body) {
        File root = sRoot;
        if (root == null) return null;
        try {
            File dir = new File(root, "crashes");
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
            String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).format(new Date());
            File f = new File(dir, stamp + "_" + userId + "_" + (pkg == null ? "unknown" : pkg) + "_" + kind + ".txt");
            try (FileOutputStream out = new FileOutputStream(f)) {
                out.write(body.getBytes(StandardCharsets.UTF_8));
            }
            // keep the newest 40
            File[] all = dir.listFiles();
            if (all != null && all.length > 40) {
                java.util.Arrays.sort(all, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
                for (int i = 0; i < all.length - 40; i++) //noinspection ResultOfMethodCallIgnored
                    all[i].delete();
            }
            return f;
        } catch (Throwable t) {
            return null;
        }
    }

    static String line(String level, String type, String pkg, int userId, String msg) {
        String ts = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(new Date());
        return ts + '\t' + (level == null ? "I" : level) + '\t' + sProcess + '\t' + Process.myPid() + '\t' + type + '\t'
                + userId + '\t' + (pkg == null ? "-" : pkg) + '\t' + escape(msg) + '\n';
    }

    private static String escape(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\t", "    ").replace("\r", "").replace("\n", "\\n");
    }

    private static void append(String line) {
        File root = sRoot;
        if (root == null) return;
        synchronized (LOCK) {
            try {
                File f = new File(root, "events.log");
                if (f.length() > MAX_SIZE) {
                    File old = new File(root, "events.1.log");
                    //noinspection ResultOfMethodCallIgnored
                    old.delete();
                    //noinspection ResultOfMethodCallIgnored
                    f.renameTo(old);
                }
                try (FileOutputStream out = new FileOutputStream(f, true)) {
                    out.write(line.getBytes(StandardCharsets.UTF_8));
                }
            } catch (Throwable ignored) {
            }
        }
    }

    public static String stackTrace(Throwable t) {
        StringWriter sw = new StringWriter();
        try (PrintWriter pw = new PrintWriter(sw)) {
            t.printStackTrace(pw);
        }
        return sw.toString();
    }

    private static int priority(String level) {
        if (level == null) return Log.INFO;
        switch (level) {
            case "V": return Log.VERBOSE;
            case "D": return Log.DEBUG;
            case "W": return Log.WARN;
            case "E": return Log.ERROR;
            default: return Log.INFO;
        }
    }
}
