# 微信登录测试 APK

Java Android 微信登录测试应用，提供 ShareSDK 微信登录和独立二维码授权入口。

## 下载

- [下载 v1.2.2 诊断版 APK](https://github.com/qiunanrima/wechat-login-probe/releases/download/v1.2.2/WechatLoginProbe-v1.2.2-diagnostics.apk)
- [查看 Release 与校验文件](https://github.com/qiunanrima/wechat-login-probe/releases/tag/v1.2.2)

## 使用

1. 安装 APK，填写自己的微信开放平台移动应用 AppID、AppSecret。
2. 独立扫码入口不需要 Mob AppKey；后端地址留空时自动取得票据并生成扫码签名。
3. 使用 ShareSDK 主登录时，另填自己的 Mob AppKey，阅读并勾选 SDK 隐私政策后开始登录。
4. 扫码异常时可点击“检测扫码网络（不带凭据）”，再点击“复制扫码诊断”。诊断文本不包含凭据值。

全新安装时配置输入为空。扫码授权成功只表示微信授权阶段完成，后续 token 换证和业务登录需分别确认。

## 版本信息

| 项目 | 值 |
| --- | --- |
| 版本 | 1.2.2 诊断版 / versionCode 5 |
| 包名 | com.example.wechatloginprobe |
| Android 最低版本 | API 24 |
| targetSdk | 35 |
| APK 原生库架构 | arm64-v8a |
| ShareSDK | 3.10.37 |
| 微信 OpenSDK | 6.8.34 |
| 构建类型 | 调试签名测试包 |

本版增加扫码阶段、耗时、脱敏 SDK 网络事件、无凭据连通性自检及诊断文本复制。114 项离线检查通过，APK v2/v3 签名验证通过。手机实测曾完成扫码授权，先前偶发 -2 的根因尚未确定。

## SHA-256

```text
1d40bae78a670b39f80b27da6865869676fef75165f619ce463eadae0c86d388  WechatLoginProbe-v1.2.2-diagnostics.apk
```
