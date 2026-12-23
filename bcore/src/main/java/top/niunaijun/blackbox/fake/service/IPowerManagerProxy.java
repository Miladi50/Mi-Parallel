package top.niunaijun.blackbox.fake.service;

import android.content.Context;

import black.android.os.BRIPowerManagerStub;
import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.core.env.SpaceUiConfig;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.service.base.ValueMethodProxy;
import top.niunaijun.blackbox.utils.MethodParameterUtils;

import java.lang.reflect.Method;


public class IPowerManagerProxy extends BinderInvocationStub {
    public IPowerManagerProxy() {
        super(BRServiceManager.get().getService(Context.POWER_SERVICE));
    }

    @Override
    protected Object getWho() {
        return BRIPowerManagerStub.get().asInterface(BRServiceManager.get().getService(Context.POWER_SERVICE));
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService(Context.POWER_SERVICE);
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    private static class WakeLockHook extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (SpaceUiConfig.isBlockWakelocks()) {
                return 0;
            }
            MethodParameterUtils.replaceFirstUid(args);
            MethodParameterUtils.replaceFirstAppPkg(args);
            try {
                return method.invoke(who, args);
            } catch (Throwable ignored) {
                return 0;
            }
        }
    }

    @Override
    protected void onBindMethod() {
        super.onBindMethod();
        addMethodHook(new WakeLockHook() { @Override public String getMethodName() { return "acquireWakeLock"; } });
        addMethodHook(new WakeLockHook() { @Override public String getMethodName() { return "acquireWakeLockWithUid"; } });
        addMethodHook(new WakeLockHook() { @Override public String getMethodName() { return "releaseWakeLock"; } });
        addMethodHook(new WakeLockHook() { @Override public String getMethodName() { return "updateWakeLockWorkSource"; } });
        addMethodHook(new ValueMethodProxy("isWakeLockLevelSupported", true));
    }
}
