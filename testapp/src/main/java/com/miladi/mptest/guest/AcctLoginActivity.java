package com.miladi.mptest.guest;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.TextView;

/** 1.11.2: the authenticator's own sign-in screen; closes after 3 s like a user backing out of it. */
public class AcctLoginActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        TextView t = new TextView(this);
        t.setPadding(48, 160, 48, 48);
        t.setTextSize(20);
        t.setText("MP_ACCT_LOGIN");
        setContentView(t);
        Log.i(MainActivity.TAG, "GUEST_ACCT_LOGIN shown");
        new Handler(Looper.getMainLooper()).postDelayed(this::finish, 3000);
    }
}
