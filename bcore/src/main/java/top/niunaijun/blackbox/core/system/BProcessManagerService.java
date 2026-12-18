package top.niunaijun.blackbox.core.system;

import android.app.ActivityManager;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Process;
import android.os.RemoteException;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.core.IBActivityThread;
import top.niunaijun.blackbox.core.env.BEnvironment;
import top.niunaijun.blackbox.core.system.notification.BNotificationManagerService;
import top.niunaijun.blackbox.core.system.pm.BPackageManagerService;
import top.niunaijun.blackbox.core.system.user.BUserHandle;
import top.niunaijun.blackbox.entity.AppConfig;
import top.niunaijun.blackbox.proxy.ProxyManifest;
import top.niunaijun.blackbox.utils.FileUtils;
import top.niunaijun.blackbox.utils.Slog;
import top.niunaijun.blackbox.utils.SpaceLog;
import top.niunaijun.blackbox.utils.compat.ApplicationThreadCompat;
import top.niunaijun.blackbox.utils.compat.BundleCompat;
import top.niunaijun.blackbox.utils.provider.ProviderCall;


public class BProcessManagerService implements ISystemService {
    public static final String TAG = "BProcessManager";

    public static BProcessManagerService sBProcessManagerService = new BProcessManagerService();
    private final Map<Integer, Map<String, ProcessRecord>> mProcessMap = new HashMap<>();
    private final List<ProcessRecord> mPidsSelfLocked = new ArrayList<>();
    private final Object mProcessLock = new Object();

    public static BProcessManagerService get() {
        return sBProcessManagerService;
    }

    /** 1.9: how long a second caller waits for a start of the same guest process that is already under way. */
    private static final long START_WAIT_MS = 20000L;

    /**
     * Starts (or returns) the stub process for a guest process.
     *
     * <p>1.9: the slow part — the init call into the freshly forked stub process, whose own start-up calls back into
     * this process — no longer runs under {@code mProcessLock}. Upstream held the global lock across it (and blocked on
     * another record's initLock with no timeout while holding it), so while Chrome/Brave started renderers every other
     * engine call (process death, stopSelf, provider look-ups) queued on the lock, :black's binder threads ran out and
     * every guest froze for ~20 s, including the browsers' first-run screen (device report 22:56, v1.8.0).
     */
    public ProcessRecord startProcessLocked(String packageName, String processName, int userId, int bpid, int callingPid) {
        ApplicationInfo info = BPackageManagerService.get().getApplicationInfo(packageName, 0, userId);
        if (info == null)
            return null;

        ProcessRecord app;
        int buid = BUserHandle.getUid(userId, BPackageManagerService.get().getAppId(packageName));
        long deadline = android.os.SystemClock.elapsedRealtime() + START_WAIT_MS;
        while (true) {
            ProcessRecord pending = null;
            synchronized (mProcessLock) {
                Map<String, ProcessRecord> bProcess = mProcessMap.get(buid);
                if (bProcess == null) {
                    bProcess = new HashMap<>();
                }
                if (bpid == -1) {
                    ProcessRecord existing = bProcess.get(processName);
                    if (existing != null) {
                        if (existing.starting) {
                            pending = existing;
                        } else if (existing.bActivityThread != null) {
                            return existing;
                        }
                    }
                }
                if (pending == null) {
                    int slot = bpid == -1 ? getUsingBPidL() : bpid;
                    if (bpid == -1) Slog.d(TAG, "init bUid = " + buid + ", bPid = " + slot);
                    if (slot == -1) {
                        SpaceLog.e("process_start_failed", packageName, userId, "no free stub process (all " + ProxyManifest.FREE_COUNT + " in use)", null);
                        throw new RuntimeException("No processes available");
                    }
                    SpaceLog.i("process_start", packageName, userId, processName + " → stub :p" + slot);
                    if (packageName.equals(processName)) SpaceLog.state("launch", packageName, userId, "process_start", ":p" + slot);
                    app = new ProcessRecord(info, processName);
                    app.uid = Process.myUid();
                    app.bpid = slot;
                    app.buid = BPackageManagerService.get().getAppId(packageName);
                    app.callingBUid = getBUidByPidOrPackageName(callingPid, packageName);
                    app.userId = userId;

                    bProcess.put(processName, app);
                    synchronized (mPidsSelfLocked) {
                        mPidsSelfLocked.add(app);
                    }
                    synchronized (mProcessMap) {
                        mProcessMap.put(buid, bProcess);
                    }
                    break;
                }
            }
            long left = deadline - android.os.SystemClock.elapsedRealtime();
            if (left <= 0 || !pending.startDone.block(left)) {
                SpaceLog.w("process_start_wait", packageName, userId, processName + " is still starting in stub :p"
                        + pending.bpid + " after " + START_WAIT_MS + " ms; not waiting longer", null);
                return pending.bActivityThread != null ? pending : null;
            }
            // the other start finished (or failed and was removed): look again
        }

        boolean ok = false;
        try {
            ok = initAppProcessL(app);
            if (ok) app.pid = getPid(BlackBoxCore.getContext(), ProxyManifest.getProcessName(app.bpid));
        } catch (Throwable t) {
            SpaceLog.e("process_start_failed", packageName, userId, "init of stub :p" + app.bpid + " threw", t);
        } finally {
            if (!ok) {
                SpaceLog.e("process_start_failed", packageName, userId, "stub :p" + app.bpid + " did not answer the init call (provider " + app.getProviderAuthority() + ")", null);
                SpaceLog.state("launch", packageName, userId, "failed", "stub process did not start");
                synchronized (mProcessLock) {
                    Map<String, ProcessRecord> bProcess = mProcessMap.get(buid);
                    if (bProcess != null && bProcess.get(processName) == app) bProcess.remove(processName);
                    synchronized (mPidsSelfLocked) {
                        mPidsSelfLocked.remove(app);
                    }
                }
            }
            app.starting = false;
            app.initLock.open();
            app.startDone.open();
        }
        return ok ? app : null;
    }

