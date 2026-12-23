package top.niunaijun.blackbox.core.env;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;

import top.niunaijun.blackbox.utils.FileUtils;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Mi Parallel: optional per-app device spoofing. A guest can be told to report a different phone model (Build fields +
 * ro.product.* system properties) than the real one. Off by default. Stored per package in the engine system dir so the
 * guest process can read its own profile at bind time.
 *
 * This is separate from anti-detection hardening (AntiDetectConfig). Hardening hides the virtual container; a device
 * profile just changes the reported hardware. Spoofing an inconsistent device can itself trip some checks, so it stays
 * opt-in per app.
 */
public class DeviceProfile {
    private static final String TAG = "DeviceProfile";
    public static final String OFF = "off";

    private static File file() {
        return new File(BEnvironment.getSystemDir(), "device-profile.conf");
    }

    /** id -> {display, MANUFACTURER, BRAND, MODEL, DEVICE, PRODUCT}. Build.FINGERPRINT is synthesized. */
    public static Map<String, String[]> presets() {
        Map<String, String[]> m = new LinkedHashMap<>();
        // id, {display, manufacturer, brand, model, device, product}
        m.put("pixel8", new String[]{"Google Pixel 8", "Google", "google", "Pixel 8", "shiba", "shiba"});
        m.put("pixel7", new String[]{"Google Pixel 7", "Google", "google", "Pixel 7", "panther", "panther"});
        m.put("galaxy_s23", new String[]{"Samsung Galaxy S23", "samsung", "samsung", "SM-S911B", "dm1q", "dm1qxxx"});
        m.put("galaxy_a54", new String[]{"Samsung Galaxy A54", "samsung", "samsung", "SM-A546E", "a54x", "a54xxxx"});
        m.put("xiaomi13", new String[]{"Xiaomi 13", "Xiaomi", "Xiaomi", "2211133C", "fuxi", "fuxi"});
        m.put("oneplus11", new String[]{"OnePlus 11", "OnePlus", "OnePlus", "CPH2447", "OP594DL1", "CPH2447"});
        return m;
    }


    /**
     * Mi Parallel 1.5: a profile may now be a full device spec taken from the catalogue of real devices
     * (app assets/devices.json, ported from Mi Cloner), not only one of the six built-in presets. The spec is
     * stored as one line, so nothing else about the file format changes:
     *
     * <pre>v2|display|manufacturer|brand|model|device|product|incremental|board|hardware</pre>
     *
     * VERSION.RELEASE and Build.ID are deliberately NOT spoofed: they are taken from the phone the guest is
     * really running on, so the fingerprint stays internally consistent with the running platform (a device
     * claiming Android 16 on an Android 14 kernel is easier to spot than no spoof at all).
     */
    public static final String SPEC = "v2|";

    private static String[] spec(String id) {
        if (id == null || OFF.equals(id)) return null;
        if (id.startsWith(SPEC)) {
            String[] f = id.split("\\|", -1);
            // v2|display|manufacturer|brand|model|device|product|incremental|board|hardware
            if (f.length >= 10) return new String[]{f[1], f[2], f[3], f[4], f[5], f[6], f[7], f[8], f[9]};
            return null;
        }
        String[] p = presets().get(id);
        if (p == null) return null;
        // preset: {display, manufacturer, brand, model, device, product} -> no incremental/board/hardware
        return new String[]{p[0], p[1], p[2], p[3], p[4], p[5], "1", p[4], p[4]};
    }

    private static String fingerprint(String[] s) {
        String release = android.os.Build.VERSION.RELEASE;
        String buildId = android.os.Build.ID;
        return s[2] + "/" + s[5] + "/" + s[4] + ":" + release + "/" + buildId + "/" + s[6] + ":user/release-keys";
    }

    public static String displayName(String id) {
        if (id == null || OFF.equals(id)) return OFF;
        String[] s = spec(id);
        return s != null ? s[0] : id;
    }

