package com.miladi.mptest.guest;

import android.app.Activity;
import android.os.Bundle;
import android.widget.TextView;

public class SecondActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        TextView t = new TextView(this);
        t.setText("MP_SECOND_OK");
        android.util.Log.i(MainActivity.TAG, "GUEST_SECOND from_bg=" + getIntent().getBooleanExtra("from_bg", false)
                + " from_notif=" + getIntent().getBooleanExtra("from_notif", false));
        setContentView(t);
    }
}
