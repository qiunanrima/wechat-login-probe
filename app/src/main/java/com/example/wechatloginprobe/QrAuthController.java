package com.example.wechatloginprobe;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.SystemClock;

import com.tencent.mm.opensdk.diffdev.DiffDevOAuthFactory;
import com.tencent.mm.opensdk.diffdev.IDiffDevOAuth;
import com.tencent.mm.opensdk.diffdev.OAuthErrCode;
import com.tencent.mm.opensdk.diffdev.OAuthListener;

import java.util.function.Supplier;

public final class QrAuthController {
    public interface Listener {
        void onStatus(String message);
        void onImage(Bitmap bitmap);
        void onAuthorized(String code, String state);
    }

    private final Activity activity;
    private final Listener listener;
    private final Supplier<IDiffDevOAuth> oauthFactory;
    private IDiffDevOAuth oauth;
    private int generation;
    private String phase = "尚未开始";
    private String outcome = "尚无结果";
    private long startedAt = -1, qrcodeAt = -1, scannedAt = -1, finishedAt = -1;

    public QrAuthController(Activity activity, Listener listener) {
        this(activity, listener, DiffDevOAuthFactory::getDiffDevOAuth);
    }

    QrAuthController(Activity activity, Listener listener, Supplier<IDiffDevOAuth> oauthFactory) {
        this.activity = activity;
        this.listener = listener;
        this.oauthFactory = oauthFactory;
    }

    public boolean start(String appId, String nonce, String timestamp, String signature, String state) {
        stop();
        int current = generation;
        SdkLogSilencer.clearDiagnostics();
        startedAt = SystemClock.elapsedRealtime();
        qrcodeAt = scannedAt = finishedAt = -1;
        phase = "获取二维码：open.weixin.qq.com";
        outcome = "进行中";
        oauth = oauthFactory.get();
        boolean accepted = oauth != null && oauth.auth(appId, "snsapi_userinfo", nonce, timestamp, signature, new OAuthListener() {
            @Override
            public void onAuthGotQrcode(String path, byte[] bytes) {
                dispatch(current, () -> {
                    qrcodeAt = SystemClock.elapsedRealtime();
                    phase = "扫码结果轮询：long.open.weixin.qq.com（等待扫描）";
                    Bitmap image = bytes == null || bytes.length > 2 * 1024 * 1024 ? null
                            : BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                    if (image == null) listener.onStatus("二维码图片解析失败");
                    else {
                        listener.onImage(image);
                        listener.onStatus("二维码已生成，请使用微信扫一扫，并确认授权。");
                    }
                });
            }

            @Override
            public void onQrcodeScanned() {
                dispatch(current, () -> {
                    scannedAt = SystemClock.elapsedRealtime();
                    phase = "扫码结果轮询：long.open.weixin.qq.com（已扫描，等待确认）";
                    listener.onStatus("二维码已扫描，等待微信确认。");
                });
            }

            @Override
            public void onAuthFinish(OAuthErrCode error, String code) {
                dispatch(current, () -> {
                    finishedAt = SystemClock.elapsedRealtime();
                    outcome = describe(error);
                    if (error == OAuthErrCode.WechatAuth_Err_OK && code != null && !code.isEmpty()) {
                        listener.onAuthorized(code, state);
                    } else {
                        if (error == OAuthErrCode.WechatAuth_Err_OK) outcome = "SDK 成功回调缺少授权码";
                        listener.onStatus("扫码授权结束：" + outcome + "\n失败阶段：" + phase
                                + "\n请点击“复制扫码诊断”，获取脱敏错误信息。");
                    }
                });
            }
        });
        if (!accepted) {
            finishedAt = SystemClock.elapsedRealtime();
            outcome = "SDK 未接受请求";
        }
        return accepted;
    }

    static String describe(OAuthErrCode error) {
        if (error == null) return "SDK 未返回错误码";
        String reason;
        switch (error.getCode()) {
            case 0: reason = "成功"; break;
            case -1: reason = "通用失败"; break;
            case -2: reason = "网络失败/空响应"; break;
            case -3: reason = "二维码数据解码失败"; break;
            case -4: reason = "用户取消"; break;
            case -5: reason = "扫码会话超时"; break;
            case -6: reason = "扫码授权已停止"; break;
            default: reason = "未知错误";
        }
        return error.name() + " (" + error.getCode() + ")：" + reason;
    }

    public String diagnosticSummary() {
        return "流程阶段：" + phase + "\n结果：" + outcome
                + "\n收到二维码：" + elapsed(qrcodeAt) + "\nSDK 收到扫描状态：" + elapsed(scannedAt)
                + "\n结束：" + elapsed(finishedAt);
    }

    private String elapsed(long when) {
        return when < 0 || startedAt < 0 ? "尚未发生" : (when - startedAt) + " ms";
    }

    private void dispatch(int current, Runnable action) {
        activity.runOnUiThread(() -> {
            if (current == generation && !activity.isFinishing() && !activity.isDestroyed()) {
                action.run();
            }
        });
    }

    public void stop() {
        generation++;
        if (startedAt >= 0 && finishedAt < 0) {
            finishedAt = SystemClock.elapsedRealtime();
            outcome = "本机停止扫码（不代表微信拒绝）";
        }
        if (oauth != null) {
            oauth.stopAuth();
            oauth.removeAllListeners();
            oauth.detach();
            oauth = null;
        }
    }
}
