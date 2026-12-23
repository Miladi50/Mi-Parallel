package top.niunaijun.blackbox.core.env;

import android.content.ComponentName;
import android.os.Build;

import java.util.ArrayList;
import java.util.List;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.utils.compat.BuildCompat;


public class AppSystemEnv {
    private static final List<String> sSystemPackages = new ArrayList<>();
    private static final List<String> sSuPackages = new ArrayList<>();

    private static final List<String> sPreInstallPackages = new ArrayList<>();

    static {
        sSystemPackages.add("android");
        sSystemPackages.add("com.google.android.webview");
        sSystemPackages.add("com.google.android.webview.dev");
        sSystemPackages.add("com.google.android.webview.beta");
        sSystemPackages.add("com.google.android.webview.canary");
        sSystemPackages.add("com.android.webview");
        sSystemPackages.add("com.android.camera");
        sSystemPackages.add("com.android.talkback");
        sSystemPackages.add("com.miui.gallery");

        
        sSystemPackages.add("com.google.android.inputmethod.latin");
        

        
        sSystemPackages.add("com.huawei.webview");

        
        sSystemPackages.add("com.coloros.safecenter");

        
        sSuPackages.add("com.noshufou.android.su");
        sSuPackages.add("com.noshufou.android.su.elite");
        sSuPackages.add("eu.chainfire.supersu");
        sSuPackages.add("com.koushikdutta.superuser");
        sSuPackages.add("com.thirdparty.superuser");
        sSuPackages.add("com.yellowes.su");
        sSuPackages.add("com.topjohnwu.magisk");
        sSuPackages.add("io.github.vvb2060.magisk");
        sSuPackages.add("me.weishu.kernelsu");
        sSuPackages.add("com.rifsxd.ksunext");
        sSuPackages.add("me.bmax.apatch");
        sSuPackages.add("org.lsposed.manager");
        sSuPackages.add("de.robv.android.xposed.installer");
        sSuPackages.add("com.saurik.substrate");
        sSuPackages.add("com.zachspong.temprootremovejb");
        sSuPackages.add("com.ramdroid.appquarantine");
        sSuPackages.add("com.kingroot.kinguser");
        sSuPackages.add("com.kingo.root");



        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && Build.VERSION.SDK_INT < 29){
            
        }else{

        }
    }

    public static boolean isOpenPackage(String packageName) {
        if (packageName == null) return false;
        // 1.6: the Trichrome static library (Chrome/WebView's shared native + Java code, installed as
        // com.google.android.trichromelibrary[_<version>]) must stay reachable from inside the space like the WebView
        // provider itself, or Chrome-family apps and WebView-based guests cannot load it. (Same list idea as the
        // Apache-2.0 NewBlackbox fork Mrmabaoguo/NewBlackbox.)
        if (packageName.startsWith("com.google.android.trichromelibrary")
                || packageName.startsWith("com.android.chrome.trichromelibrary")) return true;
        return sSystemPackages.contains(packageName);
    }

    public static boolean isOpenPackage(ComponentName componentName) {
        return componentName != null && isOpenPackage(componentName.getPackageName());
    }

    public static boolean isBlackPackage(String packageName) {
        if (BlackBoxCore.get().isHideRoot() && sSuPackages.contains(packageName)) {
            return true;
        }
        return false;
    }

    public static List<String> getPreInstallPackages() {
        return sPreInstallPackages;
    }
}
