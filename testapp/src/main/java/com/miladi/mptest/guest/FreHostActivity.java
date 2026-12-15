package com.miladi.mptest.guest;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;

/**
 * 1.10: mimics how Chromium (Chrome, Brave, Cromite...) starts its first-run screen: the launching activity creates a
 * PendingIntent for the activity to open when first run is complete, hands it to the first-run activity in an extra
 * (FirstRunActivityBase.EXTRA_FRE_COMPLETE_LAUNCH_INTENT) and finishes. See FreActivity for the other half.
 */
public class FreHostActivity extends Activity {
    static final String EXTRA_DONE_INTENT = "mp_fre_complete_launch_intent";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Intent done = new Intent(this, FreDoneActivity.class).putExtra("mp_orig", "orig-ok")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        int flags = PendingIntent.FLAG_ONE_SHOT | PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pi = PendingIntent.getActivity(this, 101, done, flags);
        // a second PendingIntent with the SAME request code for another activity: must not replace the first one
        // (identity is the target intent, not the extras the engine stores it in)
        PendingIntent other = PendingIntent.getActivity(this, 101, new Intent(this, SecondActivity.class), flags);
        Log.i(MainActivity.TAG, "GUEST_FRE created pi distinct=" + !pi.equals(other));
        startActivity(new Intent(this, FreActivity.class).putExtra(EXTRA_DONE_INTENT, pi)
                .putExtra("distinct", !pi.equals(other)));
        finish();
    }
}
