package com.miladi.mptest.guest;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.widget.TextView;

/** 1.11.2: what Chromium does when AccountManager can't add a Google account: start Settings.ACTION_ADD_ACCOUNT. */
public class AddAcctActivity extends Activity {
    private boolean started;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        TextView t = new TextView(this);
        t.setPadding(48, 160, 48, 48);
        t.setTextSize(20);
        t.setText("MP_ADDACCT_SCREEN");
        setContentView(t);
    }

    @Override
    protected void onResume() {
        super.onResume();
        Log.i(MainActivity.TAG, "GUEST_ADDACCT resumed started=" + started);
        if (started) return;
        started = true;
        String type = getIntent().getStringExtra("type");
        Intent i = new Intent(android.provider.Settings.ACTION_ADD_ACCOUNT)
                .putExtra(android.provider.Settings.EXTRA_ACCOUNT_TYPES, new String[]{type != null ? type : MpAuthService.TYPE});
        try {
            startActivity(i);
            Log.i(MainActivity.TAG, "GUEST_ADDACCT start ok type=" + type);
        } catch (Throwable e) {
            Log.i(MainActivity.TAG, "GUEST_ADDACCT start threw " + e);
        }
    }
}
