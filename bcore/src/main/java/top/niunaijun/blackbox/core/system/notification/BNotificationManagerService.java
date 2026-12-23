package top.niunaijun.blackbox.core.system.notification;

import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationChannelGroup;
import android.app.NotificationManager;
import android.content.Context;
import android.os.Binder;
import android.os.Build;
import android.os.RemoteException;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import black.android.app.BRNotificationChannel;
import black.android.app.BRNotificationChannelGroup;
import black.android.app.BRNotificationO;
import black.android.app.NotificationChannelContext;
import black.android.app.NotificationChannelGroupContext;
import black.android.app.NotificationOContext;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.core.system.BProcessManagerService;
import top.niunaijun.blackbox.core.system.ISystemService;
import top.niunaijun.blackbox.core.system.ProcessRecord;
import top.niunaijun.blackbox.utils.compat.BuildCompat;


public class BNotificationManagerService extends IBNotificationManagerService.Stub implements ISystemService {
    private final static BNotificationManagerService sService = new BNotificationManagerService();
    public static final String CHANNEL_BLACK = "@black-";
    public static final String GROUP_BLACK = "@black-group-";

    private NotificationChannelManager mNotificationChannelManager;
    private final Map<String, NotificationRecord> mNotificationRecords = new HashMap<>();

    private final NotificationManager mRealNotificationManager =
            (NotificationManager) BlackBoxCore.getContext().getSystemService(Context.NOTIFICATION_SERVICE);

    public static BNotificationManagerService get() {
        return sService;
    }

    @Override
    public void systemReady() {
        mNotificationChannelManager = NotificationChannelManager.get();
    }


    private NotificationRecord getNotificationRecord(String packageName, int userId) {
        String key = packageName + "-" + userId;
        synchronized (mNotificationRecords) {
            NotificationRecord notificationRecord = mNotificationRecords.get(key);
            if (notificationRecord == null) {
                notificationRecord = new NotificationRecord();
                mNotificationRecords.put(key, notificationRecord);
            }
            return notificationRecord;
        }
    }

    private void removeNotificationRecord(String packageName, int userId) {
        String key = packageName + "-" + userId;
        synchronized (mNotificationRecords) {
            mNotificationRecords.remove(key);
        }
    }

    @Override
    @TargetApi(Build.VERSION_CODES.O)
    public NotificationChannel getNotificationChannel(String channelId, int userId) throws RemoteException {
        int callingPid = getCallingPid();
        ProcessRecord processByPid = BProcessManagerService.get().findProcessByPid(callingPid);
        if (processByPid == null)
            return null;
        NotificationRecord notificationRecord = getNotificationRecord(processByPid.getPackageName(), userId);
        synchronized (notificationRecord.mNotificationChannels) {
            return notificationRecord.mNotificationChannels.get(channelId);
        }
    }

    @Override
    public List<NotificationChannel> getNotificationChannels(String packageName, int userId) throws RemoteException {
        NotificationRecord notificationRecord = getNotificationRecord(packageName, userId);
        synchronized (notificationRecord.mNotificationChannels) {
            return new ArrayList<>(notificationRecord.mNotificationChannels.values());
        }
    }

    @Override
    public List<NotificationChannelGroup> getNotificationChannelGroups(String packageName, int userId) throws RemoteException {
        NotificationRecord notificationRecord = getNotificationRecord(packageName, userId);
        synchronized (notificationRecord.mNotificationChannelGroups) {
            return new ArrayList<>(notificationRecord.mNotificationChannelGroups.values());
        }
    }

    @Override
    public List<String> getActiveNotificationCounts() {
        List<String> out = new ArrayList<>();
        // Only the host UI should inspect notification counts across spaces.
        if (BProcessManagerService.get().findProcessByPid(Binder.getCallingPid()) != null) {
            return out;
        }
        java.util.Set<Integer> activeIds = new java.util.HashSet<>();
        java.util.Set<String> activeTagged = new java.util.HashSet<>();
        try {
            android.service.notification.StatusBarNotification[] active = mRealNotificationManager.getActiveNotifications();
            if (active != null) {
                for (android.service.notification.StatusBarNotification sbn : active) {
                    if (sbn.getTag() != null) {
                        activeTagged.add(sbn.getTag() + "\u0000" + sbn.getId());
                    } else {
                        activeIds.add(sbn.getId());
                    }
                }
            }
        } catch (Throwable ignored) {
            return out;
        }
        List<Map.Entry<String, NotificationRecord>> entries;
        synchronized (mNotificationRecords) {
            entries = new ArrayList<>(mNotificationRecords.entrySet());
        }
        for (Map.Entry<String, NotificationRecord> e : entries) {
            NotificationRecord r = e.getValue();
            int count = 0;
            synchronized (r.mIds) {
                r.mIds.retainAll(activeIds);
                count += r.mIds.size();
            }
            synchronized (r.mTagged) {
                r.mTagged.retainAll(activeTagged);
                count += r.mTagged.size();
            }
            if (count <= 0) continue;
            String k = e.getKey();
            int sep = k.lastIndexOf('-');
            if (sep <= 0 || sep >= k.length() - 1) continue;
            String pkg = k.substring(0, sep);
            String user = k.substring(sep + 1);
            out.add(user + "/" + pkg + "=" + count);
        }
        return out;
    }

