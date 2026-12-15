package com.miladi.mptest.guest;

import android.accounts.AbstractAccountAuthenticator;
import android.accounts.Account;
import android.accounts.AccountAuthenticatorResponse;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.IBinder;

/** 1.10: a minimal account authenticator, so CI can prove "reset space to factory" removes the app's accounts. */
public class MpAuthService extends Service {
    static final String TYPE = "com.miladi.mptest.account";

    @Override
    public IBinder onBind(Intent intent) { return new Auth(this).getIBinder(); }

    static class Auth extends AbstractAccountAuthenticator {
        Auth(Context c) { super(c); }
        @Override public Bundle editProperties(AccountAuthenticatorResponse r, String t) { return null; }
        @Override public Bundle addAccount(AccountAuthenticatorResponse r, String t, String tt, String[] f, Bundle o) { return null; }
        @Override public Bundle confirmCredentials(AccountAuthenticatorResponse r, Account a, Bundle o) { return null; }
        @Override public Bundle getAuthToken(AccountAuthenticatorResponse r, Account a, String t, Bundle o) { return null; }
        @Override public String getAuthTokenLabel(String t) { return "MP"; }
        @Override public Bundle updateCredentials(AccountAuthenticatorResponse r, Account a, String t, Bundle o) { return null; }
        @Override public Bundle hasFeatures(AccountAuthenticatorResponse r, Account a, String[] f) { return null; }
    }
}
