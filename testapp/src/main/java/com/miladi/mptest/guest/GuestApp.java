package com.miladi.mptest.guest;

import android.app.Application;
import android.content.Context;

import java.util.Locale;

/**
 * 1.7: records the default locale the guest sees at its earliest point (like Chromium's early native init), so the
 * activity can report whether it changed afterwards (the Chrome Dev "Killing process because of OS locale change" path).
 */
public class GuestApp extends Application {
    static volatile String sEarlyLocale;

    @Override
    protected void attachBaseContext(Context base) {
        sEarlyLocale = Locale.getDefault().toLanguageTag();
        super.attachBaseContext(base);
    }
}
