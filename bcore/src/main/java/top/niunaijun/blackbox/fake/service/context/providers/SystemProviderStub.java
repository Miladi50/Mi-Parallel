package top.niunaijun.blackbox.fake.service.context.providers;

import android.os.IInterface;

import java.lang.reflect.Method;

import black.android.content.BRAttributionSource;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.fake.hook.ClassInvocationStub;
import top.niunaijun.blackbox.utils.compat.ContextCompat;


public class SystemProviderStub extends ClassInvocationStub implements BContentProvider {
    private IInterface mBase;

    @Override
    public IInterface wrapper(IInterface contentProviderProxy, String appPkg) {
        mBase = contentProviderProxy;
        injectHook();
        return (IInterface) getProxyInvocation();
    }

    @Override
    protected Object getWho() {
        return mBase;
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {

    }

    @Override
    protected void onBindMethod() {

    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        if ("asBinder".equals(method.getName())) {
            return method.invoke(mBase, args);
        }
        
        String methodName = method.getName();
        
        
        
        if ("call".equals(methodName)) {
            if (args != null) {
                Class<?> attributionSourceClass = BRAttributionSource.getRealClass();
                for (int i = 0; i < args.length; i++) {
                    Object arg = args[i];
                    if (arg != null && attributionSourceClass != null &&
                            arg.getClass().getName().equals(attributionSourceClass.getName())) {
                        ContextCompat.fixAttributionSourceState(arg, BlackBoxCore.getHostUid());
                    }
                }
                boolean needSettingsFilter = top.niunaijun.blackbox.core.env.SpaceUiConfig.isHideDevOptions()
                        || top.niunaijun.blackbox.core.env.SpaceUiConfig.isHideMockLocation()
                        || top.niunaijun.blackbox.core.env.SpaceUiConfig.isSpoofAndroidId();
                if (needSettingsFilter && isSettingsCall(args)) {
                    for (int i = 0; i < args.length - 1; i++) {
                        if (args[i] instanceof String && args[i + 1] instanceof String) {
                            String callMethod = (String) args[i];
                            if ("GET_global".equals(callMethod) || "GET_secure".equals(callMethod) || "GET_system".equals(callMethod)) {
                                String ns = callMethod.substring(4);
                                String spoofed = spoofedSettingValue(ns, (String) args[i + 1]);
                                if (spoofed != null) {
                                    android.os.Bundle out = new android.os.Bundle();
                                    out.putString("value", spoofed);
                                    return out;
                                }
                                break;
                            }
                        }
                    }
                }
            }
            return method.invoke(mBase, args);
        }

        if (args != null && args.length > 0) {
            Object arg = args[0];
            if (arg instanceof String) {
                String authority = (String) arg;
                if (!isSystemProviderAuthority(authority)) {
                    args[0] = BlackBoxCore.getHostPkg();
                }
            } else if (arg != null) {
                Class<?> attrSourceClass = BRAttributionSource.getRealClass();
                if (attrSourceClass != null && arg.getClass().getName().equals(attrSourceClass.getName())) {
                    ContextCompat.fixAttributionSourceState(arg, BlackBoxCore.getHostUid());
                }
            }
        }
        Object result = method.invoke(mBase, args);
        if ("query".equals(methodName) && result instanceof android.database.Cursor) {
            boolean needSettingsFilter = top.niunaijun.blackbox.core.env.SpaceUiConfig.isHideDevOptions()
                    || top.niunaijun.blackbox.core.env.SpaceUiConfig.isHideMockLocation()
                    || top.niunaijun.blackbox.core.env.SpaceUiConfig.isSpoofAndroidId();
            if (needSettingsFilter) {
                android.net.Uri settingsUri = findSettingsUri(args);
                if (settingsUri != null) {
                    return scrubSettingsCursor((android.database.Cursor) result, settingsUri);
                }
            }
        }
        return result;
    }

    private static String spoofedSettingValue(String namespace, String key) {
        if (key == null || namespace == null || "system".equals(namespace)) return null;
        if (top.niunaijun.blackbox.core.env.SpaceUiConfig.isHideDevOptions()) {
            if ("global".equals(namespace) || "secure".equals(namespace)) {
                if ("development_settings_enabled".equals(key)
                        || "adb_enabled".equals(key)
                        || "adb_wifi_enabled".equals(key)
                        || "stay_on_while_plugged_in".equals(key)) {
                    return "0";
                }
            }
        }
        if ("secure".equals(namespace)) {
            if (top.niunaijun.blackbox.core.env.SpaceUiConfig.isHideMockLocation() && "mock_location".equals(key)) {
                return "0";
            }
            if (top.niunaijun.blackbox.core.env.SpaceUiConfig.isSpoofAndroidId() && "android_id".equals(key)) {
                return top.niunaijun.blackbox.core.env.SpaceIdGen.androidId(
                        top.niunaijun.blackbox.app.BActivityThread.getUserId());
            }
        }
        return null;
    }

    private static boolean isSettingsCall(Object[] args) {
        if (args == null) return false;
        for (Object a : args) {
            if ("settings".equals(a)) return true;
        }
        return false;
    }

    private static android.net.Uri findSettingsUri(Object[] args) {
        if (args == null) return null;
        for (Object a : args) {
            if (a instanceof android.net.Uri && "settings".equals(((android.net.Uri) a).getAuthority())) {
                return (android.net.Uri) a;
            }
        }
        return null;
    }

    private static android.database.Cursor scrubSettingsCursor(android.database.Cursor c, android.net.Uri uri) {
        boolean replaced = false;
        try {
            java.util.List<String> segs = uri.getPathSegments();
            if (segs == null || segs.isEmpty()) return c;
            String ns = segs.get(0);
            if (!"global".equals(ns) && !"secure".equals(ns)) return c;

            int nameIdx = c.getColumnIndex("name");
            int valueIdx = c.getColumnIndex("value");
            if (valueIdx < 0) return c;
            String singleSpoof = (nameIdx < 0 && segs.size() >= 2) ? spoofedSettingValue(ns, segs.get(1)) : null;
            if (nameIdx < 0 && singleSpoof == null) return c;

            String[] cols = c.getColumnNames();
            android.database.MatrixCursor out = new android.database.MatrixCursor(cols, Math.max(1, c.getCount()));
            if (c.moveToFirst()) {
                do {
                    Object[] row = new Object[cols.length];
                    String rowSpoof = singleSpoof != null ? singleSpoof
                            : (nameIdx >= 0 ? spoofedSettingValue(ns, c.getString(nameIdx)) : null);
                    if (rowSpoof != null) replaced = true;
                    for (int i = 0; i < cols.length; i++) {
                        if (rowSpoof != null && i == valueIdx) {
                            row[i] = rowSpoof;
                        } else {
                            switch (c.getType(i)) {
                                case android.database.Cursor.FIELD_TYPE_NULL:
                                    row[i] = null;
                                    break;
                                case android.database.Cursor.FIELD_TYPE_INTEGER:
                                    row[i] = c.getLong(i);
                                    break;
                                case android.database.Cursor.FIELD_TYPE_FLOAT:
                                    row[i] = c.getDouble(i);
                                    break;
                                case android.database.Cursor.FIELD_TYPE_BLOB:
                                    row[i] = c.getBlob(i);
                                    break;
                                default:
                                    row[i] = c.getString(i);
                                    break;
                            }
                        }
                    }
                    out.addRow(row);
                } while (c.moveToNext());
            }
            if (!replaced) {
                out.close();
                c.moveToPosition(-1);
                return c;
            }
            return out;
        } catch (Throwable ignored) {
            replaced = false;
            return c;
        } finally {
            if (replaced) {
                try {
                    c.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private boolean isSystemProviderAuthority(String authority) {
        if (authority == null) return false;
        
        return authority.equals("settings") || 
               authority.equals("media") || 
               authority.equals("downloads") || 
               authority.equals("contacts") || 
               authority.equals("call_log") || 
               authority.equals("telephony") || 
               authority.equals("calendar") || 
               authority.equals("browser") || 
               authority.equals("user_dictionary") || 
               authority.equals("applications") ||
               authority.startsWith("com.android.") ||
               authority.startsWith("android.");
    }
}
