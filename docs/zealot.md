# 基于自建 Zealot 的 App 更新与发版

将 [Zealot](https://github.com/tryzealot/zealot)（本环境：https://appstore.timefly.art）作为内测分发与检查更新平台时，使用本仓库 `update-zealot` + `uploadToZealot.gradle`（单 app）或 `uploadToZealotModule.gradle`（多 app）。

> 与蒲公英 / 七牛方案二选一即可，**不要**在同一工程同时 `apply` Zealot 脚本与 `uploadToPyger.gradle` / `uploadToQiniu.gradle`；也**不要**同时 apply 两个 Zealot 脚本。

## 一键集成

按工程里 **application module 数量** 二选一（**不要**同时 apply 两个脚本，也勿与蒲公英 / 七牛脚本混用）。

### A. 单 application module（根工程 apply）

根工程 `build.gradle`：

```groovy
buildscript {
    apply from: 'https://raw.githubusercontent.com/skyNet2017/AppUpdate/master/uploadToZealot.gradle'
    // 本仓库本地调试也可：
    // apply from: 'uploadToZealot.gradle'
}
```

`local.properties`（勿提交 git）：

```properties
zealot_endpoint=https://appstore.timefly.art
zealot_channel_key=渠道详情里的 Key
zealot_token=用户页底部 API Key
# 可选：jitpack 版本（外部工程）
# zealot_lib_version=5.0.5
# 本仓库调试强制用本地模块：
# zealot_use_local=true
```

### B. 多 application module（各 module 内 apply）

每个应用 module 的 `build.gradle`：

```groovy
apply plugin: 'com.android.application'

ext.zealot_channel_key = '该应用自己的渠道 Key'  // 必填；不是 slug
// ext.zealot_endpoint = 'https://appstore.timefly.art'  // 可选，覆盖 local.properties
// ext.zealot_lib_version = '5.0.5'

apply from: 'https://raw.githubusercontent.com/skyNet2017/AppUpdate/master/uploadToZealotModule.gradle'
// 本仓库本地调试也可：
// apply from: rootProject.file('uploadToZealotModule.gradle')
```

`local.properties` 只放共享上传凭证（**不要**再写全局 `zealot_channel_key`）：

```properties
zealot_endpoint=https://appstore.timefly.art
zealot_token=用户页底部 API Key
# zealot_lib_version=5.0.5
# zealot_use_local=true
```

根工程 **不要** `apply` `uploadToZealot.gradle`，否则会重复加依赖 / 重复建任务。

本仓库 `sample` 已按方案 B 接入：`apply from: rootProject.file('uploadToZealotModule.gradle')`，并将 `local.properties` 中的 `zealot_channel_key` 写入 `ext`（演示用，避免把 key 提交进仓库；真实多 app 工程请在各 module 直接写死各自的 key）。

### 配置项说明

上传实现与蒲公英脚本相同：`HttpURLConnection` multipart；changelog 等文本字段用 **UTF-8** 写入（不用 `DataOutputStream.writeBytes`，避免中文损坏）。

| 配置项 | 是否进 APK | 单 module（A） | 多 module（B） |
|--------|------------|----------------|----------------|
| `zealot_endpoint` | 是（BuildConfig） | `local.properties` | `local.properties` 或 module `ext` |
| `zealot_channel_key` | 是（BuildConfig） | `local.properties` | **各 module `ext.zealot_channel_key`** |
| `zealot_token` | **否** | `local.properties` | `local.properties`（共享） |

### Release 上传前加固（可选）

对接本机 / 内网 [XopProtector protect-server](http://127.0.0.1:18052/)（默认 `:18052`）。**仅 Release** 变体会在上传前加固；Debug 跳过。

全流程仍是一条 Gradle 任务：

`clean → assemble（须已用正式证签名）→ 加固（不传 keystore）→ 本机 apksigner 再签 → 上传`

加固服务只负责加固；证书指纹从**输入 APK 已有签名**自动提取；私钥只在打包机用于再签，不传给加固侧。

在根工程 `local.properties` 增加（勿提交 git）：

```properties
protect_enabled=true
protect_endpoint=http://127.0.0.1:18052
# local=同机路径直传（零拷贝）；upload=multipart 上传后再下载未签名加固包
protect_mode=local
# protect_mode=upload

# protect_profile=balanced
# protect_token=
# protect_timeout_ms=1800000

# 本机再签默认复用 sign.gradle（无需再配 protect_keystore）：
#   证书文件：ks/app.jks
#   storePassword / keyAlias / keyPassword（与 assemble 相同）
# 若需覆盖，可另设 protect_keystore / protect_alias / protect_store_pass [/ protect_key_pass]
```

| 配置项 | 说明 |
|--------|------|
| `protect_enabled` | `true` / `1` 开启；未配或 false 则不加固 |
| `protect_endpoint` | 加固服务地址，默认 `http://127.0.0.1:18052` |
| `protect_mode` | `local`：传本机 `input_path`；`upload`：上传 APK，完成后下载 `*-protected-unsigned.apk` |
| 再签 | 默认 `ks/app.jks` + `storePassword` / `keyAlias` / `keyPassword`（同 `sign.gradle`） |
| `protect_token` | 服务端启用 `-token` 时填写（请求头 `X-API-Token`） |
| `protect_timeout_ms` | 轮询超时，默认 30 分钟 |

产物：`*-protected-unsigned.apk`（加固未签）→ `*-protected.apk`（本机签完，用于上传）。找包时会跳过这两类文件。

#### 模拟器 / 真机验收注意

1. **优先用 arm64 真机**做加固包运行验收；发版流水线本身不依赖模拟器。  
2. **x86_64 模拟器**：若输入 APK **没有** `lib/<abi>`，XopProtector 默认只嵌入 `armeabi-v7a` + `arm64-v8a` 壳，**不含 x86_64**。在 x86_64 模拟器上会走 ARM 翻译加载壳，易 native 崩溃。要在该模拟器验运行，输入包需自带 `lib/x86_64`（或保证加固产物含 `lib/x86_64/libprotector.so`）。  
3. **勿在 Windows 上对 APK 全量解压再打包**（`jar xf` / `Expand-Archive` 等）。AGP 短名资源（如 `res/Hq.xml` 与 `res/hq.xml`）在大小写不敏感磁盘上会互相覆盖，表现为 `res/` 数量变少、`findViewById` 为 null（NPE）。需要改 zip 时用 Python `zipfile` 等**不解压到磁盘**的方式操作。  
4. 联调记录见 [protect-test-report.md](protect-test-report.md)。

配置后：

1. 应用 module 自动依赖 `update-zealot`，启动约数秒后检查更新并弹窗  
2. Android Studio Gradle 面板 → `uploadApk` → `uploadApkOf{Module}{Variant}` 一键 **clean → assemble →（Release 可选加固+本机签名）→ 上传**  


 

**混淆：** `update-zealot` 已通过 `consumer-rules.pro` 对 `**.BuildConfig` 做 keep（反射读取 `zealot_endpoint` / `zealot_channel_key`）。宿主开启 `minifyEnabled true` 时无需再手写；若自行接入且未依赖本库 consumer rules，请自行 keep：

```proguard
-keep class **.BuildConfig { *; }
```

找包路径（取最新匹配的 `.apk`）：

| 场景 | 目录 |
|------|------|
| 原生 / AGP | `{app}/build/outputs/apk/{debug\|release}` |
| Flutter | `{flutterRoot}/build/app/outputs/flutter-apk` 与 `.../apk`（如 `mobile/build/app/outputs`） |

若 APK 只在 Flutter 输出目录，会再复制一份到 AGP 常规 `build/outputs/apk` 便于核对，上传用找到的文件。

本仓库根工程若包含 `:update-zealot`，脚本默认走 `project(':update-zealot')`（无需等 jitpack tag）。外部工程走 `com.github.skyNet2017.AppUpdate:update-zealot:5.0.5`（需打对应 tag）。

## slug 与 channel_key

| 用途 | 用什么 |
|------|--------|
| 安装页 / 二维码 | slug，如 `https://appstore.timefly.art/JLM4A` |
| 检查更新 / 上传 API | **channel_key**（渠道详情页复制） |

后台概览页 `.../JLM4A/overview` **不是** API 地址。

## API 对照

| 能力 | 请求 |
|------|------|
| 检查最新版 | `GET {endpoint}/api/apps/latest?channel_key=...&release_version={versionName}&build_version={versionCode}` |
| 发版上传 | `POST {endpoint}/api/apps/upload?token=...` multipart：`channel_key`、`file`、`changelog`、`source=gradle` |

客户端比较远端 `build_version` 与本机 `versionCode`，更大则弹更新。

**下载安装（与蒲公英一致，应用内完成）：**

1. 接口返回的 `install_url` 多为 `/download/releases/{id}`（会 302），库内会 `HEAD` 跟随重定向，解析出真正的 `.apk` 直链  
2. 强制 `downloadByBrowser=false` / `guideToGooglePlay=false`，由 `DownloadService` 应用内下载后调起系统安装器  
3. 首次安装需系统「允许来自此来源的应用」授权（跳系统设置，不是浏览器）；宿主需合并 `REQUEST_INSTALL_PACKAGES`（`update-app` 已声明）

**注意（Zealot 6.2.x）：** `GET /api/apps/latest` 若带 `release_version` / `build_version` 会服务端 500（`Release.find_since_version` NameError）。本库只传 `channel_key`，响应里取 `releases[0]` 再本地比较。

## 手动触发检查更新

```java
// 用户点击按钮：显示 loading（可返回键取消）；无新版本 Toast“当前已是最新版本”，失败提示重试
ZealotAppUpdateUtil.checkUpdateWithUi();

// App 启动时静默检查：不显示 loading，也不提示“已是最新”
ZealotAppUpdateUtil.doUpdate();

// 参数控制：showLoading / toastResult；只有用户主动点击才建议传 true / true
ZealotAppUpdateUtil.doUpdate(true, true);

// 或显式传参（静默）
ZealotAppUpdateUtil.doUpdate(
    "https://appstore.timefly.art",
    "你的 channel_key",
    e -> LogUtils.w(e)
);
```

## 依赖（不经过脚本时）

```groovy
api 'com.github.skyNet2017.AppUpdate:update-zealot:5.0.5'
// 并自行写入 BuildConfig.zealot_endpoint / zealot_channel_key
```

## 发版给其他 App 用

1. 合并本仓库改动后打 git tag（如 `5.0.5`）并 push  
2. 外部工程：单 app 用远程 `uploadToZealot.gradle`；多 app 用远程 `uploadToZealotModule.gradle` + 各 module `ext.zealot_channel_key`  
3. 配置 `local.properties` 中的 `zealot_token`（及可选 `zealot_endpoint`）  
4. 若 jitpack 尚未构建成功，可临时 `zealot_lib_version` 指向已有 tag，或先用本仓库 `composite` / `mavenLocal`