    @Override
    @TargetApi(Build.VERSION_CODES.O)
    public void createNotificationChannel(NotificationChannel notificationChannel, int userId) {
        if (notificationChannel == null)
            return;
        int callingPid = getCallingPid();
        ProcessRecord processByPid = BProcessManagerService.get().findProcessByPid(callingPid);
        if (processByPid == null)
            return;
        String pkg = processByPid.getPackageName();
        handleNotificationChannel(notificationChannel, pkg, userId);
        // 1.12: every clone's channels sit in Mi Parallel's own notification settings; name them "‹channel› · ‹App›
        // · ‹Space›" there so the user can tell Telegram (space 2) from the rest. The guest keeps its own name.
        CharSequence ownName = notificationChannel.getName();
        try {
            notificationChannel.setName(ownName + " · " + labelOf(pkg, userId) + " · "
                    + top.niunaijun.blackbox.core.env.SpaceUiConfig.displayName(userId,
                    "fa".equals(java.util.Locale.getDefault().getLanguage())));
        } catch (Throwable ignored) {
        }
        mRealNotificationManager.createNotificationChannel(notificationChannel);
        try {
            notificationChannel.setName(ownName);
        } catch (Throwable ignored) {
        }

        resetNotificationChannel(notificationChannel, pkg, userId);
        NotificationRecord notificationRecord = getNotificationRecord(pkg, userId);
        synchronized (notificationRecord.mNotificationChannels) {
            notificationRecord.mNotificationChannels.put(notificationChannel.getId(), notificationChannel);
        }
    }

    @Override
    @TargetApi(Build.VERSION_CODES.O)
    public void deleteNotificationChannel(String channelId, int userId) {
        int callingPid = getCallingPid();
        ProcessRecord processByPid = BProcessManagerService.get().findProcessByPid(callingPid);
        if (processByPid == null)
            return;
        String pkg = processByPid.getPackageName();
        NotificationRecord notificationRecord = getNotificationRecord(pkg, userId);
        String blackChannelId = null;
        synchronized (notificationRecord.mNotificationChannels) {
            NotificationChannel remove = notificationRecord.mNotificationChannels.remove(channelId);
            if (remove != null) {
                blackChannelId = getBlackChannelId(remove.getId(), pkg, userId);
            }
        }
        if (blackChannelId != null) {
            mRealNotificationManager.deleteNotificationChannel(blackChannelId);
        }
    }

    @Override
    @TargetApi(Build.VERSION_CODES.O)
    public void createNotificationChannelGroup(NotificationChannelGroup notificationChannelGroup, int userId) {
        if (notificationChannelGroup == null)
            return;
        int callingPid = getCallingPid();
        ProcessRecord processByPid = BProcessManagerService.get().findProcessByPid(callingPid);
        if (processByPid == null)
            return;
        String pkg = processByPid.getPackageName();
        handleNotificationGroup(notificationChannelGroup, pkg, userId);
        mRealNotificationManager.createNotificationChannelGroup(notificationChannelGroup);

        resetNotificationGroup(notificationChannelGroup, pkg, userId);
        NotificationRecord notificationRecord = getNotificationRecord(pkg, userId);
        synchronized (notificationRecord.mNotificationChannelGroups) {
            notificationRecord.mNotificationChannelGroups.put(notificationChannelGroup.getId(), notificationChannelGroup);
        }
    }

    @Override
    @TargetApi(Build.VERSION_CODES.O)
    public void deleteNotificationChannelGroup(String groupId, int userId) {
        int callingPid = getCallingPid();
        ProcessRecord processByPid = BProcessManagerService.get().findProcessByPid(callingPid);
        if (processByPid == null)
            return;
        String pkg = processByPid.getPackageName();
        NotificationRecord notificationRecord = getNotificationRecord(pkg, userId);
        String blackGroupId = null;
        synchronized (notificationRecord.mNotificationChannelGroups) {
            NotificationChannelGroup remove = notificationRecord.mNotificationChannelGroups.remove(groupId);
            if (remove != null) {
                blackGroupId = getBlackGroupId(remove.getId(), pkg, userId);
            }
        }
        if (blackGroupId != null) {
            mRealNotificationManager.deleteNotificationChannelGroup(blackGroupId);
        }
    }

