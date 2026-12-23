package top.niunaijun.blackbox.fake.service;

import android.content.ClipData;

import java.lang.reflect.Method;

import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.core.env.SpaceUiConfig;

/**
 * Extends {@link CallerPackageServiceProxy} for {@code clipboard} so apps cannot read text copied
 * outside the app when "Protect clipboard" is enabled. When enabled, reads are served exclusively
 * from the clip last written inside this guest process (no expiry, no external leaks, no Android
 * 12+ clipboard-read toast).
 */
public class IClipboardProxy extends CallerPackageServiceProxy {
    private static final Object LOCK = new Object();
    private static ClipData sGuestClip = null;
    private static boolean sGuestHasText = false;

    public IClipboardProxy() {
        super("clipboard", "android.content.IClipboard");
    }

    public static IClipboardProxy create() {
        try {
            if (BRServiceManager.get().getService("clipboard") == null) return null;
            Class.forName("android.content.IClipboard");
            return new IClipboardProxy();
        } catch (Throwable t) {
            return null;
        }
    }

    private static boolean clipHasText(ClipData data) {
        if (data == null || data.getItemCount() <= 0) return false;
        for (int i = 0; i < data.getItemCount(); i++) {
            ClipData.Item item = data.getItemAt(i);
            if (item != null) {
                CharSequence text = item.getText();
                if (text != null && text.length() > 0) return true;
                String html = item.getHtmlText();
                if (html != null && !html.isEmpty()) return true;
            }
        }
        return false;
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        String name = method.getName();

        if ("setPrimaryClip".equals(name) || "setPrimaryClipAsPackage".equals(name)) {
            ClipData written = null;
            if (args != null) {
                for (Object a : args) {
                    if (a instanceof ClipData) {
                        written = (ClipData) a;
                        break;
                    }
                }
            }
            Object res = super.invoke(proxy, method, args);
            synchronized (LOCK) {
                sGuestClip = written;
                sGuestHasText = clipHasText(written);
            }
            return res;
        }

        if ("clearPrimaryClip".equals(name)) {
            synchronized (LOCK) {
                sGuestClip = null;
                sGuestHasText = false;
            }
            return super.invoke(proxy, method, args);
        }

        if (SpaceUiConfig.isProtectClipboard()) {
            synchronized (LOCK) {
                if ("hasPrimaryClip".equals(name)) {
                    return sGuestClip != null;
                }
                if ("hasClipboardText".equals(name)) {
                    return sGuestHasText;
                }
                if ("getPrimaryClipDescription".equals(name)) {
                    return sGuestClip != null ? sGuestClip.getDescription() : null;
                }
                if ("getPrimaryClipSource".equals(name)) {
                    return sGuestClip != null ? BActivityThread.getAppPackageName() : null;
                }
                if ("getPrimaryClip".equals(name)) {
                    return sGuestClip;
                }
            }
        }

        return super.invoke(proxy, method, args);
    }
}
