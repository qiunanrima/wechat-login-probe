package com.example.wechatloginprobe;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import javax.net.ssl.HttpsURLConnection;

public final class WechatOAuth {
    private static final int MAX_RESPONSE_BYTES = 65536;
    private static final String TOKEN_URL = "https://api.weixin.qq.com/sns/oauth2/access_token";

    private WechatOAuth() {}

    public static String validate(String appId, char[] secret, String code) {
        if (appId == null || !appId.matches("wx[0-9a-fA-F]{16}")) {
            return "请填写你自己微信应用的正确 AppID。";
        }
        if (secret == null || secret.length == 0) return "请填写微信 AppSecret。";
        if (secret.length != 32) return "AppSecret 应为 32 位十六进制字符。";
        for (char value : secret) {
            if (Character.digit(value, 16) < 0 || value > 127) {
                return "AppSecret 应为 32 位十六进制字符。";
            }
        }
        return code == null || code.isEmpty() ? "请先完成微信授权并取得 code。" : "";
    }

    public static Reply exchange(String appId, char[] secret, String code) {
        HttpsURLConnection connection = null;
        try {
            String error = validate(appId, secret, code);
            if (!error.isEmpty()) return Reply.error(error);
            String query = "?appid=" + encode(appId) + "&secret=" + encode(new String(secret))
                    + "&code=" + encode(code) + "&grant_type=authorization_code";
            connection = (HttpsURLConnection) new URL(TOKEN_URL + query).openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(15000);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("Cache-Control", "no-store");
            int status = connection.getResponseCode();
            if (status != 200) return Reply.error("微信换证接口 HTTP " + status);
            try (InputStream input = connection.getInputStream()) {
                return decode(readBounded(input));
            }
        } catch (IOException | IllegalArgumentException | SecurityException error) {
            return Reply.error("微信换证请求失败：" + error.getClass().getSimpleName());
        } finally {
            if (connection != null) connection.disconnect();
            if (secret != null) Arrays.fill(secret, '\0');
        }
    }

    static Reply decode(String body) {
        try {
            JSONObject json = new JSONObject(body);
            long errorCode = json.optLong("errcode", 0);
            if (errorCode != 0) {
                String prefix = "微信拒绝换证，errcode=" + errorCode;
                if (errorCode == 40163) return Reply.error(prefix
                        + "：授权码已被使用，不能再次换证。请查看首次换证结果；若没有 token，请重新扫码授权。");
                if (errorCode == 42003) return Reply.error(prefix + "：授权码已过期，请重新扫码授权。");
                if (errorCode == 40029) return Reply.error(prefix + "：授权码无效，请重新授权并核对 AppID。");
                return Reply.error(prefix + "。请核对应用配置或重新授权。");
            }
            if (!hasText(json, "access_token") || !hasText(json, "openid")
                    || json.optLong("expires_in", 0) <= 0) {
                return Reply.error("微信响应缺少有效的 access_token、openid 或 expires_in。");
            }
            return new Reply(json, "");
        } catch (JSONException error) {
            return Reply.error("微信换证响应不是有效的 JSON 对象。");
        }
    }

    private static boolean hasText(JSONObject json, String name) {
        Object value = json.opt(name);
        return value instanceof String && !((String) value).trim().isEmpty();
    }

    private static String encode(String value) throws IOException {
        return URLEncoder.encode(value, StandardCharsets.UTF_8.name());
    }

    private static String readBounded(InputStream input) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int length;
        while ((length = input.read(buffer)) != -1) {
            if (output.size() + length > MAX_RESPONSE_BYTES) throw new IOException("Response too large");
            output.write(buffer, 0, length);
        }
        return output.toString(StandardCharsets.UTF_8.name());
    }

    public static final class Reply {
        public final JSONObject json;
        public final String error;

        private Reply(JSONObject json, String error) {
            this.json = json;
            this.error = error;
        }

        private static Reply error(String error) { return new Reply(null, error); }
        public boolean ok() { return json != null; }

        public String display() {
            if (!ok()) return error;
            return "微信官方换证成功\n\nopenid：\n" + json.optString("openid")
                    + "\n\naccess_token：\n" + json.optString("access_token")
                    + "\n\nrefresh_token：\n" + json.optString("refresh_token", "未返回")
                    + "\n\nexpires_in（秒）：" + json.optLong("expires_in")
                    + "\nscope：" + json.optString("scope", "未返回")
                    + "\nunionid：" + json.optString("unionid", "未返回")
                    + "\n\n以上为微信授权凭据；业务凭据需通过后端换证返回。";
        }
    }
}
