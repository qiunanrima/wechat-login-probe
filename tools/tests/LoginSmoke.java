package com.example.wechatloginprobe;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.os.Bundle;
import android.os.Parcel;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.RadioButton;
import android.widget.TextView;

import com.tencent.mm.opensdk.diffdev.IDiffDevOAuth;
import com.tencent.mm.opensdk.diffdev.OAuthErrCode;
import com.tencent.mm.opensdk.diffdev.OAuthListener;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLStreamHandler;
import java.net.URLStreamHandlerFactory;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.security.cert.Certificate;
import java.util.concurrent.atomic.AtomicReference;

import javax.net.ssl.HttpsURLConnection;

public final class LoginSmoke extends Instrumentation {
    private int checks;
    private static int httpStatus = 200;
    private static String responseBody;
    private static boolean failConnection;
    private static IOException connectionFailure;
    private static int probeConnections;
    private static FakeConnection lastConnection;
    private static boolean qrFixtures;
    private static String qrTokenBody;
    private static String qrTicketBody;
    private static int tokenRequests;
    private static int ticketRequests;
    private static FakeConnection tokenConnection;
    private static FakeConnection ticketConnection;

    @Override
    public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        start();
    }

    @Override
    public void onStart() {
        Bundle result = new Bundle();
        try {
            URL.setURLStreamHandlerFactory(new URLStreamHandlerFactory() {
                public URLStreamHandler createURLStreamHandler(String protocol) {
                    return protocol.equals("https") ? new URLStreamHandler() {
                        protected URLConnection openConnection(URL url) {
                            lastConnection = new FakeConnection(url);
                            return lastConnection;
                        }
                    } : null;
                }
            });
            checkTransport();
            checkQrSigning();
            checkQrDiagnostics();
            checkShareSdk();
            checkExchangeOnce();
            checkUi();
            result.putString("status", "PASS");
            result.putInt("checks", checks);
            finish(Activity.RESULT_OK, result);
        } catch (Throwable error) {
            result.putString("status", "FAIL");
            result.putString("failure", error.getClass().getSimpleName());
            result.putString("check", error instanceof AssertionError ? error.getMessage() : "test runtime");
            finish(Activity.RESULT_CANCELED, result);
        }
    }

    private void checkTransport() throws Exception {
        responseBody = "{\"access_token\":\"fixture-access\",\"openid\":\"fixture-openid\","
                + "\"refresh_token\":\"fixture-refresh\",\"expires_in\":7200,\"scope\":\"snsapi_userinfo\"}";
        char[] fixture = fixtureSecret();
        WechatOAuth.Reply success = WechatOAuth.exchange("wx0000000000000000", fixture, "code +/&");
        require(success.ok(), "successful response");
        require(success.display().contains("fixture-access"), "display returned token");
        require(success.display().contains("以上为微信授权凭据"), "WeChat credential labeling");
        org.json.JSONObject wechat = new org.json.JSONObject(responseBody);
        org.json.JSONObject wrapped = new org.json.JSONObject().put("wechat", wechat)
                .put("unrelated", new org.json.JSONObject().put("access_token", "unexpected-extra-data"));
        String described = WechatBackend.describeTokens(wrapped);
        require(described.contains("微信 access_token：\nfixture-access") && described.contains("fixture-openid"),
                "backend formatter preserves WeChat credentials");
        require(!described.contains("unexpected-extra-data"), "backend formatter ignores unrelated payload");
        require(WechatBackend.describeTokens(wechat).equals(described), "flat and wrapped WeChat responses agree");
        require(WechatBackend.describeTokens(new org.json.JSONObject()).equals("微信凭据：服务端未返回\n\n业务凭据：服务端未返回"),
                "missing payload reports both credential sections");
        org.json.JSONObject business = new org.json.JSONObject().put("uid", "fixture-uid")
                .put("access_token", "fixture-app-access").put("refresh_token", "fixture-app-refresh");
        String explicit = WechatBackend.describeTokens(new org.json.JSONObject().put("wechat", wechat).put("business", business));
        require(explicit.contains("fixture-uid") && explicit.contains("fixture-app-access") && explicit.contains("fixture-app-refresh"),
                "explicit business credentials retained");
        require(WechatBackend.describeTokens(new org.json.JSONObject().put("wechat", wechat).put("provider", business)).equals(explicit),
                "opaque provider key remains compatible without platform naming");
        org.json.JSONObject aliases = new org.json.JSONObject().put("user_id", "fixture-user").put("token", "fixture-app-token");
        String aliasDisplay = WechatBackend.describeTokens(new org.json.JSONObject().put("business", aliases));
        require(aliasDisplay.contains("fixture-user") && aliasDisplay.contains("fixture-app-token"), "business field aliases supported");
        require(WechatBackend.describeTokens(business).contains("fixture-app-access"), "root business credential payload supported");
        String ambiguous = WechatBackend.describeTokens(new org.json.JSONObject().put("first", business).put("second", aliases));
        require(!ambiguous.contains("fixture-app-access") && !ambiguous.contains("fixture-app-token"), "ambiguous provider payload is not guessed");
        String preferred = WechatBackend.describeTokens(new org.json.JSONObject().put("business", business).put("other", aliases));
        require(preferred.contains("fixture-app-access") && !preferred.contains("fixture-app-token"), "explicit business object wins over unrelated candidates");
        require(zeroed(fixture), "successful request clears copied secret");
        require(lastConnection.getURL().getHost().equals("api.weixin.qq.com"), "fixed official host");
        require(lastConnection.getURL().getPath().equals("/sns/oauth2/access_token"), "fixed token path");
        require(lastConnection.getURL().getQuery().contains("code=code+%2B%2F%26"), "query encoding");
        require(!lastConnection.getInstanceFollowRedirects(), "redirects disabled");
        require(!lastConnection.getUseCaches(), "response cache disabled");
        require(lastConnection.disconnected, "connection closed");

        require(WechatOAuth.decode("{\"errcode\":40163}").error.contains("已被使用"), "used code has specific guidance");
        require(WechatOAuth.decode("{\"errcode\":42003}").error.contains("已过期"), "expired code is distinct from used code");
        require(WechatOAuth.decode("{\"errcode\":40029}").error.contains("无效"), "invalid code has specific guidance");
        responseBody = "{\"errcode\":40029,\"errmsg\":\"fixture-sensitive-error\"}";
        WechatOAuth.Reply denied = WechatOAuth.exchange("wx0000000000000000", fixtureSecret(), "fixture");
        require(!denied.ok() && denied.error.contains("40029"), "OAuth error code");
        require(!denied.error.contains("fixture-sensitive-error"), "raw error is not echoed");
        responseBody = "{\"access_token\":123,\"openid\":\"fixture\",\"expires_in\":7200}";
        require(!WechatOAuth.exchange("wx0000000000000000", fixtureSecret(), "fixture").ok(), "reject scalar token");
        responseBody = "not-json";
        require(!WechatOAuth.exchange("wx0000000000000000", fixtureSecret(), "fixture").ok(), "malformed response");
        responseBody = new String(new char[65537]).replace('\0', 'x');
        require(!WechatOAuth.exchange("wx0000000000000000", fixtureSecret(), "fixture").ok(), "response size limit");
        httpStatus = 302;
        require(!WechatOAuth.exchange("wx0000000000000000", fixtureSecret(), "fixture").ok(), "reject redirect status");
        httpStatus = 200;
        failConnection = true;
        char[] failedSecret = fixtureSecret();
        WechatOAuth.Reply failed = WechatOAuth.exchange("wx0000000000000000", failedSecret, "fixture");
        require(!failed.ok() && !failed.error.contains("fixture-sensitive-network"), "network errors are sanitized");
        require(zeroed(failedSecret), "failed request clears copied secret");
        failConnection = false;
        FakeConnection previous = lastConnection;
        char[] invalidSecret = fixtureSecret();
        require(!WechatOAuth.exchange("", invalidSecret, "fixture").ok(), "empty AppID validation");
        require(previous == lastConnection && zeroed(invalidSecret), "invalid input makes no connection");
        require(!WechatOAuth.validate("wx0000000000000000", new char[0], "fixture").isEmpty(), "empty secret validation");
        require(!WechatOAuth.validate("wx0000000000000000", fixtureSecret(), "").isEmpty(), "empty code validation");
    }

    private void checkQrSigning() throws Exception {
        String appId = "wx0000000000000000";
        require(WechatQrSigner.signature(appId, "fixture-nonce", "fixture-ticket +/&=", "1700000000")
                .equals("af58cce06a04c8cd3c083cfd065487b7433e3b42"), "independent SHA1 vector and unescaped values");
        qrFixtures = true;
        qrTokenBody = "{\"access_token\":\"fixture-app-token +/&=\",\"expires_in\":7200}";
        qrTicketBody = "{\"errcode\":0,\"ticket\":\"fixture-ticket +/&=\",\"expires_in\":7200}";
        WechatQrSigner signer = new WechatQrSigner();
        char[] secret = fixtureSecret();
        WechatQrSigner.Reply first = signer.create(appId, secret);
        require(first.ok() && zeroed(secret), "automatic QR signing clears copied secret");
        require(tokenRequests == 1 && ticketRequests == 1, "application token then sdk_ticket");
        require(first.nonce.matches("[0-9a-f]{32}"), "automatic 128-bit nonce");
        require(Math.abs(Long.parseLong(first.timestamp) - System.currentTimeMillis() / 1000L) < 5L,
                "automatic timestamp in seconds");
        require(first.signature.equals(WechatQrSigner.signature(appId, first.nonce, "fixture-ticket +/&=", first.timestamp)),
                "signature matches generated nonce and timestamp");
        require(tokenConnection.getURL().getHost().equals("api.weixin.qq.com")
                && tokenConnection.getURL().getQuery().contains("grant_type=client_credential"), "fixed application-token endpoint");
        require(ticketConnection.getURL().getQuery().contains("access_token=fixture-app-token+%2B%2F%26%3D&type=2"),
                "encoded ticket request with type 2");
        require(!tokenConnection.getInstanceFollowRedirects() && !ticketConnection.getInstanceFollowRedirects()
                && !tokenConnection.getUseCaches() && !ticketConnection.getUseCaches(), "QR HTTP redirects and disk cache disabled");
        require(tokenConnection.disconnected && ticketConnection.disconnected, "QR HTTP connections closed");
        WechatQrSigner.Reply second = signer.create(appId, fixtureSecret());
        require(second.ok() && !first.nonce.equals(second.nonce), "fresh nonce with cached ticket");
        require(tokenRequests == 1 && ticketRequests == 1, "valid ticket reused without network");
        char[] changed = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb".toCharArray();
        require(signer.create(appId, changed).ok() && tokenRequests == 2 && ticketRequests == 2 && zeroed(changed),
                "changed secret invalidates both caches");
        require(signer.create("wx1111111111111111", fixtureSecret()).ok() && tokenRequests == 3 && ticketRequests == 3,
                "changed app invalidates both caches");
        signer.clear();
        require(signer.create(appId, fixtureSecret()).ok() && tokenRequests == 4 && ticketRequests == 4,
                "clear removes cached credentials");
        expire(signer, "ticketUntil");
        require(signer.create(appId, fixtureSecret()).ok() && tokenRequests == 4 && ticketRequests == 5,
                "expired ticket refresh preserves valid app token");
        expire(signer, "ticketUntil");
        expire(signer, "tokenUntil");
        require(signer.create(appId, fixtureSecret()).ok() && tokenRequests == 5 && ticketRequests == 6,
                "both expired credentials refresh");
        expire(signer, "ticketUntil");
        qrTicketBody = "{\"errcode\":40014,\"errmsg\":\"fixture-sensitive-ticket\"}";
        WechatQrSigner.Reply denied = signer.create(appId, fixtureSecret());
        require(!denied.ok() && denied.error.contains("40014") && !denied.error.contains("fixture-sensitive-ticket"),
                "ticket API errors are sanitized");
        qrTicketBody = "{\"ticket\":\"fixture-ticket\",\"expires_in\":7200}";
        require(signer.create(appId, fixtureSecret()).ok() && tokenRequests == 6 && ticketRequests == 8,
                "invalid application token cleared before next attempt");
        signer.clear();
        qrTokenBody = "{\"errcode\":40164,\"errmsg\":\"fixture-sensitive-token\"}";
        char[] deniedSecret = fixtureSecret();
        denied = signer.create(appId, deniedSecret);
        require(!denied.ok() && denied.error.contains("40164") && !denied.error.contains("fixture-sensitive-token")
                && zeroed(deniedSecret) && ticketRequests == 8, "token rejection halts before ticket request");
        qrTokenBody = "{\"access_token\":123,\"expires_in\":7200}";
        require(!signer.create(appId, fixtureSecret()).ok(), "reject non-string application token");
        qrTokenBody = "not-json";
        require(!signer.create(appId, fixtureSecret()).ok(), "reject malformed QR response");
        qrTokenBody = new String(new char[65537]).replace('\0', 'x');
        require(!signer.create(appId, fixtureSecret()).ok() && tokenConnection.disconnected, "bound QR response size");
        httpStatus = 302;
        require(!signer.create(appId, fixtureSecret()).ok(), "reject QR redirect status");
        httpStatus = 200;
        failConnection = true;
        denied = signer.create(appId, fixtureSecret());
        require(!denied.ok() && !denied.error.contains("fixture-sensitive-network"), "sanitize QR network errors");
        failConnection = false;
        qrTokenBody = "{\"access_token\":\"fixture\",\"expires_in\":7200}";
        qrTicketBody = "{\"ticket\":\"fixture\",\"expires_in\":0}";
        require(!signer.create(appId, fixtureSecret()).ok(), "reject expired ticket response");
        int before = tokenRequests + ticketRequests;
        char[] invalid = fixtureSecret();
        require(!signer.create("", invalid).ok() && zeroed(invalid)
                && before == tokenRequests + ticketRequests, "invalid QR input stays local");
        signer.clear();
        qrFixtures = false;
    }

    private void checkQrDiagnostics() {
        SdkLogSilencer.install();
        SdkLogSilencer.clearDiagnostics();
        com.tencent.mm.opensdk.utils.Log.e("MicroMsg.SDK.NetUtil",
                "httpGet ex:Unable to resolve host fixture-sensitive.invalid?token=fixture-sensitive");
        require(SdkLogSilencer.diagnosticSummary().contains("DNS"), "SDK callback captures sanitized DNS category");
        SdkLogSilencer.record("MicroMsg.SDK.NetUtil", "httpGet ex:SSLHandshakeException fixture-sensitive");
        SdkLogSilencer.record("MicroMsg.SDK.NetUtil", "httpGet ex:Read timed out fixture-sensitive");
        SdkLogSilencer.record("MicroMsg.SDK.NetUtil", "httpURLConnectionGet 300");
        SdkLogSilencer.record("MicroMsg.SDK.GetQRCodeResult", "resp errcode = 40013");
        SdkLogSilencer.record("MicroMsg.SDK.NoopingResult", "nooping uuidStatusCode = 404");
        SdkLogSilencer.record("MicroMsg.SDK.NoopingResult", "parse fail, buf is null");
        String sdkReport = SdkLogSilencer.diagnosticSummary();
        require(sdkReport.contains("TLS") && sdkReport.contains("请求超时") && sdkReport.contains("HTTP >=300"),
                "SDK HTTP and TLS classifications");
        require(sdkReport.contains("40013") && sdkReport.contains("wx_errcode=404") && sdkReport.contains("轮询：响应为空"),
                "safe numeric errors and empty poll response");
        require(!sdkReport.contains("fixture-sensitive") && !sdkReport.contains("token="), "SDK raw messages discarded");
        SdkLogSilencer.record("MicroMsg.SDK.NoopingResult", "nooping uuidStatusCode = 405 token=fixture-sensitive");
        SdkLogSilencer.record("MicroMsg.SDK.NoopingTask", "nooping, url = https://fixture-sensitive/?uuid=fixture-sensitive");
        require(SdkLogSilencer.diagnosticSummary().equals(sdkReport), "unrecognized or credential-shaped SDK logs ignored");
        for (int i = 0; i < 20; i++) SdkLogSilencer.record("MicroMsg.SDK.NoopingResult", "nooping uuidStatusCode = " + i);
        require(SdkLogSilencer.diagnosticSummary().split("\n").length == 9, "SDK diagnostic ring bounded to eight events");
        SdkLogSilencer.clearDiagnostics();
        require(SdkLogSilencer.diagnosticSummary().contains("暂无"), "new QR session can clear SDK events");
        require(QrAuthController.describe(OAuthErrCode.WechatAuth_Err_NetworkErr).contains("(-2)"), "diffdev minus two network meaning");
        require(QrAuthController.describe(OAuthErrCode.WechatAuth_Err_Cancel).contains("(-4)"), "diffdev cancellation distinct");

        qrFixtures = false;
        failConnection = false;
        connectionFailure = null;
        responseBody = "fixture-sensitive-body";
        httpStatus = 403;
        probeConnections = 0;
        String report = QrNetworkDiagnostics.probe();
        require(probeConnections == 2 && report.contains("open.weixin.qq.com") && report.contains("long.open.weixin.qq.com"),
                "diagnostic probes fixed official domains");
        require(report.contains("HTTP 403") && report.contains("不证明扫码授权成功"), "HTTP response not equated with authorization");
        require(lastConnection.getURL().getQuery() == null && lastConnection.getURL().getPath().equals("/"),
                "diagnostic probe contains no authentication query");
        require(lastConnection.getConnectTimeout() == 5000 && lastConnection.getReadTimeout() == 5000
                && !lastConnection.getInstanceFollowRedirects() && !lastConnection.getUseCaches(), "bounded direct probe configuration");
        require(lastConnection.disconnected && !lastConnection.inputRead && !report.contains(responseBody),
                "probe disconnects without reading response body");
        connectionFailure = new java.net.UnknownHostException("fixture-sensitive-network");
        report = QrNetworkDiagnostics.probe();
        require(report.contains("DNS") && !report.contains("fixture-sensitive"), "probe DNS failure sanitized");
        connectionFailure = new javax.net.ssl.SSLHandshakeException("fixture-sensitive-network");
        require(QrNetworkDiagnostics.probe().contains("TLS/证书"), "probe TLS failure categorized");
        connectionFailure = new java.net.SocketTimeoutException("fixture-sensitive-network");
        require(QrNetworkDiagnostics.probe().contains("请求超时"), "probe timeout categorized");
        require(QrNetworkDiagnostics.classify(new IOException("fixture-sensitive", new java.net.ConnectException()))
                .contains("ConnectException"), "wrapped connection cause categorized");
        require(QrNetworkDiagnostics.classify(new java.net.NoRouteToHostException("fixture-sensitive"))
                .contains("网络不可达"), "no route category");
        connectionFailure = null;
        httpStatus = 200;
    }

    private void checkQrCallbacks(Activity activity) {
        FakeOAuth sdk = new FakeOAuth();
        final String[] status = {""};
        final int[] authorized = {0};
        QrAuthController controller = new QrAuthController(activity, new QrAuthController.Listener() {
            public void onStatus(String message) { status[0] = message; }
            public void onImage(android.graphics.Bitmap image) {}
            public void onAuthorized(String code, String state) { authorized[0]++; }
        }, () -> sdk);
        require(controller.start("wx0000000000000000", "fixture-nonce", "123", "fixture-signature", "fixture-state"),
                "QR diagnostic session accepted");
        require(sdk.scope.equals("snsapi_userinfo") && controller.diagnosticSummary().contains("获取二维码"),
                "mobile scope and initial phase preserved");
        ByteArrayOutputStream image = new ByteArrayOutputStream();
        android.graphics.Bitmap bitmap = android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888);
        bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, image);
        sdk.callback.onAuthGotQrcode("fixture-sensitive-path", image.toByteArray());
        bitmap.recycle();
        require(controller.diagnosticSummary().contains("long.open.weixin.qq.com（等待扫描）"), "QR arrival switches to poll phase");
        sdk.callback.onQrcodeScanned();
        require(controller.diagnosticSummary().contains("已扫描，等待确认"), "scan callback records confirmation phase");
        sdk.callback.onAuthFinish(OAuthErrCode.WechatAuth_Err_NetworkErr, null);
        require(status[0].contains("(-2)") && status[0].contains("已扫描，等待确认") && authorized[0] == 0,
                "failure preserves last observed phase without granting authorization");
        require(!controller.diagnosticSummary().contains("fixture") && !controller.diagnosticSummary().contains("wx000"),
                "QR diagnostic contains no request or callback credentials");
        OAuthListener stale = sdk.callback;
        controller.stop();
        String stopped = controller.diagnosticSummary();
        stale.onAuthFinish(OAuthErrCode.WechatAuth_Err_OK, "fixture-code");
        stale.onQrcodeScanned();
        require(authorized[0] == 0 && controller.diagnosticSummary().equals(stopped), "stopped generation suppresses old callbacks");
        controller.start("wx0000000000000000", "fixture-nonce", "123", "fixture-signature", "fixture-state");
        require(controller.diagnosticSummary().contains("获取二维码") && !controller.diagnosticSummary().contains("已扫描"),
                "new session resets diagnostic phases");
        stale.onQrcodeScanned();
        require(!controller.diagnosticSummary().contains("已扫描"), "restarted generation ignores previous scan event");
        sdk.callback.onAuthFinish(OAuthErrCode.WechatAuth_Err_OK, "fixture-code");
        require(authorized[0] == 1 && !controller.diagnosticSummary().contains("fixture-code"), "success callback remains functional and secret-free");
        controller.stop();
        sdk.accepted = false;
        require(!controller.start("wx0000000000000000", "fixture-nonce", "123", "fixture-signature", "fixture-state")
                && controller.diagnosticSummary().contains("SDK 未接受请求"), "SDK rejected start reported separately");
        controller.stop();
    }

    private static void expire(WechatQrSigner signer, String name) throws Exception {
        java.lang.reflect.Field field = WechatQrSigner.class.getDeclaredField(name);
        field.setAccessible(true);
        field.setLong(signer, 0L);
    }

    private void checkShareSdk() throws Exception {
        ClassLoader loader = getTargetContext().getClassLoader();
        Class<?> callback = Class.forName("com.example.wechatloginprobe.wxapi.WXEntryActivity", false, loader);
        require(callback.getSuperclass().getName().equals("cn.sharesdk.wechat.utils.WechatHandlerActivity"),
                "ShareSDK callback superclass");
        for (String name : new String[]{"cn.sharesdk.wechat.friends.Wechat", "cn.sharesdk.framework.ShareSDK",
                "com.mob.MobSDK", "com.mob.tools.MobUIShell", "cn.fly.tools.FlyUIShell",
                "cn.fly.id.FlyIDActivity", "cn.fly.id.FlyIDService"}) {
            require(Class.forName(name, false, loader) != null, "SDK class: " + name);
        }
        java.lang.reflect.Method validate = Class.forName("com.example.wechatloginprobe.ShareLoginController",
                false, loader).getMethod("validate", String.class, String.class, char[].class, boolean.class);
        require(((String) validate.invoke(null, "", "", new char[0], false)).contains("Mob AppKey"), "empty Mob key guard");
        require(!((String) validate.invoke(null, "fixture-mob-key", "", fixtureSecret(), true)).isEmpty(), "empty AppID guard");
        require(!((String) validate.invoke(null, "fixture-mob-key", "wx0000000000000000", new char[0], true)).isEmpty(),
                "empty ShareSDK secret guard");
        require(((String) validate.invoke(null, "fixture-mob-key", "wx0000000000000000", fixtureSecret(), false))
                .contains("隐私"), "consent guard");
        require(((String) validate.invoke(null, "fixture-mob-key", "wx0000000000000000", fixtureSecret(), true)).isEmpty(),
                "valid-shaped ShareSDK configuration");
        try (InputStream input = getTargetContext().getAssets().open("ShareSDK.xml")) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[1024];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
            String xml = output.toString("UTF-8");
            require(xml.contains("AppId=\"\"") && xml.contains("AppSecret=\"\""), "blank packaged Wechat configuration");
        }
    }

    private void checkExchangeOnce() {
        android.content.Context context = getTargetContext();
        AuthSession.clear(context);
        AuthSession.saveAppId(context, "wx0000000000000000");
        AuthSession.authorized(context, "fixture-once", "fixture-state", "qr");
        AuthSession.Result first = AuthSession.result();
        require(!AuthSession.exchangeClaimed(first.code), "new code has not been submitted");
        require(AuthSession.claimExchange(first.code) && !AuthSession.claimExchange(first.code), "same code can only be claimed once");
        require(AuthSession.completeExchange(first, "fixture-first-result"), "first exchange result accepted");
        require(AuthSession.exchangeClaimed(first.code) && AuthSession.tokenDisplay().equals("fixture-first-result"), "completed code remains claimed");
        AuthSession.begin(context);
        AuthSession.authorized(context, "fixture-new-code", "fixture-new-state", "qr");
        require(AuthSession.claimExchange(AuthSession.result().code), "new authorization can exchange again");
        require(!AuthSession.completeExchange(first, "fixture-stale-result")
                && !AuthSession.tokenDisplay().contains("fixture-stale-result"), "old request cannot overwrite new authorization");
        AuthSession.clear(context);
    }

    private void checkUi() {
        AuthSession.clear(getTargetContext());
        AuthSession.saveAppId(getTargetContext(), "");
        AuthSession.saveBackend(getTargetContext(), "");
        Intent intent = new Intent(getTargetContext(), MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        Activity activity = startActivitySync(intent);
        waitForIdleSync();
        AtomicReference<Bundle> saved = new AtomicReference<>();
        runOnMainSync(() -> {
            View root = activity.getWindow().getDecorView();
            EditText secret = findSecret(root);
            require(secret != null, "AppSecret input exists");
            EditText mob = findMobKey(root);
            EditText appId = findAppId(root);
            require(mob != null && mob.length() == 0 && appId.length() == 0 && secret.length() == 0,
                    "three required inputs start blank");
            Button login = findButton(root, "方式一 · ShareSDK 微信登录");
            require(login != null, "ShareSDK main login action");
            require(findButton(root, "检测扫码网络（不带凭据）") != null && findButton(root, "复制扫码诊断") != null,
                    "phone diagnostic actions available");
            login.performClick();
            require(AuthSession.result().message.contains("Mob AppKey"), "blank login stays local");
            Button qrButton = findButton(root, "方式二 · 生成登录二维码");
            require(qrButton != null, "separate QR entry retained");
            String invalidatedState = AuthSession.begin(activity);
            qrButton.performClick();
            require(containsText(root, "请先填写正确的微信 AppID。"), "blank QR AppID stays local");
            require(!AuthSession.consumeState(activity, invalidatedState), "invalid new QR request cancels old state");
            appId.setText("wx0000000000000000");
            String staleState = AuthSession.begin(activity);
            try {
                java.lang.reflect.Method startQr = MainActivity.class.getDeclaredMethod("startQr",
                        String.class, String.class, String.class, String.class, String.class);
                startQr.setAccessible(true);
                startQr.invoke(activity, "wx1111111111111111", "fixture", "1700000000", "fixture", staleState);
            } catch (Exception error) {
                throw new AssertionError("stale AppID guard invocation");
            }
            require(containsText(root, "AppID 已更改，请重新生成二维码。")
                    && !AuthSession.consumeState(activity, staleState), "changed AppID rejected before SDK starts");
            qrButton.performClick();
            require(containsText(root, "请填写微信 AppSecret。"), "QR requires secret instead of manual signature dialog");
            require(!secret.isSaveEnabled() && !secret.isSaveFromParentEnabled(), "secret view state disabled");
            require((secret.getInputType() & InputType.TYPE_TEXT_VARIATION_PASSWORD) != 0, "password input");
            require((activity.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE) != 0,
                    "secure window");
            RadioButton direct = findRadio(root);
            require(direct != null && direct.isChecked(), "QR direct exchange selected by default");
            CheckBox consent = findConsent(root);
            require(consent != null && !consent.isChecked(), "SDK consent unchecked by default");
            Button exchange = findButton(root, "使用扫码授权码换取 token");
            require(exchange != null, "exchange action exists");
            exchange.performClick();
            require(AuthSession.tokenDisplay().contains("请先完成微信授权"), "empty authorization guard");
            AuthSession.saveAppId(activity, "wx0000000000000000");
            appId.setText("wx0000000000000000");
            AuthSession.authorized(activity, "fixture-code", "fixture-state", "qr");
            exchange.performClick();
            require(AuthSession.tokenDisplay().contains("AppSecret"), "empty secret UI guard");
            require(!AuthSession.exchangeClaimed(AuthSession.result().code), "validation failure does not consume authorization code");
            secret.setText(new String(fixtureSecret()));
            try {
                java.lang.reflect.Method diagnostic = MainActivity.class.getDeclaredMethod("qrDiagnosticReport");
                diagnostic.setAccessible(true);
                String report = (String) diagnostic.invoke(activity);
                require(!report.contains(new String(fixtureSecret())) && !report.contains("fixture-code")
                        && !report.contains("wx0000000000000000"), "copy report excludes live input and AuthSession credentials");
            } catch (ReflectiveOperationException error) { throw new AssertionError("diagnostic report invocation"); }
            checkQrCallbacks(activity);
            require(AuthSession.claimExchange(AuthSession.result().code), "UI fixture claims code once");
            AuthSession.completeExchange(AuthSession.result(), "fixture-retained-success");
            secret.getText().clear();
            exchange.performClick();
            require(AuthSession.tokenDisplay().equals("fixture-retained-success"), "manual retry with cleared secret preserves first result");
            appId.setText("wx1111111111111111");
            exchange.performClick();
            require(AuthSession.tokenDisplay().equals("fixture-retained-success"), "changed AppID cannot overwrite completed exchange");
            direct.setChecked(false);
            exchange.performClick();
            require(AuthSession.tokenDisplay().equals("fixture-retained-success"), "changed exchange mode cannot resubmit completed code");
            findButton(root, "保存服务地址").performClick();
            require(AuthSession.tokenDisplay().equals("fixture-retained-success"), "saving backend does not overwrite first result");
            callActivityOnResume(activity);
            require(AuthSession.tokenDisplay().equals("fixture-retained-success"), "resume cannot repeat completed exchange");
            try {
                java.lang.reflect.Method newIntent = MainActivity.class.getDeclaredMethod("onNewIntent", Intent.class);
                newIntent.setAccessible(true);
                newIntent.invoke(activity, new Intent(activity, MainActivity.class));
            } catch (ReflectiveOperationException error) { throw new AssertionError("new intent guard invocation"); }
            require(AuthSession.tokenDisplay().equals("fixture-retained-success"), "new intent cannot repeat completed exchange");
            require(containsText(root, "fixture-retained-success"), "first exchange result remains visible");
            appId.setText("wx0000000000000000");
            direct.setChecked(true);
            secret.setText(new String(fixtureSecret()));
            Bundle bundle = new Bundle();
            callActivityOnSaveInstanceState(activity, bundle);
            saved.set(bundle);
        });
        Parcel parcel = Parcel.obtain();
        try {
            parcel.writeBundle(saved.get());
            String bytes = new String(parcel.marshall(), StandardCharsets.UTF_16LE);
            require(!bytes.contains(new String(fixtureSecret())), "saved state contains no secret fixture");
        } finally { parcel.recycle(); }
        runOnMainSync(() -> {
            Button clear = findButton(activity.getWindow().getDecorView(), "清除 AppSecret");
            clear.performClick();
            require(findSecret(activity.getWindow().getDecorView()).length() == 0, "clear secret action");
            AuthSession.clear(activity);
            AuthSession.saveAppId(activity, "");
            activity.finish();
        });
    }

    private void require(boolean condition, String name) {
        if (!condition) throw new AssertionError(name);
        checks++;
    }

    private static char[] fixtureSecret() {
        return "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa".toCharArray();
    }

    private static boolean zeroed(char[] secret) {
        for (char value : secret) if (value != '\0') return false;
        return true;
    }

    private static EditText findSecret(View view) {
        if (view instanceof EditText && "AppSecret 输入框".equals(view.getContentDescription())) return (EditText) view;
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
            EditText match = findSecret(((ViewGroup) view).getChildAt(i));
            if (match != null) return match;
        }
        return null;
    }

    private static EditText findAppId(View view) {
        if (view instanceof EditText && "微信开放平台 AppID".contentEquals(((EditText) view).getHint())) return (EditText) view;
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
            EditText match = findAppId(((ViewGroup) view).getChildAt(i));
            if (match != null) return match;
        }
        return null;
    }

    private static RadioButton findRadio(View view) {
        if (view instanceof RadioButton && ((RadioButton) view).getText().toString().startsWith("扫码 code：直接")) return (RadioButton) view;
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
            RadioButton match = findRadio(((ViewGroup) view).getChildAt(i));
            if (match != null) return match;
        }
        return null;
    }

    private static EditText findMobKey(View view) {
        if (view instanceof EditText && "Mob AppKey 输入框".equals(view.getContentDescription())) return (EditText) view;
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
            EditText match = findMobKey(((ViewGroup) view).getChildAt(i));
            if (match != null) return match;
        }
        return null;
    }

    private static CheckBox findConsent(View view) {
        if (view instanceof CheckBox) return (CheckBox) view;
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
            CheckBox match = findConsent(((ViewGroup) view).getChildAt(i));
            if (match != null) return match;
        }
        return null;
    }

    private static boolean containsText(View view, String text) {
        if (view instanceof TextView && ((TextView) view).getText().toString().contains(text)) return true;
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
            if (containsText(((ViewGroup) view).getChildAt(i), text)) return true;
        }
        return false;
    }

    private static Button findButton(View view, String text) {
        if (view instanceof Button && text.contentEquals(((Button) view).getText())) return (Button) view;
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
            Button match = findButton(((ViewGroup) view).getChildAt(i), text);
            if (match != null) return match;
        }
        return null;
    }

    private static final class FakeOAuth implements IDiffDevOAuth {
        OAuthListener callback;
        String scope;
        boolean accepted = true;
        public boolean auth(String appId, String scope, String nonce, String timestamp, String signature, OAuthListener callback) {
            this.scope = scope;
            this.callback = callback;
            return accepted;
        }
        public boolean stopAuth() { return true; }
        public void addListener(OAuthListener listener) {}
        public void removeListener(OAuthListener listener) {}
        public void removeAllListeners() {}
        public void detach() {}
    }

    private static final class FakeConnection extends HttpsURLConnection {
        boolean disconnected;
        boolean inputRead;
        final String body;
        FakeConnection(URL url) {
            super(url);
            if (url.getHost().equals("open.weixin.qq.com") || url.getHost().equals("long.open.weixin.qq.com")) probeConnections++;
            String selected = responseBody;
            if (qrFixtures && url.getPath().equals("/cgi-bin/token")) {
                selected = qrTokenBody;
                tokenConnection = this;
                tokenRequests++;
            } else if (qrFixtures && url.getPath().equals("/cgi-bin/ticket/getticket")) {
                selected = qrTicketBody;
                ticketConnection = this;
                ticketRequests++;
            }
            body = selected;
        }
        public void connect() {}
        public void disconnect() { disconnected = true; }
        public boolean usingProxy() { return false; }
        public String getCipherSuite() { return "TEST"; }
        public Certificate[] getLocalCertificates() { return new Certificate[0]; }
        public Certificate[] getServerCertificates() { return new Certificate[0]; }
        public int getResponseCode() throws IOException {
            if (connectionFailure != null) throw connectionFailure;
            if (failConnection) throw new IOException("fixture-sensitive-network");
            return httpStatus;
        }
        public InputStream getInputStream() {
            inputRead = true;
            return new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8));
        }
    }
}