    /** 1.8: when each stub slot was last released (its process died), for {@link #getUsingBPidL}. */
    private final Map<Integer, Long> mReleasedAt = new HashMap<>();
    private int mLastBpid = -1;
    /** A slot freed less than this long ago is not handed out again (the system may still be restarting it). */
    private static final long SLOT_QUARANTINE_MS = 3000L;

    /**
     * Picks a free stub process slot.
     *
     * <p>1.8: the slot must be free in every sense, not only absent from getRunningAppProcesses. On the user's Xiaomi
     * phone (report 15:27) a slot was handed to a second app while the first one still lived there — a hung Kuku TV
     * that the system no longer listed, or a renderer slot the system was busy restarting — and two apps shared one
     * process: Brave's and Chrome Dev's renderers killed each other a dozen times, then the system refused the bind and
     * Brave crashed. Now a slot is skipped while the engine still has a live record on it, while the system lists it,
     * and for {@link #SLOT_QUARANTINE_MS} after it was released; slots are handed out round-robin.
     */
    private int getUsingBPidL() {
        ActivityManager manager = (ActivityManager) BlackBoxCore.getContext().getSystemService(Context.ACTIVITY_SERVICE);
        Set<Integer> usingPs = new HashSet<>();
        try {
            List<ActivityManager.RunningAppProcessInfo> runningAppProcesses = manager.getRunningAppProcesses();
            if (runningAppProcesses != null) {
                for (ActivityManager.RunningAppProcessInfo runningAppProcess : runningAppProcesses) {
                    usingPs.add(parseBPid(runningAppProcess.processName));
                }
            }
        } catch (Throwable ignored) {
        }
        synchronized (mPidsSelfLocked) {
            for (ProcessRecord r : mPidsSelfLocked) usingPs.add(r.bpid);
        }
        long now = android.os.SystemClock.elapsedRealtime();
        int fallback = -1;
        for (int k = 1; k <= ProxyManifest.FREE_COUNT; k++) {
            int i = (mLastBpid + k) % ProxyManifest.FREE_COUNT;
            if (usingPs.contains(i)) continue;
            Long released = mReleasedAt.get(i);
            if (released != null && now - released < SLOT_QUARANTINE_MS) {
                if (fallback == -1) fallback = i;
                continue;
            }
            mLastBpid = i;
            return i;
        }
        if (fallback != -1) mLastBpid = fallback;
        return fallback;
    }

    /** 1.8: a live record (engine-side) already sitting on this slot, other than {@code self}. */
    private ProcessRecord liveRecordOnSlotL(int bpid, ProcessRecord self) {
        synchronized (mPidsSelfLocked) {
            for (ProcessRecord r : mPidsSelfLocked) {
                if (r != self && r.bpid == bpid && (r.bActivityThread == null
                        || r.bActivityThread.asBinder().isBinderAlive())) return r;
            }
        }
        return null;
    }

