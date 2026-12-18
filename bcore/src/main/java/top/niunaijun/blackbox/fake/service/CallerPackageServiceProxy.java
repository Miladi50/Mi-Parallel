package top.niunaijun.blackbox.fake.service;

import android.os.IBinder;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.utils.SpaceLog;

/**
 * Mi Parallel 1.11 — system services that check "the package named in the call belongs to the calling uid".
 *
 * <p>A guest passes its own package name; the caller the system sees is Mi Parallel's uid, so these services refuse
 * the call with a SecurityException that the app never expects (it is its own package): ClipboardManager
 * (copy/paste in every app), UiModeManager.setApplicationNightMode (AppCompat dark-mode switch on Android 12+),
 * GameManager.getGameMode (Unity and other game engines on Android 12+), CredentialManager (passkeys and
 * "Sign in with Google" on Android 14+), GrammaticalInflectionManager (Android 14+). Found by comparing our hooked
 * services with Mikan and Blacks-BlackBox (Apache-2.0), which carry dedicated proxies for some of them; this is one
 * generic proxy instead. Every guest package in the arguments becomes Mi Parallel's own (the identity the system
 * already sees), and a refusal still left comes back as the method's empty value with one log line.
 */
public class CallerPackageServiceProxy extends BinderInvocationStub {
    private static final Set<String> LOGGED = Collections.synchronizedSet(new HashSet<>());
    private final String mService;
    private final String mStubClass;

    public CallerPackageServiceProxy(String service, String stubClass) {
        super(BRServiceManager.get().getService(service));
        mService = service;
        mStubClass = stubClass;
    }

    /** Null when the service does not exist on this Android version (then it is simply not hooked). */
    public static CallerPackageServiceProxy create(String service, String stubClass) {
        try {
            if (BRServiceManager.get().getService(service) == null) return null;
            Class.forName(stubClass);
            return new CallerPackageServiceProxy(service, stubClass);
        } catch (Throwable t) {
            return null;
        }
    }

    @Override
    protected Object getWho() {
        try {
            IBinder b = BRServiceManager.get().getService(mService);
            return Class.forName(mStubClass).getMethod("asInterface", IBinder.class).invoke(null, b);
        } catch (Throwable t) {
            return null;
        }
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService(mService);
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        if (args != null) {
            String guest = BActivityThread.getAppPackageName();
            String host = BlackBoxCore.getHostPkg();
            for (int i = 0; i < args.length; i++) {
                if (args[i] instanceof String && guest != null && guest.equals(args[i])) args[i] = host;
            }
        }
        try {
            return super.invoke(proxy, method, args);
        } catch (Throwable t) {
            Throwable c = t;
            while ((c instanceof InvocationTargetException) && c.getCause() != null) c = c.getCause();
            if (c instanceof SecurityException) {
                String key = mService + "." + method.getName();
                if (LOGGED.add(key)) {
                    SpaceLog.w("service_refused", BActivityThread.getAppPackageName(), BActivityThread.getUserId(),
                            key + " refused: " + c.getMessage(), null);
                }
                return IActivityManagerProxy.safeDefault(method, method.getName());
            }
            throw c;
        }
    }
}
