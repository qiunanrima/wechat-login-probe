package com.example.wechatloginprobe.wxapi;

import android.os.Bundle;
import android.view.WindowManager;

import cn.sharesdk.wechat.utils.WechatHandlerActivity;

public final class WXEntryActivity extends WechatHandlerActivity {
    @Override
    public void onCreate(Bundle state) {
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        super.onCreate(state);
    }
}
