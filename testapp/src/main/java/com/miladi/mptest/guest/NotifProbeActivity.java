package com.miladi.mptest.guest;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.widget.RemoteViews;

/**
 * 1.12: notifications as real apps post them, for the CI: a resource small icon, two notifications with one id and
 * different tags (WhatsApp-style), a custom RemoteViews layout, a large icon and an action icon from resources.
 * extra "only" = a single title to post (mute test).
 */
public class NotifProbeActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        NotificationManager nm = getSystemService(NotificationManager.class);
        String ch = "mp_probe";
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(new NotificationChannel(ch, "MP probe channel", NotificationManager.IMPORTANCE_DEFAULT));
        PendingIntent pi = PendingIntent.getActivity(this, 1, new Intent(this, SecondActivity.class).putExtra("from_notif", true),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        int n = 0;
        try {
            String only = getIntent().getStringExtra("only");
            if (only != null) {
                nm.notify(709, b(ch).setContentTitle(only).setContentText("muted test").build());
                n++;
            } else {
                nm.notify("a", 701, b(ch).setContentTitle("MP_NOTIF_RES").setContentText("resource small icon").setContentIntent(pi).build());
                n++;
                nm.notify("b", 701, b(ch).setContentTitle("MP_NOTIF_TAG_B").setContentText("same id, other tag").build());
                n++;
                RemoteViews rv = new RemoteViews(getPackageName(), R.layout.mp_notif_custom);
                Notification.Builder cb = b(ch).setContentTitle("MP_NOTIF_CUSTOM").setContentText("custom layout");
                if (Build.VERSION.SDK_INT >= 24) cb.setCustomContentView(rv); else cb.setContent(rv);
                nm.notify(702, cb.build());
                n++;
                Notification.Builder ab = b(ch).setContentTitle("MP_NOTIF_ACTION").setContentText("large + action icon")
                        .setLargeIcon(Icon.createWithResource(this, R.drawable.mp_notif))
                        .addAction(new Notification.Action.Builder(Icon.createWithResource(this, R.drawable.mp_notif), "MP_ACT", pi).build());
                nm.notify(703, ab.build());
                n++;
            }
            Log.i(MainActivity.TAG, "GUEST_NOTIF posted=" + n);
        } catch (Throwable t) {
            Log.i(MainActivity.TAG, "GUEST_NOTIF posted=" + n + " threw " + t);
        }
        finish();
    }

    private Notification.Builder b(String ch) {
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, ch) : new Notification.Builder(this);
        return b.setSmallIcon(R.drawable.mp_notif).setAutoCancel(true);
    }
}
