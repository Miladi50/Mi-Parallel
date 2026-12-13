package com.miladi.mptest.guest;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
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
        check("cmdline", () -> {
            byte[] b = new byte[256];
            int n;
            try (FileInputStream i = new FileInputStream("/proc/self/cmdline")) { n = i.read(b); }
            String cmd = new String(b, 0, Math.max(n, 0)).replace('\0', ' ').trim();
            return "MP_CMDLINE=" + cmd;
        });
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            line("receiver_delivery=" + (receiverOk ? "ok" : "MISSING"));
            line("MP_GUEST_DONE");
            Log.i(TAG, "GUEST_REPORT " + report.toString().replace('\n', ' '));
        }, 1500);
        Log.i(TAG, "GUEST_STARTED pkg=" + getPackageName() + " pid=" + android.os.Process.myPid());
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
}
