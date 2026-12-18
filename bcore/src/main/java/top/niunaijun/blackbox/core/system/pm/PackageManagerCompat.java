package top.niunaijun.blackbox.core.system.pm;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.ConfigurationInfo;
import android.content.pm.FeatureInfo;
import android.content.pm.InstrumentationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.PackageParser;
import android.content.pm.PermissionInfo;
import android.content.pm.ProviderInfo;
import android.content.pm.ServiceInfo;
import android.content.res.AssetManager;
import android.content.res.Resources;
import android.os.Build;

import java.util.HashSet;
import java.util.Set;

import black.android.content.pm.BRApplicationInfoL;
import black.android.content.pm.BRApplicationInfoN;
import black.android.content.pm.BRPackageParserSigningDetails;
import black.android.content.pm.BRSigningInfo;
import black.android.content.res.BRAssetManager;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.core.env.AppSystemEnv;
import top.niunaijun.blackbox.core.env.BEnvironment;
import top.niunaijun.blackbox.entity.pm.InstallOption;
import top.niunaijun.blackbox.utils.ArrayUtils;
import top.niunaijun.blackbox.utils.FileUtils;
import top.niunaijun.blackbox.utils.Slog;
import top.niunaijun.blackbox.utils.compat.BuildCompat;


@SuppressLint({"SdCardPath", "NewApi"})
public class PackageManagerCompat {
    private static final String TAG = "PackageManagerCompat";


    public static PackageInfo generatePackageInfo(BPackageSettings ps, int flags, BPackageUserState state, int userId) {
        if (ps == null) {
            return null;
        }
        BPackage p = ps.pkg;
        if (p != null) {
            PackageInfo packageInfo = null;
            try {
                packageInfo = generatePackageInfo(p, flags, 0, 0, state, userId);
            } catch (Throwable ignored) {
            }
            return packageInfo;
        }
        return null;
    }

