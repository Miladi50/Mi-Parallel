package com.miladi.mptest.guest;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;

/**
 * 1.12 (run on the PHONE, not in the space): shares a file of its own non-exported provider to Mi Parallel's
 * "share to an app in Mi Parallel" screen with a read grant, like any app's share sheet does.
 */
public class ShareOutActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Uri u = Uri.parse("content://com.miladi.mptest.guest.share/hello.txt");
        Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, u)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .setComponent(new ComponentName("com.milad.miparallel", "com.milad.micloner.share.ShareIntoSpaceActivity"));
        try {
            startActivity(i);
            Log.i(MainActivity.TAG, "GUEST_SHAREOUT sent " + u);
        } catch (Throwable t) {
            Log.i(MainActivity.TAG, "GUEST_SHAREOUT threw " + t);
        }
        finish();
    }
}
