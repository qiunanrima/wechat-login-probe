package com.example.wechatloginprobe;

import android.app.Activity;

import com.mob.MobSDK;

import java.util.HashMap;

import cn.sharesdk.framework.Platform;
import cn.sharesdk.framework.PlatformActionListener;
import cn.sharesdk.framework.PlatformDb;
import cn.sharesdk.framework.ShareSDK;
import cn.sharesdk.wechat.friends.Wechat;

public final class ShareLoginController implements PlatformActionListener {
    public interface Listener {
        void onFinished(String message, String tokens);
    }

    private final Activity activity;
    private final Listener listener;
    private volatile Platform platform;
    private volatile boolean stopped;
    private static volatile String initializedKey = "";

    public ShareLoginController(Activity activity, Listener listener) {
        this.activity = activity;
        this.listener = listener;
    }

    public static String validate(String mobKey, String appId, char[] secret, boolean consent) {
        if (mobKey == null || mobKey.isEmpty()) return "请填写 Mob AppKey。";
        String error = WechatOAuth.validate(appId, secret, "configuration-check");
        if (!error.isEmpty()) return error;
        if (!consent) return "请阅读并勾选 MobSDK 隐私授权后再启动登录。";
        return "";
    }

    public void login(String mobKey, String appId, char[] secret) {
        try {
            if (stopped) return;
            if (!initializedKey.isEmpty() && !initializedKey.equals(mobKey)) {
                finish("Mob AppKey 已变更，请关闭应用进程后重新打开再登录。", "尚未获取微信凭据");
                return;
            }
            initializedKey = mobKey;
            ShareSDK.closeDebug();
            MobSDK.init(activity.getApplicationContext(), mobKey);
            MobSDK.submitPolicyGrantResult(true);
            HashMap<String, Object> devInfo = new HashMap<>();
            devInfo.put("Id", "4");
            devInfo.put("SortId", "4");
            devInfo.put("AppId", appId);
            devInfo.put("AppSecret", new String(secret));
            devInfo.put("BypassApproval", "false");
            devInfo.put("Enable", "true");
            ShareSDK.setPlatformDevInfo(Wechat.NAME, devInfo);
            if (stopped) return;
            platform = ShareSDK.getPlatform(Wechat.NAME);
            if (platform == null) {
                finish("ShareSDK 微信平台未能初始化，请核对 Mob 应用配置。", "尚未获取微信凭据");
                return;
            }
            platform.removeAccount(true);
            platform.SSOSetting(false);
            platform.setPlatformActionListener(this);
            platform.showUser(null);
        } catch (Throwable error) {
            finish("ShareSDK 启动失败：" + error.getClass().getSimpleName(), "尚未获取微信凭据");
        } finally {
            if (secret != null) java.util.Arrays.fill(secret, '\0');
        }
    }

    @Override
    public void onComplete(Platform source, int action, HashMap<String, Object> profile) {
        if (action != Platform.ACTION_USER_INFOR) return;
        try {
            PlatformDb db = source.getDb();
            String openid = db.get("openid");
            if (openid == null || openid.isEmpty()) openid = db.getUserId();
            String token = db.getToken();
            if (token == null || token.isEmpty() || openid == null || openid.isEmpty()) {
                finish("ShareSDK 已回调，但没有返回完整微信凭据。", "缺少 openid 或 access_token");
                return;
            }
            String text = "来源：ShareSDK 微信平台数据库\n\nopenid：\n" + openid
                    + "\n\naccess_token：\n" + token
                    + "\n\nrefresh_token：\n" + optional(db.get("refresh_token"))
                    + "\n\nexpires_in（秒）：" + db.getExpiresIn()
                    + "\nunionid：" + optional(db.get("unionid"))
                    + "\n\n昵称：" + optional(db.getUserName())
                    + "\n\n以上为微信授权凭据；业务凭据需通过后端换证返回。";
            finish("ShareSDK 微信授权、换证及资料获取完成。", text);
        } catch (Throwable error) {
            finish("ShareSDK 凭据读取失败：" + error.getClass().getSimpleName(), "尚未获取微信凭据");
        } finally {
            clearAccount(source);
        }
    }

    @Override
    public void onError(Platform source, int action, Throwable error) {
        clearAccount(source);
        finish("ShareSDK 登录失败，action=" + action + "，"
                + (error == null ? "未知错误" : error.getClass().getSimpleName()),
                "请核对 Mob AppKey、微信应用配置、包名与签名；未输出含密钥的原始错误。");
    }

    @Override
    public void onCancel(Platform source, int action) {
        clearAccount(source);
        finish("已取消 ShareSDK 微信登录，action=" + action, "尚未获取微信凭据");
    }

    private void finish(String message, String tokens) {
        activity.runOnUiThread(() -> {
            if (!stopped && !activity.isDestroyed()) listener.onFinished(message, tokens);
        });
    }

    public void stop() {
        stopped = true;
        Platform current = platform;
        if (current != null) {
            current.setPlatformActionListener(null);
            clearAccount(current);
        }
    }

    private static void clearAccount(Platform source) {
        if (source == null) return;
        try { source.removeAccount(true); } catch (Throwable ignored) {}
    }

    private static String optional(String value) {
        return value == null || value.isEmpty() ? "未返回" : value;
    }
}