    public static PackageInfo generatePackageInfo(BPackage p, int flags, long firstInstallTime, long lastUpdateTime, BPackageUserState state, int userId) {
        if (!checkUseInstalledOrHidden(flags, state, p.applicationInfo)) {
            return null;
        }

        PackageInfo pi = new PackageInfo();
        pi.packageName = p.packageName;
        pi.versionCode = p.mVersionCode;
        pi.versionName = p.mVersionName;
        pi.sharedUserId = p.mSharedUserId;
        pi.sharedUserLabel = p.mSharedUserLabel;
        pi.applicationInfo = generateApplicationInfo(p, flags, state, userId);
        final ApplicationInfo shared = pi.applicationInfo;

        pi.firstInstallTime = firstInstallTime;
        pi.lastUpdateTime = lastUpdateTime;
        if (!p.requestedPermissions.isEmpty()) {
            String[] requestedPermissions = new String[p.requestedPermissions.size()];
            p.requestedPermissions.toArray(requestedPermissions);
            pi.requestedPermissions = requestedPermissions;
        }

        if ((flags & PackageManager.GET_GIDS) != 0) {
            pi.gids = new int[]{};
        }
        if ((flags & PackageManager.GET_CONFIGURATIONS) != 0) {
            int N = p.configPreferences != null ? p.configPreferences.size() : 0;
            if (N > 0) {
                pi.configPreferences = new ConfigurationInfo[N];
                p.configPreferences.toArray(pi.configPreferences);
            }
            N = p.reqFeatures != null ? p.reqFeatures.size() : 0;
            if (N > 0) {
                pi.reqFeatures = new FeatureInfo[N];
                p.reqFeatures.toArray(pi.reqFeatures);
            }
        }
        if ((flags & PackageManager.GET_ACTIVITIES) != 0) {
            pi.activities = null;
            final int N = p.activities.size();
            if (N > 0) {
                int num = 0;
                final ActivityInfo[] res = new ActivityInfo[N];
                for (int i = 0; i < N; i++) {
                    final BPackage.Activity a = p.activities.get(i);
                    ActivityInfo info = generateActivityInfo(a, flags, state, userId, shared);
                    if (info != null) res[num++] = info;
                }
                pi.activities = ArrayUtils.trimToSize(res, num);
            }
        }
        if ((flags & PackageManager.GET_RECEIVERS) != 0) {
            pi.receivers = null;
            final int N = p.receivers.size();
            if (N > 0) {
                int num = 0;
                final ActivityInfo[] res = new ActivityInfo[N];
                for (int i = 0; i < N; i++) {
                    final BPackage.Activity a = p.receivers.get(i);
                    ActivityInfo info = generateActivityInfo(a, flags, state, userId, shared);
                    if (info != null) res[num++] = info;
                }
                pi.receivers = ArrayUtils.trimToSize(res, num);
            }
        }
        if ((flags & PackageManager.GET_SERVICES) != 0) {
            pi.services = null;
            final int N = p.services.size();
            if (N > 0) {
                int num = 0;
                final ServiceInfo[] res = new ServiceInfo[N];
                for (int i = 0; i < N; i++) {
                    final BPackage.Service s = p.services.get(i);
                    
                    ServiceInfo serviceInfo = generateServiceInfo(s, flags, state, userId, shared);
                    if(serviceInfo == null) continue;
                    if ((flags & PackageManager.GET_META_DATA) != 0) {
                        if(serviceInfo.metaData != null){
                            res[num++] = serviceInfo;
                        }
                    }else{
                        res[num++] = serviceInfo;
                    }
                }
                pi.services = ArrayUtils.trimToSize(res, num);
            }
        }
        if ((flags & PackageManager.GET_PROVIDERS) != 0) {
            pi.providers = null;
            final int N = p.providers.size();
            if (N > 0) {
                int num = 0;
                final ProviderInfo[] res = new ProviderInfo[N];
                for (int i = 0; i < N; i++) {
                    final BPackage.Provider pr = p.providers.get(i);
                    ProviderInfo providerInfo = generateProviderInfo(pr, flags, state, userId, shared);
                    if (providerInfo != null) {
                        res[num++] = providerInfo;
                    }
                }
                pi.providers = ArrayUtils.trimToSize(res, num);
            }
        }
        if ((flags & PackageManager.GET_INSTRUMENTATION) != 0) {
            pi.instrumentation = null;
            int N = p.instrumentation.size();
            if (N > 0) {
                pi.instrumentation = new InstrumentationInfo[N];
                for (int i = 0; i < N; i++) {
                    pi.instrumentation[i] = generateInstrumentationInfo(
                            p.instrumentation.get(i), flags);
                }
            }
        }
        if ((flags & PackageManager.GET_PERMISSIONS) != 0) {
            pi.permissions = null;
            int N = p.permissions.size();
            if (N > 0) {
                pi.permissions = new PermissionInfo[N];
                for (int i = 0; i < N; i++) {
                    pi.permissions[i] = generatePermissionInfo(p.permissions.get(i), flags);
                }
            }
            pi.requestedPermissions = null;
            N = p.requestedPermissions.size();
            if (N > 0) {
                pi.requestedPermissions = new String[N];
                pi.requestedPermissionsFlags = new int[N];
                for (int i = 0; i < N; i++) {
                    final String perm = p.requestedPermissions.get(i);
                    pi.requestedPermissions[i] = perm;
                    




                }
            }
        }
        // 1.6: only the signature fields are read from the real package; asking the host PM with the caller's full
        // flags (GET_ACTIVITIES|GET_SERVICES|…) fetched the whole real PackageInfo of e.g. GMS on every call.
        PackageInfo base = null;
        int sigFlags = flags & (PackageManager.GET_SIGNATURES | (BuildCompat.isPie() ? PackageManager.GET_SIGNING_CERTIFICATES : 0));
        if (sigFlags != 0) {
            try {
                base = BlackBoxCore.getContext().getPackageManager().getPackageInfo(p.packageName, sigFlags);
            } catch (Throwable ignored) {
            }
        }
        if ((flags & PackageManager.GET_SIGNATURES) != 0) {
            if (base == null) {
                pi.signatures = p.mSignatures;
            } else {
                pi.signatures = base.signatures;
            }
        }
        if (BuildCompat.isPie()) {
            if ((flags & PackageManager.GET_SIGNING_CERTIFICATES) != 0) {
                if (base == null) {
                    PackageParser.SigningDetails signingDetails = PackageParser.SigningDetails.UNKNOWN;
                    BRPackageParserSigningDetails.get(signingDetails)._set_signatures(p.mSigningDetails.signatures);
                    pi.signingInfo = BRSigningInfo.get()._new(signingDetails);
                } else {
                    pi.signingInfo = base.signingInfo;
                }
            }
        }
        return pi;
    }

    public static ActivityInfo generateActivityInfo(BPackage.Activity a, int flags, BPackageUserState state, int userId) {
        return generateActivityInfo(a, flags, state, userId, null);
    }

