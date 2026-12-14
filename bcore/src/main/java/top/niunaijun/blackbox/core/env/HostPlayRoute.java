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
}
