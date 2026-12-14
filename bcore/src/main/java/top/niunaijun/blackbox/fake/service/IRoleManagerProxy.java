package top.niunaijun.blackbox.fake.service;

import java.lang.reflect.Method;
import java.util.Collections;

import black.android.app.role.BRIRoleManagerStub;
import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Mi Parallel 1.6 — proxy for the system "role" service (android.app.role.IRoleManager), API 29+.
 *
 * <p>Browsers ask RoleManager whether they are the default browser (RoleManager.isRoleHeld(ROLE_BROWSER)) during
 * start-up: Firefox does it in its onboarding (Browsers.kt), Chromium in its default-browser promo. The real
 * RoleManagerService checks that the package in the call belongs to the calling uid; inside the space the caller is
 * Mi Parallel's uid and the package is the guest's, so it threw
 * {@code SecurityException: Package org.mozilla.firefox does not belong to 10740} and Firefox crashed on every start.
 *
 * <p>A cloned app can never hold a system role (default browser, SMS, dialer, home, …): the phone's role holders are
 * real apps outside the space. So for a guest package the honest answer is "not held". Calls about other packages
 * pass through; any SecurityException from a pass-through call is answered with the matching empty value
 * (false / empty list / null) instead of crashing the guest. Substitution only, nothing is denied to the real phone.
 */
public class IRoleManagerProxy extends BinderInvocationStub {
    public static final String TAG = "IRoleManagerProxy";
    private static final String NAME = "role"; // Context.ROLE_SERVICE

    public IRoleManagerProxy() {
        super(BRServiceManager.get().getService(NAME));
    }

    @Override
    protected Object getWho() {
        return BRIRoleManagerStub.get().asInterface(BRServiceManager.get().getService(NAME));
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService(NAME);
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    /** True when the call names a package other than Mi Parallel itself, i.e. a guest. */
    private static boolean namesGuest(Object[] args) {
        if (args == null) return false;
        String host = BlackBoxCore.getHostPkg();
        for (int i = 1; i < args.length; i++) { // args[0] is the role name
            if (args[i] instanceof String && ((String) args[i]).indexOf('.') > 0 && !((String) args[i]).equals(host)) {
                return true;
            }
        }
        return false;
    }

    static Object emptyFor(Method method) {
        Class<?> r = method.getReturnType();
        if (r == boolean.class) return false;
        if (r == int.class) return 0;
        if (r == long.class) return 0L;
        if (java.util.List.class.isAssignableFrom(r)) return Collections.emptyList();
        return null;
    }

    static Object passThrough(Object who, Method method, Object[] args) throws Throwable {
        try {
            return method.invoke(who, args);
        } catch (java.lang.reflect.InvocationTargetException e) {
            Throwable c = e.getCause();
            if (c instanceof SecurityException) {
                Slog.d(TAG, method.getName() + " refused by the system for the space: " + c.getMessage());
                return emptyFor(method);
            }
            throw c != null ? c : e;
        } catch (SecurityException e) {
            return emptyFor(method);
        }
    }

    @ProxyMethod("isRoleHeldAsUser")
    public static class IsRoleHeldAsUser extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (namesGuest(args)) return false;
            return passThrough(who, method, args);
        }
    }

    // API 29 name of the same call
    @ProxyMethod("isRoleHeld")
    public static class IsRoleHeld extends IsRoleHeldAsUser {
    }

    @ProxyMethod("getRoleHoldersAsUser")
    public static class GetRoleHoldersAsUser extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return passThrough(who, method, args);
        }
    }

    @ProxyMethod("isRoleAvailable")
    public static class IsRoleAvailable extends GetRoleHoldersAsUser {
    }

    @ProxyMethod("getDefaultApplicationAsUser")
    public static class GetDefaultApplicationAsUser extends GetRoleHoldersAsUser {
    }

    @ProxyMethod("getBrowserRoleHolder")
    public static class GetBrowserRoleHolder extends GetRoleHoldersAsUser {
    }

    @ProxyMethod("getSmsRoleHolder")
    public static class GetSmsRoleHolder extends GetRoleHoldersAsUser {
    }

    @ProxyMethod("getHeldRolesFromController")
    public static class GetHeldRolesFromController extends GetRoleHoldersAsUser {
    }

    @ProxyMethod("getRoleHoldersFromController")
    public static class GetRoleHoldersFromController extends GetRoleHoldersAsUser {
    }
}
