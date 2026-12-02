package com.example.wechatloginprobe;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Build;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

public final class PackageIdentity {
    private PackageIdentity() {}

    @SuppressWarnings("deprecation")
    public static String signingMd5(Context context) {
        try {
            PackageManager manager = context.getPackageManager();
            Signature[] signatures;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageInfo info = manager.getPackageInfo(context.getPackageName(),
                        PackageManager.GET_SIGNING_CERTIFICATES);
                signatures = info.signingInfo == null ? new Signature[0]
                        : info.signingInfo.getApkContentsSigners();
            } else {
                signatures = manager.getPackageInfo(context.getPackageName(),
                        PackageManager.GET_SIGNATURES).signatures;
            }
            if (signatures == null || signatures.length == 0) return "未取得签名";
            byte[] digest = MessageDigest.getInstance("MD5").digest(signatures[0].toByteArray());
            char[] hex = "0123456789abcdef".toCharArray();
            StringBuilder result = new StringBuilder(32);
            for (byte value : digest) {
                result.append(hex[(value & 255) >>> 4]).append(hex[value & 15]);
            }
            return result.toString();
        } catch (PackageManager.NameNotFoundException | NoSuchAlgorithmException error) {
            return "读取失败：" + error.getClass().getSimpleName();
        }
    }
}
