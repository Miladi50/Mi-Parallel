package com.miladi.mptest.guest;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;

/**
 * 1.12: an app that opens a screen from the background, like a call or an alarm: finishes at once and sets an alarm;
 * [delay] ms later its receiver (woken by the alarm, the process may have been frozen meanwhile) starts
 * SecondActivity while the CI has sent the phone to the home screen.
 */
public class BgStartActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        long delay = getIntent().getLongExtra("delay", 15000);
        try {
            AlarmManager am = (AlarmManager) getSystemService(Context.ALARM_SERVICE);
            PendingIntent pi = PendingIntent.getBroadcast(this, 12, new Intent(this, Receiver.class).setAction("mp.bgstart.FIRE"),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            try {
                am.setExact(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + delay, pi);
            } catch (SecurityException e) {
                am.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + delay, pi);
            }
            Log.i(MainActivity.TAG, "GUEST_BGSTART armed delay=" + delay);
        } catch (Throwable t) {
            Log.i(MainActivity.TAG, "GUEST_BGSTART arm threw " + t);
        }
        finish();
    }

    public static class Receiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context c, Intent intent) {
            try {
                c.startActivity(new Intent(c, SecondActivity.class).setData(android.net.Uri.parse("mptest://bgstart")).putExtra("from_bg", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                Log.i(MainActivity.TAG, "GUEST_BGSTART start called");
            } catch (Throwable t) {
                Log.i(MainActivity.TAG, "GUEST_BGSTART start threw " + t);
            }
        }
    }
}
