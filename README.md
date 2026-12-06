# OPlus Camera Passkey (`OPlusCameraFido-LSPosed`)

极简 **Vector / LSPosed** 模块（零权限、无桌面图标），修复 ColorOS / 一加国行自带相机（`com.oplus.camera`）与扫一扫（`com.coloros.ocrscanner`）扫描跨设备 Passkey / 通行密钥二维码（`FIDO:/...`）时无法唤起 Google Play 服务通行密钥弹窗的问题。

> Minimal Xposed / Vector / LSPosed module that routes `FIDO:/...` Passkey QR codes scanned by ColorOS / OnePlus stock Camera (`com.oplus.camera`) and Scanner (`com.coloros.ocrscanner`) directly to Google Play Services (`com.google.android.gms`), enabling Android Credential Manager / Enpass / Google Password Manager cross-device sign-in.

## 为什么国行自带相机无法唤起通行密钥？

在 ColorOS 国行版自带相机（`OplusCamera.apk`）内置的 `com.oplus.scanengine` 中：

- `FIDOParser` 与 `FIDORouter` 硬编码了包名白名单 `{"com.fido.fido2client", "com.oplus.credential"}`，**遗漏了 `com.google.android.gms`**。
- 点击取景框「通行密钥」提示条后，相机会强行把 `FIDO:/...` 路由给 OPPO 欢太密码本专用的 `com.fido.fido2client`（`Fido2ClientCN`），无法调用 Google Play 服务（`com.google.android.gms/.fido.authenticator.ui.QRBounceActivity`）及第三方凭据管理器（如 Enpass / Bitwarden / 1Password）。
- 若冻结了 `com.fido.fido2client`，相机则会直接退化为文本并拉起浏览器搜索；而「小布扫一扫」（`com.coloros.ocrscanner`）未内置 `FIDORouter`，同样无法直达通行密钥验证。

## 工作原理

模块仅 ~20 KB，不依赖 R8/ProGuard 混淆类名，采用双层安全拦截：

1. **Router 层拦截**：结构化 Hook 未混淆入口 `com.oplus.scanengine.router.Router`，从路由实体中反射提取 `FIDO:/`（不区分大小写，混合大小写自动规范为 `FIDO:/`）载荷，直接向 `com.google.android.gms` 发起 `ACTION_VIEW` Intent 并跳过原生 `FIDORouter` / 浏览器回退。
2. **Intent 层兜底**：Hook `android.app.Instrumentation#execStartActivity`，若后续系统升级重构 `scanengine` 并直接向 `com.fido.fido2client` / `com.oplus.credential` 或隐式目标发送 `FIDO:/` 视图 Intent，透明改写目标包名为 `com.google.android.gms`。

如果设备未安装或停用 GMS，模块会自动回退系统原逻辑，不影响其它任何普通二维码扫描。

## 使用方法

1. 从 [Releases](https://github.com/Youngv/OPlusCameraFido-LSPosed/releases) 下载并安装最新 APK。
2. 打开 **Vector**（或 **LSPosed**）管理器 → 启用 **OPlus Camera Passkey**。
3. 勾选作用域（模块已内置推荐作用域）：
   - `com.oplus.camera`（相机，必选）
   - `com.coloros.ocrscanner`（扫一扫 / 小布扫一扫，推荐勾选）
4. **强行停止**「相机」与「扫一扫」（注意：ColorOS 仅从多任务划掉后台不会终止相机常驻进程）。
5. 打开自带相机（普通「照片」模式）对准电脑上的 Passkey 二维码（如 `https://webauthn.me/`），点击取景框中的「通行密钥」提示即可直接弹出设备验证。

## 常见问题排查

- **自带相机对着任何二维码都完全不弹提示，但小布扫一扫可以识别？**
  1. 检查相机右上角「设置」→ 开启 **「扫描二维码」** 开关（国行部分机型默认关闭，且相机需允许联网权限）。
  2. **确认没有冻结 `com.oplus.aiunit`**（AIUnit 视觉服务）：ColorOS 自带相机取景框扫码先通过 `com.oplus.aiunit` 识别二维码区域，再交给 `scanengine` 解码；若曾使用冻结工具禁用了 `com.oplus.aiunit`，需将其解冻后强行停止并重开相机。
- **启用模块后仍弹出欢太密码本或无变化？**
  - 请在应用详情页点击「强行停止」相机（或执行 `adb shell am force-stop com.oplus.camera`），确保相机以新进程重启加载模块。

## 本地编译与签名

需要 JDK 11+ 与 Android SDK（`ANDROID_HOME` 或 `local.properties` 中的 `sdk.dir`）：

```bash
./gradlew :app:testDebugUnitTest :app:assembleRelease
```

如需使用自定义发布签名，可设置环境变量：

- `SIGNING_STORE_FILE`
- `SIGNING_STORE_PASSWORD`
- `SIGNING_KEY_ALIAS`
- `SIGNING_KEY_PASSWORD`

产物位于 `app/build/outputs/apk/release/app-release.apk`。

## License

[MIT](LICENSE)
