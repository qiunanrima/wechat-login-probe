package com.example.wechatloginprobe;

import com.tencent.mm.opensdk.utils.ILog;
import com.tencent.mm.opensdk.utils.Log;

import java.util.ArrayDeque;
import java.util.Locale;

public final class SdkLogSilencer {
    private static final ArrayDeque<String> diagnostics = new ArrayDeque<>();

    private SdkLogSilencer() {}

    public static void install() {
        Log.setLogImpl(new ILog() {
            public void v(String tag, String message) { record(tag, message); }
            public void d(String tag, String message) { record(tag, message); }
            public void i(String tag, String message) { record(tag, message); }
            public void w(String tag, String message) { record(tag, message); }
            public void e(String tag, String message) { record(tag, message); }
        });
    }

    public static synchronized void clearDiagnostics() { diagnostics.clear(); }

    public static synchronized String diagnosticSummary() {
        if (diagnostics.isEmpty()) return "最近 SDK 事件：暂无可公开的诊断事件";
        StringBuilder result = new StringBuilder("最近 SDK 事件（仅保留分类/数字）：");
        for (String event : diagnostics) result.append('\n').append(event);
        return result.toString();
    }

    static void record(String tag, String message) {
        if (tag == null || message == null) return;
        String safe = null;
        if (tag.equals("MicroMsg.SDK.NetUtil")) {
            if (message.equals("httpURLConnectionGet 300")) {
                safe = "网络：HTTP >=300（SDK 未提供具体状态码）";
            } else if (message.startsWith("httpGet ex:")) {
                String lower = message.toLowerCase(Locale.ROOT);
                if (lower.contains("unable to resolve") || lower.contains("unknownhost")
                        || lower.contains("no address associated")) safe = "网络：DNS 解析失败";
                else if (lower.contains("ssl") || lower.contains("certificate") || lower.contains("handshake")
                        || lower.contains("trust anchor") || lower.contains("certpath")) safe = "网络：TLS/证书握手失败";
                else if (lower.contains("timed out") || lower.contains("timeout")) safe = "网络：请求超时";
                else if (lower.contains("refused")) safe = "网络：连接被拒绝";
                else if (lower.contains("reset")) safe = "网络：连接被重置";
                else if (lower.contains("unreachable") || lower.contains("no route")
                        || lower.contains("failed to connect")) safe = "网络：连接不可达";
                else safe = "网络：SDK HTTP 请求异常（原始消息已丢弃）";
            }
        } else if (tag.equals("MicroMsg.SDK.GetQRCodeResult")) {
            if (message.matches("resp errcode = -?[0-9]{1,10}")) {
                safe = "取二维码：微信 errcode=" + message.substring("resp errcode = ".length());
            } else if (message.equals("parse fail, buf is null")) safe = "取二维码：响应为空";
            else if (message.startsWith("parse json fail,")) safe = "取二维码：JSON 解析失败";
        } else if (tag.equals("MicroMsg.SDK.NoopingResult")) {
            if (message.matches("nooping uuidStatusCode = -?[0-9]{1,10}")) {
                safe = "扫码轮询：wx_errcode=" + message.substring("nooping uuidStatusCode = ".length());
            } else if (message.equals("parse fail, buf is null")) safe = "扫码轮询：响应为空";
            else if (message.startsWith("parse json fail,")) safe = "扫码轮询：JSON 解析失败";
        }
        if (safe == null) return;
        synchronized (SdkLogSilencer.class) {
            if (safe.equals(diagnostics.peekLast())) return;
            if (diagnostics.size() == 8) diagnostics.removeFirst();
            diagnostics.addLast(safe);
        }
    }
}
