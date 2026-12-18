package top.niunaijun.blackbox.core.system.am;

import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ResolveInfo;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.IInterface;
import android.os.Looper;
import android.os.Message;
import android.os.RemoteException;
import android.util.Log;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import black.android.app.BRActivityManagerNative;
import black.android.app.BRIActivityManager;
import black.com.android.internal.BRRstyleable;
import top.niunaijun.blackbox.utils.SpaceLog;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.core.system.BProcessManagerService;
import top.niunaijun.blackbox.core.system.ProcessRecord;
import top.niunaijun.blackbox.core.system.pm.BPackageManagerService;
import top.niunaijun.blackbox.core.system.pm.PackageManagerCompat;
import top.niunaijun.blackbox.proxy.ProxyActivity;
import top.niunaijun.blackbox.proxy.ProxyManifest;
import top.niunaijun.blackbox.proxy.record.ProxyActivityRecord;
import top.niunaijun.blackbox.utils.ComponentUtils;
import top.niunaijun.blackbox.utils.Slog;
import top.niunaijun.blackbox.utils.compat.ActivityManagerCompat;

import static android.content.pm.PackageManager.GET_ACTIVITIES;


@SuppressWarnings({"deprecation", "unchecked"})
public class ActivityStack {
    public static final String TAG = "ActivityStack";

    private final ActivityManager mAms;
    private final Map<Integer, TaskRecord> mTasks = new LinkedHashMap<>();
    private final Set<ActivityRecord> mLaunchingActivities = new HashSet<>();
    /**
     * 1.11.1: set by startActivityLocked to the system task id when the start went into an existing guest task
     * (brought to front, onNewIntent, or a new activity on top of it); -1 when a new task was created. Read by
     * BActivityManagerService.startActivity for LauncherActivity, which brings the task to front from the foreground.
     */
    public static final ThreadLocal<Integer> sReuseTask = new ThreadLocal<>();
    /**
     * 1.11.2: true while BActivityManagerService.startActivity runs, i.e. for a start from OUTSIDE the guest (Mi
     * Parallel's launcher tile / LauncherActivity, a link or view intent handed in by the host). Starts made by the
     * guest itself (Activity.startActivity, a PendingIntent the guest sent) go through startActivityAms and are false.
     */
    public static final ThreadLocal<Boolean> sOutsideStart = new ThreadLocal<>();

    private static void reuse(TaskRecord task, ActivityInfo info, int userId, String how) {
        sReuseTask.set(task.id);
        try {
            SpaceLog.i("activity_reuse", info.packageName, userId, info.name + " -> existing task " + task.id + ": " + how);
        } catch (Throwable ignored) {
        }
    }

    public static final int LAUNCH_TIME_OUT = 0;
    /** 1.12: the started screen did not come up and nothing of Mi Parallel is visible -> "Tap to open" (BgStartFallback). */
    public static final int BG_START_CHECK = 1;
    private final Handler mHandler = new Handler(Looper.getMainLooper()) {
        @Override
        public void handleMessage(Message msg) {
            switch (msg.what) {
                case LAUNCH_TIME_OUT:
                    ActivityRecord record = (ActivityRecord) msg.obj;
                    if (record != null) {
                        mLaunchingActivities.remove(record);
                    }
                    break;
                case BG_START_CHECK:
                    ActivityRecord r = (ActivityRecord) msg.obj;
                    if (r != null && r.token == null && !r.finished && r.info != null && !BgStartFallback.hostVisible()) {
                        r.bgStartNotified = true;
                        BgStartFallback.post(r);
                    }
                    break;
                default:
                    break;
            }
        }
    };

    public ActivityStack() {
        mAms = (ActivityManager) BlackBoxCore.getContext().getSystemService(Context.ACTIVITY_SERVICE);
    }

    public boolean containsFlag(Intent intent, int flag) {
        return (intent.getFlags() & flag) != 0;
    }

    public int startActivitiesLocked(int userId, Intent[] intents, String[] resolvedTypes, IBinder resultTo, Bundle options) {
        if (intents == null) {
            throw new NullPointerException("intents is null");
        }
        if (resolvedTypes == null) {
            throw new NullPointerException("resolvedTypes is null");
        }
        if (intents.length != resolvedTypes.length) {
            throw new IllegalArgumentException("intents are length different than resolvedTypes");
        }
        for (int i = 0; i < intents.length; i++) {
            startActivityLocked(userId, intents[i], resolvedTypes[i], resultTo, null, -1, 0, options);
        }
        return 0;
    }