    @Override
    public void enqueueNotificationWithTag(int id, String tag, Notification notification, int userId) {
        if (notification == null)
            return;
        ProcessRecord processByPid = BProcessManagerService.get().findProcessByPid(Binder.getCallingPid());
        if (processByPid == null)
            return;
        String pkg = processByPid.getPackageName();
        int notificationId = getNotificationId(userId, id, pkg);

        if (BuildCompat.isOreo()) {
            NotificationOContext notificationOContext = BRNotificationO.get(notification);
            
            if (notificationOContext._check_mChannelId() != null) {
                String blackChannelId = getBlackChannelId(notificationOContext.mChannelId(), pkg, userId);
                notificationOContext._set_mChannelId(blackChannelId);
            }
            
            if (notificationOContext._check_mGroupKey() != null) {
                String blackGroupId = getBlackGroupId(notificationOContext.mGroupKey(), pkg, userId);
                notificationOContext._set_mGroupKey(blackGroupId);
            }
        }
        // 1.12: the guest's tag is kept (apps such as WhatsApp post several notifications with one id and different
        // tags; without the tag each one replaced the previous). Posted by Mi Parallel's own user.
        mRealNotificationManager.notify(tag, notificationId, notification);
        NotificationRecord notificationRecord = getNotificationRecord(pkg, userId);
        if (tag != null) {
            synchronized (notificationRecord.mTagged) {
                notificationRecord.mTagged.add(tag + "\u0000" + notificationId);
            }
        } else {
            synchronized (notificationRecord.mIds) {
                notificationRecord.mIds.add(notificationId);
            }
        }
    }

    @Override
    public void cancelNotificationWithTag(int id, String tag, int userId) throws RemoteException {
        ProcessRecord processByPid = BProcessManagerService.get().findProcessByPid(Binder.getCallingPid());
        if (processByPid == null)
            return;
        String pkg = processByPid.getPackageName();
        int notificationId = getNotificationId(userId, id, pkg);
        mRealNotificationManager.cancel(tag, notificationId);

        NotificationRecord notificationRecord = getNotificationRecord(pkg, userId);
        if (tag != null) {
            synchronized (notificationRecord.mTagged) {
                notificationRecord.mTagged.remove(tag + "\u0000" + notificationId);
            }
        } else synchronized (notificationRecord.mIds) {
            notificationRecord.mIds.remove(notificationId);
        }
    }

    @TargetApi(Build.VERSION_CODES.O)
    private void handleNotificationChannel(NotificationChannel notificationChannel, String packageName, int userId) {
        NotificationChannelContext channelContext = BRNotificationChannel.get(notificationChannel);
        String channelId = channelContext.mId();
        String blackChannelId = getBlackChannelId(channelId, packageName, userId);
        channelContext._set_mId(blackChannelId);

        String group = notificationChannel.getGroup();
        if (group != null) {
            notificationChannel.setGroup(getBlackGroupId(group, packageName, userId));
        }
    }

    private void resetNotificationChannel(NotificationChannel notificationChannel, String packageName, int userId) {
        NotificationChannelContext channelContext = BRNotificationChannel.get(notificationChannel);
        String channelId = channelContext.mId();
        String realChannelId = getRealChannelId(channelId, packageName, userId);
        channelContext._set_mId(realChannelId);
    }

    private void handleNotificationGroup(NotificationChannelGroup notificationChannelGroup, String packageName, int userId) {
        NotificationChannelGroupContext groupContext = BRNotificationChannelGroup.get(notificationChannelGroup);
        String groupId = groupContext.mId();
        String blackGroupId = getBlackGroupId(groupId, packageName, userId);
        groupContext._set_mId(blackGroupId);

        List<NotificationChannel> notificationChannels = groupContext.mChannels();
        if (notificationChannels != null) {
            for (NotificationChannel notificationChannel : notificationChannels) {
                createNotificationChannel(notificationChannel, userId);
            }
        }
    }

    private void resetNotificationGroup(NotificationChannelGroup notificationChannelGroup, String packageName, int userId) {
        NotificationChannelGroupContext groupContext = BRNotificationChannelGroup.get(notificationChannelGroup);
        String groupId = groupContext.mId();
        String realGroupId = getRealGroupId(groupId, packageName, userId);
        groupContext._set_mId(realGroupId);

        List<NotificationChannel> notificationChannels = groupContext.mChannels();
        if (notificationChannels != null) {
            for (NotificationChannel notificationChannel : notificationChannels) {
                resetNotificationChannel(notificationChannel, packageName, userId);
            }
        }
    }

