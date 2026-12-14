package top.niunaijun.blackbox.utils;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Mi Parallel 1.6 — stops a guest app from crash-looping in the background.
 *
 * <p>On the user's phone Play Store's ":background" process inside the space was started over and over by Play
 * services, crashed within 50 ms every time (22 crashes in five minutes), and each crash cost a stub process start,
 * a full bind and an ApplicationInfo build on the engine — CPU and binder time every other app was waiting for.
 *
 * <p>Every guest crash appends its time to {@code state/<user>_<pkg>.crashes}. When an app has crashed
 * {@link #MAX_CRASHES} times within {@link #WINDOW_MS}, the engine refuses to start new processes for it for
 * {@link #COOL_DOWN_MS} unless the user opens it: a launch from Mi Parallel ({@link #clear}) always goes through.
 * File based, because the crash happens in the guest process and the decision is made in the engine process.
 */
public final class CrashLoopGuard {
    static final int MAX_CRASHES = 4;
    static final long WINDOW_MS = 90_000L;
    static final long COOL_DOWN_MS = 180_000L;

    private CrashLoopGuard() {
    }

    private static File file(String pkg, int userId) {
        File root = SpaceLog.root();
        if (root == null || pkg == null) return null;
        return new File(new File(root, "state"), userId + "_" + pkg + ".crashes");
    }

    private static List<Long> read(File f) {
        List<Long> out = new ArrayList<>();
        if (f == null || !f.isFile()) return out;
        try {
            byte[] b = java.nio.file.Files.readAllBytes(f.toPath());
            for (String l : new String(b, StandardCharsets.UTF_8).split("\n")) {
                try {
                    out.add(Long.parseLong(l.trim()));
                } catch (NumberFormatException ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    /** Called from the guest's crash handler. */
    public static void recordCrash(String pkg, int userId) {
        File f = file(pkg, userId);
        if (f == null) return;
        try {
            List<Long> l = read(f);
            l.add(System.currentTimeMillis());
            while (l.size() > 10) l.remove(0);
            StringBuilder sb = new StringBuilder();
            for (Long t : l) sb.append(t).append('\n');
            //noinspection ResultOfMethodCallIgnored
            f.getParentFile().mkdirs();
            try (FileOutputStream o = new FileOutputStream(f)) {
                o.write(sb.toString().getBytes(StandardCharsets.UTF_8));
            }
        } catch (Throwable ignored) {
        }
    }

    /** The user opened the app: forget its crash history so the launch is never blocked. */
    public static void clear(String pkg, int userId) {
        File f = file(pkg, userId);
        if (f != null && f.exists()) {
            //noinspection ResultOfMethodCallIgnored
            f.delete();
        }
    }

    /** True while the app is in its cool-down after crashing {@link #MAX_CRASHES} times in {@link #WINDOW_MS}. */
    public static boolean shouldBlock(String pkg, int userId) {
        List<Long> l = read(file(pkg, userId));
        if (l.size() < MAX_CRASHES) return false;
        long now = System.currentTimeMillis();
        long last = l.get(l.size() - 1);
        long nth = l.get(l.size() - MAX_CRASHES);
        return last - nth <= WINDOW_MS && now - last <= COOL_DOWN_MS;
    }
}
