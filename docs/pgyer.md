# 基于蒲公英的 App 更新

将[蒲公英](https://www.pgyer.com/)作为更新管理平台时，可使用本仓库提供的 `update-pyger` / `update-default` 模块，完成发布与版本检测。

## 依赖

```groovy
api 'com.github.skyNet2017.AppUpdate:update-pyger:5.0.2'
```

或使用默认封装：

```groovy
api 'com.github.skyNet2017.AppUpdate:update-default:5.0.2'
```

## 一键发布与更新脚本

```groovy
buildscript {
    apply from:'https://raw.githubusercontent.com/skyNet2017/AppUpdate/master/uploadToPyger.gradle?a=3'
}
```

在 `local.properties` 中配置：

```properties
pyger_api_key=xxxx
pyger_app_key=yyyy
```

### Release 上传前加固（可选）

与 Zealot 脚本相同，对接 XopProtector `protect-server`（默认 `http://127.0.0.1:18052`）。**仅 Release** 在上传前加固。

全流程一条任务：`assemble（须已用正式证签名）→ 加固（不传 keystore）→ 本机 apksigner 再签 → 上传`。

```properties
protect_enabled=true
protect_endpoint=http://127.0.0.1:18052
protect_mode=local
# protect_mode=upload

# protect_profile=balanced
# protect_token=
# protect_timeout_ms=1800000
# 本机再签默认复用 sign.gradle：ks/app.jks + storePassword / keyAlias / keyPassword
```

- `local`：同机路径直传；`upload`：上传 APK 再下载 `*-protected-unsigned.apk`
- 再签与 `sign.gradle` 同一套证书；私钥不传给加固服务
- 找包会跳过 `*-protected.apk` / `*-protected-unsigned.apk`
- **模拟器验收**：优先 arm64 真机；x86_64 模拟器需输入包含 `lib/x86_64`（无 so 时加固默认只嵌 arm 壳）。勿在 Windows 上全量解压再打 APK（短名 `res/` 会因大小写冲突丢失，导致 `findViewById` NPE）。详见 [zealot.md 加固节](zealot.md#模拟器--真机验收注意) 与 [protect-test-report.md](protect-test-report.md)。

配置完成后，在 Android Studio 的 Gradle 面板中运行对应的 `uploadApk` 命令即可。该工程的应用 module 也会自动带有 App 更新功能。

![gradle uploadApk](https://cdn.jsdelivr.net/gh/shuiniuhss/myimages@main/imagemac3/image-20241101143533073.png)

## App 更新

```java
PygerAppUpdateUtil.doUpdate("key", "token", new ExceptionHandler() {
    @Override
    public void onException(Exception e) {
        e.printStackTrace();
    }
});
```

![蒲公英更新示意](https://cdn.jsdelivr.net/gh/shuiniuhss/myimages@main/imagemac3/image-20230130120530421.png)
