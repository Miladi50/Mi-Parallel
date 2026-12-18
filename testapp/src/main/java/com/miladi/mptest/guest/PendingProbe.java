package com.miladi.mptest.guest;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.app.Service;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.IBinder;
import android.os.SystemClock;
import android.util.Log;

/**
 * 1.11: what a normal app does in the background — a broadcast PendingIntent, a service PendingIntent, an alarm and a
 * JobScheduler job. Each end reports one line (tag MPGuestTest, prefix GUEST_PI) that CI requires.
 */
public final class PendingProbe {
    static final String TAG = MainActivity.TAG;
    static final int FLAGS = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
    /** fill-in extras only reach a MUTABLE PendingIntent (FLAG_MUTABLE, required to say so on 31+) */
    static final int MUTABLE = PendingIntent.FLAG_UPDATE_CURRENT | (android.os.Build.VERSION.SDK_INT >= 31 ? 0x02000000 : 0);

    private PendingProbe() {
    }

    public static void run(Context c) {
        location(c);
        try {
            Intent b = new Intent(c, PiReceiver.class).setAction("mp.pi.BCAST").putExtra("k", "bcast");
            PendingIntent.getBroadcast(c, 1, b, MUTABLE).send(c, 0, new Intent().putExtra("fill", "yes"));
            Log.i(TAG, "GUEST_PI MP_PI_BCAST_SENT");
        } catch (Throwable t) {
            Log.i(TAG, "GUEST_PI MP_PI_BCAST_FAIL " + t);
        }
        try {
            Intent s = new Intent(c, PiService.class).putExtra("k", "svc");
            PendingIntent.getService(c, 2, s, FLAGS).send();
            Log.i(TAG, "GUEST_PI MP_PI_SERVICE_SENT");
        } catch (Throwable t) {
            Log.i(TAG, "GUEST_PI MP_PI_SERVICE_FAIL " + t);
        }
        try {
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            Intent a = new Intent(c, PiReceiver.class).setAction("mp.pi.ALARM").putExtra("k", "alarm");
            am.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + 3000, PendingIntent.getBroadcast(c, 3, a, FLAGS));
            Log.i(TAG, "GUEST_PI MP_ALARM_SET");
        } catch (Throwable t) {
            Log.i(TAG, "GUEST_PI MP_ALARM_FAIL " + t);
        }
        try {
            JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            int r = js.schedule(new JobInfo.Builder(4242, new ComponentName(c, PiJobService.class))
                    .setOverrideDeadline(1000).build());
            Log.i(TAG, "GUEST_PI MP_JOB_SCHEDULE=" + r);
        } catch (Throwable t) {
            Log.i(TAG, "GUEST_PI MP_JOB_SCHEDULE_FAIL " + t);
        }
    }

    /** 1.11: the location an app reads (Mi Parallel's per-app fake location must be what it gets). */
    public static void location(Context c) {
        try {
            android.location.LocationManager lm = (android.location.LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
            android.location.Location l = lm.getLastKnownLocation(android.location.LocationManager.GPS_PROVIDER);
            Log.i(TAG, "GUEST_LOC MP_LOC=" + (l == null ? "null" : String.format(java.util.Locale.US, "%.4f,%.4f", l.getLatitude(), l.getLongitude())));
        } catch (Throwable t) {
            Log.i(TAG, "GUEST_LOC MP_LOC=error " + t);
        }
    }

    public static class PiReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context c, Intent i) {
            String k = i.getStringExtra("k");
            if ("alarm".equals(k)) Log.i(TAG, "GUEST_PI MP_ALARM_FIRED_OK");
            else Log.i(TAG, "GUEST_PI MP_PI_BCAST_OK fill=" + i.getStringExtra("fill"));
        }
    }

    public static class PiService extends Service {
        @Override
        public int onStartCommand(Intent intent, int flags, int startId) {
            Log.i(TAG, "GUEST_PI MP_PI_SERVICE_OK k=" + (intent == null ? null : intent.getStringExtra("k")));
            stopSelf(startId);
            return START_NOT_STICKY;
        }

        @Override
        public IBinder onBind(Intent intent) {
            return null;
        }
    }

    public static class PiJobService extends JobService {
        @Override
        public boolean onStartJob(JobParameters p) {
            Log.i(TAG, "GUEST_PI MP_JOB_RUN_OK id=" + p.getJobId());
            return false;
        }

        @Override
        public boolean onStopJob(JobParameters p) {
            return false;
        }
    }
}
