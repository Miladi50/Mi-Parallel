package top.niunaijun.blackbox.core.env;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import top.niunaijun.blackbox.utils.FileUtils;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Mi Parallel 1.12: what Mi Parallel's UI tells the engine about spaces and notifications, in one small file in the
 * engine's system dir (readable by every Mi Parallel process, so the guest processes decide without an IPC round-trip):
 * <ul>
 *   <li>{@code name.<userId>=<space name>} - the user's own space names (absent = "Space N");</li>
 *   <li>{@code notif_label=0|1} - add "‹App› · ‹Space›" to the notifications of apps in the space (default on);</li>
 *   <li>{@code mute=<userId>/<package>} - notifications of that app in that space are dropped.</li>
 * </ul>
 * Written only by Mi Parallel's main process; read with an mtime cache.
 */
public class SpaceUiConfig {
    private static final String TAG = "SpaceUiConfig";
    private static long sStamp = -1;
    private static long sLastCheckMs = -1;
    private static final long RECHECK_TTL_MS = 2000L;
    private static Map<Integer, String> sNames = new HashMap<>();
    private static Set<String> sMuted = new HashSet<>();
    private static Set<Integer> sMutedSpaces = new HashSet<>();
    private static Map<String, Boolean> sFlags = new HashMap<>();
    private static boolean sLabel = true;

    public static final String FLAG_SPOOF_IDS = "spoof_ids";
    public static final String FLAG_HIDE_DEV_OPTIONS = "hide_dev_options";
    public static final String FLAG_PROTECT_CLIPBOARD = "protect_clipboard";
    public static final String FLAG_DISABLE_VIBRATION = "disable_vibration";
    public static final String FLAG_ALLOW_SCREEN_SLEEP = "allow_screen_sleep";
    public static final String FLAG_BLOCK_WAKELOCKS = "block_wakelocks";
    public static final String FLAG_BG_START_ALERTS = "bg_start_alerts";
    public static final String FLAG_SHARE_PICTURES = "share_pictures";
    public static final String FLAG_SHARE_DCIM = "share_dcim";
    public static final String FLAG_SHARE_DOWNLOAD = "share_download";
    public static final String FLAG_ISOLATE_SPACE_APPS = "isolate_space_apps";

    private static File file() {
        return new File(BEnvironment.getSystemDir(), "space-ui.conf");
    }

    private static synchronized void load() {
        long now = android.os.SystemClock.elapsedRealtime();
        if (sLastCheckMs >= 0 && now >= sLastCheckMs && (now - sLastCheckMs) < RECHECK_TTL_MS) {
            return;
        }
        sLastCheckMs = now;
        File f = file();
        byte[] raw = null;
        long stamp = 0;
        if (f.isFile()) {
            try {
                raw = FileUtils.toByteArray(f);
                java.util.zip.CRC32 crc = new java.util.zip.CRC32();
                crc.update(raw);
                stamp = (((long) raw.length) << 32) ^ crc.getValue();
            } catch (Throwable t) {
                Slog.w(TAG, "read failed: " + t.getMessage());
                return;
            }
        }
        if (stamp == sStamp) return;
        Map<Integer, String> names = new HashMap<>();
        Set<String> muted = new HashSet<>();
        Set<Integer> mutedSpaces = new HashSet<>();
        Map<String, Boolean> flags = new HashMap<>();
        boolean label = true;
        try {
            if (raw != null) {
                String data = new String(raw, StandardCharsets.UTF_8);
                for (String line : data.split("\n")) {
                    int eq = line.indexOf('=');
                    if (eq <= 0) continue;
                    String k = line.substring(0, eq).trim();
                    String v = line.substring(eq + 1).trim();
                    if (k.equals("notif_label")) label = !v.equals("0");
                    else if (k.equals("mute")) muted.add(v);
                    else if (k.equals("mute_space")) {
                        try {
                            mutedSpaces.add(Integer.parseInt(v));
                        } catch (NumberFormatException ignored) {
                        }
                    } else if (k.startsWith("flag.")) {
                        flags.put(k.substring(5), !"0".equals(v));
                    } else if (k.startsWith("name.")) {
                        try {
                            names.put(Integer.parseInt(k.substring(5)), v);
                        } catch (NumberFormatException ignored) {
                        }
                    }
                }
            }
        } catch (Throwable t) {
            Slog.w(TAG, "parse failed: " + t.getMessage());
            return;
        }
        sNames = names;
        sMuted = muted;
        sMutedSpaces = mutedSpaces;
        sFlags = flags;
        sLabel = label;
        sStamp = stamp;
    }

