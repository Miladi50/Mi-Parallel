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

    public static String displayName(String id) {
        if (id == null || OFF.equals(id)) return OFF;
        String[] p = presets().get(id);
        return p != null ? p[0] : id;
    }

    /** The key/value pairs (flattened) for NativeCore.setSpoofProps, or null for OFF/unknown. */
    public static String[] spoofProps(String id) {
        if (id == null || OFF.equals(id)) return null;
        String[] p = presets().get(id);
        if (p == null) return null;
        String manufacturer = p[1], brand = p[2], model = p[3], device = p[4], product = p[5];
        String fingerprint = brand + "/" + product + "/" + device + ":14/UP1A.231005.007/1:user/release-keys";
        return new String[]{
                "ro.product.manufacturer", manufacturer,
                "ro.product.brand", brand,
                "ro.product.model", model,
                "ro.product.device", device,
                "ro.product.name", product,
                "ro.product.vendor.manufacturer", manufacturer,
                "ro.product.vendor.brand", brand,
                "ro.product.vendor.model", model,
                "ro.build.fingerprint", fingerprint,
                "ro.bootloader", "unknown",
        };
    }

    /** The Build.* fields to overwrite via reflection: {FIELD, value}. Empty for OFF. */
    public static String[][] buildFields(String id) {
        if (id == null || OFF.equals(id)) return new String[0][];
        String[] p = presets().get(id);
        if (p == null) return new String[0][];
        String manufacturer = p[1], brand = p[2], model = p[3], device = p[4], product = p[5];
        String fingerprint = brand + "/" + product + "/" + device + ":14/UP1A.231005.007/1:user/release-keys";
        return new String[][]{
                {"MANUFACTURER", manufacturer},
                {"BRAND", brand},
                {"MODEL", model},
                {"DEVICE", device},
                {"PRODUCT", product},
                {"FINGERPRINT", fingerprint},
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

    public static synchronized String get(String packageName) {
        if (packageName == null) return OFF;
        String v = all().get(packageName);
        return v == null ? OFF : v;
    }

    public static synchronized void set(String packageName, String profileId) {
        if (packageName == null) return;
        Map<String, String> map = all();
        if (profileId == null || OFF.equals(profileId)) map.remove(packageName);
        else map.put(packageName, profileId);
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
