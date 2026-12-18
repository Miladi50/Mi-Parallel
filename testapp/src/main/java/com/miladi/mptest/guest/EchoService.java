package com.miladi.mptest.guest;

import android.app.Service;
import android.content.Intent;
import android.os.IBinder;
import android.util.Log;

public class EchoService extends Service {
    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Log.i(MainActivity.TAG, "SERVICE_STARTED");
        stopSelf(startId);
        return START_NOT_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