    public int startActivityLocked(int userId, Intent intent, String resolvedType, IBinder resultTo, String resultWho, int requestCode, int flags, Bundle options) {
        synchronized (mTasks) {
            synchronizeTasks();
        }

        ResolveInfo resolveInfo = BPackageManagerService.get().resolveActivity(intent, GET_ACTIVITIES, resolvedType, userId);
        if (resolveInfo == null || resolveInfo.activityInfo == null) {
            return 0;
        }
        Log.d(TAG, "startActivityLocked : " + resolveInfo.activityInfo);
        ActivityInfo activityInfo = resolveInfo.activityInfo;

        ActivityRecord sourceRecord = findActivityRecordByToken(userId, resultTo);
        if (sourceRecord == null) {
            resultTo = null;
        }
        TaskRecord sourceTask = null;
        if (sourceRecord != null) {
            sourceTask = sourceRecord.task;
        }

        String taskAffinity = ComponentUtils.getTaskAffinity(activityInfo);

        int launchModeFlags = 0;
        boolean singleTop = containsFlag(intent, Intent.FLAG_ACTIVITY_SINGLE_TOP) || activityInfo.launchMode == ActivityInfo.LAUNCH_SINGLE_TOP;
        boolean newTask = containsFlag(intent, Intent.FLAG_ACTIVITY_NEW_TASK);
        boolean clearTop = containsFlag(intent, Intent.FLAG_ACTIVITY_CLEAR_TOP);
        boolean clearTask = containsFlag(intent, Intent.FLAG_ACTIVITY_CLEAR_TASK);

        TaskRecord taskRecord = null;
        switch (activityInfo.launchMode) {
            case ActivityInfo.LAUNCH_SINGLE_TOP:
            case ActivityInfo.LAUNCH_MULTIPLE:
            case ActivityInfo.LAUNCH_SINGLE_TASK:
                taskRecord = findTaskRecordByTaskAffinityLocked(userId, taskAffinity);
                if (taskRecord == null && !newTask) {
                    taskRecord = sourceTask;
                }
                break;
            case ActivityInfo.LAUNCH_SINGLE_INSTANCE:
                taskRecord = findTaskRecordByTaskAffinityLocked(userId, taskAffinity);
                break;
        }

        
        if (taskRecord == null || taskRecord.needNewTask()) {
            return startActivityInNewTaskLocked(userId, intent, activityInfo, resultTo, launchModeFlags);
        }
        // 1.11.1: a task whose app process is gone (stopped, killed in the background) is still in recents and was
        // reused: the new activity was started through the dead process's thread/token and never appeared, while the
        // system restored the task's old screen (outside start of a stopped guest's other activity: first-run screen,
        // a link, a notification). Only a plain relaunch of the same root intent keeps the system's restore.
        ActivityRecord liveTop = taskRecord.getTopActivityRecord();
        boolean sameRootIntent = !(clearTop || singleTop || clearTask)
                && ComponentUtils.intentFilterEquals(taskRecord.rootIntent, intent)
                && taskRecord.rootIntent.getFlags() == intent.getFlags();
        // 1.11.2: "same root intent -> only bring the task to front" is Android's rule for a task whose ROOT ACTIVITY IS
        // STILL THERE. Android keeps the task's intent pointing at its effective root (the bottom activity that is not
        // finishing); the engine kept the intent of the task's first activity forever. Chromium browsers start through
        // a trampoline (Main -> ChromeTabbedActivity -> FirstRunActivity, Main and the tabbed activity finish), and the
        // first-run screen sends a ONE_SHOT PendingIntent for that same Main intent when the user finishes it. The engine
        // matched the long-gone Main and only moved the task to front: nothing was started, the first-run screen waited
        // for another activity to resume, the user tapped again, the one-shot PendingIntent answered START_CANCELED
        // (-96), Chromium then finished the first-run screen and the empty task dropped the user on Mi Parallel's home
        // (Brave "Start browsing", Chrome "Stay signed out"). Now a start made by the guest itself collapses into "task
        // to front" only while the root activity is alive; otherwise the activity is really started on top of the task.
        // A start from outside (Mi Parallel's tile = the phone launcher's icon tap) keeps the old behaviour: a launcher
        // tap of a running app restores its task as it is.
        boolean outside = Boolean.TRUE.equals(sOutsideStart.get());
        boolean rootAlive = rootActivityAlive(taskRecord);
        boolean sameRoot = sameRootIntent && (rootAlive || outside);
        if (sameRootIntent && !sameRoot) {
            try {
                SpaceLog.i("activity_reuse", activityInfo.packageName, userId, activityInfo.name + " -> task " + taskRecord.id
                        + ": root activity finished, started again on top (in-app start)");
            } catch (Throwable ignored) {
            }
        }
        if (!sameRoot && (liveTop == null || !processAlive(liveTop))) {
            synchronized (taskRecord.activities) {
                for (ActivityRecord a : taskRecord.activities) a.finished = true;
            }
            try {
                SpaceLog.i("activity_reuse", activityInfo.packageName, userId, activityInfo.name + " -> task " + taskRecord.id
                        + " belongs to a dead process; new task");
            } catch (Throwable ignored) {
            }
            return startActivityInNewTaskLocked(userId, intent, activityInfo, resultTo, launchModeFlags);
        }

        mAms.moveTaskToFront(taskRecord.id, 0);

        boolean notStartToFront = false;
        if (clearTop || singleTop || clearTask) {
            notStartToFront = true;
        }

        boolean startTaskToFront = !notStartToFront && sameRoot;

        if (startTaskToFront) {
            reuse(taskRecord, activityInfo, userId, "same root intent, task to front");
            return 0;
        }

        ActivityRecord topActivityRecord = taskRecord.getTopActivityRecord();
        ActivityRecord targetActivityRecord = findActivityRecordByComponentName(userId, ComponentUtils.toComponentName(activityInfo));
        ActivityRecord newIntentRecord = null;
        boolean ignore = false;

        if (clearTop) {
            if (targetActivityRecord != null) {
                
                synchronized (targetActivityRecord.task.activities) {
                    for (int i = targetActivityRecord.task.activities.size() - 1; i >= 0; i--) {
                        ActivityRecord next = targetActivityRecord.task.activities.get(i);
                        if (next != targetActivityRecord) {
                            next.finished = true;
                            Log.d(TAG, "makerFinish: " + next.component.toString());
                        } else {
                            if (singleTop) {
                                newIntentRecord = targetActivityRecord;
                            } else {
                                
                                targetActivityRecord.finished = true;
                            }
                            break;
                        }
                    }
                }
            }
        }

        if (singleTop && !clearTop) {
            if (ComponentUtils.intentFilterEquals(topActivityRecord.intent, intent)) {
                newIntentRecord = topActivityRecord;
            } else {
                synchronized (mLaunchingActivities) {
                    for (ActivityRecord launchingActivity : mLaunchingActivities) {
                        if (!launchingActivity.finished && launchingActivity.component.equals(intent.getComponent())) {
                            
                            ignore = true;
                        }
                    }
                }
            }
        }

        if (activityInfo.launchMode == ActivityInfo.LAUNCH_SINGLE_TASK && !clearTop) {
            if (ComponentUtils.intentFilterEquals(topActivityRecord.intent, intent)) {
                newIntentRecord = topActivityRecord;
            } else {
                ActivityRecord record = findActivityRecordByComponentName(userId, ComponentUtils.toComponentName(activityInfo));
                if (record != null) {
                    
                    newIntentRecord = record;
                    
                    synchronized (taskRecord.activities) {
                        for (int i = taskRecord.activities.size() - 1; i >= 0; i--) {
                            ActivityRecord next = taskRecord.activities.get(i);
                            if (next != record) {
                                next.finished = true;
                            } else {
                                break;
                            }
                        }
                    }
                }
            }
        }

        if (activityInfo.launchMode == ActivityInfo.LAUNCH_SINGLE_INSTANCE) {
            newIntentRecord = topActivityRecord;
        }

        
        if (clearTask && newTask) {
            for (ActivityRecord activity : taskRecord.activities) {
                activity.finished = true;
            }
            finishAllActivity(userId);
        }
        

        if (newIntentRecord != null) {
            reuse(taskRecord, activityInfo, userId, "onNewIntent to " + newIntentRecord.component.getShortClassName());
            deliverNewIntentLocked(newIntentRecord, intent);
            return 0;
        } else if (ignore) {
            reuse(taskRecord, activityInfo, userId, "already launching, ignored");
            return 0;
        }

        if (resultTo == null) {
            ActivityRecord top = taskRecord.getTopActivityRecord();
            if (top != null) {
                resultTo = top.token;
            }
        } else if (sourceTask != null) {
            ActivityRecord top = sourceTask.getTopActivityRecord();
            if (top != null) {
                resultTo = top.token;
            }
        }
        reuse(taskRecord, activityInfo, userId, "new activity on top of " + (topActivityRecord != null && topActivityRecord.component != null
                ? topActivityRecord.component.getShortClassName() : "?"));
        return startActivityInSourceTask(intent,
                resolvedType, resultTo, resultWho, requestCode, flags, options, userId, topActivityRecord, activityInfo, launchModeFlags);
    }

