package top.niunaijun.blackbox.fake.delegate;

import android.app.Activity;
import android.app.Application;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.os.Bundle;
import android.os.PersistableBundle;
import android.util.Log;

import java.lang.reflect.Field;

import black.android.app.BRActivity;
import black.android.app.BRActivityThread;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.fake.hook.HookManager;
import top.niunaijun.blackbox.fake.hook.IInjectHook;
import top.niunaijun.blackbox.fake.service.HCallbackProxy;
import top.niunaijun.blackbox.fake.service.IActivityClientProxy;
import top.niunaijun.blackbox.utils.HackAppUtils;
import top.niunaijun.blackbox.utils.SpaceLog;
import top.niunaijun.blackbox.utils.compat.ActivityCompat;
import top.niunaijun.blackbox.utils.compat.ActivityManagerCompat;
import top.niunaijun.blackbox.utils.compat.ContextCompat;

public final class AppInstrumentation extends BaseInstrumentationDelegate implements IInjectHook {

    private static final String TAG = AppInstrumentation.class.getSimpleName();

    private static AppInstrumentation sAppInstrumentation;

    public static AppInstrumentation get() {
        if (sAppInstrumentation == null) {
            synchronized (AppInstrumentation.class) {
                if (sAppInstrumentation == null) {
                    sAppInstrumentation = new AppInstrumentation();
                }
            }
        }
        return sAppInstrumentation;
    }

    public AppInstrumentation() {
    }

