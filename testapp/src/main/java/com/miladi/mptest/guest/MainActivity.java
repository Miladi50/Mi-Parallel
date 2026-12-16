package com.miladi.mptest.guest;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Parcel;
import android.os.LocaleList;
import android.os.Looper;
import android.util.Log;
import android.widget.TextView;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;

/** Runs a few everyday app operations inside the parallel space and prints the result (read by the CI test). */
public class MainActivity extends Activity {
    static final String TAG = "MPGuestTest";
    private TextView text;
    private final StringBuilder report = new StringBuilder();
    private volatile boolean receiverOk = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        text = new TextView(this);
        text.setTextSize(18);
        text.setPadding(32, 96, 32, 32);
        setContentView(text);
        line("MP_GUEST_OK");
        line("pkg=" + getPackageName());
        // 1.4: reproduce the exact crash path of normal AndroidX AppCompat per-app language apps
        // (e.g. com.banyac.midrive.app.na / 70mai). AppCompatDelegate.applyAppLocales() calls
        // LocaleManager.setApplicationLocales() in the launching Activity's onCreate. Before 1.4 the
        // guest hit the real LocaleManagerService with the host uid and threw SecurityException
        // ("Neither user <uid> nor current process has CHANGE_CONFIGURATION"), so the activity never
        // resumed. This call is deliberately UNCAUGHT: if the engine stops proxying ILocaleManager,
        // the guest crashes here and the "activity_resumed" CI gate fails. SDK 33+ only (the service
        // does not exist before Tiramisu).
        if (Build.VERSION.SDK_INT >= 33) {
            android.app.LocaleManager lm =
                    (android.app.LocaleManager) getSystemService(Context.LOCALE_SERVICE);
            if (lm != null) {
                lm.setApplicationLocales(LocaleList.forLanguageTags("fa"));
                String tags = lm.getApplicationLocales().toLanguageTags();
                line("locale=ok (MP_LOCALE_OK tags=" + tags + ")");
            } else {
                line("locale=skip (no LocaleManager)");
            }
        } else {
            line("locale=skip (SDK " + Build.VERSION.SDK_INT + " < 33)");
        }
        // 1.6: which launcher entry started us (must be the ENABLED alias ".Launcher", not the disabled one)
        line("MP_LAUNCHED_AS=" + (getIntent() != null && getIntent().getComponent() != null
                ? getIntent().getComponent().getShortClassName() : "?"));
        // 1.6: the exact Firefox crash path: RoleManager.isRoleHeld(ROLE_BROWSER) during start-up. Before 1.6 the
        // real RoleManagerService threw "SecurityException: Package <guest> does not belong to <host uid>". This
        // call is deliberately UNCAUGHT, so if the engine stops proxying IRoleManager the guest crashes here and the
        // activity_resumed gate fails. API 29+ only (RoleManager does not exist before Q).
        if (Build.VERSION.SDK_INT >= 29) {
            android.app.role.RoleManager rm = (android.app.role.RoleManager) getSystemService(Context.ROLE_SERVICE);
            if (rm != null) {
                boolean held = rm.isRoleHeld(android.app.role.RoleManager.ROLE_BROWSER);
                line("role=ok (MP_ROLE_OK browser_held=" + held + ")");
            } else {
                line("role=skip (no RoleManager)");
            }
        } else {
            line("role=skip (SDK " + Build.VERSION.SDK_INT + " < 29)");
        }
        // 1.6: the Chromium/GeckoView renderer path: bind an isolated service with an instance name.
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                boolean ok = bindIsolatedService(new Intent(this, IsoService.class), BIND_AUTO_CREATE, "renderer0",
                        getMainExecutor(), new android.content.ServiceConnection() {
                            @Override public void onServiceConnected(android.content.ComponentName n, android.os.IBinder b) {
                                Log.i(TAG, "GUEST_ISO MP_ISO_OK connected " + n.getShortClassName());
                                churn(0, 0, 0);
                            }
                            @Override public void onServiceDisconnected(android.content.ComponentName n) { }
                        });
                line("iso_bind=" + (ok ? "ok (requested)" : "FAIL (bindIsolatedService returned false)"));
                if (!ok) Log.i(TAG, "GUEST_ISO MP_ISO_FAIL returned-false");
            } catch (Throwable t) {
                line("iso_bind=FAIL " + t);
                Log.i(TAG, "GUEST_ISO MP_ISO_FAIL " + t);
            }
        } else {
            Log.i(TAG, "GUEST_ISO MP_ISO_SKIP sdk" + Build.VERSION.SDK_INT);
        }
        check("files", () -> {
            File f = new File(getFilesDir(), "probe.txt");
            try (FileOutputStream o = new FileOutputStream(f)) { o.write("hello".getBytes()); }
            byte[] b = new byte[5];
            try (FileInputStream i = new FileInputStream(f)) { if (i.read(b) != 5) throw new IllegalStateException("short read"); }
            if (!"hello".equals(new String(b))) throw new IllegalStateException("bad content");
            return getFilesDir().getAbsolutePath();
        });
        check("prefs", () -> {
            SharedPreferences p = getSharedPreferences("probe", MODE_PRIVATE);
            int n = p.getInt("n", 0) + 1;
            if (!p.edit().putInt("n", n).commit()) throw new IllegalStateException("commit failed");
            return "launch#" + n;
        });
        check("provider", () -> {
            Bundle r = getContentResolver().call(Uri.parse("content://com.miladi.mptest.guest.echo"), "echo", "ping", null);
            if (r == null || !"ping".equals(r.getString("echo"))) throw new IllegalStateException("no echo");
            return "echo";
        });
        check("service", () -> {
            startService(new Intent(this, EchoService.class));
            return "started";
        });
        BroadcastReceiver rcv = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) { receiverOk = true; }
        };
        check("receiver", () -> {
            registerReceiver(rcv, new IntentFilter("com.miladi.mptest.guest.PING"));
            Intent i = new Intent("com.miladi.mptest.guest.PING").setPackage(getPackageName());
            sendBroadcast(i);
            return "registered";
        });
        // 1.9: AppOps calls whose binder method returns SyncNotedAppOp (API 31+) must not throw ClassCastException
        check("appops", () -> {
            android.app.AppOpsManager ao = (android.app.AppOpsManager) getSystemService(APP_OPS_SERVICE);
            int uid = android.os.Process.myUid();
            String op = android.app.AppOpsManager.OPSTR_COARSE_LOCATION;
            int note = ao.noteOpNoThrow(op, uid, getPackageName());
            int start = ao.startOpNoThrow(op, uid, getPackageName());
            ao.finishOp(op, uid, getPackageName());
            int proxy = ao.noteProxyOpNoThrow(op, getPackageName());
            int chk = ao.checkOpNoThrow(op, uid, getPackageName());
            return "MP_APPOPS=ok note=" + note + " start=" + start + " proxy=" + proxy + " check=" + chk;
        });
        // 1.9: the manifest receiver is reached through the engine's shared proxy receiver
        check("manifest_receiver_send", () -> {
            sendBroadcast(new Intent("com.miladi.mptest.guest.MPING").setPackage(getPackageName()));
            return "sent";
        });
        // 1.3: proof that a class living in a split APK is reachable from the guest's class loader.
        check("split", () -> {
            Class<?> c = Class.forName("com.miladi.mptest.split.SplitHello");
            Object v = c.getMethod("hello").invoke(null);
            if (!"split-dex-ok".equals(v)) throw new IllegalStateException("bad split value " + v);
            return String.valueOf(v);
        });
        line("classloader=" + getClassLoader());
        // 1.3: what an anti-virtualization check would see. With "Bypass detection" off these simply report the
        // container (expected); with it on, maps/mounts must not name the host and the installer must be Play.
        check("maps", () -> {
            int hits = 0, lines = 0;
            try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader("/proc/self/maps"))) {
                String l;
                while ((l = r.readLine()) != null) {
                    lines++;
                    if (l.contains("blackbox") || l.contains("miparallel")) hits++;
                }
            }
            return "lines=" + lines + " MP_MAPS_HITS=" + hits;
        });
        check("mounts", () -> {
            int hits = 0;
            try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader("/proc/self/mounts"))) {
                String l;
                while ((l = r.readLine()) != null) if (l.contains("blackbox") || l.contains("miparallel")) hits++;
            }
            return "MP_MOUNTS_HITS=" + hits;
        });
        check("installer", () -> "MP_INSTALLER=" + getPackageManager().getInstallerPackageName(getPackageName()));
        // 1.7: the install source the guest sees must be the one the phone recorded (Pairip's local installer check
        // reads exactly this), unless "Bypass detection" is on.
        check("installsrc", () -> {
            if (Build.VERSION.SDK_INT < 30) return "MP_INSTALL_SRC=n/a";
            android.content.pm.InstallSourceInfo i = getPackageManager().getInstallSourceInfo(getPackageName());
            return "MP_INSTALL_SRC=" + (i == null ? "null" : i.getInstallingPackageName());
        });
        // 1.7: Play's package as the guest sees it must be the real one (or absent), never the old hand-made fake
        // (version 33.8.16-21, no signatures) that made Google Play services report SERVICE_INVALID.
        check("vending", () -> {
            try {
                android.content.pm.PackageInfo pi = getPackageManager().getPackageInfo("com.android.vending",
                        android.content.pm.PackageManager.GET_SIGNATURES);
                boolean fake = "33.8.16-21".equals(pi.versionName) || pi.signatures == null || pi.signatures.length == 0;
                return "MP_VENDING=" + pi.versionName + " MP_VENDING_FAKE=" + (fake ? 1 : 0);
            } catch (android.content.pm.PackageManager.NameNotFoundException e) {
                return "MP_VENDING=absent MP_VENDING_FAKE=0";
            }
        });
        // 1.7: locale seen at Application start must still be the default now (Chromium kills itself otherwise).
        check("localestable", () -> {
            String early = GuestApp.sEarlyLocale, now = java.util.Locale.getDefault().toLanguageTag();
            return (now.equals(early) ? "MP_LOCALE_STABLE" : "MP_LOCALE_FLIP") + " early=" + early + " now=" + now;
        });
        // 1.7: Pairip-style licence bind (Intent action + setPackage("com.android.vending")). It must come back at once
        // (true or false) and, when true, get an answer; it must never leave the app waiting on a dead Play copy.
        probeLicensingBind();
        // 1.5: what device does the guest think it runs on, and does its data survive / disappear as it should?
        check("device", () -> "MP_MODEL=" + android.os.Build.MODEL + " MP_MANUFACTURER=" + android.os.Build.MANUFACTURER
                + " MP_FINGERPRINT=" + android.os.Build.FINGERPRINT);
        check("mark", () -> {
            java.io.File mark = new java.io.File(getFilesDir(), "mp_mark");
            boolean existed = mark.isFile();
            if (!existed) {
                try (java.io.FileOutputStream o = new java.io.FileOutputStream(mark)) { o.write("mark".getBytes()); }
            }
            java.io.File db = getDatabasePath("mp_mark.db");
            if (db.getParentFile() != null) db.getParentFile().mkdirs();
            if (!db.isFile()) {
                try (java.io.FileOutputStream o = new java.io.FileOutputStream(db)) { o.write("db".getBytes()); }
            }
            getSharedPreferences("mp_mark", MODE_PRIVATE).edit().putBoolean("seen", true).apply();
            return "MP_MARK=" + (existed ? "kept" : "fresh");
        });
        // 1.10: an account of the app's own authenticator, kept in the space (reset space to factory must remove it)
        check("acct", () -> {
            android.accounts.AccountManager am = android.accounts.AccountManager.get(this);
            android.accounts.Account[] have = am.getAccountsByType(MpAuthService.TYPE);
            boolean existed = have != null && have.length > 0;
            if (!existed) am.addAccountExplicitly(new android.accounts.Account("mp-ci", MpAuthService.TYPE), null, null);
            return "MP_ACCT=" + (existed ? "kept" : "fresh");
        });
        check("cmdline", () -> {
            byte[] b = new byte[256];
            int n;
            try (FileInputStream i = new FileInputStream("/proc/self/cmdline")) { n = i.read(b); }
            String cmd = new String(b, 0, Math.max(n, 0)).replace('\0', ' ').trim();
            return "MP_CMDLINE=" + cmd;
        });
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            line("receiver_delivery=" + (receiverOk ? "ok" : "MISSING"));
            line("MP_MANIFEST_RCV=" + (PingReceiver.got ? "ok" : "MISSING"));
            line("MP_GUEST_DONE");
            Log.i(TAG, "GUEST_REPORT " + report.toString().replace('\n', ' '));
        }, 1500);
        Log.i(TAG, "GUEST_STARTED pkg=" + getPackageName() + " pid=" + android.os.Process.myPid());
        PendingProbe.run(this);
    }

    private void probeLicensingBind() {
        final long t0 = android.os.SystemClock.uptimeMillis();
        final boolean[] answered = {false};
        android.content.ServiceConnection conn = new android.content.ServiceConnection() {
            @Override public void onServiceConnected(android.content.ComponentName n, android.os.IBinder b) {
                answered[0] = true;
                Log.i(TAG, "GUEST_LIC MP_LIC_CONNECTED ms=" + (android.os.SystemClock.uptimeMillis() - t0) + " " + n.flattenToShortString());
                try { unbindService(this); } catch (Throwable ignored) { }
            }
            @Override public void onServiceDisconnected(android.content.ComponentName n) { }
            @Override public void onNullBinding(android.content.ComponentName n) {
                answered[0] = true;
                Log.i(TAG, "GUEST_LIC MP_LIC_NULL_BINDING ms=" + (android.os.SystemClock.uptimeMillis() - t0));
                try { unbindService(this); } catch (Throwable ignored) { }
            }
        };
        boolean r;
        try {
            Intent i = new Intent("com.android.vending.licensing.ILicensingService").setPackage("com.android.vending");
            r = bindService(i, conn, Context.BIND_AUTO_CREATE);
        } catch (Throwable t) {
            r = false;
            Log.i(TAG, "GUEST_LIC_THROW " + t);
        }
        final long callMs = android.os.SystemClock.uptimeMillis() - t0;
        final boolean ret = r;
        Log.i(TAG, "GUEST_LIC_CALL MP_LIC_RET=" + ret + " call_ms=" + callMs);
        if (!ret) {
            try { unbindService(conn); } catch (Throwable ignored) { }
            Log.i(TAG, "GUEST_LIC MP_LIC_DONE ret=false call_ms=" + callMs);
            return;
        }
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (!answered[0]) Log.i(TAG, "GUEST_LIC MP_LIC_TIMEOUT call_ms=" + callMs);
            else Log.i(TAG, "GUEST_LIC MP_LIC_DONE ret=true call_ms=" + callMs);
        }, 8000);
    }

    interface Probe { String run() throws Exception; }

    private void check(String name, Probe p) {
        try {
            line(name + "=ok (" + p.run() + ")");
        } catch (Throwable t) {
            line(name + "=FAIL " + t);
            Log.w(TAG, "probe " + name + " failed", t);
        }
    }

    private void line(String s) {
        report.append(s).append('\n');
        text.setText(report.toString());
    }

    /**
     * 1.8: renderer churn, the way Chromium restarts renderers: bind an isolated service with a new instance name,
     * kill its process while still bound, unbind, bind the next one. Every round must connect again; the engine must
     * never hand a dying or system-restarted stub to the next bind (Brave crashed on "Not allowed to bind" after this).
     */
    private static final int CHURN_ROUNDS = 6;

    private void churn(int round, int ok, int failed) {
        if (round >= CHURN_ROUNDS) {
            Log.i(TAG, "GUEST_ISO_CHURN MP_ISO_CHURN ok=" + ok + "/" + CHURN_ROUNDS + " failed=" + failed);
            return;
        }
        final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
        final boolean[] done = {false};
        final android.content.ServiceConnection[] holder = new android.content.ServiceConnection[1];
        holder[0] = new android.content.ServiceConnection() {
            @Override public void onServiceConnected(android.content.ComponentName n, android.os.IBinder b) {
                if (done[0]) return;
                done[0] = true;
                try {
                    Parcel d = Parcel.obtain();
                    b.transact(IsoService.DIE, d, null, IBinder.FLAG_ONEWAY);
                    d.recycle();
                } catch (Throwable ignored) {
                }
                h.postDelayed(() -> {
                    try { unbindService(holder[0]); } catch (Throwable ignored) { }
                    h.postDelayed(() -> churn(round + 1, ok + 1, failed), 300);
                }, 300);
            }
            @Override public void onServiceDisconnected(android.content.ComponentName n) { }
        };
        boolean requested;
        try {
            requested = bindIsolatedService(new Intent(this, IsoService.class), BIND_AUTO_CREATE, "churn" + round,
                    getMainExecutor(), holder[0]);
        } catch (Throwable t) {
            Log.i(TAG, "GUEST_ISO_CHURN round " + round + " threw " + t);
            requested = false;
        }
        if (!requested) {
            churn(round + 1, ok, failed + 1);
            return;
        }
        h.postDelayed(() -> {
            if (done[0]) return;
            done[0] = true;
            Log.i(TAG, "GUEST_ISO_CHURN round " + round + " did not connect in 8 s");
            try { unbindService(holder[0]); } catch (Throwable ignored) { }
            churn(round + 1, ok, failed + 1);
        }, 8000);
    }
}
