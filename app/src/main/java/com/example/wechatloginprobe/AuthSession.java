package com.example.wechatloginprobe;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;

import java.util.UUID;

public final class AuthSession {
    private static final String PREFS = "wechat_probe_sharesdk";
    private static final long REQUEST_TTL_MS = 10 * 60 * 1000L;
    private static volatile Result latestResult = new Result("尚未发起授权", "", "", "", "");
    private static volatile String tokenDisplay = "尚未换取 token";
    private static String claimedCode = "";

    private AuthSession() {}

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static String appId(Context context) {
        return prefs(context).getString("app_id", BuildConfig.WECHAT_APP_ID);
    }

    public static void saveAppId(Context context, String appId) {
        prefs(context).edit().putString("app_id", appId).apply();
    }

    public static String backend(Context context) {
        return prefs(context).getString("backend", "");
    }

    public static void saveBackend(Context context, String backend) {
        prefs(context).edit().putString("backend", backend).apply();
    }

    public static String begin(Context context) {
        String state = "probe_" + UUID.randomUUID().toString().replace("-", "");
        prefs(context).edit()
                .putString("pending_state", state)
                .putLong("pending_at", SystemClock.elapsedRealtime())
                .apply();
        resetTokens();
        report("已发起授权，等待微信回调", "");
        return state;
    }

    public static boolean consumeState(Context context, String returnedState) {
        SharedPreferences storage = prefs(context);
        String expected = storage.getString("pending_state", "");
        long started = storage.getLong("pending_at", -1L);
        long age = SystemClock.elapsedRealtime() - started;
        if (expected.isEmpty() || !expected.equals(returnedState)
                || started < 0 || age < 0 || age > REQUEST_TTL_MS) {
            return false;
        }
        cancelPending(context);
        return true;
    }

    public static void cancelPending(Context context) {
        prefs(context).edit().remove("pending_state").remove("pending_at").apply();
    }

    public static void clear(Context context) {
        cancelPending(context);
        resetTokens();
        report("结果已清除", "");
    }

    public static void report(String message, String code) {
        latestResult = new Result(message, code == null ? "" : code, "", "", "");
    }

    public static void authorized(Context context, String code, String state, String channel) {
        latestResult = new Result("微信授权完成，state 校验通过。", code, state,
                channel, appId(context));
    }

    public static synchronized boolean claimExchange(String code) {
        if (code.isEmpty() || code.equals(claimedCode)) return false;
        claimedCode = code;
        return true;
    }

    public static synchronized boolean exchangeClaimed(String code) {
        return code != null && !code.isEmpty() && code.equals(claimedCode);
    }

    private static synchronized void resetTokens() {
        tokenDisplay = "尚未换取 token";
        claimedCode = "";
    }

    public static void setTokenDisplay(String value) {
        tokenDisplay = value;
    }

    public static String tokenDisplay() {
        return tokenDisplay;
    }

    public static synchronized boolean completeExchange(Result expected, String display) {
        if (latestResult != expected) return false;
        tokenDisplay = display;
        return true;
    }

    public static Result result() {
        return latestResult;
    }

    public static final class Result {
        public final String message;
        public final String code;
        public final String state;
        public final String channel;
        public final String appId;

        private Result(String message, String code, String state, String channel, String appId) {
            this.message = message;
            this.code = code;
            this.state = state;
            this.channel = channel;
            this.appId = appId;
        }
    }
}
