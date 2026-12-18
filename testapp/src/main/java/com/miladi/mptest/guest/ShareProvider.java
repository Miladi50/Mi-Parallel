package com.miladi.mptest.guest;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileOutputStream;

/** 1.12: a non-exported provider with grantUriPermissions (the shared file of ShareOutActivity). */
public class ShareProvider extends ContentProvider {
    @Override public boolean onCreate() { return true; }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) {
        try {
            String where = getContext().getApplicationInfo().dataDir.contains("miparallel") ? "space" : "phone";
            File f = new File(getContext().getCacheDir(), "hello.txt");
            try (FileOutputStream o = new FileOutputStream(f)) { o.write(("hello-share-" + where).getBytes()); }
            return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
        } catch (Exception e) {
            return null;
        }
    }

    @Override public String getType(Uri uri) { return "text/plain"; }
    @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
