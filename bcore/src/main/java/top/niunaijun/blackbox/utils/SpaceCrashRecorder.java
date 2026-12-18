package top.niunaijun.blackbox.utils;

import android.os.Build;
import android.os.Process;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;

/**
 * Mi Parallel 1.1: records uncaught exceptions of every runtime process (full stack trace, which guest app, which
 * process) into {@link SpaceLog} and then passes them on to the handler that was installed before - normally the
 * platform's, which ends the process and lets Android show its usual "app has stopped" dialog. It never swallows a
 * crash: a swallowed main-thread exception leaves a frozen process that looks like "the app does not open".
 */
public final class SpaceCrashRecorder implements Thread.UncaughtExceptionHandler {
    private static volatile boolean sInstalled;
    private final Thread.UncaughtExceptionHandler mPrevious;

    private SpaceCrashRecorder(Thread.UncaughtExceptionHandler previous) {
        mPrevious = previous;
    }

    public static synchronized void install() {
        if (sInstalled) return;
        sInstalled = true;
        Thread.setDefaultUncaughtExceptionHandler(new SpaceCrashRecorder(Thread.getDefaultUncaughtExceptionHandler()));
    }

    @Override
    public void uncaughtException(Thread thread, Throwable throwable) {
        try {
            record(thread, throwable);
        } catch (Throwable ignored) {
        }
        // 1.6: a guest process that crashes while nothing of it is on screen (Play Store's :background, a sync
        // service, a push receiver) ends quietly. Handing it to the platform made Android show "Mi Parallel keeps
        // stopping" — the stub process belongs to Mi Parallel's uid — for an app the user never opened. The crash is
        // already recorded above and Mi Parallel's own notification points to it. A crash of the app the user is
        // looking at still goes to the platform handler, as before.
        boolean quiet = false;
        try {
            quiet = BlackBoxCore.get().isBlackProcess() && !isVisible();
        } catch (Throwable ignored) {
        }
        if (!quiet && mPrevious != null && mPrevious != this) {
            mPrevious.uncaughtException(thread, throwable);
        } else {
            Process.killProcess(Process.myPid());
            System.exit(10);
        }
    }

    private static boolean isVisible() {
        android.app.ActivityManager.RunningAppProcessInfo st = new android.app.ActivityManager.RunningAppProcessInfo();
        android.app.ActivityManager.getMyMemoryState(st);
        return st.importance <= android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE;
    }

    public static void record(Thread thread, Throwable throwable) {
        String pkg = null;
        int user = -1;
        try {
            if (BlackBoxCore.get().isBlackProcess()) {
                pkg = BActivityThread.getAppPackageName();
                user = BActivityThread.getUserId();
            }
        } catch (Throwable ignored) {
        }
        String proc = SpaceLog.processName();
        StringBuilder sb = new StringBuilder();
        sb.append("Mi Parallel crash report\n");
        sb.append("app: ").append(pkg == null ? "(Mi Parallel itself)" : pkg).append("  space: ").append(user).append('\n');
        sb.append("process: ").append(proc).append("  pid: ").append(Process.myPid()).append("  thread: ").append(thread == null ? "?" : thread.getName()).append('\n');
        sb.append("device: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append(" (").append(Build.DEVICE).append(")  Android ")
                .append(Build.VERSION.RELEASE).append(" / SDK ").append(Build.VERSION.SDK_INT).append('\n');
        sb.append("time: ").append(new java.util.Date()).append("\n\n");
        sb.append(SpaceLog.stackTrace(throwable));
        java.io.File f = SpaceLog.crashFile(pkg == null ? "host" : pkg, user, "java", sb.toString());
        SpaceLog.event("E", "crash", pkg, user, "uncaught " + throwable + " on " + (thread == null ? "?" : thread.getName())
                + (f == null ? "" : " → " + f.getName()), throwable);
        if (pkg != null) CrashLoopGuard.recordCrash(pkg, user);
        boolean speaksForLaunch = !SpaceLog.isSecondaryProcess();
        if (!speaksForLaunch) {
            try { speaksForLaunch = isVisible(); } catch (Throwable ignored) { }
        }
        if (pkg != null && speaksForLaunch) SpaceLog.state("launch", pkg, user, "crashed", String.valueOf(throwable) + (f == null ? "" : "|" + f.getName()));
    }
}
