package top.niunaijun.blackbox.core.env;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;

import top.niunaijun.blackbox.BlackBoxCore;

/**
 * Deterministic, realistic per-space device identifiers so spaces do not share the same hardcoded
 * identifiers or leak the engine name (previously "BlackBox_Wifi" and md5(hostPkg)).
 *
 * <p>Derived from SHA-256(hostPkg + ":" + userId + ":" + purpose), so values stay stable across
 * launches of the same space while differing across spaces.
 */
public final class SpaceIdGen {
    private static final char[] SERIAL_CHARS = "0123456789ABCDEFGHJKLMNPQRSTUVWXYZ".toCharArray();
    private static final String[] WIFI_SSIDS = {
            "HomeWiFi", "TP-Link_5G", "ASUS_24G", "DLink-Home", "FiberNet_5G", "Netgear_Home"
    };

    private SpaceIdGen() {
    }

    private static byte[] digest(String purpose, int userId, int slot) {
        String seed = BlackBoxCore.getHostPkg() + ":" + userId + ":" + slot + ":" + purpose;
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return md.digest(seed.getBytes(StandardCharsets.UTF_8));
        } catch (Throwable t) {
            byte[] out = new byte[32];
            int h = seed.hashCode();
            for (int i = 0; i < out.length; i++) {
                h = h * 31 + i + 17;
                out[i] = (byte) (h & 0xFF);
            }
            return out;
        }
    }

    private static int uByte(byte b) {
        return b & 0xFF;
    }

    /** Valid 15-digit IMEI using Luhn check digit, stable per (userId, slot). */
    public static String imei(int userId, int slot) {
        byte[] d = digest("imei", userId, slot);
        // Use neutral 35-prefixed TAC pattern (14 digits + Luhn check digit).
        int[] digits = new int[15];
        digits[0] = 3;
        digits[1] = 5;
        for (int i = 2; i < 14; i++) {
            digits[i] = uByte(d[i]) % 10;
        }
        int sum = 0;
        for (int i = 0; i < 14; i++) {
            int v = digits[i];
            if (i % 2 == 1) {
                v *= 2;
                if (v > 9) v -= 9;
            }
            sum += v;
        }
        digits[14] = (10 - (sum % 10)) % 10;
        StringBuilder sb = new StringBuilder(15);
        for (int x : digits) sb.append(x);
        return sb.toString();
    }

    /** 14-character uppercase hex MEID, stable per (userId, slot). */
    public static String meid(int userId, int slot) {
        byte[] d = digest("meid", userId, slot);
        StringBuilder sb = new StringBuilder(14);
        for (int i = 0; i < 7; i++) {
            sb.append(String.format(Locale.US, "%02X", uByte(d[i])));
        }
        return sb.toString();
    }

    /** 15-digit IMSI, stable per space. */
    public static String imsi(int userId) {
        byte[] d = digest("imsi", userId, 0);
        StringBuilder sb = new StringBuilder(15);
        sb.append("310260"); // standard test/neutral MCC+MNC digits
        for (int i = 0; i < 9; i++) {
            sb.append(uByte(d[i]) % 10);
        }
        return sb.toString();
    }

    /** 10-character uppercase alphanumeric serial number, stable per space. */
    public static String serial(int userId) {
        byte[] d = digest("serial", userId, 0);
        StringBuilder sb = new StringBuilder(10);
        for (int i = 0; i < 10; i++) {
            sb.append(SERIAL_CHARS[uByte(d[i]) % SERIAL_CHARS.length]);
        }
        return sb.toString();
    }

    /** Locally administered, unicast MAC address (xx:xx:xx:xx:xx:xx), stable per space. */
    public static String mac(int userId) {
        byte[] d = digest("mac", userId, 0);
        int b0 = (uByte(d[0]) & 0xFE) | 0x02;
        return String.format(Locale.US, "%02x:%02x:%02x:%02x:%02x:%02x",
                b0, uByte(d[1]), uByte(d[2]), uByte(d[3]), uByte(d[4]), uByte(d[5]));
    }

    /** Locally administered, unicast BSSID distinct from device MAC, stable per space. */
    public static String bssid(int userId) {
        byte[] d = digest("bssid", userId, 0);
        int b0 = (uByte(d[0]) & 0xFE) | 0x02;
        return String.format(Locale.US, "%02x:%02x:%02x:%02x:%02x:%02x",
                b0, uByte(d[1]), uByte(d[2]), uByte(d[3]), uByte(d[4]), uByte(d[5]));
    }

    /** Neutral Wi-Fi SSID (never reveals the engine name), stable per space. */
    public static String ssid(int userId) {
        byte[] d = digest("ssid", userId, 0);
        String base = WIFI_SSIDS[uByte(d[0]) % WIFI_SSIDS.length];
        int suffix = 100 + (uByte(d[1]) % 900);
        return base + "_" + suffix;
    }

    /** 16-character lowercase hex Android ID (SSAID), stable per space. */
    public static String androidId(int userId) {
        byte[] d = digest("android_id", userId, 0);
        StringBuilder sb = new StringBuilder(16);
        for (int i = 0; i < 8; i++) {
            sb.append(String.format(Locale.US, "%02x", uByte(d[i])));
        }
        return sb.toString();
    }
}
