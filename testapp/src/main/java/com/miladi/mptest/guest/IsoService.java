package com.miladi.mptest.guest;

import android.app.Service;
import android.content.Intent;
import android.os.Binder;
import android.os.IBinder;

/**
 * 1.6: stands in for a Chromium renderer / GeckoView content process: an isolated-process service that the
 * guest binds with Context.bindIsolatedService(..., instanceName, ...). Inside the space it runs in an ordinary
 * stub process, so the engine must drop the instance name and the isolated-only flags or the system rejects the bind.
 */
public class IsoService extends Service {
    private final Binder binder = new Binder();

    @Override
    public IBinder onBind(Intent intent) {
        return binder;
    }
}
