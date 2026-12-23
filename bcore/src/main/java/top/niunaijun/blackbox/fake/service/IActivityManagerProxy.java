package top.niunaijun.blackbox.fake.service;

import android.Manifest;
import android.app.ActivityManager;
import android.app.IServiceConnection;
import android.content.ComponentName;
import android.content.Context;
import android.content.IIntentReceiver;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.content.pm.ResolveInfo;
import android.os.IBinder;
import android.os.IInterface;
import android.util.Log;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Objects;

import black.android.app.BRActivityManagerNative;
import black.android.app.BRActivityManagerOreo;
import black.android.app.BRLoadedApkReceiverDispatcher;
import black.android.app.BRLoadedApkReceiverDispatcherInnerReceiver;
import black.android.app.BRLoadedApkServiceDispatcher;
import black.android.app.BRLoadedApkServiceDispatcherInnerConnection;
import black.android.content.BRContentProviderNative;
import black.android.content.pm.BRUserInfo;
import black.android.util.BRSingleton;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.core.env.AppSystemEnv;
import top.niunaijun.blackbox.entity.AppConfig;
import top.niunaijun.blackbox.entity.am.RunningAppProcessInfo;
import top.niunaijun.blackbox.entity.am.RunningServiceInfo;
import top.niunaijun.blackbox.fake.delegate.ContentProviderDelegate;
import top.niunaijun.blackbox.fake.delegate.InnerReceiverDelegate;
import top.niunaijun.blackbox.fake.delegate.ServiceConnectionDelegate;
import top.niunaijun.blackbox.fake.frameworks.BActivityManager;
import top.niunaijun.blackbox.fake.frameworks.BPackageManager;
import top.niunaijun.blackbox.fake.hook.ClassInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.fake.hook.ScanClass;
import top.niunaijun.blackbox.fake.service.base.PkgMethodProxy;
import top.niunaijun.blackbox.fake.service.context.providers.ContentProviderStub;
import top.niunaijun.blackbox.proxy.ProxyManifest;
import top.niunaijun.blackbox.proxy.record.ProxyBroadcastRecord;
import top.niunaijun.blackbox.proxy.record.ProxyPendingRecord;
import top.niunaijun.blackbox.utils.MethodParameterUtils;
import top.niunaijun.blackbox.utils.Reflector;
import top.niunaijun.blackbox.utils.compat.ActivityManagerCompat;
import top.niunaijun.blackbox.utils.compat.BuildCompat;
import top.niunaijun.blackbox.utils.compat.ParceledListSliceCompat;
import top.niunaijun.blackbox.utils.compat.TaskDescriptionCompat;
import top.niunaijun.blackbox.utils.Slog;

import static android.content.Context.RECEIVER_EXPORTED;
import static android.content.Context.RECEIVER_NOT_EXPORTED;
import static android.content.pm.PackageManager.GET_META_DATA;
import static android.content.pm.PackageManager.PERMISSION_GRANTED;


@ScanClass(ActivityManagerCommonProxy.class)
public class IActivityManagerProxy extends ClassInvocationStub {
    public static final String TAG = "ActivityManagerStub";

    @Override
    protected Object getWho() {
        Object iActivityManager = null;
        if (BuildCompat.isOreo()) {
            iActivityManager = BRActivityManagerOreo.get().IActivityManagerSingleton();
        } else if (BuildCompat.isL()) {
            iActivityManager = BRActivityManagerNative.get().gDefault();
        }
        return BRSingleton.get(iActivityManager).get();
    }

    @Override
    protected void inject(Object base, Object proxy) {
        Object iActivityManager = null;
        if (BuildCompat.isOreo()) {
            iActivityManager = BRActivityManagerOreo.get().IActivityManagerSingleton();
        } else if (BuildCompat.isL()) {
            iActivityManager = BRActivityManagerNative.get().gDefault();
        }
        BRSingleton.get(iActivityManager)._set_mInstance(proxy);
    }

    @Override
    public boolean isBadEnv() {
        return getProxyInvocation() != getWho();
    }

    @Override
    protected void onBindMethod() {
        super.onBindMethod();
        addMethodHook(new PkgMethodProxy("getAppStartMode"));
        addMethodHook(new PkgMethodProxy("setAppLockedVerifying"));
        addMethodHook(new PkgMethodProxy("reportJunkFromApp"));
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        try {
            return super.invoke(proxy, method, args);
        } catch (SecurityException e) {
            
            String methodName = method.getName();
            Slog.w(TAG, "ActivityManager invoke: SecurityException in " + methodName + ", returning safe default", e);
            
            
            // 1.8: the default must match the method's return type. Returning null for an int (getUidProcessState,
            // bindServiceInstance) made the framework's proxy throw "NullPointerException: Expected to unbox a 'int'
            // primitive type but was returned null" inside the guest — Google Play services in the space crashed that
            // way in ActivityManager.getUidImportance.
            return safeDefault(method, methodName);
        } catch (Exception e) {
            Slog.e(TAG, "ActivityManager invoke: Unexpected error in " + method.getName(), e);
            throw e;
        }
    }

    /** 1.8: a value of the method's own return type for a call the system refused. */
    static Object safeDefault(Method method, String methodName) {
        Class<?> rt = method.getReturnType();
        if (rt == void.class) return null;
        if (rt == boolean.class) {
            return methodName.startsWith("stop") || methodName.startsWith("unbind");
        }
        if (rt == int.class) {
            // getUidProcessState: PROCESS_STATE_NONEXISTENT (20) = "not running", never a crash
            if ("getUidProcessState".equals(methodName)) return 20;
            return 0;
        }
        if (rt == long.class) return 0L;
        if (rt == float.class) return 0f;
        if (rt == double.class) return 0d;
        if (rt == short.class) return (short) 0;
        if (rt == byte.class) return (byte) 0;
        if (rt == char.class) return (char) 0;
        if (rt == java.util.List.class) return new java.util.ArrayList<>();
        if (rt.isArray()) return java.lang.reflect.Array.newInstance(rt.getComponentType(), 0);
        return null;
    }

