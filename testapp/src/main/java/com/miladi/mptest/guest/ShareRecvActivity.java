package com.miladi.mptest.guest;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.widget.TextView;

import java.io.InputStream;

/** 1.12: receives a share (text and/or a stream) and reports what it got and whether the stream was readable. */
public class ShareRecvActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Intent i = getIntent();
        String text = i.getStringExtra(Intent.EXTRA_TEXT);
        Uri u = i.getParcelableExtra(Intent.EXTRA_STREAM);
        if (u == null && i.getClipData() != null && i.getClipData().getItemCount() > 0) u = i.getClipData().getItemAt(0).getUri();
        String read = "none";
        if (u != null) {
            try (InputStream in = getContentResolver().openInputStream(u)) {
                byte[] buf = new byte[256];
                int n = in.read(buf);
                read = "ok:" + new String(buf, 0, Math.max(0, n)).trim();
            } catch (Throwable t) {
                read = "fail:" + t.getClass().getSimpleName() + ":" + t.getMessage();
            }
        }
        Log.i(MainActivity.TAG, "GUEST_SHARE text=" + text + " uri=" + u + " read=" + read);
        TextView t = new TextView(this);
        t.setPadding(48, 160, 48, 48);
        t.setText("MP_SHARE_SCREEN " + text + " " + read);
        setContentView(t);
    }
}
