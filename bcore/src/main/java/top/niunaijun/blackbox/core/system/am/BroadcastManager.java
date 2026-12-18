package top.niunaijun.blackbox.core.system.am;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;

import android.content.IntentFilter;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.Set;
import java.util.TreeSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.core.system.pm.BPackage;
import top.niunaijun.blackbox.core.system.pm.BPackageManagerService;
import top.niunaijun.blackbox.core.system.pm.BPackageSettings;
import top.niunaijun.blackbox.core.system.pm.PackageMonitor;
import top.niunaijun.blackbox.entity.am.PendingResultData;
import top.niunaijun.blackbox.proxy.ProxyBroadcastReceiver;
import top.niunaijun.blackbox.utils.Slog;
import top.niunaijun.blackbox.utils.SpaceLog;


public class BroadcastManager implements PackageMonitor {
    public static final String TAG = "BroadcastManager";

    public static final int TIMEOUT = 9000;

    public static final int MSG_TIME_OUT = 1;

    private static BroadcastManager sBroadcastManager;

    private final BActivityManagerService mAms;
    private final BPackageManagerService mPms;
    private final Map<String, PendingResultData> mReceiversData = new HashMap<>();

    private final Handler mHandler = new Handler(Looper.getMainLooper()) {
        @Override
        public void handleMessage(Message msg) {
            super.handleMessage(msg);
            switch (msg.what) {
                case MSG_TIME_OUT:
                    try {
                        PendingResultData data = (PendingResultData) msg.obj;
                        data.build().finish();
                        Slog.d(TAG, "Timeout Receiver: " + data);
                    } catch (Throwable ignore) {
                    }
                    break;
            }
        }
    };

    public static BroadcastManager startSystem(BActivityManagerService ams, BPackageManagerService pms) {
        if (sBroadcastManager == null) {
            synchronized (BroadcastManager.class) {
                if (sBroadcastManager == null) {
                    sBroadcastManager = new BroadcastManager(ams, pms);
                }
            }
        }
        return sBroadcastManager;
    }

    public BroadcastManager(BActivityManagerService ams, BPackageManagerService pms) {
        mAms = ams;
        mPms = pms;
    }

    /*
     * Mi Parallel 1.9: ONE shared proxy receiver for the whole engine instead of one registered receiver per
     * guest manifest receiver per intent-filter (upstream NewBlackbox). The upstream scheme registered ~10-40
     * receivers per app (Google Play services alone has hundreds of filters) and onPackageInstalled dropped the
     * old list WITHOUT unregistering it, so every install/update/second-space install leaked all of them. Android
     * caps a process at 1000 registered receivers -> :black hit "Too many receivers, total of 1000" and every
     * further install (Google services in space 2) failed.
     *
     * What the system actually delivers here is only the shadow intent a guest's sendBroadcast is rewritten to
     * (BActivityManagerService.sendBroadcast: action only, package = host, no data/type/categories), and
     * ProxyBroadcastReceiver drops anything without the "_B_|_target_" extra. So an action-only filter carrying
     * the union of all guest receiver actions matches exactly what can be dispatched (filters with a data spec
     * never matched the data-less shadow before). The real intent is resolved per guest in
     * scheduleBroadcastReceiver. Registered NOT exported on 33+: only same-uid guest processes send the shadow.
     */
    private static final int ACTIONS_PER_RECEIVER = 800;
    private final List<BroadcastReceiver> mShared = new ArrayList<>();
    private Set<String> mSharedActions = new TreeSet<>();

    public void startup() {
        mPms.addPackageMonitor(this);
        refreshShared("startup");
    }

    /** Number of receivers this engine has registered with the system (for diagnostics / CI). */
    public int registeredCount() {
        synchronized (mShared) {
            return mShared.size() + 1; // + the package-changed receiver of BPackageManagerService
        }
    }

    private Set<String> collectActions() {
        Set<String> actions = new TreeSet<>();
        List<BPackageSettings> all = mPms.getBPackageSettings();
        for (BPackageSettings ps : all) {
            BPackage bPackage = ps == null ? null : ps.pkg;
            if (bPackage == null || bPackage.receivers == null) continue;
            for (BPackage.Activity receiver : bPackage.receivers) {
                if (receiver == null || receiver.intents == null) continue;
                for (BPackage.ActivityIntentInfo info : receiver.intents) {
                    if (info == null || info.intentFilter == null) continue;
                    Iterator<String> it = info.intentFilter.actionsIterator();
                    while (it != null && it.hasNext()) {
                        String a = it.next();
                        if (a != null && !a.isEmpty()) actions.add(a);
                    }
                }
            }
        }
        return actions;
    }

    private void refreshShared(String why) {
        synchronized (mShared) {
            Set<String> actions;
            try {
                actions = collectActions();
            } catch (Throwable t) {
                SpaceLog.w("receivers", null, -1, "collect failed (" + why + ")", t);
                return;
            }
            if (actions.equals(mSharedActions) && (!mShared.isEmpty() || actions.isEmpty())) return;
            List<BroadcastReceiver> fresh = new ArrayList<>();
            List<String> list = new ArrayList<>(actions);
            for (int i = 0; i < list.size(); i += ACTIONS_PER_RECEIVER) {
                IntentFilter filter = new IntentFilter();
                for (String a : list.subList(i, Math.min(list.size(), i + ACTIONS_PER_RECEIVER))) filter.addAction(a);
                ProxyBroadcastReceiver r = new ProxyBroadcastReceiver();
                try {
                    Context ctx = BlackBoxCore.getContext();
                    if (Build.VERSION.SDK_INT >= 33) {
                        ctx.registerReceiver(r, filter, Context.RECEIVER_NOT_EXPORTED);
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        ctx.registerReceiver(r, filter, Context.RECEIVER_EXPORTED);
                    } else {
                        ctx.registerReceiver(r, filter);
                    }
                    fresh.add(r);
                } catch (Throwable t) {
                    SpaceLog.w("receivers", null, -1, "register failed (" + why + ")", t);
                }
            }
            // new set is live before the old one goes, so no guest broadcast falls into a gap
            for (BroadcastReceiver old : mShared) {
                try {
                    BlackBoxCore.getContext().unregisterReceiver(old);
                } catch (Throwable ignored) {
                }
            }
            mShared.clear();
            mShared.addAll(fresh);
            mSharedActions = actions;
            SpaceLog.i("receivers", null, -1, why + ": " + actions.size() + " actions on " + fresh.size() + " shared receiver(s)");
        }
    }

    public void sendBroadcast(PendingResultData pendingResultData) {
        synchronized (mReceiversData) {
            
            mReceiversData.put(pendingResultData.mBToken, pendingResultData);
            Message obtain = Message.obtain(mHandler, MSG_TIME_OUT, pendingResultData);
            mHandler.sendMessageDelayed(obtain, TIMEOUT);
        }
    }

    public void finishBroadcast(PendingResultData data) {
        synchronized (mReceiversData) {
            
            mHandler.removeMessages(MSG_TIME_OUT, mReceiversData.get(data.mBToken));
        }
    }

    @Override
    public void onPackageUninstalled(String packageName, boolean removeApp, int userId) {
        if (removeApp) refreshShared("removed " + packageName);
    }

    @Override
    public void onPackageInstalled(String packageName, int userId) {
        refreshShared("installed " + packageName);
    }
}
