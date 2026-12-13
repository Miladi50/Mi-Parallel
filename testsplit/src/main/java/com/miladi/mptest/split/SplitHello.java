package com.miladi.mptest.split;

/** Lives only in the split APK: if the guest can load this, base + splits are both on its class path. */
public class SplitHello {
    public static String hello() {
        return "split-dex-ok";
    }
}