    private static synchronized void save() {
        StringBuilder sb = new StringBuilder();
        sb.append("notif_label=").append(sLabel ? 1 : 0).append('\n');
        for (Map.Entry<Integer, String> e : sNames.entrySet()) {
            String n = e.getValue();
            if (n == null || n.trim().isEmpty()) continue;
            sb.append("name.").append(e.getKey()).append('=').append(n.replace('\n', ' ').trim()).append('\n');
        }
        for (String m : sMuted) sb.append("mute=").append(m).append('\n');
        for (Integer uid : sMutedSpaces) sb.append("mute_space=").append(uid).append('\n');
        for (Map.Entry<String, Boolean> e : sFlags.entrySet()) {
            sb.append("flag.").append(e.getKey()).append('=').append(Boolean.TRUE.equals(e.getValue()) ? 1 : 0).append('\n');
        }
        try {
            FileUtils.mkdirs(BEnvironment.getSystemDir());
            File tmp = new File(BEnvironment.getSystemDir(), "space-ui.conf.tmp");
            FileUtils.writeToFile(sb.toString().getBytes(StandardCharsets.UTF_8), tmp);
            if (!tmp.renameTo(file())) FileUtils.writeToFile(sb.toString().getBytes(StandardCharsets.UTF_8), file());
        } catch (Throwable t) {
            Slog.w(TAG, "write failed: " + t.getMessage());
        }
        sStamp = -1;
        sLastCheckMs = -1;
    }

    public static synchronized boolean getFlag(String key, boolean defaultValue) {
        if (key == null) return defaultValue;
        load();
        Boolean v = sFlags.get(key);
        return v != null ? v : defaultValue;
    }

    public static synchronized void setFlag(String key, boolean value) {
        if (key == null) return;
        load();
        Boolean cur = sFlags.get(key);
        if (cur != null && cur == value) return;
        sFlags.put(key, value);
        save();
    }

    public static boolean isSpoofIds() { return getFlag(FLAG_SPOOF_IDS, true); }
    public static boolean isHideDevOptions() { return getFlag(FLAG_HIDE_DEV_OPTIONS, false); }
    public static boolean isProtectClipboard() { return getFlag(FLAG_PROTECT_CLIPBOARD, false); }
    public static boolean isDisableVibration() { return getFlag(FLAG_DISABLE_VIBRATION, false); }
    public static boolean isAllowScreenSleep() { return getFlag(FLAG_ALLOW_SCREEN_SLEEP, false); }
    public static boolean isBlockWakelocks() { return getFlag(FLAG_BLOCK_WAKELOCKS, true); }
    public static boolean isBgStartAlerts() { return getFlag(FLAG_BG_START_ALERTS, true); }
    public static boolean isSharePictures() { return getFlag(FLAG_SHARE_PICTURES, true); }
    public static boolean isShareDcim() { return getFlag(FLAG_SHARE_DCIM, false); }
    public static boolean isShareDownload() { return getFlag(FLAG_SHARE_DOWNLOAD, false); }
    public static boolean isIsolateSpaceApps() { return getFlag(FLAG_ISOLATE_SPACE_APPS, false); }

    /** The user's name for the space, or null for the default "Space N" (N = userId + 1). */
    public static synchronized String spaceName(int userId) {
        load();
        return sNames.get(userId);
    }

    /** Replaces every space name at once (Mi Parallel's main process, after a create / rename / delete). */
    public static synchronized void setSpaceNames(Map<Integer, String> names) {
        load();
        Map<Integer, String> n = new HashMap<>(names);
        if (n.equals(sNames)) return;
        sNames = n;
        save();
    }

    public static synchronized boolean isLabelOn() {
        load();
        return sLabel;
    }

    public static synchronized void setLabelOn(boolean on) {
        load();
        if (sLabel == on) return;
        sLabel = on;
        save();
    }

    public static synchronized boolean isSpaceMuted(int userId) {
        load();
        return sMutedSpaces.contains(userId);
    }

    public static synchronized void setSpaceMuted(int userId, boolean muted) {
        load();
        boolean changed = muted ? sMutedSpaces.add(userId) : sMutedSpaces.remove(userId);
        if (changed) save();
    }

    public static synchronized boolean isMuted(String pkg, int userId) {
        if (pkg == null) return false;
        load();
        return sMutedSpaces.contains(userId) || sMuted.contains(userId + "/" + pkg);
    }

    public static synchronized void setMuted(String pkg, int userId, boolean muted) {
        if (pkg == null) return;
        load();
        String k = userId + "/" + pkg;
        boolean changed = muted ? sMuted.add(k) : sMuted.remove(k);
        if (changed) save();
    }

    /** "Space N" in English / "فضای N" in Persian when the user did not name the space. */
    public static String displayName(int userId, boolean persian) {
        String n = spaceName(userId);
        if (n != null && !n.isEmpty()) return n;
        return persian ? "فضای " + toPersianDigits(userId + 1) : "Space " + (userId + 1);
    }

    private static String toPersianDigits(int n) {
        String s = String.valueOf(n);
        StringBuilder b = new StringBuilder();
        for (char ch : s.toCharArray()) b.append(ch >= '0' && ch <= '9' ? (char) ('۰' + (ch - '0')) : ch);
        return b.toString();
    }
}
