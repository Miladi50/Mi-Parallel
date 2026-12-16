package top.niunaijun.blackbox.fake.service;

import android.content.Context;

import java.lang.reflect.Method;

import black.android.app.BRIAlarmManagerStub;
import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;


public class IAlarmManagerProxy extends BinderInvocationStub {

    public IAlarmManagerProxy() {
        super(BRServiceManager.get().getService(Context.ALARM_SERVICE));
    }

    @Override
    protected Object getWho() {
        return BRIAlarmManagerStub.get().asInterface(BRServiceManager.get().getService(Context.ALARM_SERVICE));
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService(Context.ALARM_SERVICE);
    }

    /**
     * 1.11: upstream answered every AlarmManager.set*() of a guest with "done" and dropped it: no guest alarm, reminder,
     * WorkManager/JobScheduler fallback alarm, or AlarmClock ever went off. Guest PendingIntents now point at the
     * engine (ProxyPendingReceiver / ProxyPendingActivity) and listener alarms call back into the guest's own process,
     * so the alarm is handed to the system for real, under the host's package name (the caller the system sees).
     */
    @ProxyMethod("set")
    public static class Set extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (args != null) {
                String guest = top.niunaijun.blackbox.app.BActivityThread.getAppPackageName();
                for (int i = 0; i < args.length; i++) {
                    if (args[i] instanceof String && guest != null && guest.equals(args[i])) args[i] = top.niunaijun.blackbox.BlackBoxCore.getHostPkg();
                }
            }
            try {
                return method.invoke(who, args);
            } catch (java.lang.reflect.InvocationTargetException e) {
                Throwable c = e.getCause() != null ? e.getCause() : e;
                if (c instanceof SecurityException || c instanceof IllegalArgumentException || c instanceof IllegalStateException) {
                    top.niunaijun.blackbox.utils.SpaceLog.w("alarm_refused", top.niunaijun.blackbox.app.BActivityThread.getAppPackageName(),
                            top.niunaijun.blackbox.app.BActivityThread.getUserId(), "alarm refused by the system: " + c.getMessage(), null);
                    return null;
                }
                throw c;
            }
        }
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }
}
