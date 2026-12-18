package top.niunaijun.blackbox.utils;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

/**
 * Mi Parallel 1.6 — main-thread hang detector for every runtime process (Mi Parallel itself, the space server
 * ":black" and every guest ":pN").
 *
 * <p>A background thread posts a tiny message to the main looper once a second. When that message has not run for
 * {@link #HANG_MS}, the main thread is stuck: the watchdog writes a {@code hang} event with the main thread's stack
 * (what it is blocked on — a binder call, a lock, disk), once per stall, and a {@code hang_end} event with the total
 * duration when it recovers. Android shows "isn't responding" after 5 s of input not being handled, so 4 s catches the
 * stall that leads to an ANR while it is still happening. The report then names the hang instead of the user only
 * seeing a frozen screen. Costs one wake-up per second and nothing else.
 */
public final class HangWatchdog {
    public static final long HANG_MS = 4_000L;
    private static final long TICK_MS = 1_000L;
    private static volatile boolean sStarted;
    private static volatile long sLastTick;
    /** A test hook: the label of whoever owns the process, used in the event (package of a guest). */
    private static volatile String sOwner;
    private static volatile int sOwnerUser = -1;

    private HangWatchdog() {
    }

    public static void setOwner(String pkg, int userId) {
        sOwner = pkg;
        sOwnerUser = userId;
    }

    public static synchronized void start() {
        if (sStarted) return;
        sStarted = true;
        final Handler main = new Handler(Looper.getMainLooper());
        sLastTick = SystemClock.uptimeMillis();
        final Runnable tick = () -> sLastTick = SystemClock.uptimeMillis();
        Thread t = new Thread(() -> {
            boolean reported = false;
            long stallStart = 0;
            while (true) {
                try {
                    main.post(tick);
                    Thread.sleep(TICK_MS);
                    long now = SystemClock.uptimeMillis();
                    long silent = now - sLastTick;
                    if (silent >= HANG_MS + TICK_MS) {
                        if (!reported) {
                            reported = true;
                            stallStart = sLastTick;
                            report(silent - TICK_MS);
                        }
                    } else if (reported) {
                        reported = false;
                        SpaceLog.i("hang_end", sOwner, sOwnerUser, "main thread of " + SpaceLog.processName()
                                + " was blocked for " + (sLastTick - stallStart) + " ms");
                    }
                } catch (InterruptedException e) {
                    return;
                } catch (Throwable ignored) {
                }
            }
        }, "mp-hang-watchdog");
        t.setDaemon(true);
        t.setPriority(Thread.MAX_PRIORITY);
        t.start();
    }

    private static void report(long blockedMs) {
        StringBuilder sb = new StringBuilder();
        sb.append("main thread of ").append(SpaceLog.processName()).append(" blocked for ").append(blockedMs).append(" ms, at:");
        try {
            StackTraceElement[] st = Looper.getMainLooper().getThread().getStackTrace();
            int n = Math.min(st.length, 25);
            for (int i = 0; i < n; i++) sb.append("\n    at ").append(st[i]);
        } catch (Throwable ignored) {
        }
        // 1.7: the main stack alone did not say what it waited for (Kuku TV sat 20 s in a Firebase registrar
        // lambda with no lock or binder frame on top). Add the state of the main thread and the top frames of
        // every other thread that is BLOCKED/WAITING or inside a binder call, so the next report names the holder.
        try {
            Thread main = Looper.getMainLooper().getThread();
            sb.append("\n  main state=").append(main.getState());
            int shown = 0;
            for (java.util.Map.Entry<Thread, StackTraceElement[]> e : Thread.getAllStackTraces().entrySet()) {
                Thread th = e.getKey();
                if (th == main || th == Thread.currentThread()) continue;
                StackTraceElement[] st = e.getValue();
                if (st == null || st.length == 0) continue;
                Thread.State state = th.getState();
                String top = String.valueOf(st[0]);
                boolean interesting = state == Thread.State.BLOCKED
                        || top.contains("BinderProxy.transact") || top.contains("pairip")
                        || (state == Thread.State.WAITING && !top.contains("MessageQueue.nativePollOnce")
                            && !top.contains("Object.wait") && !top.contains("LockSupport.park"));
                if (!interesting) continue;
                sb.append("\n  thread \"").append(th.getName()).append("\" ").append(state).append(':');
                int n = Math.min(st.length, 8);
                for (int i = 0; i < n; i++) sb.append("\n      at ").append(st[i]);
                if (++shown >= 6) break;
            }
        } catch (Throwable ignored) {
        }
        SpaceLog.w("hang", sOwner, sOwnerUser, sb.toString(), null);
    }
}
