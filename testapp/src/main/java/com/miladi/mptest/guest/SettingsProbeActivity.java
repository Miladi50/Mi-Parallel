package com.miladi.mptest.guest;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;

/** 1.12: an app's own "App info" button (ACTION_APPLICATION_DETAILS_SETTINGS for itself). */
public class SettingsProbeActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String action = getIntent().getStringExtra("action");
        Intent i;
        if ("notif".equals(action)) {
            i = new Intent("android.settings.APP_NOTIFICATION_SETTINGS").putExtra("android.provider.extra.APP_PACKAGE", getPackageName());
        } else {
            i = new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()));
        }
        try {
            startActivity(i);
            Log.i(MainActivity.TAG, "GUEST_SETTINGS start ok " + i.getAction());
        } catch (Throwable t) {
            Log.i(MainActivity.TAG, "GUEST_SETTINGS start threw " + t);
        }
        finish();
    }
}