    /**
     * 1.6: {@code shared} is the ApplicationInfo already built for the enclosing PackageInfo. Re-using one instance
     * for every component is what the real PackageManager does; it lets Parcel squash the duplicates (API 33+) and
     * saves one full ApplicationInfo build per component. Without it getPackageInfo(GMS, GET_ACTIVITIES|GET_SERVICES…)
     * produced a 7.8 MB binder reply that overflowed the 1 MB buffer on the device ("running out of binder buffer
     * space") and stalled every guest waiting on the engine.
     */
    static ActivityInfo generateActivityInfo(BPackage.Activity a, int flags, BPackageUserState state, int userId, ApplicationInfo shared) {
        if (!checkUseInstalledOrHidden(flags, state, a.info.applicationInfo)) {
            return null;
        }
        
        ActivityInfo ai = new ActivityInfo(a.info);
        ai.metaData = a.metaData;
        ai.processName = BPackageManagerService.fixProcessName(ai.packageName, ai.processName);
        ai.applicationInfo = shared != null ? shared : generateApplicationInfo(a.owner, flags, state, userId);
        return ai;
    }

    public static ServiceInfo generateServiceInfo(BPackage.Service s, int flags, BPackageUserState state, int userId) {
        return generateServiceInfo(s, flags, state, userId, null);
    }

    static ServiceInfo generateServiceInfo(BPackage.Service s, int flags, BPackageUserState state, int userId, ApplicationInfo shared) {
        if (!checkUseInstalledOrHidden(flags, state, s.info.applicationInfo)) {
            return null;
        }
        
        ServiceInfo si = new ServiceInfo(s.info);
        si.metaData = s.metaData;
        si.processName = BPackageManagerService.fixProcessName(si.packageName, si.processName);
        si.applicationInfo = shared != null ? shared : generateApplicationInfo(s.owner, flags, state, userId);
        return si;
    }

    public static ProviderInfo generateProviderInfo(BPackage.Provider p, int flags, BPackageUserState state, int userId) {
        return generateProviderInfo(p, flags, state, userId, null);
    }

    static ProviderInfo generateProviderInfo(BPackage.Provider p, int flags, BPackageUserState state, int userId, ApplicationInfo shared) {
        if (!checkUseInstalledOrHidden(flags, state, p.info.applicationInfo)) {
            return null;
        }
        
        ProviderInfo pi = new ProviderInfo(p.info);
        if (pi.authority == null)
            return null;
        pi.metaData = p.metaData;
        pi.processName = BPackageManagerService.fixProcessName(pi.packageName, pi.processName);
        if ((flags & PackageManager.GET_URI_PERMISSION_PATTERNS) == 0) {
            pi.uriPermissionPatterns = null;
        }
        pi.applicationInfo = shared != null ? shared : generateApplicationInfo(p.owner, flags, state, userId);
        return pi;
    }

    public static PermissionInfo generatePermissionInfo(
            BPackage.Permission p, int flags) {
        if (p == null) return null;
        if ((flags & PackageManager.GET_META_DATA) == 0) {
            return p.info;
        }
        PermissionInfo pi = new PermissionInfo(p.info);
        pi.metaData = p.metaData;
        return pi;
    }

    public static InstrumentationInfo generateInstrumentationInfo(
            BPackage.Instrumentation i, int flags) {
        if (i == null) return null;
        if ((flags & PackageManager.GET_META_DATA) == 0) {
            return i.info;
        }
        InstrumentationInfo ii = new InstrumentationInfo(i.info);
        ii.metaData = i.metaData;
        return ii;
    }


    // ---- 1.6: caches for the two host-PM lookups generateApplicationInfo used to make on EVERY call ----
    private static volatile ApplicationInfo sHostAppInfo;
    private static final String[][] NO_SPLITS = new String[0][];
    private static final java.util.concurrent.ConcurrentHashMap<String, String[][]> sSplitCache = new java.util.concurrent.ConcurrentHashMap<>();

    private static ApplicationInfo hostApplicationInfo() {
        ApplicationInfo h = sHostAppInfo;
        if (h == null) {
            try {
                h = BlackBoxCore.getPackageManager().getApplicationInfo(BlackBoxCore.getHostPkg(), 0);
                sHostAppInfo = h;
            } catch (Throwable e) {
                return null;
            }
        }
        return h;
    }

    /** Drops the cached split layout of a package (its APKs moved: updated or reinstalled on the phone). */
    public static void invalidate(String packageName) {
        if (packageName == null) return;
        for (String k : sSplitCache.keySet()) {
            if (k.startsWith(packageName + "|")) sSplitCache.remove(k);
        }
    }

