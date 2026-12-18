package com.miladi.mptest.guest;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

/**
 * 1.12: an app that opens a screen from the background (a call / alarm style start): finishes at once and starts
 * SecondActivity [delay] ms later, while the CI has sent the phone to the home screen.
 */
public class BgStartActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        final Context app = getApplicationContext();
        long delay = getIntent().getLongExtra("delay", 6000);
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            try {
                app.startActivity(new Intent(app, SecondActivity.class).putExtra("from_bg", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                Log.i(MainActivity.TAG, "GUEST_BGSTART start called");
            } catch (Throwable t) {
                Log.i(MainActivity.TAG, "GUEST_BGSTART start threw " + t);
            }
        }, delay);
        Log.i(MainActivity.TAG, "GUEST_BGSTART armed delay=" + delay);
        finish();
    }
}