    /** 1.11.2: is the activity that the task's root intent started still in the task (created, not finished)? */
    private static boolean rootActivityAlive(TaskRecord task) {
        Intent root = task.rootIntent;
        if (root == null) return false;
        synchronized (task.activities) {
            for (ActivityRecord a : task.activities) {
                if (a == null || a.finished || a.intent == null) continue;
                if (a.intent == root || (ComponentUtils.intentFilterEquals(a.intent, root) && a.intent.getFlags() == root.getFlags())) {
                    return processAlive(a);
                }
            }
        }
        return false;
    }

    private static boolean processAlive(ActivityRecord r) {
        try {
            return r.processRecord != null && r.processRecord.appThread != null
                    && r.processRecord.appThread.asBinder().isBinderAlive()
                    && (r.processRecord.bActivityThread == null || r.processRecord.bActivityThread.asBinder().isBinderAlive());
        } catch (Throwable t) {
            return false;
        }
    }

    private void deliverNewIntentLocked(ActivityRecord activityRecord, Intent intent) {
        try {
            activityRecord.processRecord.bActivityThread.handleNewIntent(activityRecord.token, intent);
        } catch (RemoteException e) {
            e.printStackTrace();
        }
    }

    private Intent startActivityProcess(int userId, Intent intent, ActivityInfo
            info, ActivityRecord record) {
        ProxyActivityRecord stubRecord = new ProxyActivityRecord(userId, info, intent, record);
        ProcessRecord targetApp = BProcessManagerService.get().startProcessLocked(info.packageName, info.processName, userId, -1, Binder.getCallingPid());
        if (targetApp == null) {
            SpaceLog.e("launch_failed", info.packageName, userId, "could not create a process for " + info.name, null);
            throw new RuntimeException("Unable to create process, name:" + info.name);
        }
        return getStartStubActivityIntentInner(intent, targetApp.bpid, userId, stubRecord, info);
    }

