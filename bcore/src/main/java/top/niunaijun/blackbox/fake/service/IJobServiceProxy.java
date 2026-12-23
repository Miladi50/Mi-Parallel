package top.niunaijun.blackbox.fake.service;

import android.app.job.JobInfo;
import android.content.Context;
import android.os.IBinder;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

import black.android.app.job.BRIJobSchedulerStub;
import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.utils.Slog;
import top.niunaijun.blackbox.utils.SpaceLog;

/**
 * IJobScheduler for guests.
 *
 * <p>Mi Parallel 1.11 rewrite. The inherited hook assumed {@code schedule(JobInfo)} / {@code cancel(int)}, i.e. the
 * JobInfo or job id at args[0]. Android 14 added job namespaces: {@code schedule(String namespace, JobInfo)},
 * {@code enqueue(String namespace, JobInfo, JobWorkItem)}, {@code cancel(String namespace, int jobId)} — args[0] is the
 * (usually null) namespace. The old hook then logged "args[0] is null, returning RESULT_FAILURE" and refused EVERY job
 * on Android 14+ (seen 8x per second from Chrome Beta in the 1.10 device report), so WorkManager, Firebase, sync and
 * background downloads of every guest never ran, and the guest was told RESULT_FAILURE for no reason. The arguments are
 * now found by type, whatever their position, on every Android version.
 */
public class IJobServiceProxy extends BinderInvocationStub {
    public static final String TAG = "JobServiceStub";

    public IJobServiceProxy() {
        super(BRServiceManager.get().getService(Context.JOB_SCHEDULER_SERVICE));
    }

    @Override
    protected Object getWho() {
        IBinder jobScheduler = BRServiceManager.get().getService("jobscheduler");
        return BRIJobSchedulerStub.get().asInterface(jobScheduler);
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService(Context.JOB_SCHEDULER_SERVICE);
    }

    static int indexOf(Object[] args, Class<?> type) {
        if (args == null) return -1;
        for (int i = 0; i < args.length; i++) if (type.isInstance(args[i])) return i;
        return -1;
    }

    static int lastInt(Object[] args) {
        if (args == null) return -1;
        for (int i = args.length - 1; i >= 0; i--) if (args[i] instanceof Integer) return i;
        return -1;
    }

    static Object invokeOrFail(Object who, Method method, Object[] args, String what, Object failure) throws Throwable {
        try {
            return method.invoke(who, args);
        } catch (InvocationTargetException e) {
            Throwable c = e.getCause() != null ? e.getCause() : e;
            if (c instanceof SecurityException || c instanceof IllegalArgumentException || c instanceof IllegalStateException) {
                SpaceLog.w("job_refused", BActivityThread.getAppPackageName(), BActivityThread.getUserId(),
                        what + " refused by the system: " + c.getMessage(), null);
                return failure;
            }
            throw c;
        }
    }

    /** schedule / enqueue / scheduleAsPackage: the JobInfo is pointed at the engine's job service for this process. */
    @ProxyMethod("schedule")
    public static class Schedule extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            int i = indexOf(args, JobInfo.class);
            if (i < 0) return method.invoke(who, args);
            JobInfo jobInfo = (JobInfo) args[i];
            try {
                JobInfo proxy = BlackBoxCore.getBJobManager().schedule(jobInfo);
                if (proxy != null) args[i] = proxy;
            } catch (Throwable t) {
                Slog.w(TAG, "schedule: engine mapping failed: " + t);
            }
            return invokeOrFail(who, method, args, method.getName() + " job " + jobInfo.getId(), 0 /* RESULT_FAILURE */);
        }
    }

    @ProxyMethod("enqueue")
    public static class Enqueue extends Schedule {
    }

    @ProxyMethod("scheduleAsPackage")
    public static class ScheduleAsPackage extends Schedule {
    }

    @ProxyMethod("cancel")
    public static class Cancel extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            int i = lastInt(args);
            if (i >= 0) {
                try {
                    top.niunaijun.blackbox.entity.AppConfig cfg = BActivityThread.getAppConfig();
                    if (cfg != null) {
                        args[i] = BlackBoxCore.getBJobManager().cancel(cfg.processName, (Integer) args[i]);
                    }
                } catch (Throwable t) {
                    Slog.w(TAG, "cancel: engine mapping failed: " + t);
                }
            }
            return invokeOrFail(who, method, args, "cancel", null);
        }
    }

    /**
     * cancelAll() cancels every job of the CALLING UID — the host's, i.e. the jobs of every guest in every space and
     * of the engine. A guest's cancelAll now only clears the engine's records for that guest's process.
     */
    @ProxyMethod("cancelAll")
    public static class CancelAll extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                top.niunaijun.blackbox.entity.AppConfig cfg = BActivityThread.getAppConfig();
                if (cfg != null) {
                    BlackBoxCore.getBJobManager().cancelAll(cfg.processName);
                }
            } catch (Throwable t) {
                Slog.w(TAG, "cancelAll: " + t);
            }
            return null;
        }
    }

    @ProxyMethod("cancelAllInNamespace")
    public static class CancelAllInNamespace extends CancelAll {
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }
}
