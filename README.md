# 微信登录测试

Java Android 项目，包含 ShareSDK 微信登录、微信 OpenSDK 独立扫码、微信 token 换取和脱敏诊断。

## 下载

- [下载 v1.2.5 APK](https://github.com/qiunanrima/wechat-login-probe/releases/download/v1.2.5/WechatLoginProbe-v1.2.5.apk)
- [Release 与校验文件](https://github.com/qiunanrima/wechat-login-probe/releases/tag/v1.2.5)

## 源码结构

```text
app/src/main/                 Java 源码、界面资源和 Manifest
app/build.gradle              Android 模块配置
build.gradle                  Android Gradle 插件配置
settings.gradle               模块与 Maven 仓库配置
gradle/wrapper/                Gradle Wrapper
tools/build-apk.ps1            Windows 独立构建脚本
tools/test-login.ps1           离线设备测试脚本
tools/tests/LoginSmoke.java    传输、界面、授权状态与诊断测试
```

## 构建

需要 JDK 17、Android SDK Platform 35、Build Tools 35.0.0 和 PowerShell。已验证的构建路径为：

```powershell
.\tools\build-apk.ps1 -AndroidSdk $env:ANDROID_HOME -JavaHome $env:JAVA_HOME
```

也可将本项目导入 Android Studio；Gradle Wrapper 使用 8.9，Android Gradle Plugin 使用 8.7.3。本版实际发布包通过独立 PowerShell 脚本构建，未另行执行 Gradle 构建。

脚本自动下载固定版本依赖，生成资源与 DEX、对齐并签名；输出位于 out 目录。本地首次构建会生成自己的调试签名，证书与 Release 的签名不同。请按当前 APK 显示的包名、证书配置微信开放平台，或使用自己的签名流程。

先构建，再对连接的 Android 设备运行：

```powershell
.\tools\test-login.ps1 -Device emulator-5554
```

将设备 ID 替换为实际 adb 设备；测试脚本默认 SDK/JDK 路径在脚本顶部，需要与本机环境一致。离线测试使用假 HTTPS 连接，不发送真实应用凭据。

## 使用

1. 安装后填写自己的微信开放平台移动应用 AppID、AppSecret；全新安装时输入为空。
2. 独立扫码入口不需要 Mob AppKey。后端地址留空时，自动获取票据并生成扫码签名。
3. ShareSDK 主登录另需自己的 Mob AppKey，并阅读、勾选 SDK 隐私政策。
4. 扫码异常时运行“检测扫码网络（不带凭据）”，再点击“复制扫码诊断”。诊断不包含凭据值。

扫码授权与微信 token 换取是两个阶段，应分别查看结果。可选后端使用 HTTPS /wechat/qr 和 /wechat/exchange 接口。

后端换证可同时返回 wechat 和 business 对象。业务凭据支持 uid/user_id、access_token/token、refresh_token；未使用 business 字段时，也兼容唯一一个含用户 ID 和 token 的顶层子对象，不依赖其容器名称。多个不明确候选对象不会被自动猜测，明确的 business 对象优先。

扫码完成且配置齐全时会自动换证。手动按钮用于尚未提交的授权码，不会再次提交同一次授权的 code；返回页面、改配置、保存后端地址也不会覆盖已有换证结果。输入校验失败尚未发出请求时，可补齐配置再提交；请求已经发出后，即使响应丢失也不会复用旧 code，需要重新扫码取得新的授权码。

错误码分别提示：40163 为 code 已使用，42003 为 code 已过期，40029 为 code 无效。依据见[微信官方排错文档第 13 节](https://developers.weixin.qq.com/doc/oplatform/developers/troubleshooting/index.md)和[全局错误码](https://developers.weixin.qq.com/doc/oplatform/developers/errCode/index.md)。

## 版本与验证

- 版本 1.2.5 / versionCode 8；包名 com.example.wechatloginprobe。
- minSdk 24，targetSdk 35；附带原生库为 arm64-v8a。
- ShareSDK 3.10.37，微信 OpenSDK 6.8.34。
- 142 项离线检查通过，覆盖一次性 code 防重、首次结果保留、生命周期回调及输入校验；APK v2/v3 签名验证通过。
- 保留微信直连换证、后端换证、手动换证入口以及通用业务凭据显示。

SHA-256 校验值见 Release 附带的校验文件。