    private int startActivityInNewTaskLocked(int userId, Intent intent, ActivityInfo
            activityInfo, IBinder resultTo, int launchMode) {
        ActivityRecord record = newActivityRecord(intent, activityInfo, resultTo, userId);
        Intent shadow = startActivityProcess(userId, intent, activityInfo, record);

        shadow.addFlags(Intent.FLAG_ACTIVITY_MULTIPLE_TASK);
        shadow.addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT);
        shadow.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        shadow.addFlags(launchMode);

        try {
            BlackBoxCore.getContext().startActivity(shadow);
        } catch (SecurityException se) {
            if (shadow.getClipData() == null) {
                SpaceLog.e("launch_failed", activityInfo.packageName, userId, "the system refused to start the stub activity", se);
                throw se;
            }
            // 1.12: a shared item Mi Parallel may not pass on; start the app anyway, without the item grant
            SpaceLog.i("share_into", activityInfo.packageName, userId, "shared item could not be passed on (" + se.getMessage() + "); opened without it");
            shadow.setClipData(null);
            shadow.removeFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            BlackBoxCore.getContext().startActivity(shadow);
        } catch (Throwable t) {
            SpaceLog.e("launch_failed", activityInfo.packageName, userId, "the system refused to start the stub activity", t);
            throw t;
        }
        return 0;
    }

    /**
     * 1.12: "Share to an app in Mi Parallel". The phone's share sheet grants the shared files to Mi Parallel's
     * share screen only for as long as that screen lives (an activity-owned grant). The app in the space receives the
     * item inside the stub intent's extras, which the system does not see, so the grant ended with the share screen
     * and the app could not read the file. For starts handed in by Mi Parallel itself (outside starts) the item URIs
     * are also put on the stub intent with the same grant flags, so the system grants them to the stub activity that
     * hosts the app's screen and they stay readable while that screen is open.
     */
    private static void carryUriGrants(Intent intent, Intent shadow) {
        try {
            if (!Boolean.TRUE.equals(sOutsideStart.get())) return;
            int grant = intent.getFlags() & (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            if (grant == 0) return;
            android.content.ClipData clip = intent.getClipData();
            android.net.Uri data = intent.getData();
            android.content.ClipData out = null;
            if (clip != null) {
                for (int i = 0; i < clip.getItemCount(); i++) {
                    android.net.Uri u = clip.getItemAt(i).getUri();
                    if (u == null || !"content".equals(u.getScheme())) continue;
                    if (out == null) out = new android.content.ClipData("mp", new String[]{"*/*"}, new android.content.ClipData.Item(u));
                    else out.addItem(new android.content.ClipData.Item(u));
                }
            }
            if (data != null && "content".equals(data.getScheme())) {
                if (out == null) out = new android.content.ClipData("mp", new String[]{"*/*"}, new android.content.ClipData.Item(data));
                else out.addItem(new android.content.ClipData.Item(data));
            }
            if (out == null) return;
            shadow.setClipData(out);
            shadow.addFlags(grant);
        } catch (Throwable t) {
            Slog.w(TAG, "carryUriGrants: " + t);
        }
    }

    private int startActivityInSourceTask(Intent intent, String resolvedType,
                                          IBinder resultTo, String resultWho, int requestCode, int flags,
                                          Bundle options,
                                          int userId, ActivityRecord sourceRecord, ActivityInfo activityInfo, int launchMode) {
        ActivityRecord selfRecord = newActivityRecord(intent, activityInfo, resultTo, userId);
        Intent shadow = startActivityProcess(userId, intent, activityInfo, selfRecord);
        shadow.setAction(UUID.randomUUID().toString());
        shadow.addFlags(launchMode);
        if (resultTo == null) {
            shadow.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        return realStartActivityLocked(sourceRecord.processRecord.appThread, shadow, resolvedType, resultTo, resultWho, requestCode, flags, options);
    }

    private int realStartActivityLocked(IInterface appThread, Intent intent, String resolvedType,
                                        IBinder resultTo, String resultWho, int requestCode, int flags,
                                        Bundle options) {
        try {
            flags &= ~ActivityManagerCompat.START_FLAG_DEBUG;
            flags &= ~ActivityManagerCompat.START_FLAG_NATIVE_DEBUGGING;
            flags &= ~ActivityManagerCompat.START_FLAG_TRACK_ALLOCATION;

            try {
                BRIActivityManager.get(BRActivityManagerNative.get().getDefault()).startActivity(appThread, BlackBoxCore.getHostPkg(), intent,
                        resolvedType, resultTo, resultWho, requestCode, flags, null, options);
            } catch (Throwable se) {
                Throwable c = se instanceof java.lang.reflect.InvocationTargetException ? se.getCause() : se;
                if (!(c instanceof SecurityException) || intent.getClipData() == null) throw se;
                // 1.12: see carryUriGrants - retry without the item grant
                intent.setClipData(null);
                intent.removeFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                BRIActivityManager.get(BRActivityManagerNative.get().getDefault()).startActivity(appThread, BlackBoxCore.getHostPkg(), intent,
                        resolvedType, resultTo, resultWho, requestCode, flags, null, options);
            }
        } catch (Throwable e) {
            SpaceLog.e("launch_failed", null, -1, "startActivity (source task) failed for " + intent.getComponent(), e);
        }
        return 0;
    }

    private ActivityRecord getTopActivityRecord() {
        synchronized (mTasks) {
            synchronizeTasks();
        }
        List<TaskRecord> tasks = new LinkedList<>(mTasks.values());
        if (tasks.isEmpty())
            return null;
        return tasks.get(tasks.size() - 1).getTopActivityRecord();
    }

    private Intent getStartStubActivityIntentInner(Intent intent, int vpid,
                                                   int userId, ProxyActivityRecord target,
                                                   ActivityInfo activityInfo) {
        Intent shadow = new Intent();
        TypedArray typedArray = null;
        try {
            Resources resources = PackageManagerCompat.getResources(BlackBoxCore.getContext(), activityInfo.applicationInfo);
            int id;
            if (activityInfo.theme != 0) {
                id = activityInfo.theme;
            } else {
                id = activityInfo.applicationInfo.theme;
            }
            assert resources != null;
            typedArray = resources.newTheme().obtainStyledAttributes(id, BRRstyleable.get().Window());
            boolean windowIsTranslucent = typedArray.getBoolean(BRRstyleable.get().Window_windowIsTranslucent(), false);
            if (windowIsTranslucent) {
                shadow.setComponent(new ComponentName(BlackBoxCore.getHostPkg(), ProxyManifest.TransparentProxyActivity(vpid)));
            } else {
                shadow.setComponent(new ComponentName(BlackBoxCore.getHostPkg(), ProxyManifest.getProxyActivity(vpid)));
            }
            Slog.d(TAG, activityInfo + ", windowIsTranslucent: " + windowIsTranslucent);
        } catch (Throwable e) {
            e.printStackTrace();
            shadow.setComponent(new ComponentName(BlackBoxCore.getHostPkg(), ProxyManifest.getProxyActivity(vpid)));
        } finally {
            if (typedArray != null) {
                typedArray.recycle();
            }
        }
        ProxyActivityRecord.saveStub(shadow, intent, target.mActivityInfo, target.mActivityRecord, target.mUserId);
        carryUriGrants(intent, shadow);
        SpaceLog.i("stub_activity", activityInfo.packageName, userId, activityInfo.name + " → " + shadow.getComponent().getShortClassName());
        return shadow;
    }

    private void finishAllActivity(int userId) {
        for (TaskRecord task : mTasks.values()) {
            for (ActivityRecord activity : task.activities) {
                if (activity.userId == userId) {
                    if (activity.finished) {
                        try {
                            activity.processRecord.bActivityThread.finishActivity(activity.token);
                        } catch (RemoteException ignored) {
                        }
                    }
                }
            }
        }
    }

    ActivityRecord newActivityRecord(Intent intent, ActivityInfo info, IBinder resultTo,
                                     int userId) {
        ActivityRecord targetRecord = ActivityRecord.create(intent, info, resultTo, userId);
        synchronized (mLaunchingActivities) {
            mLaunchingActivities.add(targetRecord);
            Message obtain = Message.obtain(mHandler, LAUNCH_TIME_OUT, targetRecord);
            mHandler.sendMessageDelayed(obtain, 2000);
            mHandler.sendMessageDelayed(Message.obtain(mHandler, BG_START_CHECK, targetRecord), 3000);
        }
        return targetRecord;
    }

    private ActivityRecord findActivityRecordByComponentName(int userId, ComponentName
            componentName) {
        ActivityRecord record = null;
        for (TaskRecord next : mTasks.values()) {
            if (userId == next.userId) {
                for (ActivityRecord activity : next.activities) {
                    if (activity.component.equals(componentName)) {
                        record = activity;
                        break;
                    }
                }
            }
        }
        return record;
    }

    private ActivityRecord findActivityRecordByToken(int userId, IBinder token) {
        ActivityRecord record = null;
        if (token != null) {
            for (TaskRecord next : mTasks.values()) {
                if (userId == next.userId) {
                    for (ActivityRecord activity : next.activities) {
                        if (activity.token == token) {
                            record = activity;
                            break;
                        }
                    }
                }
            }
        }
        return record;
    }

    private TaskRecord findTaskRecordByTaskAffinityLocked(int userId, String taskAffinity) {
        synchronized (mTasks) {
            for (TaskRecord next : mTasks.values()) {
                if (userId == next.userId && next.taskAffinity.equals(taskAffinity))
                    return next;
            }
            return null;
        }
    }

    private TaskRecord findTaskRecordByTokenLocked(int userId, IBinder token) {
        synchronized (mTasks) {
            for (TaskRecord next : mTasks.values()) {
                if (userId == next.userId) {
                    for (ActivityRecord activity : next.activities) {
                        if (activity.token == token) {
                            return next;
                        }
                    }
                }
            }
            return null;
        }
    }

    public void onActivityCreated(ProcessRecord processRecord, int taskId, IBinder
            token, ActivityRecord record) {
        synchronized (mLaunchingActivities) {
            mLaunchingActivities.remove(record);
            mHandler.removeMessages(LAUNCH_TIME_OUT, record);
            mHandler.removeMessages(BG_START_CHECK, record);
        }
        if (record.bgStartNotified) {
            record.bgStartNotified = false;
            BgStartFallback.cancel(record);
        }
        synchronized (mTasks) {
            synchronizeTasks();
            TaskRecord taskRecord = mTasks.get(taskId);
            if (taskRecord == null) {
                taskRecord = new TaskRecord(taskId, record.userId, ComponentUtils.getTaskAffinity(record.info));
                taskRecord.rootIntent = record.intent;
                mTasks.put(taskId, taskRecord);
            }
            record.token = token;
            record.processRecord = processRecord;
            record.task = taskRecord;
            taskRecord.addTopActivity(record);
            Log.d(TAG, "onActivityCreated : " + record.component.toString());
        }
    }

    public void onActivityResumed(int userId, IBinder token) {
        synchronized (mTasks) {
            synchronizeTasks();
            ActivityRecord activityRecord = findActivityRecordByToken(userId, token);
            if (activityRecord == null) {
                return;
            }
            Log.d(TAG, "onActivityResumed : " + activityRecord.component.toString());
            activityRecord.task.removeActivity(activityRecord);
            activityRecord.task.addTopActivity(activityRecord);
        }
    }

    public void onActivityDestroyed(int userId, IBinder token) {
        synchronized (mTasks) {
            synchronizeTasks();
            ActivityRecord activityRecord = findActivityRecordByToken(userId, token);
            if (activityRecord == null) {
                return;
            }
            activityRecord.finished = true;
            Log.d(TAG, "onActivityDestroyed : " + activityRecord.component.toString());
            activityRecord.task.removeActivity(activityRecord);
        }
    }

    public void onFinishActivity(int userId, IBinder token) {
        synchronized (mTasks) {
            synchronizeTasks();
            ActivityRecord activityRecord = findActivityRecordByToken(userId, token);
            if (activityRecord == null) {
                return;
            }
            activityRecord.finished = true;
            Log.d(TAG, "onFinishActivity : " + activityRecord.component.toString());
        }
    }

    public String getCallingPackage(IBinder token, int userId) {
        synchronized (mTasks) {
            synchronizeTasks();
            ActivityRecord activityRecordByToken = findActivityRecordByToken(userId, token);
            if (activityRecordByToken != null) {
                ActivityRecord resultTo = findActivityRecordByToken(userId, activityRecordByToken.resultTo);
                if (resultTo != null) {
                    return resultTo.info.packageName;
                }
            }
            return BlackBoxCore.getHostPkg();
        }
    }

    public ComponentName getCallingActivity(IBinder token, int userId) {
        synchronized (mTasks) {
            synchronizeTasks();
            ActivityRecord activityRecordByToken = findActivityRecordByToken(userId, token);
            if (activityRecordByToken != null) {
                ActivityRecord resultTo = findActivityRecordByToken(userId, activityRecordByToken.resultTo);
                if (resultTo != null) {
                    return resultTo.component;
                }
            }
            return new ComponentName(BlackBoxCore.getHostPkg(), ProxyActivity.P0.class.getName());
        }
    }

    @SuppressWarnings("deprecation")
    private void synchronizeTasks() {
        List<ActivityManager.RecentTaskInfo> recentTasks = mAms.getRecentTasks(100, 0);
        Map<Integer, TaskRecord> newTacks = new LinkedHashMap<>();
        for (int i = recentTasks.size() - 1; i >= 0; i--) {
            ActivityManager.RecentTaskInfo next = recentTasks.get(i);
            TaskRecord taskRecord = mTasks.get(next.id);
            if (taskRecord == null)
                continue;
            newTacks.put(next.id, taskRecord);
        }
        mTasks.clear();
        mTasks.putAll(newTacks);
    }
}
