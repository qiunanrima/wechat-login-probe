package com.example.wechatloginprobe;

import android.app.Activity;
import android.content.Intent;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Build;
import android.text.InputType;
import android.text.Editable;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    private static final int INK = Color.rgb(25, 43, 37);
    private EditText appIdInput;
    private EditText mobKeyInput;
    private EditText appSecretInput;
    private CheckBox sdkConsent;
    private RadioButton directMode;
    private EditText backendInput;
    private TextView environmentView;
    private TextView resultView;
    private TextView tokenView;
    private TextView qrStatusView;
    private ImageView qrImageView;
    private TextView qrDiagnosticView;
    private String lastNetworkCheck = "尚未运行无凭据连通性自检";
    private boolean networkCheckRunning;
    private ShareLoginController shareLogin;
    private QrAuthController qr;
    private final WechatQrSigner qrSigner = new WechatQrSigner();
    private final ExecutorService network = Executors.newSingleThreadExecutor();
    private int flowVersion;
    private boolean exchangeRunning;
    private boolean shareRunning;

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        SdkLogSilencer.install();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        buildScreen();
        initQr();
        refreshEnvironment();
        refreshQrDiagnostics();
    }

    private void buildScreen() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setFitsSystemWindows(true);
        LinearLayout content = column();
        content.setPadding(dp(24), dp(24), dp(24), dp(32));
        scroll.addView(content);
        content.addView(text("ShareSDK 微信登录", 28, true));
        content.addView(text("ShareSDK 3.10.37 · Java · v1.2.5", 14, false));
        LinearLayout login = card(content);
        login.addView(text("应用配置", 18, true));
        appIdInput = new EditText(this);
        appIdInput.setSingleLine(true);
        appIdInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        appIdInput.setHint("微信开放平台 AppID");
        appIdInput.setText(AuthSession.appId(this));
        login.addView(appIdInput, matchWidth());
        addExchangeConfig(login);
        login.addView(button("方式一 · ShareSDK 微信登录", view -> requestLogin()));
        login.addView(text("ShareSDK 自动完成授权、换证和获取资料，无需填写后端地址。", 14, false));
        LinearLayout backend = card(content);
        backend.addView(text("后端服务（可选）", 18, true));
        backendInput = new EditText(this);
        backendInput.setSingleLine(true);
        backendInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        backendInput.setHint("https://你的服务域名");
        backendInput.setText(AuthSession.backend(this));
        backend.addView(backendInput, matchWidth());
        backend.addView(text("仅供下方独立扫码入口获取签名、换取授权码凭据；ShareSDK 主登录不使用此地址。", 14, false));
        backend.addView(button("保存服务地址", view -> {
            saveBackend();
            Toast.makeText(this, "后端地址已保存。", Toast.LENGTH_SHORT).show();
        }));
        LinearLayout scan = card(content);
        scan.addView(text("独立扫码授权", 18, true));
        addQrExchangeModes(scan);
        scan.addView(button("方式二 · 生成登录二维码", view -> requestQr()));
        qrImageView = new ImageView(this);
        qrImageView.setAdjustViewBounds(true);
        qrImageView.setMaxHeight(dp(320));
        qrImageView.setContentDescription("微信授权二维码");
        qrImageView.setVisibility(View.GONE);
        scan.addView(qrImageView, matchWidth());
        qrStatusView = text("二维码尚未生成", 14, false);
        qrStatusView.setSaveEnabled(false);
        scan.addView(qrStatusView);
        scan.addView(button("停止扫码授权", view -> {
            stopQr();
            AuthSession.cancelPending(this);
            qrStatusView.setText("扫码授权已停止");
            refreshQrDiagnostics();
        }));
        scan.addView(button("检测扫码网络（不带凭据）", view -> checkQrNetwork()));
        scan.addView(button("复制扫码诊断", view -> {
            refreshQrDiagnostics();
            ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (clipboard != null) clipboard.setPrimaryClip(ClipData.newPlainText("扫码诊断", qrDiagnosticReport()));
        }));
        qrDiagnosticView = text("", 13, false);
        qrDiagnosticView.setSaveEnabled(false);
        qrDiagnosticView.setTextIsSelectable(true);
        scan.addView(qrDiagnosticView);
        LinearLayout environment = card(content);
        environment.addView(text("当前环境", 18, true));
        environmentView = text("", 14, false);
        environment.addView(environmentView);
        environment.addView(button("刷新环境信息", view -> refreshEnvironment()));
        LinearLayout result = card(content);
        result.addView(text("授权结果", 18, true));
        resultView = text("", 14, false);
        resultView.setSaveEnabled(false);
        resultView.setTextIsSelectable(true);
        result.addView(resultView);
        tokenView = text("", 14, false);
        tokenView.setSaveEnabled(false);
        tokenView.setTextIsSelectable(true);
        result.addView(tokenView);
        result.addView(button("使用扫码授权码换取 token", view -> exchangeIfReady(true)));
        result.addView(button("清除结果", view -> {
            stopQr();
            network.execute(qrSigner::clear);
            if (shareLogin != null) shareLogin.stop();
            shareRunning = false;
            AuthSession.clear(this);
            showResult();
        }));
        content.addView(text("ShareSDK 主登录需核对开放平台登记的包名/证书。独立扫码的 -2 属于网络/空响应类错误，不能直接解释为包名不匹配。", 13, false));
        setContentView(scroll);
        showResult();
    }

    private void requestLogin() {
        if (shareRunning) return;
        stopQr();
        String appId = inputAppId();
        String mobKey = mobKeyInput.getText().toString().trim();
        char[] secret = copySecret();
        String error = ShareLoginController.validate(mobKey, appId, secret, sdkConsent.isChecked());
        if (!error.isEmpty()) {
            Arrays.fill(secret, '\0');
            AuthSession.report(error, "");
            showResult();
            return;
        }
        if (!refreshEnvironment()) {
            Arrays.fill(secret, '\0');
            AuthSession.report("请先安装微信客户端。", "");
            showResult();
            return;
        }
        AuthSession.saveAppId(this, appId);
        AuthSession.clear(this);
        AuthSession.report("ShareSDK 正在启动微信授权、换证与资料获取…", "");
        showResult();
        if (shareLogin != null) shareLogin.stop();
        shareLogin = new ShareLoginController(this, (message, tokens) -> {
            shareRunning = false;
            AuthSession.report(message, "");
            AuthSession.setTokenDisplay(tokens);
            showResult();
        });
        shareRunning = true;
        ShareLoginController current = shareLogin;
        network.execute(() -> current.login(mobKey, appId, secret));
    }

    private boolean refreshEnvironment() {
        boolean installed;
        try {
            getPackageManager().getPackageInfo("com.tencent.mm", 0);
            installed = true;
        } catch (PackageManager.NameNotFoundException error) {
            installed = false;
        }
        environmentView.setText("包名：" + getPackageName()
                + "\n签名 MD5：" + PackageIdentity.signingMd5(this)
                + "\n微信已安装：" + installed
                + "\n主登录：ShareSDK Wechat.showUser(null)"
                + "\n回调：WechatHandlerActivity");
        return installed;
    }

    private String inputAppId() {
        return appIdInput.getText().toString().trim();
    }

    private void addExchangeConfig(LinearLayout parent) {
        parent.addView(text("Mob AppKey", 15, true));
        mobKeyInput = new EditText(this);
        mobKeyInput.setSingleLine(true);
        mobKeyInput.setHint("填写你自己的 Mob AppKey");
        mobKeyInput.setContentDescription("Mob AppKey 输入框");
        mobKeyInput.setSaveEnabled(false);
        parent.addView(mobKeyInput, matchWidth());
        parent.addView(text("AppSecret（自有微信应用）", 15, true));
        appSecretInput = new EditText(this);
        appSecretInput.setSingleLine(true);
        appSecretInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        appSecretInput.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI
                | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        appSecretInput.setHint("填写微信应用 AppSecret");
        appSecretInput.setContentDescription("AppSecret 输入框");
        appSecretInput.setSaveEnabled(false);
        appSecretInput.setSaveFromParentEnabled(false);
        appSecretInput.setFreezesText(false);
        if (Build.VERSION.SDK_INT >= 26) {
            appSecretInput.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        }
        if (Build.VERSION.SDK_INT >= 29) {
            appSecretInput.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_NO);
        }
        parent.addView(appSecretInput, matchWidth());
        parent.addView(button("清除 AppSecret", view -> {
            appSecretInput.getText().clear();
            stopQr();
            AuthSession.cancelPending(this);
            network.execute(qrSigner::clear);
        }));
        sdkConsent = new CheckBox(this);
        sdkConsent.setText("我已阅读 MobSDK 隐私政策，同意启动 ShareSDK 登录");
        sdkConsent.setChecked(false);
        parent.addView(sdkConsent);
        parent.addView(button("查看 MobSDK 隐私政策", view -> startActivity(new Intent(Intent.ACTION_VIEW,
                Uri.parse("https://www.mob.com/about/policy")))));
        parent.addView(text("配置默认留空；AppSecret 不由本 App 保存。ShareSDK 可能临时缓存授权数据，回调结束后主动清除平台账户缓存。", 13, false));
    }

    private void addQrExchangeModes(LinearLayout parent) {
        RadioGroup modes = new RadioGroup(this);
        directMode = new RadioButton(this);
        directMode.setId(View.generateViewId());
        directMode.setText("扫码 code：直接向微信换证");
        RadioButton backendMode = new RadioButton(this);
        backendMode.setId(View.generateViewId());
        backendMode.setText("扫码 code：使用配置的后端换证");
        modes.addView(directMode);
        modes.addView(backendMode);
        modes.check(directMode.getId());
        parent.addView(modes);
        parent.addView(text("未填后端地址时，使用上方自有微信 AppID、AppSecret 自动获取票据，生成随机串、时间戳和签名；无需 Mob AppKey。填写后端地址则继续使用后端签名。", 13, false));
    }

    private char[] copySecret() {
        Editable input = appSecretInput.getText();
        char[] secret = new char[input.length()];
        input.getChars(0, input.length(), secret, 0);
        return secret;
    }

    private void showResult() {
        AuthSession.Result result = AuthSession.result();
        String code = result.code.isEmpty() ? "" : "\n\n授权码 code：\n" + result.code
                + "\n\n配置齐全时会自动换证；同一授权码仅提交一次。"
                + "\n授权码和 token 仅保留在进程内存。";
        resultView.setText(result.message + code);
        tokenView.setText(AuthSession.tokenDisplay());
    }

    private void initQr() {
        qr = new QrAuthController(this, new QrAuthController.Listener() {
            public void onStatus(String message) {
                qrStatusView.setText(message);
                refreshQrDiagnostics();
            }
            public void onImage(android.graphics.Bitmap bitmap) {
                qrImageView.setImageBitmap(bitmap);
                qrImageView.setVisibility(View.VISIBLE);
            }
            public void onAuthorized(String code, String state) {
                refreshQrDiagnostics();
                if (!AuthSession.consumeState(MainActivity.this, state)) {
                    qrStatusView.setText("扫码会话已过期或已经使用，未接受授权码。");
                    return;
                }
                qrStatusView.setText("扫码授权成功");
                AuthSession.authorized(MainActivity.this, code, state, "qr");
                showResult();
                exchangeIfReady(false);
            }
        });
    }

    private String qrDiagnosticReport() {
        return "WechatLoginProbe v1.2.5 / OpenSDK 6.8.34\n"
                + (qr == null ? "扫码尚未初始化" : qr.diagnosticSummary())
                + "\n\n" + SdkLogSilencer.diagnosticSummary()
                + "\n\n" + QrNetworkDiagnostics.environment(this) + "\n\n" + lastNetworkCheck
                + "\n诊断不含 AppID、密钥、nonce、签名、uuid、state、授权码或 token。"
                + "\n最近 SDK 事件可能包含已停止请求的延迟事件；自检与授权请求相互独立。";
    }

    private void refreshQrDiagnostics() {
        if (qrDiagnosticView != null) qrDiagnosticView.setText(qrDiagnosticReport());
    }

    private void checkQrNetwork() {
        if (networkCheckRunning) return;
        networkCheckRunning = true;
        lastNetworkCheck = "正在检测两个微信 HTTPS 域名（不带凭据）…";
        refreshQrDiagnostics();
        network.execute(() -> {
            String result = QrNetworkDiagnostics.probe();
            runOnUiThread(() -> {
                networkCheckRunning = false;
                if (isDestroyed()) return;
                lastNetworkCheck = result;
                refreshQrDiagnostics();
            });
        });
    }

    private String saveBackend() {
        String base = backendInput.getText().toString().trim();
        AuthSession.saveBackend(this, base);
        return base;
    }

    private void requestQr() {
        if (shareRunning) {
            qrStatusView.setText("请先完成或取消正在进行的 ShareSDK 登录。");
            return;
        }
        stopQr();
        String appId = inputAppId();
        if (!appId.matches("wx[0-9a-fA-F]{16}")) {
            qrStatusView.setText("请先填写正确的微信 AppID。");
            return;
        }
        AuthSession.saveAppId(this, appId);
        String base = saveBackend();
        if (base.isEmpty()) {
            char[] secret = copySecret();
            String error = WechatOAuth.validate(appId, secret, "qr-configuration");
            if (!error.isEmpty()) {
                Arrays.fill(secret, '\0');
                qrStatusView.setText(error);
                return;
            }
            String state = AuthSession.begin(this);
            int current = flowVersion;
            qrStatusView.setText("正在自动获取微信票据并生成扫码签名…");
            network.execute(() -> {
                WechatQrSigner.Reply reply = qrSigner.create(appId, secret);
                runOnUiThread(() -> {
                    if (isDestroyed() || current != flowVersion) return;
                    if (!inputAppId().equals(appId)) {
                        AuthSession.cancelPending(this);
                        qrStatusView.setText("AppID 已更改，请重新生成二维码。");
                    } else if (!reply.ok()) {
                        AuthSession.cancelPending(this);
                        qrStatusView.setText(reply.error);
                    } else {
                        startQr(appId, reply.nonce, reply.timestamp, reply.signature, state);
                    }
                });
            });
            return;
        }
        String state = AuthSession.begin(this);
        int current = flowVersion;
        qrStatusView.setText("正在向服务端获取扫码签名…");
        network.execute(() -> {
            WechatBackend.Reply reply = WechatBackend.qr(base, appId, state);
            runOnUiThread(() -> {
                if (isDestroyed() || current != flowVersion) return;
                if (!reply.ok()) {
                    AuthSession.cancelPending(this);
                    qrStatusView.setText(reply.error);
                    return;
                }
                JSONObject json = reply.json;
                startQr(appId, json.optString("nonce_str"), json.optString("timestamp"),
                        json.optString("signature"), state);
            });
        });
    }

    private void startQr(String appId, String nonce, String timestamp, String signature, String state) {
        if (!inputAppId().equals(appId)) {
            AuthSession.cancelPending(this);
            qrStatusView.setText("AppID 已更改，请重新生成二维码。");
            return;
        }
        if (nonce.isEmpty() || !timestamp.matches("[0-9]{1,12}") || signature.isEmpty()) {
            AuthSession.cancelPending(this);
            qrStatusView.setText("扫码签名参数不完整；需要 nonce_str、timestamp、signature。");
            return;
        }
        qrStatusView.setText("正在获取微信授权二维码…");
        if (!qr.start(appId, nonce, timestamp, signature, state)) {
            AuthSession.cancelPending(this);
            qrStatusView.setText("SDK 未接受扫码授权请求，请核对参数。");
        }
        refreshQrDiagnostics();
        showResult();
    }

    private void stopQr() {
        flowVersion++;
        AuthSession.cancelPending(this);
        if (qr != null) qr.stop();
        if (qrImageView != null) {
            qrImageView.setImageDrawable(null);
            qrImageView.setVisibility(View.GONE);
        }
    }

    private void exchangeIfReady(boolean explicit) {
        if (exchangeRunning) {
            if (explicit) Toast.makeText(this, "正在换证，请等待当前结果。", Toast.LENGTH_SHORT).show();
            return;
        }
        AuthSession.Result auth = AuthSession.result();
        if (AuthSession.exchangeClaimed(auth.code)) {
            if (explicit) Toast.makeText(this, "本次授权码已提交换证，已保留首次结果；需要重试时请重新扫码授权。", Toast.LENGTH_LONG).show();
            return;
        }
        String base = saveBackend();
        if (auth.code.isEmpty()) {
            if (explicit) exchangeMessage("请先完成微信授权并取得 code。");
            return;
        }
        if (!inputAppId().equals(auth.appId)) {
            if (explicit) exchangeMessage("AppID 与本次授权不一致，请重新授权。");
            return;
        }
        boolean direct = directMode.isChecked();
        char[] secret = direct ? copySecret() : new char[0];
        String error = direct ? WechatOAuth.validate(auth.appId, secret, auth.code)
                : base.isEmpty() ? "请填写 HTTPS 后端地址，或选择 APK 内直接换证。" : "";
        if (!error.isEmpty()) {
            Arrays.fill(secret, '\0');
            if (explicit) exchangeMessage(error);
            return;
        }
        if (!AuthSession.claimExchange(auth.code)) {
            Arrays.fill(secret, '\0');
            return;
        }
        exchangeRunning = true;
        exchangeMessage(direct ? "正在直接向微信官方换取 token…" : "正在向配置的后端换取 token…");
        network.execute(() -> {
            String display;
            try {
                if (direct) display = WechatOAuth.exchange(auth.appId, secret, auth.code).display();
                else {
                    WechatBackend.Reply reply = WechatBackend.exchange(base, auth);
                    display = reply.ok() ? WechatBackend.describeTokens(reply.json) : reply.error;
                }
            } finally {
                Arrays.fill(secret, '\0');
            }
            boolean accepted = AuthSession.completeExchange(auth, display);
            runOnUiThread(() -> {
                exchangeRunning = false;
                if (!isDestroyed() && accepted) showResult();
            });
        });
    }

    private void exchangeMessage(String message) {
        AuthSession.setTokenDisplay(message);
        showResult();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (resultView != null) {
            showResult();
            exchangeIfReady(false);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        showResult();
        exchangeIfReady(false);
    }

    @Override
    protected void onDestroy() {
        stopQr();
        if (shareLogin != null) shareLogin.stop();
        appSecretInput.getText().clear();
        network.execute(qrSigner::clear);
        network.shutdown();
        super.onDestroy();
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout card(LinearLayout parent) {
        LinearLayout layout = column();
        layout.setPadding(dp(18), dp(18), dp(18), dp(18));
        GradientDrawable background = new GradientDrawable();
        background.setColor(Color.WHITE);
        background.setCornerRadius(dp(16));
        layout.setBackground(background);
        LinearLayout.LayoutParams params = matchWidth();
        params.topMargin = dp(18);
        params.bottomMargin = dp(4);
        parent.addView(layout, params);
        return layout;
    }

    private TextView text(String value, int size, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(INK);
        view.setPadding(0, dp(4), 0, dp(8));
        view.setLineSpacing(dp(3), 1f);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private Button button(String title, View.OnClickListener listener) {
        Button button = new Button(this);
        button.setText(title);
        button.setAllCaps(false);
        button.setOnClickListener(listener);
        button.setLayoutParams(matchWidth());
        return button;
    }

    private LinearLayout.LayoutParams matchWidth() {
        return new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