    /** The key/value pairs (flattened) for NativeCore.setSpoofProps, or null for OFF/unknown. */
    public static String[] spoofProps(String id) {
        String[] s = spec(id);
        if (s == null) return null;
        String manufacturer = s[1], brand = s[2], model = s[3], device = s[4], product = s[5];
        String board = s[7], hardware = s[8];
        String fp = fingerprint(s);
        return new String[]{
                "ro.product.manufacturer", manufacturer,
                "ro.product.brand", brand,
                "ro.product.model", model,
                "ro.product.device", device,
                "ro.product.name", product,
                "ro.product.board", board,
                "ro.product.vendor.manufacturer", manufacturer,
                "ro.product.vendor.brand", brand,
                "ro.product.vendor.model", model,
                "ro.product.vendor.device", device,
                "ro.product.vendor.name", product,
                "ro.board.platform", hardware,
                "ro.hardware", hardware,
                "ro.build.product", device,
                "ro.build.fingerprint", fp,
                "ro.vendor.build.fingerprint", fp,
                "ro.bootloader", "unknown",
        };
    }

    /** The Build.* fields to overwrite via reflection: {FIELD, value}. Empty for OFF. */
    public static String[][] buildFields(String id) {
        String[] s = spec(id);
        if (s == null) return new String[0][];
        String fp = fingerprint(s);
        return new String[][]{
                {"MANUFACTURER", s[1]},
                {"BRAND", s[2]},
                {"MODEL", s[3]},
                {"DEVICE", s[4]},
                {"PRODUCT", s[5]},
                {"BOARD", s[7]},
                {"HARDWARE", s[8]},
                {"FINGERPRINT", fp},
                {"DISPLAY", s[6]},
        };
    }

    private static synchronized Map<String, String> all() {
        Map<String, String> map = new LinkedHashMap<>();
        try {
            File f = file();
            if (f.isFile()) {
                String data = new String(FileUtils.toByteArray(f));
                for (String line : data.split("\n")) {
                    int eq = line.indexOf('=');
                    if (eq > 0) map.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
                }
            }
        } catch (Throwable t) {
            Slog.w(TAG, "read failed: " + t.getMessage());
        }
        return map;
    }

    private static String key(String packageName, int userId) {
        return userId + "/" + packageName;
    }

    public static synchronized String get(String packageName, int userId) {
        if (packageName == null) return OFF;
        Map<String, String> map = all();
        String k = key(packageName, userId);
        if (map.containsKey(k)) {
            String v = map.get(k);
            return (v == null || v.isEmpty()) ? OFF : v;
        }
        String legacy = map.get(packageName);
        return (legacy == null || legacy.isEmpty()) ? OFF : legacy;
    }

    public static synchronized String get(String packageName) {
        if (packageName == null) return OFF;
        String v = all().get(packageName);
        return (v == null || v.isEmpty()) ? OFF : v;
    }

    public static synchronized void set(String packageName, int userId, String profileId) {
        if (packageName == null) return;
        Map<String, String> map = all();
        String k = key(packageName, userId);
        if (profileId == null || OFF.equals(profileId)) {
            if (map.containsKey(packageName)) map.put(k, OFF);
            else map.remove(k);
        } else {
            map.put(k, profileId);
        }
        writeAll(map);
    }

    public static synchronized void set(String packageName, String profileId) {
        if (packageName == null) return;
        Map<String, String> map = all();
        if (profileId == null || OFF.equals(profileId)) map.remove(packageName);
        else map.put(packageName, profileId);
        writeAll(map);
    }

    public static synchronized void remove(String packageName, int userId) {
        if (packageName == null) return;
        Map<String, String> map = all();
        if (map.remove(key(packageName, userId)) != null) {
            writeAll(map);
        }
    }

    private static void writeAll(Map<String, String> map) {
        try {
            StringBuilder sb = new StringBuilder();
            for (Map.Entry<String, String> e : map.entrySet()) sb.append(e.getKey()).append('=').append(e.getValue()).append('\n');
            FileUtils.mkdirs(BEnvironment.getSystemDir());
            FileUtils.writeToFile(sb.toString().getBytes(), file());
        } catch (Throwable t) {
            Slog.w(TAG, "write failed: " + t.getMessage());
        }
    }
}