    /**
     * 1.8: getUidProcessState(uid, callingPackage) — the system checks that callingPackage belongs to the caller's uid,
     * so a guest's own package name was refused (Google Play services' location service crashed on it).
     */
    @ProxyMethod("getUidProcessState")
    public static class GetUidProcessState extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (args != null) {
                for (int i = 0; i < args.length; i++) {
                    if (args[i] instanceof String) args[i] = BlackBoxCore.getHostPkg();
                }
            }
            try {
                return method.invoke(who, args);
            } catch (java.lang.reflect.InvocationTargetException e) {
                return 20; // PROCESS_STATE_NONEXISTENT
            }
        }
    }

    @ProxyMethod("getContentProvider")
    public static class GetContentProvider extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            int authIndex = getAuthIndex();
            Object auth = args[authIndex];
            Object content = null;

            if (auth instanceof String) {
                if (ProxyManifest.isProxy((String) auth)) {
                    return method.invoke(who, args);
                }

                if (BuildCompat.isQ()) {
                    args[1] = BlackBoxCore.getHostPkg();
                }

                if (auth.equals("settings")
                        || auth.equals("media")
                        || auth.equals("telephony")
                        || ((String) auth).contains("com.google.android.gms")
                        || ((String) auth).contains("com.android.vending")
                        || ((String) auth).contains("com.google.android.gsf")
                        || auth.equals("com.google.android.gms.chimera")
                        || auth.equals("com.huawei.android.launcher.settings")
                        || auth.equals("com.hihonor.android.launcher.settings")
                        // 1.12: files shared into the space from a phone app are copied by Mi Parallel and served by
                        // its own provider (ShareCopyProvider): the phone app's provider is not reachable from the space.
                        || auth.equals(BlackBoxCore.getHostPkg() + ".sharecopy")) {
                    content = method.invoke(who, args);
                    ContentProviderDelegate.update(content, (String) auth);
                    return content;
                } else {
                    

                    ProviderInfo providerInfo = BlackBoxCore.getBPackageManager()
                            .resolveContentProvider(
                                    (String) auth, GET_META_DATA, BActivityThread.getUserId());
                    if (providerInfo == null) {
                        
                        return null;
                    }

                    
                    IBinder providerBinder = null;
                    if (BActivityThread.getAppPid() != -1) {
                        AppConfig appConfig = BlackBoxCore.getBActivityManager()
                                .initProcess(
                                        providerInfo.packageName,
                                        providerInfo.processName,
                                        BActivityThread.getUserId());
                        if (appConfig == null) {
                            return null;
                        }
                        if (appConfig.bpid != BActivityThread.getAppPid()) {
                            providerBinder = BlackBoxCore.getBActivityManager()
                                    .acquireContentProviderClient(providerInfo);
                        }
                        args[authIndex] = ProxyManifest.getProxyAuthorities(appConfig.bpid);
                        args[getUserIndex()] = BlackBoxCore.getHostUserId();
                    }
                    if (providerBinder == null)
                        return null;

                    content = method.invoke(who, args);
                    Reflector.with(content).field("info").set(providerInfo);
                    Reflector.with(content)
                            .field("provider")
                            .set(
                                    new ContentProviderStub()
                                            .wrapper(
                                                    BRContentProviderNative.get().asInterface(providerBinder),
                                                    providerInfo.packageName));
                }

                return content;
            }
            return method.invoke(who, args);
        }

        protected int getAuthIndex() {
            
            if (BuildCompat.isQ()) {
                return 2;
            } else {
                return 1;
            }
        }

        protected int getUserIndex() {
            return getAuthIndex() + 1;
        }
    }

    @ProxyMethod("startService")
    public static class StartService extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Intent intent = (Intent) args[1];
            String resolvedType = (String) args[2];
            ResolveInfo resolveInfo = BlackBoxCore.getBPackageManager().resolveService(intent, 0, resolvedType, BActivityThread.getUserId());
            if (resolveInfo == null) {
                return method.invoke(who, args);
            }

            int requireForegroundIndex = getRequireForeground();
            boolean requireForeground = false;
            if (requireForegroundIndex != -1) {
                requireForeground = (boolean) args[requireForegroundIndex];
            }
            return BlackBoxCore.getBActivityManager().startService(intent, resolvedType, requireForeground, BActivityThread.getUserId());
        }

        public int getRequireForeground() {
            if (BuildCompat.isOreo()) {
                return 3;
            }
            return -1;
        }
    }

    @ProxyMethod("stopService")
    public static class StopService extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                Intent intent = (Intent) args[1];
                String resolvedType = (String) args[2];
                
                                        
                        if (intent != null && intent.getComponent() != null) {
                            String servicePackage = intent.getComponent().getPackageName();
                            String currentPackage = BActivityThread.getAppPackageName();

                            
                            if (!servicePackage.equals(currentPackage)) {
                                Slog.w(TAG, "StopService: Attempting to stop service from different package: " +
                                        servicePackage + " (current: " + currentPackage + "), returning false");
                                return false;
                            }
                        }
                
                return BlackBoxCore.getBActivityManager().stopService(intent, resolvedType, BActivityThread.getUserId());
            } catch (SecurityException e) {
                Slog.w(TAG, "StopService: SecurityException caught, returning false", e);
                return false;
            } catch (Exception e) {
                Slog.e(TAG, "StopService: Error stopping service", e);
                return false;
            }
        }
    }

    @ProxyMethod("stopServiceToken")
    public static class StopServiceToken extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                ComponentName componentName = (ComponentName) args[0];
                IBinder token = (IBinder) args[1];
                
                                        
                        if (componentName != null) {
                            String servicePackage = componentName.getPackageName();
                            String currentPackage = BActivityThread.getAppPackageName();

                            
                            if (!servicePackage.equals(currentPackage)) {
                                Slog.w(TAG, "StopServiceToken: Attempting to stop service from different package: " +
                                        servicePackage + " (current: " + currentPackage + "), returning true");
                                return true;
                            }
                        }
                
                BlackBoxCore.getBActivityManager().stopServiceToken(componentName, token, BActivityThread.getUserId());
                return true;
            } catch (SecurityException e) {
                Slog.w(TAG, "StopServiceToken: SecurityException caught, returning true", e);
                return true;
            } catch (Exception e) {
                Slog.e(TAG, "StopServiceToken: Error stopping service token", e);
                return true;
            }
        }
    }

    @ProxyMethod("setActivityLocusContext")
    public static class SetActivityLocusContext extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                                        
                        if (args != null && args.length >= 2) {
                            String targetPackage = (String) args[1];
                            String currentPackage = BActivityThread.getAppPackageName();

                            
                            if (targetPackage != null && !targetPackage.equals(currentPackage)) {
                                Slog.w(TAG, "SetActivityLocusContext: Attempting to set locus context for different package: " +
                                        targetPackage + " (current: " + currentPackage + "), returning success");
                                return null; 
                            }
                        }
                
                
                return method.invoke(who, args);
            } catch (SecurityException e) {
                Slog.w(TAG, "SetActivityLocusContext: SecurityException caught, returning success", e);
                return null; 
            } catch (Exception e) {
                Slog.e(TAG, "SetActivityLocusContext: Error setting locus context", e);
                return null; 
            }
        }
    }

    public static Object BindServiceCommon(Object who, Method method, Object[] args,int callingPackageIndex) throws Throwable {
        return BindServiceCommon(who, method, args, callingPackageIndex, -1);
    }

    public static Object BindServiceCommon(Object who, Method method, Object[] args, int callingPackageIndex, int instanceNameIndex) throws Throwable {
        String inst = instanceNameIndex >= 0 && instanceNameIndex < args.length && args[instanceNameIndex] instanceof String
                ? (String) args[instanceNameIndex] : null;
        return BindServiceCommon(who, method, args, callingPackageIndex, instanceNameIndex, inst);
    }

    /** @param instanceName the bind's instance name (bindIsolatedService / bindServiceInstance), null when none. */
    public static Object BindServiceCommon(Object who, Method method, Object[] args, int callingPackageIndex, int instanceNameIndex,
                                           String instanceName) throws Throwable {
        try {
            Intent intent = (Intent) args[2];
            String resolvedType = (String) args[3];
            IServiceConnection connection = (IServiceConnection) args[4];

            
            if (intent == null) {
                Slog.w(TAG, "BindServiceCommon: Intent is null, proceeding with original call");
                return method.invoke(who, args);
            }

            

            int userId = intent.getIntExtra("_B_|_UserId", -1);
            userId = userId == -1 ? BActivityThread.getUserId() : userId;
            ResolveInfo resolveInfo = BlackBoxCore.getBPackageManager().resolveService(intent, 0, resolvedType, userId);
            // 1.7: binds to Google Play (licensing, licence report, billing, referrer, integrity) go to the phone's
            // real Play Store, never to a Play copy inside the space (which crash-loops, so the bind hung). Same
            // intent, same connection; the system attributes it to Mi Parallel. See HostPlayRoute.
            String resolvedPkg = resolveInfo != null && resolveInfo.serviceInfo != null ? resolveInfo.serviceInfo.packageName : null;
            // 1.11: Play Games sign-in when Google Play services is not in this space: the bind used to reach the
            // phone's Play services as Mi Parallel, which has no Play Games identity, and a game (Unity) sat on its
            // splash waiting for an answer. Refused at once, exactly what a phone without Play Games does.
            if (resolveInfo == null && top.niunaijun.blackbox.core.env.HostPlayRoute.isGamesBind(intent)) {
                try {
                    top.niunaijun.blackbox.utils.SpaceLog.i("play_route", BActivityThread.getAppPackageName(), userId,
                            "bind " + intent.getAction() + " -> Play Games not in the space, refused");
                } catch (Throwable ignored) {
                }
                return (method.getReturnType() == boolean.class) ? (Object) Boolean.FALSE : (Object) 0;
            }
            if (top.niunaijun.blackbox.core.env.HostPlayRoute.routeService(intent, resolvedPkg)
                    && top.niunaijun.blackbox.core.env.HostPlayRoute.isIdentityBound(intent)) {
                try {
                    top.niunaijun.blackbox.utils.SpaceLog.i("play_route", BActivityThread.getAppPackageName(), userId,
                            "bind " + intent.getAction() + " -> not available in the space (as on a phone without Play)");
                } catch (Throwable ignored) {
                }
                return (method.getReturnType() == boolean.class) ? (Object) Boolean.FALSE : (Object) 0;
            }
            if (top.niunaijun.blackbox.core.env.HostPlayRoute.routeService(intent, resolvedPkg)) {
                args[callingPackageIndex] = BlackBoxCore.getHostPkg();
                Object r;
                try {
                    r = method.invoke(who, args);
                } catch (java.lang.reflect.InvocationTargetException e) {
                    // a refused bind must come back as "false" at once, never as a hang or a crash
                    Slog.w(TAG, "play bind refused: " + e.getCause());
                    r = (method.getReturnType() == boolean.class) ? (Object) Boolean.FALSE : (Object) 0;
                }
                try {
                    top.niunaijun.blackbox.utils.SpaceLog.i("play_route", BActivityThread.getAppPackageName(), userId,
                            "bind " + intent.getAction() + " -> phone's Play Store, result=" + r);
                } catch (Throwable ignored) {
                }
                return r;
            }
            if (resolveInfo != null || AppSystemEnv.isOpenPackage(intent.getComponent())) {
                // 1.11: bindIsolatedService / bindServiceInstance with an instance name is ONE service class bound
                // several times, each instance its own process (Chrome/Brave Trichrome-Monochrome renderers: every tab
                // and the spare renderer are SandboxedProcessService0 with instance "0", "1", ...). The engine used to
                // put every instance into the same stub process and hand every connection the same service, so two
                // renderer hosts in the browser shared one renderer and closing one (the spare) closed the other: the
                // renderer exited again and again and the tab never drew. The instance now travels to the engine as
                // the intent identifier (part of intent identity, invisible to the service), which gives it its own
                // process and its own service record.
                Intent engineIntent = intent;
                if (resolveInfo != null && android.os.Build.VERSION.SDK_INT >= 29 && instanceName != null) {
                    engineIntent = new Intent(intent);
                    String id = intent.getIdentifier();
                    engineIntent.setIdentifier(top.niunaijun.blackbox.core.system.am.ActiveServices.INSTANCE_PREFIX
                            + instanceName + (id != null ? "|" + id : ""));
                }
                Intent proxyIntent = BlackBoxCore.getBActivityManager().bindService(engineIntent,
                        connection == null ? null : connection.asBinder(),
                        resolvedType,
                        userId);
                if (proxyIntent != null && top.niunaijun.blackbox.core.system.am.ActiveServices.BLOCKED_BIND_ACTION.equals(proxyIntent.getAction())) {
                    return 0; // bindService() returns false: the target app is in its crash-loop cool-down
                }
                if (connection != null) {
                    if (intent.getComponent() == null && resolveInfo != null) {
                        intent.setComponent(new ComponentName(resolveInfo.serviceInfo.packageName, resolveInfo.serviceInfo.name));
                    }
                    IServiceConnection proxy = ServiceConnectionDelegate.createProxy(connection, intent);
                    args[4] = proxy;

                    WeakReference<?> weakReference = BRLoadedApkServiceDispatcherInnerConnection.get(connection).mDispatcher();
                    if (weakReference != null) {
                        BRLoadedApkServiceDispatcher.get(weakReference.get())._set_mConnection(proxy);
                    }
                }

                
                if (proxyIntent != null && proxyIntent.getComponent() != null && 
                    proxyIntent.getComponent().getPackageName().equals(BlackBoxCore.getHostPkg())){
                    int flagsIndex = getFlagsIndex(args);
                    if (flagsIndex >= 0) {
                        // 1.6: the guest service now runs in one of Mi Parallel's ordinary (non-isolated) stub
                        // services, so flags that only isolated / external services may carry must go, or the
                        // system rejects the bind. Chromium binds its sandboxed renderers with them. Keep the
                        // argument's own type: bindServiceInstance takes a long since API 34.
                        Object raw = args[flagsIndex];
                        long flags = raw instanceof Long ? (Long) raw : MethodParameterUtils.toInt(raw);
                        flags &= ~((long) Context.BIND_EXTERNAL_SERVICE);
                        flags &= ~0x2000L;        // Context.BIND_SHARED_ISOLATED_PROCESS (API 34)
                        flags &= ~(1L << 62);     // Context.BIND_EXTERNAL_SERVICE_LONG (API 34)
                        args[flagsIndex] = raw instanceof Long ? (Object) flags : (Object) (int) flags;
                    }
                    // An instance name is only allowed for isolated services; the stub is not one. Chromium and
                    // GeckoView pass one for every renderer/content process (Context.bindIsolatedService), and on
                    // API 33+ every bind goes through bindServiceInstance, so it must be dropped here too.
                    if (instanceNameIndex >= 0 && instanceNameIndex < args.length && args[instanceNameIndex] instanceof String) {
                        args[instanceNameIndex] = null;
                    }
                }
                args[callingPackageIndex] = BlackBoxCore.getHostPkg();

                if (proxyIntent != null) {
                    args[2] = proxyIntent;
                    Object r;
                    try {
                        r = method.invoke(who, args);
                    } catch (java.lang.reflect.InvocationTargetException e) {
                        if (!(e.getCause() instanceof SecurityException)) throw e;
                        r = -1;
                        Slog.w(TAG, "stub bind refused: " + e.getCause());
                    }
                    // 1.8: the system refused the bind to Mi Parallel's own stub service (seen on a Xiaomi phone while
                    // a browser's renderer was restarting in a stub another app had just left). The framework turns a
                    // negative result into "SecurityException: Not allowed to bind to service" and Brave died on it;
                    // hand the guest a plain failed bind (false) instead, which every client already handles.
                    if (r instanceof Integer && (Integer) r < 0) {
                        try {
                            top.niunaijun.blackbox.utils.SpaceLog.w("bind_refused", BActivityThread.getAppPackageName(), userId,
                                    "system refused bind " + (intent.getComponent() != null ? intent.getComponent().flattenToShortString() : intent.getAction())
                                            + " -> " + (proxyIntent.getComponent() != null ? proxyIntent.getComponent().getShortClassName() : "?")
                                            + " (result " + r + "); reported as a failed bind", null);
                        } catch (Throwable ignored) {
                        }
                        return 0;
                    }
                    return r;
                }
            }
            return method.invoke(who, args);
        } catch (Exception e) {
            Slog.e(TAG, "BindServiceCommon: Unexpected error", e);
            return method.invoke(who, args);
        }
    }

    private static int getFlagsIndex(Object[] args) {
        
        for (int i = 5; i < args.length; i++) {
            Object arg = args[i];
            if (arg instanceof Integer || arg instanceof Long) {
                return i;
            }
        }
        return -1;
    }
    @ProxyMethod("bindService")
    public static class BindService extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return BindServiceCommon(who,method,args,6);
        }

        @Override
        protected boolean isEnable() {
            return BlackBoxCore.get().isBlackProcess() || BlackBoxCore.get().isServerProcess();
        }
    }

    
    @ProxyMethod("bindServiceInstance")
    public static class bindServiceInstance extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // (caller, token, service, resolvedType, connection, flags, instanceName, callingPackage, userId)
            return BindServiceCommon(who,method,args,7, 6);
        }

        @Override
        protected boolean isEnable() {
            return BlackBoxCore.get().isBlackProcess() || BlackBoxCore.get().isServerProcess();
        }
    }

    
    @ProxyMethod("bindIsolatedService")
    public static class BindIsolatedService extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // (caller, token, service, resolvedType, connection, flags, instanceName, callingPackage, userId), API 29-32.
            // 1.11.1: the instance name still reaches the engine (own process per instance), never the system.
            String inst = args.length > 6 && args[6] instanceof String ? (String) args[6] : null;
            args[6] = null;
            return BindServiceCommon(who, method, args, 7, -1, inst);
        }

        @Override
        protected boolean isEnable() {
            return BlackBoxCore.get().isBlackProcess() || BlackBoxCore.get().isServerProcess();
        }
    }

    /**
     * 1.6: Context.updateServiceGroup(conn, group, importance) (API 29+) names a service connection the guest bound.
     * The engine registered that bind with the system under its delegate connection, so the system did not know the
     * guest's own one and threw "IllegalArgumentException: Could not find connection" — GeckoView's ServiceAllocator
     * calls it for every content process, and Firefox's main process went down with it. Hand the system the delegate
     * it knows; the call only adjusts process priority, so if it is still refused it is dropped.
     */
    @ProxyMethod("updateServiceGroup")
    public static class UpdateServiceGroup extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (args != null && args.length > 0 && args[0] instanceof IServiceConnection) {
                ServiceConnectionDelegate delegate = ServiceConnectionDelegate.getDelegate(((IServiceConnection) args[0]).asBinder());
                if (delegate != null) {
                    args[0] = delegate;
                }
            }
            try {
                return method.invoke(who, args);
            } catch (java.lang.reflect.InvocationTargetException e) {
                if (e.getCause() instanceof IllegalArgumentException) {
                    Slog.d(TAG, "updateServiceGroup refused for an engine connection, ignored: " + e.getCause().getMessage());
                    return null;
                }
                throw e.getCause() != null ? e.getCause() : e;
            }
        }
    }

    @ProxyMethod("unbindService")
    public static class UnbindService extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            IServiceConnection iServiceConnection = (IServiceConnection) args[0];
            if (iServiceConnection == null) {
                return method.invoke(who, args);
            }
            BlackBoxCore.getBActivityManager().unbindService(iServiceConnection.asBinder(), BActivityThread.getUserId());
            ServiceConnectionDelegate delegate = ServiceConnectionDelegate.getDelegate(iServiceConnection.asBinder());
            if (delegate != null) {
                args[0] = delegate;
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getRunningAppProcesses")
    public static class GetRunningAppProcesses extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            RunningAppProcessInfo runningAppProcesses = BActivityManager.get().getRunningAppProcesses(BActivityThread.getAppPackageName(), BActivityThread.getUserId());
            if (runningAppProcesses == null) {
                return new ArrayList<>();
            }
            return runningAppProcesses.mAppProcessInfoList;
        }
    }

    @ProxyMethod("getServices")
    public static class GetServices extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            RunningServiceInfo runningServices = BActivityManager.get().getRunningServices(BActivityThread.getAppPackageName(), BActivityThread.getUserId());
            if (runningServices == null) {
                return new ArrayList<>();
            }
            return runningServices.mRunningServiceInfoList;
        }
    }

    @ProxyMethod("getIntentSender")
    public static class GetIntentSender extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            int type = (int) args[0];
            Intent[] intents = (Intent[]) args[getIntentsIndex(args)];
            MethodParameterUtils.replaceFirstAppPkg(args);

            for (int i = 0; i < intents.length; i++) {
                Intent intent = intents[i];
                switch (type) {
                    case ActivityManagerCompat.INTENT_SENDER_ACTIVITY:
                        Intent shadow = new Intent();
                        shadow.setComponent(new ComponentName(BlackBoxCore.getHostPkg(), ProxyManifest.getProxyPendingActivity(BActivityThread.getAppPid())));
                        ProxyPendingRecord.saveStub(shadow, intent, BActivityThread.getUserId());
                        // 1.10: keep the guest's PendingIntent identity (filterEquals ignores the extras that carry
                        // the target, so without this every activity PendingIntent of a process looked the same)
                        if (intent != null) shadow.setData(GuestPendingIntents.identity(intent, BActivityThread.getUserId()));
                        intents[i] = shadow;
                        break;
                    case ActivityManagerCompat.INTENT_SENDER_BROADCAST:
                    case ActivityManagerCompat.INTENT_SENDER_SERVICE:
                    case 5 /* INTENT_SENDER_FOREGROUND_SERVICE */:
                        // 1.11: broadcast and service PendingIntents (alarms, notification action buttons, geofences,
                        // media buttons...) used to go to the system unchanged and owned by the host: when fired, the
                        // system delivered the raw guest intent outside the space (to the same app installed on the
                        // phone, or nowhere). They now target the engine's ProxyPendingReceiver, which hands the
                        // original intent (plus the sender's fill-in extras) to the guest inside its space.
                        if (intent == null) break;
                        intents[i] = GuestPendingIntents.shadowForReceiver(intent, type, BActivityThread.getUserId());
                        break;
                }
            }
            if (type == ActivityManagerCompat.INTENT_SENDER_SERVICE || type == 5) {
                args[0] = ActivityManagerCompat.INTENT_SENDER_BROADCAST;
            }
            if (type != ActivityManagerCompat.INTENT_SENDER_ACTIVITY) {
                // the resolved types belonged to the guest intents; the shadows carry no MIME type
                for (int k = 0; k < args.length; k++) {
                    if (args[k] instanceof String[] && ((String[]) args[k]).length == intents.length) {
                        args[k] = new String[intents.length];
                        break;
                    }
                }
            }
            IInterface invoke = (IInterface) method.invoke(who, args);
            if (invoke != null && type == ActivityManagerCompat.INTENT_SENDER_ACTIVITY) {
                GuestPendingIntents.rememberActivitySender(invoke.asBinder());
            }
            if (invoke != null) {
                String[] packagesForUid = BPackageManager.get().getPackagesForUid(BActivityThread.getCallingBUid());
                if (packagesForUid.length < 1) {
                    packagesForUid = new String[]{BlackBoxCore.getHostPkg()};
                }
                BlackBoxCore.getBActivityManager().getIntentSender(invoke.asBinder(), packagesForUid[0], BActivityThread.getCallingBUid());
            }
            return invoke;
        }

        private int getIntentsIndex(Object[] args) {
            for (int i = 0; i < args.length; i++) {
                if (args[i] instanceof Intent[]) {
                    return i;
                }
            }
            if (BuildCompat.isR()) {
                return 6;
            } else {
                return 5;
            }
        }
    }

    @ProxyMethod("getPackageForIntentSender")
    public static class getPackageForIntentSender extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            IInterface invoke = (IInterface) args[0];
            return BlackBoxCore.getBActivityManager().getPackageForIntentSender(invoke.asBinder());
        }
    }

    @ProxyMethod("getUidForIntentSender")
    public static class getUidForIntentSender extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            IInterface invoke = (IInterface) args[0];
            return BlackBoxCore.getBActivityManager().getUidForIntentSender(invoke.asBinder());
        }
    }

    @ProxyMethod("getIntentSenderWithSourceToken")
    public static class GetIntentSenderWithSourceToken extends GetIntentSender {
    }

    @ProxyMethod("getIntentSenderWithFeature")
    public static class GetIntentSenderWithFeature extends GetIntentSender {
    }

    @ProxyMethod("broadcastIntentWithFeature")
    public static class BroadcastIntentWithFeature extends BroadcastIntent {
    }

    @ProxyMethod("broadcastIntent")
    public static class BroadcastIntent extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            int intentIndex = getIntentIndex(args);
            Intent intent = (Intent) args[intentIndex];
            String resolvedType = (String) args[intentIndex + 1];
            Intent proxyIntent = BlackBoxCore.getBActivityManager().sendBroadcast(intent, resolvedType, BActivityThread.getUserId());
            if (proxyIntent != null) {
                proxyIntent.setExtrasClassLoader(BActivityThread.getApplication().getClassLoader());
                ProxyBroadcastRecord.saveStub(proxyIntent, intent, BActivityThread.getUserId());
                args[intentIndex] = proxyIntent;
            }
            
            for (int i = 0; i < args.length; i++) {
                Object o = args[i];
                if (o instanceof String[]) {
                    args[i] = null;
                }
            }
            // 1.11.2: the last argument is the target Android user. Guests send to UserHandle.ALL (-1) / CURRENT (-2)
            // (Google Play services' sendBroadcastAsUser(ALL) every few seconds), which the system allows only with
            // INTERACT_ACROSS_USERS - Mi Parallel doesn't have it, so Google Play services crashed with a
            // SecurityException ("asks to run as user -1") and restarted in a loop inside the space (device report
            // 2026-12-18): its account authenticator could never be bound, so Chrome's "Add account to device" failed.
            // A broadcast from the space only ever reaches the space anyway: send it as Mi Parallel's own user.
            int last = args.length - 1;
            if (last >= 0 && args[last] instanceof Integer) {
                int target = (Integer) args[last];
                int me = android.os.Process.myUid() / 100000;
                if (target != me) {
                    args[last] = me;
                }
            }
            return method.invoke(who, args);
        }

        int getIntentIndex(Object[] args) {
            for (int i = 0; i < args.length; i++) {
                Object arg = args[i];
                if (arg instanceof Intent) {
                    return i;
                }
            }
            return 1;
        }
    }

    @ProxyMethod("unregisterReceiver")
    public static class unregisterReceiver extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("finishReceiver")
    public static class finishReceiver extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("publishService")
    public static class PublishService extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("peekService")
    public static class PeekService extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            MethodParameterUtils.replaceLastAppPkg(args);
            Intent intent = (Intent) args[0];
            String resolvedType = (String) args[1];
            IBinder peek = BlackBoxCore.getBActivityManager().peekService(intent, resolvedType, BActivityThread.getUserId());
            return peek;
        }
    }

    
    @ProxyMethod("sendIntentSender")
    public static class SendIntentSender extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // 1.10: upstream answered every guest PendingIntent.send() with START_SUCCESS without sending it.
            // Activity senders created through the engine open ProxyPendingActivity -> the guest's activity, so
            // they are sent for real (Chromium's first-run "Start browsing"/"Stay signed out" relies on it).
            IInterface sender = GuestPendingIntents.findSender(args);
            // 1.11: every PendingIntent a guest creates now points at the host (ProxyPendingActivity for activities,
            // ProxyPendingReceiver for broadcasts and services), so sending one for real cannot leave the space.
            // PendingIntents the guest got from someone else (another app, the system) are sent as they are, which is
            // what PendingIntent.send() means. Nothing is answered "sent" without being sent any more.
            if (sender != null) {
                try {
                    Object r = method.invoke(who, args);
                    top.niunaijun.blackbox.utils.SpaceLog.i("pending_send", BActivityThread.getAppPackageName(),
                            BActivityThread.getUserId(), (GuestPendingIntents.isActivitySender(who, sender) ? "activity" : "broadcast/service")
                                    + " PendingIntent sent, result=" + r);
                    return r;
                } catch (java.lang.reflect.InvocationTargetException e) {
                    Throwable c = e.getCause() != null ? e.getCause() : e;
                    top.niunaijun.blackbox.utils.SpaceLog.w("pending_send", BActivityThread.getAppPackageName(),
                            BActivityThread.getUserId(), "PendingIntent send failed", c);
                    throw c;
                }
            }
            return 0;
        }
    }

    
    @ProxyMethod("registerReceiverWithFeature")
    public static class RegisterReceiverWithFeature extends MethodHook{
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            MethodParameterUtils.replaceFirstAppPkg(args);
            int receiverIndex = getReceiverIndex();
            if (args[receiverIndex] != null) {
                IIntentReceiver intentReceiver = (IIntentReceiver) args[receiverIndex];
                IIntentReceiver proxy = InnerReceiverDelegate.createProxy(intentReceiver);

                WeakReference<?> weakReference = BRLoadedApkReceiverDispatcherInnerReceiver.get(intentReceiver).mDispatcher();
                Object dispatcher = weakReference != null ? weakReference.get() : null;
                if (dispatcher != null) {
                    BRLoadedApkReceiverDispatcher.get(dispatcher)._set_mIIntentReceiver(proxy);
                }

                args[receiverIndex] = proxy;
            }
            
            if (args[getPermissionIndex()] != null) {
                args[getPermissionIndex()] = null;
            }

            if (BuildCompat.isU()) {
                int flagsIndex = args.length - 1;
                int flags = (int)args[flagsIndex];
                if((flags & RECEIVER_NOT_EXPORTED) == 0 && (flags & RECEIVER_EXPORTED) == 0){
                    flags |= RECEIVER_NOT_EXPORTED;
                }
                args[flagsIndex] = flags;
            }

            return scrubBatteryIntent(method.invoke(who, args));
        }

        public int getReceiverIndex() {
            if (BuildCompat.isS()) {
                return 4;
            }
            return 3;
        }

        public int getPermissionIndex() {
            if (BuildCompat.isS()) {
                return 6;
            }
            return 5;
        }
    }

    
    @ProxyMethod("registerReceiver")
    public static class RegisterReceiver extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            MethodParameterUtils.replaceFirstAppPkg(args);
            int receiverIndex = 2;
            if (args[receiverIndex] != null) {
                IIntentReceiver intentReceiver = (IIntentReceiver) args[receiverIndex];
                IIntentReceiver proxy = InnerReceiverDelegate.createProxy(intentReceiver);

                WeakReference<?> weakReference = BRLoadedApkReceiverDispatcherInnerReceiver.get(intentReceiver).mDispatcher();
                Object dispatcher = weakReference != null ? weakReference.get() : null;
                if (dispatcher != null) {
                    BRLoadedApkReceiverDispatcher.get(dispatcher)._set_mIIntentReceiver(proxy);
                }

                args[receiverIndex] = proxy;
            }
            int permissionIndex = 4;
            
            if (args[permissionIndex] != null) {
                args[permissionIndex] = null;
            }
            return scrubBatteryIntent(method.invoke(who, args));
        }
    }

    private static Object scrubBatteryIntent(Object result) {
        if (!(result instanceof Intent) || !top.niunaijun.blackbox.core.env.SpaceUiConfig.isNormalizeStats()) {
            return result;
        }
        Intent it = (Intent) result;
        if (!Intent.ACTION_BATTERY_CHANGED.equals(it.getAction())) {
            return result;
        }
        Intent copy = new Intent(it);
        int level = copy.getIntExtra("level", -1);
        int scale = copy.getIntExtra("scale", 100);
        if (level >= 0 && scale > 0) {
            int pct = Math.round((level * 100f) / scale);
            int rounded = Math.max(pct > 0 ? 10 : 0, Math.min(100, ((pct + 5) / 10) * 10));
            copy.putExtra("level", rounded);
            copy.putExtra("scale", 100);
        }
        copy.putExtra("temperature", 300);
        copy.putExtra("voltage", 3900);
        return copy;
    }

    @ProxyMethod("getMemoryInfo")
    public static class GetMemoryInfo extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Object ret = method.invoke(who, args);
            if (args != null && args.length > 0 && args[0] instanceof android.app.ActivityManager.MemoryInfo
                    && top.niunaijun.blackbox.core.env.SpaceUiConfig.isNormalizeStats()) {
                android.app.ActivityManager.MemoryInfo mi = (android.app.ActivityManager.MemoryInfo) args[0];
                long twoGb = 2L * 1024L * 1024L * 1024L;
                long step256 = 256L * 1024L * 1024L;
                long step128 = 128L * 1024L * 1024L;
                if (mi.totalMem > 0) {
                    mi.totalMem = Math.max(twoGb, ((mi.totalMem + twoGb / 2) / twoGb) * twoGb);
                }
                if (mi.availMem > 0) {
                    long avail = (mi.availMem / step256) * step256;
                    mi.availMem = Math.max(step256, mi.totalMem > 0 ? Math.min(avail, mi.totalMem) : avail);
                }
                if (mi.threshold > 0) {
                    long th = Math.max(step128, (mi.threshold / step128) * step128);
                    mi.threshold = mi.totalMem > 0 ? Math.min(th, mi.totalMem) : th;
                }
                if (mi.totalMem > 0 && mi.availMem > 0 && mi.threshold > 0) {
                    mi.lowMemory = mi.availMem <= mi.threshold;
                }
            }
            return ret;
        }
    }

    @ProxyMethod("grantUriPermission")
    public static class GrantUriPermission extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            MethodParameterUtils.replaceLastUid(args);
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("setServiceForeground")
    public static class setServiceForeground extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            
            
            for (int i = args.length - 1; i >= 0; i--) {
                if (args[i] instanceof Integer) {
                    args[i] = 0; 
                    break;
                }
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getHistoricalProcessExitReasons")
    public static class getHistoricalProcessExitReasons extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return ParceledListSliceCompat.create(new ArrayList<>());
        }
    }

    @ProxyMethod("getCurrentUser")
    public static class getCurrentUser extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Object blackBox = BRUserInfo.get()._new(BActivityThread.getUserId(), "BlackBox", BRUserInfo.get().FLAG_PRIMARY());
            return blackBox;
        }
    }

    /**
     * 1.11.2: Android 15 checks permissions with IActivityManager.checkPermissionForDevice(permission, pid, uid, deviceId)
     * (PermissionManager.checkPermissionUncached), so the checkPermission hook below was never reached there. CI (API 35):
     * an in-space account authenticator refused the engine's addAccount call with "Access denied, requires:
     * android.permission.ACCOUNT_MANAGER" (IAccountAuthenticator.Stub enforces it through PermissionEnforcer ->
     * Context.checkPermission), while API 30/34 passed. Same grants as checkPermission; the uid is the third argument.
     */
    @ProxyMethod("checkPermissionForDevice")
    public static class checkPermissionForDevice extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (args != null && args.length >= 3 && args[2] instanceof Integer
                    && (int) args[2] == BlackBoxCore.getBUid()) {
                args[2] = BlackBoxCore.getHostUid();
            }
            String permission = args != null && args.length > 0 && args[0] instanceof String ? (String) args[0] : null;
            if (permission != null && grantedInSpace(permission)) {
                return PackageManager.PERMISSION_GRANTED;
            }
            return method.invoke(who, args);
        }
    }

    static boolean grantedInSpace(String permission) {
        return permission.equals(Manifest.permission.ACCOUNT_MANAGER)
                || permission.equals(Manifest.permission.SEND_SMS)
                || isAudioPermission(permission)
                || isStorageOrMediaPermission(permission);
    }

    @ProxyMethod("checkPermission")
    public static class checkPermission extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            MethodParameterUtils.replaceLastUid(args);
            String permission = (String) args[0];
            if (permission.equals(Manifest.permission.ACCOUNT_MANAGER)
                    || permission.equals(Manifest.permission.SEND_SMS)) {
                return PackageManager.PERMISSION_GRANTED;
            }
            
            
            if (isAudioPermission(permission)) {
                Slog.d(TAG, "ActivityManager checkPermission: Granting audio permission: " + permission);
                return PackageManager.PERMISSION_GRANTED;
            }

            
            if (isStorageOrMediaPermission(permission)) {
                Slog.d(TAG, "ActivityManager checkPermission: Granting storage/media permission: " + permission);
                return PackageManager.PERMISSION_GRANTED;
            }
            
            return method.invoke(who, args);
        }
    }

    
    private static boolean isAudioPermission(String permission) {
        if (permission == null) return false;
        return permission.equals(Manifest.permission.RECORD_AUDIO)
                || permission.equals(Manifest.permission.CAPTURE_AUDIO_OUTPUT)
                || permission.equals(Manifest.permission.MODIFY_AUDIO_SETTINGS)
                || permission.equals("android.permission.FOREGROUND_SERVICE_MICROPHONE")
                || permission.equals("android.permission.FOREGROUND_SERVICE_MEDIA_PROJECTION")
                || permission.equals("android.permission.FOREGROUND_SERVICE_CAMERA")
                || permission.equals("android.permission.FOREGROUND_SERVICE_LOCATION")
                || permission.equals("android.permission.FOREGROUND_SERVICE_HEALTH")
                || permission.equals("android.permission.FOREGROUND_SERVICE_DATA_SYNC")
                || permission.equals("android.permission.FOREGROUND_SERVICE_SPECIAL_USE")
                || permission.equals("android.permission.FOREGROUND_SERVICE_SYSTEM_EXEMPTED")
                || permission.equals("android.permission.FOREGROUND_SERVICE_PHONE_CALL")
                || permission.equals("android.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE");
    }

    @ProxyMethod("checkUriPermission")
    public static class checkUriPermission extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return PERMISSION_GRANTED;
        }
    }

    
    private static boolean isStorageOrMediaPermission(String permission) {
        if (permission == null) return false;
        if (permission.equals(Manifest.permission.READ_EXTERNAL_STORAGE)
                || permission.equals(Manifest.permission.WRITE_EXTERNAL_STORAGE)) {
            return true;
        }
        if (permission.equals(Manifest.permission.READ_MEDIA_AUDIO)
                || permission.equals(Manifest.permission.READ_MEDIA_VIDEO)
                || permission.equals(Manifest.permission.READ_MEDIA_IMAGES)
                || permission.equals("android.permission.READ_MEDIA_VISUAL")
                || permission.equals("android.permission.READ_MEDIA_AURAL")
                || permission.equals(Manifest.permission.ACCESS_MEDIA_LOCATION)) {
            return true;
        }
        if (permission.equals("android.permission.READ_MEDIA_AUDIO_USER_SELECTED")
                || permission.equals("android.permission.READ_MEDIA_VIDEO_USER_SELECTED")
                || permission.equals("android.permission.READ_MEDIA_IMAGES_USER_SELECTED")
                || permission.equals("android.permission.READ_MEDIA_VISUAL_USER_SELECTED")
                || permission.equals("android.permission.READ_MEDIA_AURAL_USER_SELECTED")) {
                return true;
        }
        return false;
    }

    
    @ProxyMethod("setTaskDescription")
    public static class SetTaskDescription extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            ActivityManager.TaskDescription td = (ActivityManager.TaskDescription) args[1];
            args[1] = TaskDescriptionCompat.fix(td);
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("setRequestedOrientation")
    public static class setRequestedOrientation extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                return method.invoke(who, args);
            } catch (Throwable e) {
                e.printStackTrace();
            }
            return 0;
        }
    }

    @ProxyMethod("registerUidObserver")
    public static class registerUidObserver extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return 0;
        }
    }

    @ProxyMethod("unregisterUidObserver")
    public static class unregisterUidObserver extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return 0;
        }
    }

    @ProxyMethod("updateConfiguration")
    public static class updateConfiguration extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return 0;
        }
    }
}
