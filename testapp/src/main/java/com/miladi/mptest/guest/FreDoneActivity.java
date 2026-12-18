package com.miladi.mptest.guest;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import android.widget.TextView;

/** 1.10: what the first-run PendingIntent opens (Chromium: ChromeTabbedActivity). */
public class FreDoneActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        TextView t = new TextView(this);
        t.setPadding(48, 160, 48, 48);
        t.setTextSize(20);
        t.setText("MP_FRE_DONE");
        setContentView(t);
    }

    @Override
    protected void onResume() {
        super.onResume();
        Log.i(MainActivity.TAG, "GUEST_FRE MP_FRE_DONE orig=" + getIntent().getStringExtra("mp_orig")
                + " fill=" + getIntent().getStringExtra("mp_fill"));
    }
}
