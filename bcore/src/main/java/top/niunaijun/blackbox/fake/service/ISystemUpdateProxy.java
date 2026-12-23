package top.niunaijun.blackbox.fake.service;


import android.os.IBinder;

import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;


public class ISystemUpdateProxy extends BinderInvocationStub {
    public ISystemUpdateProxy() {
        super(BRServiceManager.get().getService("system_update"));
    }

    @Override
    protected Object getWho() {
        try {
            IBinder binder = BRServiceManager.get().getService("system_update");
            if (binder == null) return null;
            return Class.forName("android.os.ISystemUpdateManager$Stub")
                    .getMethod("asInterface", IBinder.class)
                    .invoke(null, binder);
        } catch (Throwable ignored) {
            return null;
        }
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        if (proxyInvocation != null) {
            replaceSystemService("system_update");
        }
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }
}