    @SuppressLint("NewApi")
    public void deletePackageNotification(String packageName, int userId) {
        NotificationRecord notificationRecord = getNotificationRecord(packageName, userId);
        List<NotificationChannelGroup> groups;
        List<NotificationChannel> channels;
        List<Integer> ids;
        List<String> tagged;
        synchronized (notificationRecord.mNotificationChannelGroups) {
            groups = new ArrayList<>(notificationRecord.mNotificationChannelGroups.values());
        }
        synchronized (notificationRecord.mNotificationChannels) {
            channels = new ArrayList<>(notificationRecord.mNotificationChannels.values());
        }
        synchronized (notificationRecord.mIds) {
            ids = new ArrayList<>(notificationRecord.mIds);
        }
        synchronized (notificationRecord.mTagged) {
            tagged = new ArrayList<>(notificationRecord.mTagged);
        }
        if (BuildCompat.isOreo()) {
            for (NotificationChannelGroup value : groups) {
                String blackGroupId = getBlackGroupId(value.getId(), packageName, userId);
                mRealNotificationManager.deleteNotificationChannelGroup(blackGroupId);
            }
            for (NotificationChannel value : channels) {
                String blackChannelId = getBlackChannelId(value.getId(), packageName, userId);
                mRealNotificationManager.deleteNotificationChannel(blackChannelId);
            }
        }
        for (Integer id : ids) {
            mRealNotificationManager.cancel(id);
        }
        for (String t : tagged) {
            int z = t.lastIndexOf('\u0000');
            if (z < 0) continue;
            try {
                mRealNotificationManager.cancel(t.substring(0, z), Integer.parseInt(t.substring(z + 1)));
            } catch (Throwable ignored) {
            }
        }
        removeNotificationRecord(packageName, userId);
    }

    private static String channelSuffix(String packageName, int userId) {
        return CHANNEL_BLACK + userId + "-" + packageName;
    }

    private static String groupSuffix(String packageName, int userId) {
        return GROUP_BLACK + userId + "-" + packageName;
    }

    private String getBlackChannelId(String channelId, String packageName, int userId) {
        if (channelId == null) {
            return null;
        }
        String suffix = channelSuffix(packageName, userId);
        if (channelId.endsWith(suffix)) {
            return channelId;
        }
        return channelId + suffix;
    }

    private String getRealChannelId(String channelId, String packageName, int userId) {
        if (channelId == null) {
            return null;
        }
        String suffix = channelSuffix(packageName, userId);
        if (channelId.endsWith(suffix)) {
            return channelId.substring(0, channelId.length() - suffix.length());
        }
        int idx = channelId.lastIndexOf(CHANNEL_BLACK);
        return idx >= 0 ? channelId.substring(0, idx) : channelId;
    }

    private String getBlackGroupId(String groupId, String packageName, int userId) {
        if (groupId == null) {
            return null;
        }
        String suffix = groupSuffix(packageName, userId);
        if (groupId.endsWith(suffix)) {
            return groupId;
        }
        return groupId + suffix;
    }

    private String getRealGroupId(String groupId, String packageName, int userId) {
        if (groupId == null) {
            return null;
        }
        String suffix = groupSuffix(packageName, userId);
        if (groupId.endsWith(suffix)) {
            return groupId.substring(0, groupId.length() - suffix.length());
        }
        int idx = groupId.lastIndexOf(GROUP_BLACK);
        return idx >= 0 ? groupId.substring(0, idx) : groupId;
    }

    private final Map<String, String> mLabels = new HashMap<>();

    private String labelOf(String pkg, int userId) {
        synchronized (mLabels) {
            String l = mLabels.get(pkg);
            if (l != null) return l;
        }
        String l = pkg;
        try {
            android.content.pm.ApplicationInfo ai = top.niunaijun.blackbox.core.system.pm.BPackageManagerService.get()
                    .getApplicationInfo(pkg, 0, userId);
            if (ai != null) {
                CharSequence cs = BlackBoxCore.getContext().getPackageManager().getApplicationLabel(ai);
                if (cs != null) l = cs.toString();
            }
        } catch (Throwable ignored) {
        }
        synchronized (mLabels) {
            mLabels.put(pkg, l);
        }
        return l;
    }

    public static int getNotificationId(int userId, int notificationId, String packageName) {
        return (packageName + "\u0000" + userId + "\u0000" + notificationId).hashCode();
    }
}
