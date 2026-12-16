package top.niunaijun.blackbox.fake.service;

import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.IBinder;
import android.os.IInterface;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Mi Parallel 1.10 — PendingIntents a guest creates for its own activities.
 *
 * The engine turns every activity PendingIntent a guest creates into one that opens a host ProxyPendingActivity,
 * which then starts the real guest activity. Two things were missing upstream (NewBlackbox):
 *
 *  1. IActivityManager.sendIntentSender, the call behind every PendingIntent.send() made BY THE GUEST ITSELF, was
 *     hooked to "return 0" (START_SUCCESS) and never reached the system. The guest was told its intent was sent while
 *     nothing happened. Chromium's first-run screen (Chrome, Brave, Cromite...) finishes exactly that way: it sends
 *     the PendingIntent it was given (EXTRA_FRE_COMPLETE_LAUNCH_INTENT, the browser's main activity) and then waits
 *     for another activity to resume before finishing itself — so "Start browsing" / "Stay signed out" did nothing
 *     until the user left the app (the FRE then stopped and finished, and the next launch had first-run done).
 *     Activity senders are now sent through the system (which opens ProxyPendingActivity -> the guest activity).
 *     Broadcast/service senders keep the old behaviour: their target intent names the guest's own component, which
 *     the system would deliver to the same package installed on the phone, outside the space.
 *
 *  2. The shadow intent was the same (component only) for every activity PendingIntent of a process, so the system
 *     matched different PendingIntents with the same request code as ONE (Intent.filterEquals ignores extras):
 *     FLAG_UPDATE_CURRENT overwrote another target, FLAG_ONE_SHOT/cancel hit the wrong one. The shadow now carries a
 *     data URI derived from the target's own filterEquals identity, so PendingIntent identity is the guest's again.
 */
public final class GuestPendingIntents {
    private static final Set<IBinder> ACTIVITY_SENDERS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<IBinder, Boolean>()));
    private static volatile Method sIsActivity;

    private GuestPendingIntents() {
    }

    public static void rememberActivitySender(IBinder binder) {
        if (binder != null) ACTIVITY_SENDERS.add(binder);
    }

    /** True when the sender opens an activity (created here, or the system says so). */
    public static boolean isActivitySender(Object am, IInterface sender) {
        if (sender == null) return false;
        IBinder b = sender.asBinder();
        if (b != null && ACTIVITY_SENDERS.contains(b)) return true;
        try {
            Method m = sIsActivity;
            if (m == null) {
                for (Method x : am.getClass().getMethods()) {
                    if (x.getName().equals("isIntentSenderAnActivity") && x.getParameterTypes().length == 1) {
                        x.setAccessible(true);
                        sIsActivity = m = x;
                        break;
                    }
                }
            }
            if (m != null) {
                Object r = m.invoke(am, sender);
                return r instanceof Boolean && (Boolean) r;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    /** The IIntentSender argument of a sendIntentSender call (its position moved on Android 14). */
    public static IInterface findSender(Object[] args) {
        if (args == null) return null;
        for (Object a : args) {
            if (a instanceof IInterface) {
                for (Class<?> c : a.getClass().getInterfaces()) {
                    if ("android.content.IIntentSender".equals(c.getName())) return (IInterface) a;
                }
                Class<?> s = a.getClass();
                while (s != null) {
                    if (s.getName().startsWith("android.content.IIntentSender")) return (IInterface) a;
                    s = s.getSuperclass();
                }
            }
        }
        return null;
    }

    /** A data URI that is equal for two targets exactly when Intent.filterEquals says they are the same. */
    public static Uri identity(Intent target, int userId) {
        StringBuilder sb = new StringBuilder();
        sb.append(target.getAction()).append('|')
                .append(target.getData()).append('|')
                .append(target.getType()).append('|')
                .append(target.getPackage()).append('|')
                .append(target.getComponent() == null ? null : target.getComponent().flattenToShortString()).append('|');
        if (target.getCategories() != null) {
            java.util.TreeSet<String> cats = new java.util.TreeSet<>(target.getCategories());
            sb.append(cats);
        }
        if (Build.VERSION.SDK_INT >= 29) sb.append('|').append(target.getIdentifier());
        return new Uri.Builder().scheme("mppi").authority("u" + userId).appendPath(Integer.toHexString(sb.toString().hashCode()))
                .appendQueryParameter("k", sb.toString()).build();
    }

    /** 1.11: extra keys of the receiver shadow (also read by ProxyPendingReceiver). */
    public static final String EXTRA_KIND = "_B_|_pi_kind_";
    public static final int KIND_BROADCAST = 1;
    public static final int KIND_SERVICE = 4;
    public static final int KIND_FOREGROUND_SERVICE = 5;

    /**
     * The intent the system is given instead of a guest's broadcast/service PendingIntent target: an explicit broadcast
     * to the host's ProxyPendingReceiver (in the engine process) carrying the target and the space. The data URI keeps
     * the guest's PendingIntent identity (and the kind, so a broadcast and a service PendingIntent of the same intent
     * stay two PendingIntents, as they are for a normal app).
     */
    public static Intent shadowForReceiver(Intent target, int type, int userId) {
        Intent shadow = new Intent();
        shadow.setComponent(new android.content.ComponentName(top.niunaijun.blackbox.BlackBoxCore.getHostPkg(),
                top.niunaijun.blackbox.proxy.ProxyPendingReceiver.class.getName()));
        top.niunaijun.blackbox.proxy.record.ProxyBroadcastRecord.saveStub(shadow, target, userId);
        shadow.putExtra(EXTRA_KIND, type);
        Uri id = identity(target, userId);
        shadow.setData(id.buildUpon().appendQueryParameter("t", String.valueOf(type)).build());
        if ((target.getFlags() & Intent.FLAG_RECEIVER_FOREGROUND) != 0) shadow.addFlags(Intent.FLAG_RECEIVER_FOREGROUND);
        return shadow;
    }
}