    @Override
    public void injectHook() {
        try {
            Instrumentation mInstrumentation = getCurrInstrumentation();
            if (mInstrumentation == this || checkInstrumentation(mInstrumentation))
                return;
            mBaseInstrumentation = (Instrumentation) mInstrumentation;
            BRActivityThread.get(BlackBoxCore.mainThread())._set_mInstrumentation(this);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private Instrumentation getCurrInstrumentation() {
        Object currentActivityThread = BlackBoxCore.mainThread();
        return BRActivityThread.get(currentActivityThread).mInstrumentation();
    }

    @Override
    public boolean isBadEnv() {
        return !checkInstrumentation(getCurrInstrumentation());
    }

    private boolean checkInstrumentation(Instrumentation instrumentation) {
        if (instrumentation instanceof AppInstrumentation) {
            return true;
        }
        Class<?> clazz = instrumentation.getClass();
        if (Instrumentation.class.equals(clazz)) {
            return false;
        }
        do {
            assert clazz != null;
            Field[] fields = clazz.getDeclaredFields();
            for (Field field : fields) {
                if (Instrumentation.class.isAssignableFrom(field.getType())) {
                    field.setAccessible(true);
                    try {
                        Object obj = field.get(instrumentation);
                        if ((obj instanceof AppInstrumentation)) {
                            return true;
                        }
                    } catch (Exception e) {
                        return false;
                    }
                }
            }
            clazz = clazz.getSuperclass();
        } while (!Instrumentation.class.equals(clazz));
        return false;
    }

    private void checkHCallback() {
        HookManager.get().checkEnv(HCallbackProxy.class);
    }

    private void checkActivity(Activity activity) {
        Log.d(TAG, "callActivityOnCreate: " + activity.getClass().getName());
        HackAppUtils.enableQQLogOutput(activity.getPackageName(), activity.getClassLoader());
        checkHCallback();
        HookManager.get().checkEnv(IActivityClientProxy.class);
        ActivityInfo info = BRActivity.get(activity).mActivityInfo();
        ContextCompat.fix(activity);
        ActivityCompat.fix(activity);
        if (info.theme != 0) {
            activity.getTheme().applyStyle(info.theme, true);
        }
        applySpaceUiOverrides(activity, info);
    }

    private static void applySpaceUiOverrides(Activity activity, ActivityInfo info) {
        int userId = BActivityThread.getUserId();
        boolean forceDark = top.niunaijun.blackbox.core.env.SpaceUiConfig.isForceDark();
        float fontScale = top.niunaijun.blackbox.core.env.SpaceUiConfig.getSpaceFontScale(userId);
        String lang = top.niunaijun.blackbox.core.env.SpaceUiConfig.getSpaceLang(userId);
        int orient = top.niunaijun.blackbox.core.env.SpaceUiConfig.getSpaceOrientation(userId);

        if (forceDark || fontScale > 0f || (lang != null && !lang.isEmpty())) {
            try {
                android.content.res.Resources res = activity.getResources();
                android.content.res.Configuration cfg = new android.content.res.Configuration(res.getConfiguration());
                boolean changed = false;
                if (forceDark) {
                    int night = android.content.res.Configuration.UI_MODE_NIGHT_YES;
                    if ((cfg.uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK) != night) {
                        cfg.uiMode = (cfg.uiMode & ~android.content.res.Configuration.UI_MODE_NIGHT_MASK) | night;
                        changed = true;
                    }
                }
                if (fontScale > 0f && Math.abs(cfg.fontScale - fontScale) > 0.01f) {
                    cfg.fontScale = fontScale;
                    changed = true;
                }
                if (lang != null && !lang.isEmpty() && android.os.Build.VERSION.SDK_INT >= 24) {
                    java.util.Locale loc = java.util.Locale.forLanguageTag(lang);
                    if (loc != null && !loc.getLanguage().isEmpty()) {
                        android.os.LocaleList cur = cfg.getLocales();
                        String curLang = (cur != null && !cur.isEmpty()) ? cur.get(0).getLanguage() : "";
                        if (!loc.getLanguage().equalsIgnoreCase(curLang)) {
                            android.os.LocaleList ll = new android.os.LocaleList(loc);
                            cfg.setLocales(ll);
                            android.os.LocaleList.setDefault(ll);
                            changed = true;
                        }
                    }
                }
                if (changed) {
                    res.updateConfiguration(cfg, res.getDisplayMetrics());
                }
            } catch (Throwable ignored) {
            }
        }

        if (orient == 1) {
            ActivityManagerCompat.setActivityOrientation(activity, ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        } else if (orient == 2) {
            ActivityManagerCompat.setActivityOrientation(activity, ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
        } else {
            ActivityManagerCompat.setActivityOrientation(activity, info.screenOrientation);
        }
    }

    @Override
    public Application newApplication(ClassLoader cl, String className, Context context) throws InstantiationException, IllegalAccessException, ClassNotFoundException {
        ContextCompat.fix(context);

        return super.newApplication(cl, className, context);
    }

    @Override
    public void callActivityOnCreate(Activity activity, Bundle icicle, PersistableBundle persistentState) {
        checkActivity(activity);
        try {
            super.callActivityOnCreate(activity, icicle, persistentState);
        } catch (Throwable t) {
            activityFailed(activity, t);
            throw t;
        }
        activityCreated(activity);
    }

    @Override
    public void callActivityOnCreate(Activity activity, Bundle icicle) {
        checkActivity(activity);
        try {
            super.callActivityOnCreate(activity, icicle);
        } catch (Throwable t) {
            activityFailed(activity, t);
            throw t;
        }
        activityCreated(activity);
    }

    @Override
    public void callActivityOnResume(Activity activity) {
        super.callActivityOnResume(activity);
        if (android.os.Build.VERSION.SDK_INT >= 29
                && top.niunaijun.blackbox.core.env.SpaceUiConfig.isForceDark()) {
            try {
                if (activity.getWindow() != null) {
                    activity.getWindow().getDecorView().setForceDarkAllowed(true);
                }
            } catch (Throwable ignored) {
            }
        }
        try {
            SpaceLog.state("launch", activity.getPackageName(), BActivityThread.getUserId(), "activity_resumed", activity.getClass().getName());
        } catch (Throwable ignored) {
        }
    }

    // Mi Parallel 1.1: launch tracking for the splash screen and the per-app log.
    private static void activityCreated(Activity activity) {
        try {
            String pkg = activity.getPackageName();
            int user = BActivityThread.getUserId();
            SpaceLog.i("activity_create", pkg, user, activity.getClass().getName() + " in " + SpaceLog.processName());
            SpaceLog.state("launch", pkg, user, "activity_created", activity.getClass().getName());
        } catch (Throwable ignored) {
        }
    }

    private static void activityFailed(Activity activity, Throwable t) {
        try {
            SpaceLog.e("activity_create_failed", activity.getPackageName(), BActivityThread.getUserId(), activity.getClass().getName(), t);
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void callApplicationOnCreate(Application app) {
        checkHCallback();
        super.callApplicationOnCreate(app);
    }

    public Activity newActivity(ClassLoader cl, String className, Intent intent) throws InstantiationException, IllegalAccessException, ClassNotFoundException {
        try {
            return super.newActivity(cl, className, intent);
        } catch (ClassNotFoundException e) {
            return mBaseInstrumentation.newActivity(cl, className, intent);
        }
    }
}
