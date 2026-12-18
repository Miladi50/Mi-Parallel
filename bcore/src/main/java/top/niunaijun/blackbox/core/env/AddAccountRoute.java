package top.niunaijun.blackbox.core.env;

import android.accounts.AccountManager;
import android.accounts.AccountManagerFuture;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import java.util.Arrays;
import java.util.Locale;

import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.utils.SpaceLog;

/**
 * Mi Parallel 1.11.2: a guest's "add an account" settings screen stays in the space.
 *
 * Chromium's "Add account to device" (Chrome / Chrome Dev / Canary first run and sign-in) first asks AccountManager to
 * add a "com.google" account; when that fails it starts the system's Settings.ACTION_ADD_ACCOUNT screen. That screen
 * is not in the space, so the engine handed the intent to the phone: the phone's own Settings → Accounts & sync opened,
 * outside the space, and an account added there goes to the PHONE, not to the cloned app (device report 2026-12-18).
 *
 * Now the intent never leaves the space: the engine runs the in-space AccountManager.addAccount for the requested
 * account type and opens the authenticator's own screen inside the space (works when the space holds an app that
 * provides that account type, e.g. Google Play services for "com.google"); when no app in the space can add it, the
 * user gets a short message instead of the phone's settings. Nothing is forged: the guest simply gets the in-space
 * account flow it would get on a phone, or a clear "not available here".
 */
public final class AddAccountRoute {
    /** android.provider.Settings.ACTION_ADD_ACCOUNT / EXTRA_ACCOUNT_TYPES */
    public static final String ACTION_ADD_ACCOUNT = "android.settings.ADD_ACCOUNT_SETTINGS";
    public static final String EXTRA_ACCOUNT_TYPES = "account_types";

    private AddAccountRoute() {
    }

    /** True when the intent was handled here (the caller must then not start it). */
    public static boolean route(Intent intent) {
        if (intent == null || !ACTION_ADD_ACCOUNT.equals(intent.getAction())) return false;
        final Context ctx;
        final String pkg;
        final int user;
        try {
            ctx = BActivityThread.getApplication();
            pkg = BActivityThread.getAppPackageName();
            user = BActivityThread.getUserId();
        } catch (Throwable t) {
            return false;
        }
        if (ctx == null) return false;
        String[] types = null;
        try {
            types = intent.getStringArrayExtra(EXTRA_ACCOUNT_TYPES);
        } catch (Throwable ignored) {
        }
        final String type = types != null && types.length > 0 ? types[0] : null;
        log(pkg, user, "add-account settings " + (types == null ? "(any type)" : Arrays.toString(types))
                + " kept in the space (not the phone's Settings)");
        if (type == null) {
            notAvailable(ctx, pkg, user, "no account type given");
            return true;
        }
        try {
            final Handler main = new Handler(Looper.getMainLooper());
            AccountManager.get(ctx).addAccount(type, null, null, null, null, (AccountManagerFuture<Bundle> f) -> {
                try {
                    Bundle b = f.getResult();
                    Intent next = b != null ? (Intent) b.getParcelable(AccountManager.KEY_INTENT) : null;
                    if (next != null) {
                        next.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        log(pkg, user, "add-account for " + type + " opens " + next.getComponent() + " in the space");
                        ctx.startActivity(next);
                    } else if (b != null && b.getString(AccountManager.KEY_ACCOUNT_NAME) != null) {
                        log(pkg, user, "account of type " + type + " added in the space");
                    } else {
                        notAvailable(ctx, pkg, user, "authenticator for " + type + " returned nothing");
                    }
                } catch (Throwable t) {
                    notAvailable(ctx, pkg, user, "no app in this space can add a " + type + " account (" + t.getClass().getSimpleName() + ")");
                }
            }, main);
        } catch (Throwable t) {
            notAvailable(ctx, pkg, user, "addAccount failed: " + t);
        }
        return true;
    }

    private static void notAvailable(Context ctx, String pkg, int user, String why) {
        log(pkg, user, "add-account not available in the space: " + why);
        try {
            new Handler(Looper.getMainLooper()).post(() -> {
                try {
                    boolean fa = "fa".equals(Locale.getDefault().getLanguage());
                    Toast.makeText(ctx, fa
                            ? "افزودن این نوع حساب در این فضا ممکن نیست. برای حساب گوگل، سرویس‌های گوگل را به همین فضا اضافه کنید."
                            : "This account type can't be added inside this space. For a Google account, add Google services to this space.",
                            Toast.LENGTH_LONG).show();
                } catch (Throwable ignored) {
                }
            });
        } catch (Throwable ignored) {
        }
    }

    private static void log(String pkg, int user, String msg) {
        try {
            SpaceLog.i("account_route", pkg, user, msg);
        } catch (Throwable ignored) {
        }
    }
}
