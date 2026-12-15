package top.niunaijun.blackbox.fake.hook;

import android.os.Build;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

import top.niunaijun.blackbox.utils.Slog;

/**
 * Mi Parallel 1.9: every value a binder proxy hands back to framework code must fit the REAL method's return type.
 *
 * Upstream hooks return AppOpsManager.MODE_ALLOWED (an Integer) for every check / note / start AppOps call, but on
 * API 30+ noteOperation / noteProxyOperation / startOperation / startProxyOperation return
 * android.app.SyncNotedAppOp, so java.lang.reflect.Proxy threw "ClassCastException: Couldn't convert result of type
 * java.lang.Integer to android.app.SyncNotedAppOp" (Google Play services' location service in the space).
 * Applied once, in the proxy's InvocationHandler, so it covers every stub including ones that override invoke().
 */
public final class ReturnTypes {
    private static final String TAG = "ReturnTypes";
    private static volatile Constructor<?> sSyncOp4;
    private static volatile Constructor<?> sSyncOp2;

    private ReturnTypes() {
    }

    public static Object fit(Method method, Object value, Object[] args) {
        Class<?> rt = method.getReturnType();
        if (rt == void.class) return null;
        if (value == null) {
            return rt.isPrimitive() ? primitiveDefault(rt, method.getName()) : null;
        }
        if (rt.isPrimitive()) {
            Class<?> boxed = box(rt);
            if (boxed.isInstance(value)) return value;
            if (value instanceof Number) {
                Number n = (Number) value;
                if (rt == int.class) return n.intValue();
                if (rt == long.class) return n.longValue();
                if (rt == float.class) return n.floatValue();
                if (rt == double.class) return n.doubleValue();
                if (rt == short.class) return n.shortValue();
                if (rt == byte.class) return n.byteValue();
                if (rt == boolean.class) return n.intValue() == 0; // MODE_ALLOWED (0) -> "allowed"
            }
            if (value instanceof Boolean && rt == int.class) return ((Boolean) value) ? 0 : 1;
            Slog.w(TAG, method.getName() + ": " + value.getClass().getName() + " does not fit " + rt + ", default used");
            return primitiveDefault(rt, method.getName());
        }
        if (rt.isInstance(value)) return value;
        if ("android.app.SyncNotedAppOp".equals(rt.getName()) && value instanceof Integer) {
            Object op = syncNotedAppOp((Integer) value, args);
            if (op != null) return op;
        }
        Slog.w(TAG, method.getName() + ": " + value.getClass().getName() + " does not fit " + rt.getName() + ", null used");
        return null;
    }

    /** SyncNotedAppOp(opMode, opCode, attributionTag, packageName) built from the call's own arguments. */
    public static Object syncNotedAppOp(int mode, Object[] args) {
        if (Build.VERSION.SDK_INT < 30) return null;
        int opCode = 0;
        String tag = null, pkg = null;
        if (args != null) {
            boolean haveOp = false;
            int strings = 0;
            for (Object a : args) {
                if (!haveOp && a instanceof Integer) {
                    opCode = (Integer) a;
                    haveOp = true;
                } else if (a instanceof String) {
                    if (strings == 0) pkg = (String) a;
                    else if (strings == 1) tag = (String) a;
                    strings++;
                }
            }
        }
        try {
            Class<?> c = Class.forName("android.app.SyncNotedAppOp");
            Constructor<?> k = sSyncOp4;
            if (k == null) {
                try {
                    k = c.getDeclaredConstructor(int.class, int.class, String.class, String.class);
                    k.setAccessible(true);
                    sSyncOp4 = k;
                } catch (Throwable ignored) {
                }
            }
            if (k != null) return k.newInstance(mode, opCode, tag, pkg == null ? "" : pkg);
            Constructor<?> k2 = sSyncOp2;
            if (k2 == null) {
                k2 = c.getDeclaredConstructor(int.class, String.class);
                k2.setAccessible(true);
                sSyncOp2 = k2;
            }
            return k2.newInstance(opCode, tag);
        } catch (Throwable t) {
            Slog.w(TAG, "SyncNotedAppOp: " + t);
            return null;
        }
    }

    public static Object primitiveDefault(Class<?> rt, String name) {
        if (rt == boolean.class) return false;
        if (rt == int.class) return 0;
        if (rt == long.class) return 0L;
        if (rt == float.class) return 0f;
        if (rt == double.class) return 0d;
        if (rt == short.class) return (short) 0;
        if (rt == byte.class) return (byte) 0;
        if (rt == char.class) return (char) 0;
        return null;
    }

    private static Class<?> box(Class<?> p) {
        if (p == int.class) return Integer.class;
        if (p == boolean.class) return Boolean.class;
        if (p == long.class) return Long.class;
        if (p == float.class) return Float.class;
        if (p == double.class) return Double.class;
        if (p == short.class) return Short.class;
        if (p == byte.class) return Byte.class;
        if (p == char.class) return Character.class;
        return p;
    }
}
