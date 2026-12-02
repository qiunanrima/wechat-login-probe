package com.example.wechatloginprobe;

import android.os.SystemClock;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Arrays;

import javax.net.ssl.HttpsURLConnection;

public final class WechatQrSigner {
    private final SecureRandom random = new SecureRandom();
    private String configuration = "";
    private String accessToken = "";
    private String ticket = "";
    private long tokenUntil;
    private long ticketUntil;

    public synchronized Reply create(String appId, char[] secret) {
        try {
            String error = WechatOAuth.validate(appId, secret, "qr-configuration");
            if (!error.isEmpty()) return Reply.error(error);
            String key = digest("SHA-256", appId + ":" + new String(secret));
            if (!key.equals(configuration)) {
                clear();
                configuration = key;
            }
            if (ticket.isEmpty() || ticketUntil <= SystemClock.elapsedRealtime()) {
                if (accessToken.isEmpty() || tokenUntil <= SystemClock.elapsedRealtime()) {
                    Response tokenReply = request("/cgi-bin/token", "grant_type=client_credential&appid="
                            + encode(appId) + "&secret=" + encode(new String(secret)), "应用凭据接口");
                    if (!tokenReply.ok()) return Reply.error(tokenReply.error);
                    if (!valid(tokenReply.json, "access_token")) return Reply.error("微信应用凭据响应缺少有效字段。");
                    accessToken = tokenReply.json.optString("access_token");
                    tokenUntil = deadline(tokenReply.json.optLong("expires_in"));
                }
                Response ticketReply = request("/cgi-bin/ticket/getticket", "access_token="
                        + encode(accessToken) + "&type=2", "扫码票据接口");
                if (!ticketReply.ok()) {
                    if (ticketReply.code == 40001 || ticketReply.code == 40014 || ticketReply.code == 42001) clear();
                    return Reply.error(ticketReply.error);
                }
                if (!valid(ticketReply.json, "ticket")) return Reply.error("微信扫码票据响应缺少有效字段。");
                ticket = ticketReply.json.optString("ticket");
                ticketUntil = deadline(ticketReply.json.optLong("expires_in"));
            }
            byte[] bytes = new byte[16];
            random.nextBytes(bytes);
            String nonce = hex(bytes);
            String timestamp = Long.toString(System.currentTimeMillis() / 1000L);
            return new Reply(nonce, timestamp, signature(appId, nonce, ticket, timestamp), "");
        } catch (IOException | IllegalArgumentException | SecurityException error) {
            return Reply.error("扫码签名生成失败：" + error.getClass().getSimpleName());
        } finally {
            if (secret != null) Arrays.fill(secret, '\0');
        }
    }

    public synchronized void clear() {
        configuration = "";
        accessToken = "";
        ticket = "";
        tokenUntil = 0;
        ticketUntil = 0;
    }

    static String signature(String appId, String nonce, String ticket, String timestamp) {
        return digest("SHA-1", "appid=" + appId + "&noncestr=" + nonce
                + "&sdk_ticket=" + ticket + "&timestamp=" + timestamp);
    }

    private static long deadline(long seconds) {
        long ttl = Math.min(seconds, 7200L) * 1000L;
        return SystemClock.elapsedRealtime() + ttl - Math.min(120000L, ttl / 10L);
    }

    private static boolean valid(JSONObject json, String field) {
        Object value = json.opt(field);
        return value instanceof String && !((String) value).trim().isEmpty()
                && json.optLong("expires_in", 0) > 0;
    }

    private static Response request(String path, String query, String label) {
        HttpsURLConnection connection = null;
        try {
            connection = (HttpsURLConnection) new URL("https://api.weixin.qq.com" + path + "?" + query).openConnection();
            connection.setRequestMethod("GET");
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(15000);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("Cache-Control", "no-store");
            int status = connection.getResponseCode();
            if (status != 200) return new Response(null, label + " HTTP " + status, 0);
            try (InputStream input = connection.getInputStream()) {
                ByteArrayOutputStream output = new ByteArrayOutputStream();
                byte[] buffer = new byte[4096];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    if (output.size() + count > 65536) return new Response(null, label + "响应过大。", 0);
                    output.write(buffer, 0, count);
                }
                JSONObject json = new JSONObject(output.toString(StandardCharsets.UTF_8.name()));
                long code = json.optLong("errcode", 0);
                if (code != 0) return new Response(null, label + "被微信拒绝，errcode=" + code
                        + "。请核对应用配置及接口权限。", code);
                return new Response(json, "", 0);
            }
        } catch (IOException | JSONException | IllegalArgumentException | SecurityException error) {
            return new Response(null, label + "请求失败：" + error.getClass().getSimpleName(), 0);
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static String encode(String value) throws IOException {
        return URLEncoder.encode(value, StandardCharsets.UTF_8.name());
    }

    private static String digest(String algorithm, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        try {
            return hex(MessageDigest.getInstance(algorithm).digest(bytes));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(algorithm);
        } finally {
            Arrays.fill(bytes, (byte) 0);
        }
    }

    private static String hex(byte[] bytes) {
        char[] result = new char[bytes.length * 2];
        String digits = "0123456789abcdef";
        for (int i = 0; i < bytes.length; i++) {
            result[i * 2] = digits.charAt((bytes[i] & 255) >>> 4);
            result[i * 2 + 1] = digits.charAt(bytes[i] & 15);
        }
        return new String(result);
    }

    private static final class Response {
        final JSONObject json;
        final String error;
        final long code;
        Response(JSONObject json, String error, long code) {
            this.json = json;
            this.error = error;
            this.code = code;
        }
        boolean ok() { return json != null; }
    }

    public static final class Reply {
        public final String nonce;
        public final String timestamp;
        public final String signature;
        public final String error;
        private Reply(String nonce, String timestamp, String signature, String error) {
            this.nonce = nonce;
            this.timestamp = timestamp;
            this.signature = signature;
            this.error = error;
        }
        static Reply error(String message) { return new Reply("", "", "", message); }
        public boolean ok() { return error.isEmpty(); }
    }
}