    public void restartAppProcess(String packageName, String processName, int userId) {
        int startSlot = -1;
        synchronized (mProcessLock) {
            int callingUid = Binder.getCallingUid();
            int callingPid = Binder.getCallingPid();
            ProcessRecord app = findProcessByPid(callingPid);;
            if (app == null) {
                String stubProcessName = getProcessName(BlackBoxCore.getContext(), callingPid);
                int bpid = parseBPid(stubProcessName);
                if (bpid < 0) return;
                // 1.8: a stub the system restarted on its own (a service whose process died while still bound) must not
                // take over a slot the engine has given to another app, and must not become a second copy of a guest
                // process that already runs elsewhere — that is how two apps ended up sharing one process.
                ProcessRecord owner = liveRecordOnSlotL(bpid, null);
                if (owner != null) {
                    SpaceLog.w("slot_conflict", packageName, userId, "stub :p" + bpid + " restarted by the system for "
                            + processName + " but it now belongs to " + owner.processName + "; not reused", null);
                    return;
                }
                ProcessRecord existing = findProcessRecord(packageName, processName, userId);
                if (existing != null && existing.bActivityThread != null && existing.bpid != bpid) {
                    SpaceLog.w("slot_conflict", packageName, userId, processName + " already runs in stub :p"
                            + existing.bpid + "; the system's restart in :p" + bpid + " is not used", null);
                    return;
                }
                startSlot = bpid;
            }
        }
        // 1.9: started outside mProcessLock (see startProcessLocked)
        if (startSlot >= 0) startProcessLocked(packageName, processName, userId, startSlot, Binder.getCallingPid());
    }

    private int parseBPid(String stubProcessName) {
        String prefix;
        if (stubProcessName == null) {
            return -1;
        } else {
            prefix = BlackBoxCore.getHostPkg() + ":p";
        }
        if (stubProcessName.startsWith(prefix)) {
            try {
                return Integer.parseInt(stubProcessName.substring(prefix.length()));
            } catch (NumberFormatException e) {
                
            }
        }
        return -1;
    }

    private boolean initAppProcessL(ProcessRecord record) {
        Log.d(TAG, "initProcess: " + record.processName);
        AppConfig appConfig = record.getClientConfig();
        Bundle bundle = new Bundle();
        bundle.putParcelable(AppConfig.KEY, appConfig);
        Bundle init = ProviderCall.callSafely(record.getProviderAuthority(), "_Black_|_init_process_", null, bundle);
        IBinder appThread = BundleCompat.getBinder(init, "_Black_|_client_");
        if (appThread == null || !appThread.isBinderAlive()) {
            return false;
        }
        attachClientL(record, appThread);

        createProc(record);
        return true;
    }

    private void attachClientL(final ProcessRecord app, final IBinder appThread) {
        IBActivityThread activityThread = IBActivityThread.Stub.asInterface(appThread);
        if (activityThread == null) {
            app.kill();
            return;
        }
        try {
            appThread.linkToDeath(new IBinder.DeathRecipient() {
                @Override
                public void binderDied() {
                    Log.d(TAG, "App Died: " + app.processName);
                    SpaceLog.event("W", "process_died", app.getPackageName(), app.userId, app.processName + " (stub :p" + app.bpid + ") died", null);
                    appThread.unlinkToDeath(this, 0);
                    onProcessDie(app);
                }
            }, 0);
        } catch (RemoteException e) {
            e.printStackTrace();
        }
        app.bActivityThread = activityThread;
        try {
            app.appThread = ApplicationThreadCompat.asInterface(activityThread.getActivityThread());
        } catch (RemoteException e) {
            e.printStackTrace();
        }
        app.initLock.open();
    }

    public void onProcessDie(ProcessRecord record) {
        synchronized (mProcessLock) {
            record.kill();
            Map<String, ProcessRecord> process = mProcessMap.get(record.buid);
            if (process != null) {
                process.remove(record.processName);
                if (process.isEmpty()) {
                    mProcessMap.remove(record.buid);
                }
            }
            mPidsSelfLocked.remove(record);
            mReleasedAt.put(record.bpid, android.os.SystemClock.elapsedRealtime());

            removeProc(record);
            BNotificationManagerService.get().deletePackageNotification(record.getPackageName(), record.userId);
        }
    }

