package com.miladi.mptest.guest;

import android.app.Service;
import android.content.Intent;
import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;

/**
 * 1.6: stands in for a Chromium renderer / GeckoView content process: an isolated-process service that the
 * guest binds with Context.bindIsolatedService(..., instanceName, ...). Inside the space it runs in an ordinary
 * stub process, so the engine must drop the instance name and the isolated-only flags or the system rejects the bind.
 *
 * <p>1.8: transaction {@link #DIE} kills the process, like a renderer that goes away while still bound — the system
 * then restarts the stub service by itself, the case in which two apps used to end up in one stub process.
 */
public class IsoService extends Service {
    static final int DIE = IBinder.FIRST_CALL_TRANSACTION + 7;

    private final Binder binder = new Binder() {
        @Override
        protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws android.os.RemoteException {
            if (code == DIE) {
                android.os.Process.killProcess(android.os.Process.myPid());
                return true;
            }
            return super.onTransact(code, data, reply, flags);
        }
    };

    @Override
    public IBinder onBind(Intent intent) {
        return binder;
    }
}
