package top.niunaijun.blackbox.fake.service;

import top.niunaijun.blackbox.BlackBoxCore;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationChannelGroup;
import android.content.Context;
import android.os.Build;
import android.os.IBinder;
import android.os.IInterface;

import androidx.annotation.RequiresApi;

import java.lang.reflect.Method;
import java.util.List;

import black.android.app.BRNotificationManager;
import black.android.content.pm.BRParceledListSlice;
import black.android.content.pm.ParceledListSliceContext;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.fake.frameworks.BNotificationManager;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.utils.MethodParameterUtils;
import top.niunaijun.blackbox.utils.compat.BuildCompat;
import top.niunaijun.blackbox.utils.compat.ParceledListSliceCompat;


public class INotificationManagerProxy extends BinderInvocationStub {
    public static final String TAG = "INotificationManagerProxy";

    private static IBinder getServiceBinder() {
        IInterface service = BRNotificationManager.get().getService();
        return service != null ? service.asBinder() : null;
    }

    public INotificationManagerProxy() {
        super(getServiceBinder());
    }

    @Override
    protected Object getWho() {
        return BRNotificationManager.get().getService();
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        BRNotificationManager.get()._set_sService(getProxyInvocation());
        replaceSystemService(Context.NOTIFICATION_SERVICE);
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        // Mi Parallel 1.1: the space server (":black") is the host itself, not a guest. Its own notifications (crash
        // alerts with "View log") go straight to the system instead of the virtual notification manager.
        if (BlackBoxCore.get().isServerProcess()) {
            try {
                return method.invoke(getBase(), args);
            } catch (java.lang.reflect.InvocationTargetException e) {
                throw e.getCause();
            }
        }
        MethodParameterUtils.replaceAllAppPkg(args);
        return super.invoke(proxy, method, args);
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    @ProxyMethod("getNotificationChannel")
    public static class GetNotificationChannel extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (args == null || args.length == 0 || !(args[args.length - 1] instanceof String)) {
                return null;
            }
            return BNotificationManager.get().getNotificationChannel((String) args[args.length - 1]);
        }
    }

    @ProxyMethod("getNotificationChannels")
    public static class GetNotificationChannels extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            List<NotificationChannel> notificationChannels = BNotificationManager.get().getNotificationChannels(BActivityThread.getAppPackageName());
            return ParceledListSliceCompat.create(notificationChannels);
        }
    }

    @ProxyMethod("cancelNotificationWithTag")
    public static class CancelNotificationWithTag extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            int tagIdx = getTagIndex();
            int idIdx = getIdIndex();
            if (args == null || args.length <= idIdx || !(args[idIdx] instanceof Integer)) {
                return 0;
            }
            String tag = args[tagIdx] instanceof String ? (String) args[tagIdx] : null;
            int id = (Integer) args[idIdx];
            BNotificationManager.get().cancelNotificationWithTag(id, tag);
            return 0;
        }

        public int getTagIndex() {
            if (BuildCompat.isR()) {
                return 2;
            }
            return 1;
        }

        public int getIdIndex() {
            return getTagIndex() + 1;
        }
    }


    @ProxyMethod("enqueueNotificationWithTag")
    public static class EnqueueNotificationWithTag extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            int tagIdx = getTagIndex();
            int idIdx = getIdIndex();
            if (args == null || args.length <= idIdx || !(args[idIdx] instanceof Integer)) {
                return 0;
            }
            String tag = args[tagIdx] instanceof String ? (String) args[tagIdx] : null;
            int id = (Integer) args[idIdx];
            Notification notification = MethodParameterUtils.getFirstParam(args, Notification.class);
            if (notification == null) {
                return 0;
            }
            // 1.12: per-app "Notifications" switch in Mi Parallel; icons / layouts / space label (see the fixer)
            if (!GuestNotificationFixer.allowed(BActivityThread.getAppPackageName(), BActivityThread.getUserId())) {
                return 0;
            }
            try {
                GuestNotificationFixer.fix(notification);
            } catch (Throwable ignored) {
            }
            BNotificationManager.get().enqueueNotificationWithTag(id, tag, notification);
            return 0;
        }

        public int getTagIndex() {
            // enqueueNotificationWithTag(pkg, opPkg, tag, id, notification, userId) has opPkg at index 1 on API 26+.
            return 2;
        }

        public int getIdIndex() {
            return getTagIndex() + 1;
        }
    }

    @ProxyMethod("createNotificationChannels")
    @RequiresApi(api = Build.VERSION_CODES.O)
    public static class CreateNotificationChannels extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (args == null || args.length < 2 || args[1] == null)
                return 0;
            ParceledListSliceContext slice = BRParceledListSlice.get(args[1]);
            List<?> list = slice != null ? slice.getList() : null;
            if (list == null)
                return 0;
            for (Object o : list) {
                if (o instanceof NotificationChannel) {
                    BNotificationManager.get().createNotificationChannel((NotificationChannel) o);
                }
            }
            return 0;
        }
    }

    @ProxyMethod("deleteNotificationChannel")
    public static class DeleteNotificationChannel extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (args == null || args.length < 2 || !(args[1] instanceof String))
                return 0;
            BNotificationManager.get().deleteNotificationChannel((String) args[1]);
            return 0;
        }
    }

    @ProxyMethod("createNotificationChannelGroups")
    @RequiresApi(api = Build.VERSION_CODES.O)
    public static class CreateNotificationChannelGroups extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (args == null || args.length < 2 || args[1] == null)
                return 0;
            ParceledListSliceContext slice = BRParceledListSlice.get(args[1]);
            List<?> list = slice != null ? slice.getList() : null;
            if (list == null)
                return 0;
            for (Object o : list) {
                if (o instanceof NotificationChannelGroup) {
                    BNotificationManager.get().createNotificationChannelGroup((NotificationChannelGroup) o);
                }
            }
            return 0;
        }
    }

    @ProxyMethod("deleteNotificationChannelGroup")
    public static class DeleteNotificationChannelGroup extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (args == null || args.length < 2 || !(args[1] instanceof String))
                return 0;
            BNotificationManager.get().deleteNotificationChannelGroup((String) args[1]);
            return 0;
        }
    }

    @ProxyMethod("getNotificationChannelGroups")
    public static class GetNotificationChannelGroups extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            List<NotificationChannelGroup> notificationChannelGroups = BNotificationManager.get().getNotificationChannelGroups(BActivityThread.getAppPackageName());
            return ParceledListSliceCompat.create(notificationChannelGroups);
        }
    }
}
