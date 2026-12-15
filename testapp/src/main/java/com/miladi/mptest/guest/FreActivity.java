package com.miladi.mptest.guest;

import android.app.Activity;
import android.app.Application;
import android.app.PendingIntent;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 1.10: the first-run screen. Its button does what Chromium's FirstRunActivity.completeFirstRunExperience() does:
 * send the PendingIntent it was given, then finish only once ANOTHER activity of the app has resumed (or this one
 * stopped). Before 1.10 the engine swallowed PendingIntent.send() -> nothing resumed -> the button "did nothing".
 */
public class FreActivity extends Activity {
    private boolean sent;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(48, 160, 48, 48);
        TextView t = new TextView(this);
        t.setText("MP_FRE_SCREEN");
        t.setTextSize(20);
        Button b = new Button(this);
        b.setText("MP Start browsing");
        b.setAllCaps(false);
        b.setOnClickListener(v -> complete());
        l.addView(t);
        l.addView(b);
        setContentView(l);
        Log.i(MainActivity.TAG, "GUEST_FRE screen shown distinct=" + getIntent().getBooleanExtra("distinct", false));
    }

    private void complete() {
        if (sent) return;
        sent = true;
        PendingIntent pi = getIntent().getParcelableExtra(FreHostActivity.EXTRA_DONE_INTENT);
        if (pi == null) { Log.i(MainActivity.TAG, "GUEST_FRE MP_FRE_FAIL no-pending-intent"); finish(); return; }
        getApplication().registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override public void onActivityResumed(Activity a) {
                if (a != FreActivity.this) {
                    Log.i(MainActivity.TAG, "GUEST_FRE other activity resumed: " + a.getClass().getSimpleName() + " -> finishing first run");
                    getApplication().unregisterActivityLifecycleCallbacks(this);
                    finish();
                }
            }
            @Override public void onActivityCreated(Activity a, Bundle b) {}
            @Override public void onActivityStarted(Activity a) {}
            @Override public void onActivityPaused(Activity a) {}
            @Override public void onActivityStopped(Activity a) {}
            @Override public void onActivitySaveInstanceState(Activity a, Bundle b) {}
            @Override public void onActivityDestroyed(Activity a) {}
        });
        try {
            Intent fill = new Intent().putExtra("mp_fill", "fill-ok");
            pi.send(this, 0, fill, null, null, null, null);
            Log.i(MainActivity.TAG, "GUEST_FRE sent");
        } catch (Throwable e) {
            Log.i(MainActivity.TAG, "GUEST_FRE MP_FRE_FAIL send " + e);
        }
    }
}