    /**
     * {splitSourceDirs, splitPublicSourceDirs, splitNames} of the installed package, or null when it has no splits.
     * Keyed by the base APK path, which changes whenever the phone updates or reinstalls the app, so a stale entry is
     * never served. LoadedApk.getClassLoader() walks splitNames in lockstep with splitSourceDirs, so the three arrays
     * are always the same length (names derived from the file names when the host PM gives none).
     */
    static String[][] splitsFor(String packageName, String sourceDir) {
        String key = packageName + "|" + sourceDir;
        String[][] cached = sSplitCache.get(key);
        if (cached != null) return cached == NO_SPLITS ? null : cached;
        String[] splitDirs = null, splitPublic = null, splitNames = null;
        try {
            ApplicationInfo real = BlackBoxCore.getPackageManager().getApplicationInfo(packageName, 0);
            if (real != null && real.splitSourceDirs != null && real.splitSourceDirs.length > 0
                    && sourceDir != null && sourceDir.equals(real.sourceDir)) {
                splitDirs = real.splitSourceDirs;
                splitPublic = (real.splitPublicSourceDirs != null && real.splitPublicSourceDirs.length == splitDirs.length)
                        ? real.splitPublicSourceDirs : splitDirs;
                try {
                    Object names = ApplicationInfo.class.getField("splitNames").get(real);
                    if (names instanceof String[] && ((String[]) names).length == splitDirs.length) splitNames = (String[]) names;
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
            // not installed on the device (APK-file install): fall through to the sibling scan below
        }
        if (splitDirs == null) splitDirs = scanSiblingSplits(sourceDir);
        String[][] out;
        if (splitDirs != null && splitDirs.length > 0) {
            if (splitPublic == null || splitPublic.length != splitDirs.length) splitPublic = splitDirs;
            if (splitNames == null) splitNames = deriveSplitNames(splitDirs);
            out = new String[][]{splitDirs, splitPublic, splitNames};
            Slog.d(TAG, "splits for " + packageName + ": " + splitDirs.length);
        } else {
            out = NO_SPLITS;
        }
        sSplitCache.put(key, out);
        return out == NO_SPLITS ? null : out;
    }

    /** Split APKs that sit next to base.apk (used when the host PM cannot tell us, e.g. an APK-file install). */
    private static String[] scanSiblingSplits(String baseApkPath) {
        try {
            java.io.File dir = new java.io.File(baseApkPath).getParentFile();
            if (dir == null || !dir.isDirectory()) return null;
            java.io.File[] files = dir.listFiles();
            if (files == null) return null;
            java.util.List<String> out = new java.util.ArrayList<>();
            for (java.io.File f : files) {
                String n = f.getName();
                if (f.isFile() && n.startsWith("split_") && n.endsWith(".apk")) out.add(f.getAbsolutePath());
            }
            java.util.Collections.sort(out);
            return out.isEmpty() ? null : out.toArray(new String[0]);
        } catch (Throwable t) {
            return null;
        }
    }

    /** split_config.arm64_v8a.apk -> "config.arm64_v8a"; always the same length as the dirs it describes. */
    private static String[] deriveSplitNames(String[] dirs) {
        String[] names = new String[dirs.length];
        for (int i = 0; i < dirs.length; i++) {
            String n = new java.io.File(dirs[i]).getName();
            if (n.endsWith(".apk")) n = n.substring(0, n.length() - 4);
            if (n.startsWith("split_")) n = n.substring("split_".length());
            names[i] = n;
        }
        return names;
    }

    public static ApplicationInfo generateApplicationInfo(BPackage p, int flags, BPackageUserState state, int userId) {
        if (!checkUseInstalledOrHidden(flags, state, p.applicationInfo)) {
            return null;
        }
        ApplicationInfo baseApplication = hostApplicationInfo();
        if (baseApplication == null) {
            return null;
        }
        String sourceDir = p.baseCodePath;
        if (p.applicationInfo == null) {
            p.applicationInfo = BlackBoxCore.getPackageManager()
                    .getPackageArchiveInfo(sourceDir, 0).applicationInfo;
        }
        ApplicationInfo ai = new ApplicationInfo(p.applicationInfo);
        if ((flags & PackageManager.GET_META_DATA) != 0) {
            ai.metaData = p.mAppMetaData;
        }
        ai.dataDir = BEnvironment.getDataDir(ai.packageName, userId).getAbsolutePath();
        if (!p.installOption.isFlag(InstallOption.FLAG_SYSTEM)) {
            ai.nativeLibraryDir = BEnvironment.getAppLibDir(ai.packageName).getAbsolutePath();
        }
        ai.processName = BPackageManagerService.fixProcessName(p.packageName, ai.packageName);
        ai.publicSourceDir = sourceDir;
        ai.sourceDir = sourceDir;
        ai.uid = p.mExtras.appId;

        // Mi Parallel 1.3 (split-APK support): config/feature splits (split_config.*.apk, feature modules) carry
        // their own dex and native libs. Without them on the class path a split app dies with ClassNotFoundException
        // for a class that lives in a split. LoadedApk.getClassLoader() walks splitNames in lockstep with
        // splitSourceDirs, so a non-null splitSourceDirs with a null/short splitNames NPEs inside the framework and
        // takes the whole guest down — we therefore always supply names of the same length, derived from the file
        // names when the host PM does not give us any.
        if (BuildCompat.isL()) {
            try {
                String[][] sp = splitsFor(p.packageName, sourceDir);
                if (sp != null) {
                    ai.splitSourceDirs = sp[0].clone();
                    ai.splitPublicSourceDirs = sp[1].clone();
                    try {
                        ApplicationInfo.class.getField("splitNames").set(ai, sp[2].clone());
                    } catch (Throwable t) {
                        // No splitNames field (API < 26): the framework then builds the loader from the dirs alone.
                    }
                }
            } catch (Throwable t) {
                Slog.w(TAG, "split setup failed for " + p.packageName + ": " + t);
            }
        }

        if (BuildCompat.isL()) {
            BRApplicationInfoL.get(ai)._set_primaryCpuAbi(Build.CPU_ABI);
            BRApplicationInfoL.get(ai)._set_scanPublicSourceDir(BRApplicationInfoL.get(baseApplication).scanPublicSourceDir());
            BRApplicationInfoL.get(ai)._set_scanSourceDir(BRApplicationInfoL.get(baseApplication).scanSourceDir());
        }
        if (BuildCompat.isN()) {
            ai.deviceProtectedDataDir = BEnvironment.getDeDataDir(p.packageName, userId).getAbsolutePath();

            if (BRApplicationInfoN.get(ai)._check_deviceEncryptedDataDir() != null) {
                BRApplicationInfoN.get(ai)._set_deviceEncryptedDataDir(ai.deviceProtectedDataDir);
            }
            if (BRApplicationInfoN.get(ai)._check_credentialEncryptedDataDir() != null) {
                BRApplicationInfoN.get(ai)._set_credentialEncryptedDataDir(ai.dataDir);
            }
            if (BRApplicationInfoN.get(ai)._check_deviceProtectedDataDir() != null) {
                BRApplicationInfoN.get(ai)._set_deviceProtectedDataDir(ai.deviceProtectedDataDir);
            }
            if (BRApplicationInfoN.get(ai)._check_credentialProtectedDataDir() != null) {
                BRApplicationInfoN.get(ai)._set_credentialProtectedDataDir(ai.dataDir);
            }
        }
        fixJar(ai);
        return ai;
    }

    private static boolean checkUseInstalledOrHidden(int flags, BPackageUserState state,
                                                     ApplicationInfo appInfo) {
        if (AppSystemEnv.isBlackPackage(appInfo.packageName))
            return false;
        
        if (!state.installed || state.hidden) {
            return false;
        }
        return true;
    }

    private static void fixJar(ApplicationInfo info) {
        String APACHE_LEGACY_JAR = "/system/framework/org.apache.http.legacy.boot.jar";
        String APACHE_LEGACY_JAR_Q = "/system/framework/org.apache.http.legacy.jar";
        Set<String> sharedLibraryFileList = new HashSet<>();
        if (BuildCompat.isQ()) {
            if (!FileUtils.isExist(APACHE_LEGACY_JAR_Q)) {
                sharedLibraryFileList.add(APACHE_LEGACY_JAR);
            } else {
                sharedLibraryFileList.add(APACHE_LEGACY_JAR_Q);
            }
        } else {
            sharedLibraryFileList.add(APACHE_LEGACY_JAR);
        }





        // 1.6: keep the app's own shared libraries. Chrome/Brave from Play load their native code and part of their
        // Java from a static shared library package (TrichromeLibrary); overwriting the list dropped it.
        if (info.sharedLibraryFiles != null) {
            for (String lib : info.sharedLibraryFiles) {
                if (lib != null && FileUtils.isExist(lib)) sharedLibraryFileList.add(lib);
            }
        }
        info.sharedLibraryFiles = sharedLibraryFileList.toArray(new String[]{});
    }

    public static Resources getResources(Context context, ApplicationInfo appInfo) {
        BPackageSettings ps = BPackageManagerService.get().getBPackageSetting(appInfo.packageName);
        if (ps != null) {
            AssetManager assets = BRAssetManager.get()._new();
            BRAssetManager.get(assets).addAssetPath(ps.pkg.baseCodePath);
            Resources hostRes = context.getResources();
            return new Resources(assets, hostRes.getDisplayMetrics(), hostRes.getConfiguration());
        }
        return null;
    }
}