    public ProcessRecord findProcessRecord(String packageName, String processName, int userId) {
        synchronized (mProcessMap) {
            int appId = BPackageManagerService.get().getAppId(packageName);
            int buid = BUserHandle.getUid(userId, appId);
            Map<String, ProcessRecord> processRecordMap = mProcessMap.get(buid);
            if (processRecordMap == null)
                return null;
            return processRecordMap.get(processName);
        }
    }

    public void killAllByPackageName(String packageName) {
        synchronized (mProcessLock) {
            synchronized (mPidsSelfLocked) {
                List<ProcessRecord> tmp = new ArrayList<>(mPidsSelfLocked);
                int appId = BPackageManagerService.get().getAppId(packageName);
                for (ProcessRecord processRecord : mPidsSelfLocked) {
                    int appId1 = BUserHandle.getAppId(processRecord.buid);
                    if (appId == appId1) {
                        mProcessMap.remove(processRecord.buid);
                        tmp.remove(processRecord);
                        processRecord.kill();
                    }
                }
                mPidsSelfLocked.clear();
                mPidsSelfLocked.addAll(tmp);
            }
        }
    }

    public void killPackageAsUser(String packageName, int userId) {
        synchronized (mProcessLock) {
            int buid = BUserHandle.getUid(userId, BPackageManagerService.get().getAppId(packageName));
            Map<String, ProcessRecord> process = mProcessMap.get(buid);
            if (process == null)
                return;
            for (ProcessRecord value : process.values()) {
                value.kill();
                mPidsSelfLocked.remove(value);
            }
            mProcessMap.remove(buid);
        }
    }

    public List<ProcessRecord> getPackageProcessAsUser(String packageName, int userId) {
        synchronized (mProcessMap) {
            int buid = BUserHandle.getUid(userId, BPackageManagerService.get().getAppId(packageName));
            Map<String, ProcessRecord> process = mProcessMap.get(buid);
            if (process == null)
                return new ArrayList<>();
            return new ArrayList<>(process.values());
        }
    }

    public int getBUidByPidOrPackageName(int pid, String packageName) {
        ProcessRecord callingProcess = findProcessByPid(pid);
        if (callingProcess == null) {
            return BPackageManagerService.get().getAppId(packageName);
        }
        return BUserHandle.getAppId(callingProcess.buid);
    }

    public int getUserIdByCallingPid(int callingPid) {
        ProcessRecord callingProcess = findProcessByPid(callingPid);
        if (callingProcess == null) {
            return 0;
        }
        return callingProcess.userId;
    }

    public ProcessRecord findProcessByPid(int pid) {
        synchronized (mPidsSelfLocked) {
            for (ProcessRecord processRecord : mPidsSelfLocked) {
                if (processRecord.pid == pid)
                    return processRecord;
            }
            return null;
        }
    }

    private static String getProcessName(Context context, int pid) {
        String processName = null;
        ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        for (ActivityManager.RunningAppProcessInfo info : am.getRunningAppProcesses()) {
            if (info.pid == pid) {
                processName = info.processName;
                break;
            }
        }
        if (processName == null) {
            throw new RuntimeException("processName = null");
        }
        return processName;
    }

    public static int getPid(Context context, String processName) {
        try {
            ActivityManager manager = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            List<ActivityManager.RunningAppProcessInfo> runningAppProcesses = manager.getRunningAppProcesses();
            for (ActivityManager.RunningAppProcessInfo runningAppProcess : runningAppProcesses) {
                if (runningAppProcess.processName.equals(processName)) {
                    return runningAppProcess.pid;
                }
            }
        } catch (Throwable e) {
            e.printStackTrace();
        }
        return -1;
    }

    private static void createProc(ProcessRecord record) {
        File cmdline = new File(BEnvironment.getProcDir(record.bpid), "cmdline");
        try {
            FileUtils.writeToFile(record.processName.getBytes(), cmdline);
        } catch (IOException ignored) {
        }
    }

    private static void removeProc(ProcessRecord record) {
        FileUtils.deleteDir(BEnvironment.getProcDir(record.bpid));
    }

    @Override
    public void systemReady() {
        FileUtils.deleteDir(BEnvironment.getProcDir());
    }
}
