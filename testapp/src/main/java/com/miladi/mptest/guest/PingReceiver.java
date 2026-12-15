package com.miladi.mptest.guest;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/** 1.9: manifest-declared receiver; the space must deliver the guest's own broadcast to it (shared proxy receiver). */
public class PingReceiver extends BroadcastReceiver {
    static volatile boolean got = false;

    @Override
    public void onReceive(Context c, Intent i) {
        got = true;
        Log.i(MainActivity.TAG, "GUEST_MANIFEST_RCV MP_MANIFEST_RCV_OK " + i.getAction());
    }
}
