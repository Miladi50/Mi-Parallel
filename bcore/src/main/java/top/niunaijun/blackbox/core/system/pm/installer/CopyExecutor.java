package top.niunaijun.blackbox.core.system.pm.installer;


import java.io.File;
import java.io.IOException;

import top.niunaijun.blackbox.core.env.BEnvironment;
import top.niunaijun.blackbox.core.system.pm.BPackageSettings;
import top.niunaijun.blackbox.entity.pm.InstallOption;
import top.niunaijun.blackbox.utils.FileUtils;
import top.niunaijun.blackbox.utils.NativeUtils;


public class CopyExecutor implements Executor {

    @Override
    public int exec(BPackageSettings ps, InstallOption option, int userId) {
        File origFile = new File(ps.pkg.baseCodePath);
        java.util.List<File> siblingSplits = new java.util.ArrayList<>();
        if (option.isFlag(InstallOption.FLAG_STORAGE) && "base.apk".equals(origFile.getName())) {
            File origDir = origFile.getParentFile();
            File[] files = origDir != null ? origDir.listFiles() : null;
            if (files != null) {
                for (File f : files) {
                    String n = f.getName();
                    if (f.isFile() && n.startsWith("split_") && n.endsWith(".apk")) {
                        siblingSplits.add(f);
                    }
                }
            }
        }
        try {
            if (!option.isFlag(InstallOption.FLAG_SYSTEM)) {
                File libDir = BEnvironment.getAppLibDir(ps.pkg.packageName);
                NativeUtils.copyNativeLib(origFile, libDir);
                for (File split : siblingSplits) {
                    NativeUtils.copyNativeLib(split, libDir);
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
            return -1;
        }
        if (option.isFlag(InstallOption.FLAG_STORAGE)) {
            File newFile = BEnvironment.getBaseApkDir(ps.pkg.packageName);
            try {
                boolean sameBase = origFile.getCanonicalPath().equals(newFile.getCanonicalPath());
                if (!sameBase) {
                    if (option.isFlag(InstallOption.FLAG_URI_FILE)) {
                        if (newFile.exists()) {
                            newFile.setWritable(true);
                            newFile.delete();
                        }
                        boolean b = FileUtils.renameTo(origFile, newFile);
                        if (!b) {
                            FileUtils.copyFile(origFile, newFile);
                        }
                    } else {
                        if (newFile.exists()) {
                            newFile.setWritable(true);
                            newFile.delete();
                        }
                        FileUtils.copyFile(origFile, newFile);
                    }
                    newFile.setReadOnly();
                }

                File targetDir = newFile.getParentFile();
                if (targetDir != null) {
                    java.util.Set<String> keep = new java.util.HashSet<>();
                    for (File split : siblingSplits) {
                        keep.add(split.getName());
                        File dst = new File(targetDir, split.getName());
                        if (!split.getCanonicalPath().equals(dst.getCanonicalPath())) {
                            if (dst.exists()) {
                                dst.setWritable(true);
                                dst.delete();
                            }
                            FileUtils.copyFile(split, dst);
                            dst.setReadOnly();
                        }
                    }
                    File[] existing = targetDir.listFiles();
                    if (existing != null) {
                        for (File ex : existing) {
                            String n = ex.getName();
                            if (ex.isFile() && n.startsWith("split_") && n.endsWith(".apk") && !keep.contains(n)) {
                                ex.delete();
                            }
                        }
                    }
                }

                ps.pkg.baseCodePath = newFile.getAbsolutePath();
            } catch (IOException e) {
                e.printStackTrace();
                return -1;
            }
        } else if (option.isFlag(InstallOption.FLAG_SYSTEM)) {
            
        }
        return 0;
    }
}
