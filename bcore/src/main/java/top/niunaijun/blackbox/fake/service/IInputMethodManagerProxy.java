package top.niunaijun.blackbox.fake.service;

import android.content.Context;
import android.os.IBinder;

import java.lang.reflect.Method;

import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.fake.hook.ScanClass;


@ScanClass(IInputMethodManagerProxy.class)
public class IInputMethodManagerProxy extends BinderInvocationStub {
    public static final String TAG = "IInputMethodManagerProxy";

    public IInputMethodManagerProxy() {
        super(BRServiceManager.get().getService(Context.INPUT_METHOD_SERVICE));
    }

    @Override
    protected Object getWho() {
        try {
            IBinder b = BRServiceManager.get().getService(Context.INPUT_METHOD_SERVICE);
            if (b == null) return null;
            return Class.forName("com.android.internal.view.IInputMethodManager$Stub")
                    .getMethod("asInterface", IBinder.class)
                    .invoke(null, b);
        } catch (Throwable t) {
            return null;
        }
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService(Context.INPUT_METHOD_SERVICE);
        // Best-effort: replace cached singleton / API 34+ global invoker reference if already initialized.
        try {
            Class<?> immCls = Class.forName("android.view.inputmethod.InputMethodManager");
            java.lang.reflect.Field instField = immCls.getDeclaredField("sInstance");
            instField.setAccessible(true);
            Object imm = instField.get(null);
            if (imm != null) {
                java.lang.reflect.Field svcField = immCls.getDeclaredField("mService");
                svcField.setAccessible(true);
                svcField.set(imm, proxyInvocation);
            }
        } catch (Throwable ignored) {
        }
        try {
            Class<?> invCls = Class.forName("android.view.inputmethod.IInputMethodManagerGlobalInvoker");
            java.lang.reflect.Field cacheField = invCls.getDeclaredField("sServiceCache");
            cacheField.setAccessible(true);
            cacheField.set(null, proxyInvocation);
        } catch (Throwable ignored) {
        }
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    @ProxyMethod("startInputOrWindowGainedFocus")
    public static class StartInputOrWindowGainedFocus extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (args != null && android.os.Build.VERSION.SDK_INT >= 26
                    && top.niunaijun.blackbox.core.env.SpaceUiConfig.isIncognitoKeyboard()) {
                for (Object arg : args) {
                    if (arg instanceof android.view.inputmethod.EditorInfo) {
                        android.view.inputmethod.EditorInfo ei = (android.view.inputmethod.EditorInfo) arg;
                        ei.imeOptions |= android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING;
                    }
                }
            }
            return method.invoke(who, args);
        }
    }
}
