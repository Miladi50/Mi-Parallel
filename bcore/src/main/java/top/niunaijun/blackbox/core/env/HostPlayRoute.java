package top.niunaijun.blackbox.core.env;

import android.content.ComponentName;
import android.content.Intent;

import top.niunaijun.blackbox.app.BActivityThread;

/**
 * Mi Parallel 1.7: guests talk to the phone's REAL Google Play Store, not to a copy inside the space.
 *
 * Why: a copy of com.android.vending added to the space never works there (Play crash-loops inside any container;
 * device reports since 1.1). Yet every bind a guest makes to Play — the licensing service
 * ("com.android.vending.licensing.ILicensingService"), the background licence report
 * ("...IBackgroundLicensingService"), billing, install referrer, integrity — and every "open in Play" / market://
 * link was resolved INSIDE the space first, so it went to that broken copy: the bind was never answered (Kuku TV ANR,
 * 2026-12-14) or refused during the crash-loop cool-down, and "update Google Play services" opened a crashing Play.
 *
 * What this does: such a bind or activity start is handed, unchanged, to the real system, which delivers it to the
 * Play Store installed on the phone. The call goes out under Mi Parallel's own uid and package (the system enforces
 * that; nothing is forged), so Play answers truthfully for that caller. A missing Play Store simply makes the bind
 * return false right away instead of hanging. This is compatibility routing only: no request or response is
 * modified, invented or suppressed.
 *
 * The in-space Play Store itself (if the user added it) keeps its own resolution, so nothing changes for it.
 */
public final class HostPlayRoute {
    public static final String VENDING = "com.android.vending";

    private HostPlayRoute() {
    }

    /** True when the calling guest is anything but the in-space Play Store itself. */
    public static boolean callerIsGuestApp() {
        try {
            String me = BActivityThread.getAppPackageName();
            return me != null && !VENDING.equals(me);
        } catch (Throwable t) {
            return false;
        }
    }

    /** The package an intent explicitly targets (component first, then package), or null. */
    public static String targetPackage(Intent intent) {
        if (intent == null) return null;
        ComponentName cn = intent.getComponent();
        if (cn != null) return cn.getPackageName();
        return intent.getPackage();
    }

    /** Should this service bind go to the phone's Play Store? resolvedPkg = what the space resolved it to, if anything. */
    public static boolean routeService(Intent intent, String resolvedPkg) {
        if (!callerIsGuestApp()) return false;
        return VENDING.equals(targetPackage(intent)) || VENDING.equals(resolvedPkg);
    }

    /** Should this activity start go to the phone's Play Store? */
    public static boolean routeActivity(Intent intent, String resolvedPkg) {
        if (!callerIsGuestApp()) return false;
        // market:// links count only when the space resolved them to Play; a link the space resolves to another
        // store the user added (Bazaar, Myket) keeps opening there.
        return VENDING.equals(targetPackage(intent)) || VENDING.equals(resolvedPkg);
    }

    /**
     * 1.11: Play Core services that act on behalf of the CALLING app's own package — asset packs (Play Asset Delivery),
     * in-app updates, in-app review, split install, Play Integrity. Routed to the phone's Play they are asked about the
     * guest's package by Mi Parallel's uid, which Play cannot serve; the guest then waits on an answer that never fits
     * (a game sitting on its first screen). They are refused at once instead, exactly what a phone without Play does
     * (bindService returns false -> the Play Core library reports API_NOT_AVAILABLE and the app carries on).
     * Licensing and billing keep going to the phone's Play (1.7 behaviour).
     */
    private static final String[] IDENTITY_BOUND = {
            "com.google.android.play.core.assetmoduleservice.BIND_ASSET_MODULE_SERVICE",
            "com.google.android.play.core.install.BIND_UPDATE_SERVICE",
            "com.google.android.finsky.BIND_IN_APP_REVIEW_SERVICE",
            "com.google.android.play.core.splitinstall.BIND_SPLIT_INSTALL_SERVICE",
            "com.google.android.play.core.integrityservice.BIND_INTEGRITY_SERVICE",
            "com.google.android.play.core.expressintegrityservice.BIND_EXPRESS_INTEGRITY_SERVICE",
    };

    public static boolean isIdentityBound(Intent intent) {
        String a = intent == null ? null : intent.getAction();
        if (a == null) return false;
        for (String x : IDENTITY_BOUND) if (x.equals(a)) return true;
        return false;
    }

    private static final String[] GAMES = {
            "com.google.android.gms.games.service.START",
            "com.google.android.gms.games.internal.connect.service.START",
    };

    /** 1.11: Play Games services binds (sign-in, achievements...). */
    public static boolean isGamesBind(Intent intent) {
        String a = intent == null ? null : intent.getAction();
        if (a == null) return false;
        for (String x : GAMES) if (x.equals(a)) return true;
        return false;
    }
}
