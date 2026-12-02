package com.example.wechatloginprobe;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;

import javax.net.ssl.HttpsURLConnection;

public final class WechatBackend {
    private static final int MAX_RESPONSE_BYTES = 65536;

    private WechatBackend() {}

    public static Reply qr(String base, String appId, String state) {
        JSONObject body = new JSONObject();
        try {
            body.put("app_id", appId).put("scope", "snsapi_userinfo").put("state", state);
        } catch (JSONException error) {
            return Reply.error("二维码请求格式错误");
        }
        return post(base, "/wechat/qr", body);
    }

    public static Reply exchange(String base, AuthSession.Result auth) {
        JSONObject body = new JSONObject();
        try {
            body.put("app_id", auth.appId).put("code", auth.code)
                    .put("state", auth.state).put("channel", auth.channel);
        } catch (JSONException error) {
            return Reply.error("换证请求格式错误");
        }
        return post(base, "/wechat/exchange", body);
    }

    private static Reply post(String base, String path, JSONObject body) {
        HttpsURLConnection connection = null;
        try {
            URI uri = URI.create(base.replaceAll("/+$", "") + path);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
                    || uri.getUserInfo() != null || uri.getRawQuery() != null
                    || uri.getRawFragment() != null) {
                return Reply.error("换证服务地址必须是没有查询参数的 HTTPS 地址");
            }
            connection = (HttpsURLConnection) uri.toURL().openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(15000);
            connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            connection.setRequestProperty("Accept", "application/json");
            connection.setDoOutput(true);
            byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
            connection.setFixedLengthStreamingMode(bytes.length);
            try (OutputStream output = connection.getOutputStream()) {
                output.write(bytes);
            }
            int status = connection.getResponseCode();
            if (status < 200 || status >= 300) return Reply.error("服务端 HTTP " + status);
            try (InputStream input = connection.getInputStream()) {
                JSONObject json = new JSONObject(readBounded(input));
                if (json.optInt("errcode", 0) != 0 || !json.optBoolean("ok", true)) {
                    return Reply.error("服务端拒绝请求，errcode=" + json.optInt("errcode", -1));
                }
                return Reply.success(json);
            }
        } catch (IOException | JSONException | IllegalArgumentException error) {
            return Reply.error("请求失败：" + error.getClass().getSimpleName());
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static String readBounded(InputStream input) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int length;
        while ((length = input.read(buffer)) != -1) {
            if (output.size() + length > MAX_RESPONSE_BYTES) {
                throw new IOException("Response too large");
            }
            output.write(buffer, 0, length);
        }
        return output.toString(StandardCharsets.UTF_8.name());
    }

    public static String describeTokens(JSONObject response) {
        JSONObject wechat = response.optJSONObject("wechat");
        if (wechat == null && response.has("openid")) wechat = response;
        String wx = wechat == null ? "微信凭据：服务端未返回"
                : "微信 openid：\n" + value(wechat, "openid")
                + "\n\n微信 access_token：\n" + value(wechat, "access_token")
                + "\n\n微信 refresh_token：\n" + value(wechat, "refresh_token")
                + "\nexpires_in：" + value(wechat, "expires_in");
        JSONObject business = businessCredentials(response, wechat);
        String app = business == null ? "业务凭据：服务端未返回"
                : "业务 uid：" + credentialValue(business, "uid", "user_id")
                + "\n\n业务 access_token（后续请求字段 token）：\n" + credentialValue(business, "access_token", "token")
                + "\n\n业务 refresh_token：\n" + value(business, "refresh_token");
        return wx + "\n\n" + app;
    }

    private static JSONObject businessCredentials(JSONObject response, JSONObject wechat) {
        JSONObject explicit = response.optJSONObject("business");
        if (hasBusinessCredentials(explicit)) return explicit;
        if (response != wechat && hasBusinessCredentials(response)) return response;
        JSONObject match = null;
        Iterator<String> names = response.keys();
        while (names.hasNext()) {
            JSONObject candidate = response.optJSONObject(names.next());
            if (candidate == wechat || !hasBusinessCredentials(candidate)) continue;
            if (match != null) return null;
            match = candidate;
        }
        return match;
    }

    private static boolean hasBusinessCredentials(JSONObject json) {
        return json != null && (hasValue(json, "uid") || hasValue(json, "user_id"))
                && (hasValue(json, "access_token") || hasValue(json, "token"));
    }

    private static boolean hasValue(JSONObject json, String name) {
        return !json.isNull(name) && !json.optString(name, "").isEmpty();
    }

    private static String credentialValue(JSONObject json, String primary, String fallback) {
        return value(json, hasValue(json, primary) ? primary : fallback);
    }

    private static String value(JSONObject json, String name) {
        return json.isNull(name) ? "未返回" : json.optString(name, "未返回");
    }

    public static final class Reply {
        public final JSONObject json;
        public final String error;

        private Reply(JSONObject json, String error) {
            this.json = json;
            this.error = error;
        }

        public boolean ok() { return json != null; }
        private static Reply success(JSONObject json) { return new Reply(json, ""); }
        private static Reply error(String error) { return new Reply(null, error); }
    }
}
