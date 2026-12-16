package top.niunaijun.blackbox.proxy;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.entity.am.PendingResultData;
import top.niunaijun.blackbox.fake.service.GuestPendingIntents;
import top.niunaijun.blackbox.utils.SpaceLog;

/**
 * Mi Parallel 1.11 — where a guest's broadcast/service PendingIntent lands when the system fires it (an alarm going
 * off, a notification action button, a geofence, a media button...). Runs in the engine process, which the system
 * starts if needed, so it also works when the guest's own process is gone. The original guest intent is delivered
 * inside its space: manifest receivers (their process is started when it is not running), receivers the guest
 * registered at run time, or the guest service.
 */
public class ProxyPendingReceiver extends BroadcastReceiver {
    /** Marks an intent the engine must deliver even when the receiver's process is not running (stripped before delivery). */
    public static final String CATEGORY_PENDING = "top.niunaijun.blackbox.category.PENDING";

    @Override
    public void onReceive(Context context, Intent intent) {
        intent.setExtrasClassLoader(context.getClassLoader());
        final Intent target;
        final int userId;
        final int kind;
        try {
            target = intent.getParcelableExtra("_B_|_target_");
            userId = intent.getIntExtra("_B_|_user_id_", 0);
            kind = intent.getIntExtra(GuestPendingIntents.EXTRA_KIND, GuestPendingIntents.KIND_BROADCAST);
        } catch (Throwable t) {
            SpaceLog.w("pending_fire", null, -1, "unreadable PendingIntent shadow", t);
            return;
        }
        if (target == null) return;
        // the sender's fill-in extras (alarm count, RemoteInput replies, media button key...) go to the guest
        try {
            Bundle ex = intent.getExtras();
            if (ex != null) {
                Bundle fill = new Bundle(ex);
                for (String k : ex.keySet()) if (k != null && k.startsWith("_B_|")) fill.remove(k);
                if (!fill.isEmpty()) target.putExtras(fill);
            }
        } catch (Throwable ignored) {
        }
        final String pkg = target.getComponent() != null ? target.getComponent().getPackageName() : target.getPackage();
        final PendingResult result = goAsync();
        new Thread(() -> {
            boolean finished = false;
            try {
                if (kind == GuestPendingIntents.KIND_SERVICE || kind == GuestPendingIntents.KIND_FOREGROUND_SERVICE) {
                    Object r = BlackBoxCore.getBActivityManager().startService(target, null,
                            kind == GuestPendingIntents.KIND_FOREGROUND_SERVICE, userId);
                    SpaceLog.i("pending_fire", pkg, userId, "service PendingIntent -> " + r);
                } else {
                    if (target.getComponent() == null) {
                        // receivers the guest registered at run time live in the system under the host's identity
                        Intent dyn = new Intent(target);
                        dyn.setPackage(BlackBoxCore.getHostPkg());
                        try {
                            context.sendBroadcast(dyn);
                        } catch (Throwable ignored) {
                        }
                    }
                    Intent manifest = new Intent(target);
                    manifest.addCategory(CATEGORY_PENDING);
                    BlackBoxCore.getBActivityManager().scheduleBroadcastReceiver(manifest, new PendingResultData(result), userId);
                    finished = true; // the engine finishes the broadcast
                    SpaceLog.i("pending_fire", pkg, userId, "broadcast PendingIntent -> " + describe(target));
                }
            } catch (Throwable t) {
                SpaceLog.w("pending_fire", pkg, userId, "could not deliver PendingIntent " + describe(target), t);
            } finally {
                if (!finished) {
                    try {
                        result.finish();
                    } catch (Throwable ignored) {
                    }
                }
            }
        }, "mp-pending").start();
    }

    private static String describe(Intent i) {
        return (i.getComponent() != null ? i.getComponent().flattenToShortString() : String.valueOf(i.getAction()));
    }
}
