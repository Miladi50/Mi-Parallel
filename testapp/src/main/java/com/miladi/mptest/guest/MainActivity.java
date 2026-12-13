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
