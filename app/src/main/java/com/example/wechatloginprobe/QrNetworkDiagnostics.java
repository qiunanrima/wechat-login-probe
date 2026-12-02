package com.example.wechatloginprobe;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.os.SystemClock;

import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.UnknownHostException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLException;

public final class QrNetworkDiagnostics {
    private QrNetworkDiagnostics() {}

    public static String environment(Context context) {
        StringBuilder result = new StringBuilder("Android API：").append(Build.VERSION.SDK_INT)
                .append("\n设备时间：").append(utcNow());
        try {
            ConnectivityManager manager = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
            NetworkCapabilities caps = manager == null ? null : manager.getNetworkCapabilities(manager.getActiveNetwork());
            result.append("\n活动网络：").append(caps != null);
            if (caps != null) {
                result.append("\nINTERNET：").append(caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET))
                        .append("；VALIDATED：").append(caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))
                        .append("\nWi-Fi：").append(caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))
                        .append("；移动网络：").append(caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR))
                        .append("；VPN：").append(caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN));
            }
            result.append("\n系统代理已配置：").append(manager != null && manager.getDefaultProxy() != null);
        } catch (RuntimeException error) {
            result.append("\n网络状态不可读：").append(error.getClass().getSimpleName());
        }
        return result.toString();
    }

    public static String probe() {
        StringBuilder result = new StringBuilder("无凭据连通性自检：").append(utcNow());
        for (String host : new String[]{"open.weixin.qq.com", "long.open.weixin.qq.com"}) {
            long started = SystemClock.elapsedRealtime();
            HttpsURLConnection connection = null;
            result.append("\n").append(host).append("：");
            try {
                connection = (HttpsURLConnection) new URL("https://" + host + "/").openConnection();
                connection.setConnectTimeout(5000);
                connection.setReadTimeout(5000);
                connection.setUseCaches(false);
                connection.setInstanceFollowRedirects(false);
                connection.setRequestMethod("GET");
                int status = connection.getResponseCode();
                result.append("HTTP ").append(status).append(status >= 100 && status <= 599
                        ? "（已收到 HTTP 响应）" : "（无有效 HTTP 状态）");
            } catch (Exception error) {
                result.append(classify(error));
            } finally {
                if (connection != null) connection.disconnect();
            }
            result.append("，").append(SystemClock.elapsedRealtime() - started).append(" ms");
        }
        return result.append("\n自检不带凭据/会话参数；HTTP 响应仅表示连接可达，不证明扫码授权成功，也不是失败轮询的原始响应。").toString();
    }

    static String classify(Throwable error) {
        Throwable current = error;
        for (int depth = 0; current != null && depth < 5; depth++, current = current.getCause()) {
            if (current instanceof UnknownHostException) return "DNS 解析失败 [UnknownHostException]";
            if (current instanceof SSLException) return "TLS/证书握手失败 [" + current.getClass().getSimpleName() + "]";
            if (current instanceof SocketTimeoutException) return "请求超时 [SocketTimeoutException]";
            if (current instanceof NoRouteToHostException) return "网络不可达 [NoRouteToHostException]";
            if (current instanceof ConnectException) return "连接失败 [ConnectException]";
        }
        return "请求异常 [" + error.getClass().getSimpleName() + "]";
    }

    private static String utcNow() {
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss 'UTC'", Locale.ROOT);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));
        return format.format(new Date());
    }
}
