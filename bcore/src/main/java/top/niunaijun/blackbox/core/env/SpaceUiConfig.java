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
    private static Map<Integer, String> sNames = new HashMap<>();
    private static Set<String> sMuted = new HashSet<>();
    private static Set<Integer> sMutedSpaces = new HashSet<>();
    private static boolean sLabel = true;

    private static File file() {
        return new File(BEnvironment.getSystemDir(), "space-ui.conf");
    }

    private static synchronized void load() {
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
        try {
            FileUtils.mkdirs(BEnvironment.getSystemDir());
            File tmp = new File(BEnvironment.getSystemDir(), "space-ui.conf.tmp");
            FileUtils.writeToFile(sb.toString().getBytes(StandardCharsets.UTF_8), tmp);
            if (!tmp.renameTo(file())) FileUtils.writeToFile(sb.toString().getBytes(StandardCharsets.UTF_8), file());
        } catch (Throwable t) {
            Slog.w(TAG, "write failed: " + t.getMessage());
        }
        sStamp = -1;
    }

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
