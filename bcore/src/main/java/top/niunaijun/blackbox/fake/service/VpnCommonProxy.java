package top.niunaijun.blackbox.fake.service;

import java.lang.reflect.Method;
import java.util.List;

import black.com.android.internal.net.BRVpnConfig;
import black.com.android.internal.net.VpnConfigContext;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.proxy.ProxyVpnService;
import top.niunaijun.blackbox.utils.MethodParameterUtils;


public class VpnCommonProxy {
    @ProxyMethod("setVpnPackageAuthorization")
    public static class setVpnPackageAuthorization extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            MethodParameterUtils.replaceFirstAppPkg(args);
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("prepareVpn")
    public static class PrepareVpn extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            MethodParameterUtils.replaceFirstAppPkg(args);
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("establishVpn")
    public static class establishVpn extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            VpnConfigContext vpnConfigContext = BRVpnConfig.get(args[0]);
            vpnConfigContext._set_user(ProxyVpnService.class.getName());

            handlePackage(vpnConfigContext.allowedApplications());
            handlePackage(vpnConfigContext.disallowedApplications());
            return method.invoke(who, args);
        }

        /**
         * 1.12: the guest's own package (and any other app in the space) is not known to the system under that name -
         * it would throw NameNotFoundException or route the PHONE's copy of the app. Everything in the space runs as
         * Mi Parallel's uid, so the host package stands for it (a VPN in one clone therefore covers all clones).
         */
        private void handlePackage(List<String> applications) {
            if (applications == null || applications.isEmpty())
                return;
            String host = BlackBoxCore.getHostPkg();
            String self = BActivityThread.getAppPackageName();
            boolean mapped = false;
            for (int i = applications.size() - 1; i >= 0; i--) {
                String p = applications.get(i);
                if (p == null) continue;
                boolean inSpace = p.equals(self);
                if (!inSpace) {
                    try {
                        inSpace = top.niunaijun.blackbox.fake.frameworks.BPackageManager.get()
                                .getPackageInfo(p, 0, BActivityThread.getUserId()) != null;
                    } catch (Throwable ignored) {
                    }
                }
                if (inSpace) {
                    applications.remove(i);
                    mapped = true;
                }
            }
            if (mapped && !applications.contains(host)) applications.add(host);
        }
    }

}
