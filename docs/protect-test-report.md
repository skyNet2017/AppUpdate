# 打包 + 加固联调报告

- **日期**：2026-10-21  
- **工程**：`AppUpdate` / module `sample`  
- **模拟器**：`emulator-5554`（`sdk_gphone64_x86_64`，ABI=`x86_64`，兼支持 `arm64-v8a` 翻译）  
- **加固服务**：`http://127.0.0.1:18052`（引擎就绪）  
- **签名**：`sign.gradle` → `ks/app.jks` + `storePassword` / `keyAlias=qc` / `keyPassword`  
- **流程**：`assembleRelease`（已签）→ 加固（不传 keystore）→ 本机 `apksigner` 再签 → `adb install`

---

## 1. 结论摘要

| 项目 | 结果 |
|------|------|
| Release 打包 | 通过 |
| **local 路径直传加固** | 通过（未签名产出 + 本机再签 + verify） |
| **upload 上传下载加固** | 通过（同上） |
| adb 安装（原包 / local 加固包 / upload 加固包） | **全部 Success** |
| 原包运行 | **通过**（进程存活） |
| 加固包（默认仅 arm 壳）在 x86_64 模拟器运行 | **失败**（缺 x86_64 壳，见 §4） |
| 加固包（完整 res + x86_64 壳）在模拟器运行 | **通过**（见 §4.3；此前 NPE 为测试污染） |

**流水线本身（打包 → 两种加固模式 → 本机再签 → 安装）已打通。**  
x86_64 模拟器需输入包带 `lib/x86_64`（或真机 arm64）才能验运行；默认无 so 的包只打 arm 壳。

---

## 2. 耗时与体积

### 2.1 打包

| 步骤 | 耗时 | 产物 |
|------|------|------|
| `:sample:assembleRelease` | **约 41.9 s**（`BUILD SUCCESSFUL in 41s`） | `sample-release.apk` **5.057 MB**（5,302,155 bytes） |

### 2.2 加固 + 本机再签

输入均为已签名 `sample-release.apk`（5.057 MB），`profile=balanced`。

| 模式 | 引擎耗时 `duration_ms` | 端到端墙钟（提交+轮询+下载） | 本机 `apksigner` | 加固后再签产物 |
|------|------------------------|------------------------------|------------------|----------------|
| **local** | **2.12 s** | **4.08 s** | **0.75 s** | **6.593 MB** |
| **upload** | **2.15 s** | **4.09 s** | **0.71 s** | **6.593 MB** |

| 对比 | 数值 |
|------|------|
| 体积增量 | +1.536 MB（**+30.4%**） |
| 加固+再签合计（local） | ≈ **4.8 s** |
| 打包+加固+再签合计（local） | ≈ **46.7 s** |

两种模式加固耗时与产物体积基本一致；upload 相对 local 几乎无额外开销（本机 127.0.0.1，包体约 5 MB）。

### 2.3 安装耗时（adb）

| APK | 安装 | 安装耗时 |
|-----|------|----------|
| 原包 `sample-release.apk` | Success | ~1.1 s |
| local 加固包 | Success | ~0.5 s |
| upload 加固包 | Success | ~0.4 s |

---

## 3. 流水线验证明细

### 3.1 local 模式

1. `POST /api/v1/tasks`（JSON `input_path`，**无 keystore**）  
2. 产出 `*-protected-unsigned.apk`，`signed=false`  
3. 本机 `apksigner`（`ks/app.jks`）→ `sample-release-protected-local.apk`  
4. `apksigner verify` 通过  

### 3.2 upload 模式

1. `POST /api/v1/tasks` multipart 上传 APK（**无 keystore**）  
2. 轮询完成后下载 → unsigned  
3. 本机再签 → `sample-release-protected-upload.apk`  
4. verify 通过；体积与 local 一致  

### 3.3 产物路径

```
sample/build/outputs/apk/release/
  sample-release.apk                         # 原包
  sample-release-protected-local.apk         # local 模式最终包
  sample-release-protected-upload.apk        # upload 模式最终包
```

---

## 4. 模拟器运行情况（重点）

### 4.1 原包

- 启动 `MainActivity`：`Status: ok`，冷启动约 0.4–0.5 s  
- 进程持续存活 → **运行 OK**

### 4.2 默认加固包（local / upload）

**现象**：安装成功；启动后立刻 native 崩溃。

**原因**：

1. 原包 **没有** `lib/<abi>`。  
2. XopProtector 在无 so 时默认只嵌入 **`armeabi-v7a` + `arm64-v8a`** 壳，**不带 x86_64**。  
3. 当前模拟器主 ABI 为 `x86_64`，通过 ARM 翻译加载 `libprotector.so`，tombstone 显示 `SIGILL` / 自杀（`Guest architecture: arm64` + BERBERIS）。  

→ **属模拟器 ABI / 翻译环境问题，不代表流水线失败。**

### 4.3 补齐 x86_64 壳后的加固包（额外对照）

**NPE 根因（已澄清，非加固逻辑缺陷）：**  
首次用 `jar xf` / `jar cf` 在 Windows 大小写不敏感文件系统上重打包时，`res/` 从 **701 → 671**（约 30 个资源因大小写冲突被覆盖丢失），导致 `findViewById(R.id.btn_java)` 为 null。

**正确做法**：用 Python `zipfile` 在 zip 内直接追加 `lib/x86_64/...`（不解压到磁盘），保持 `res/=701`，再加固：

| 检查项 | 结果 |
|--------|------|
| 加固后 `res/` 数量 | 701（与原包一致） |
| `lib/x86_64/libprotector.so` | 有 |
| adb 安装 | Success |
| 启动 MainActivity | `Status: ok`，冷启动 ~0.9 s |
| 进程存活 | **OK**（无 AndroidRuntime FATAL） |

→ **加固后 sample 在 x86_64 模拟器可正常安装并运行**（在壳 ABI 与资源完整的前提下）。

---

## 5. 建议

1. **发版验收**：arm64 真机最省事；x86_64 模拟器需输入包含 `lib/x86_64`（无 so 时 packer 默认只嵌 arm 壳）。  
2. 不要在 Windows 上对 APK 做「全量解压再打 zip」；短名 `res/Hq.xml` / `res/hq.xml` 会互相覆盖。  
3. 日常发版：`protect_enabled=true` + `protect_mode=local|upload` + `sign.gradle` 即可。

---

## 6. 真机验证（Honor AAP-AN00 / arm64 / Android 16）

| 包 | 安装 | 运行 |
|----|------|------|
| 原包 `sample-release.apk` | Success | **OK**（冷启动 ~183 ms，主界面正常） |
| local / upload 加固包 | Success | **启动 ANR**（卡在系统 Splash） |

### ANR 结论（`anr_2026-10-21-21-34-42`）

- **Reason**：`failed to complete startup`
- **主线程**：`tid=1 Native`，约 **29.8 s user CPU**（`utm=2984`），进程 CPU ≈ **99% user**
- **调用栈（摘要）**：

```
System.loadLibrary("protector")
  → Runtime.nativeLoad / dlopen
  → libprotector.so（内部再次 dlopen / call_constructors）
  → ProxyComponentFactory.instantiateClassLoader
  → LoadedApk.createOrUpdateClassLoaderLocked
  → ActivityThread.handleBindApplication
```

即：壳在 **`AppComponentFactory.instantiateClassLoader` 主线程路径**上执行 `System.loadLibrary("protector")`，`libprotector.so` 的 **JNI/静态构造阶段自旋或重活过久**，未在时限内完成 `BindApplication` → 系统报启动 ANR。

logcat 仅见 `protector.ProxyACF: instantiateClassLoader` 与 `protector cache invalidated`，**到不了** `shell init done`（卡在 `loadLibrary` 之后、`JniBridge.initApp` 之前或之中的 native 段）。

### 归属

| 层级 | 结论 |
|------|------|
| Gradle 打包 / 加固 HTTP / 本机再签 / 安装 | 正常 |
| XopProtector 壳（`libprotector.so` + ACF 主线程 loadLibrary） | **真机启动 ANR，需壳侧修复** |

### 根因（已定位）

ANR 主线程栈 PC `libprotector.so+0x79940` = vendored **bytehook `bh_cfi_ctor`** 内的 `dlopen("libdl.so")`：

```
call_constructors(libprotector)
  → .init_array: bh_cfi_ctor / bytesig_ctor / init_protector→bytehook_init
    → 嵌套 dlopen(libdl.so|libc.so)   ← Honor Android 16 linker 下挂死/空转
```

### 修复（XopProtector ≥ 0.7.3）

1. bytehook：去掉 constructor 里的 `dlopen`，改为 `bytehook_init` 时懒加载  
2. 壳：`ensure_bytehook` / SO hooks / risk 从 `.init_array` 挪到 `JNI_OnLoad→on_load`  
3. 重建壳 so → 重新加固 sample → 真机验收

### 复验（2026-10-21 / Honor AAP-AN00）

| 项 | 结果 |
|----|------|
| 壳 | `protector-native/0.7.3-splash2` |
| 启动 ANR | **无**（constructor `dlopen` 已修） |
| 系统 Splash 卡死 | **已修**（见下） |
| `firstWindowDrawn` | **true** |
| HiddenApi / sokeys 警告 | 可忽略（非因果） |

### Splash 卡死根因与修复

ANR 修好后仍停在系统 Splash：`idle/RESUMED` 但 `firstWindowDrawn=false`，main+RenderThread **100%**。  
与 HiddenApi 无关；`code.bin` 为空（无 hollow）。

Honor Android 16 上 **bytehook 全家桶**（`openat`/`dlopen`/`mmap` 等）+ ART class hook 导致绘制空转。

壳侧（sdk≥36）：

1. 跳过 ART DefineClass/LoadClass Dobby  
2. 跳过 mmap/execve bytehook  
3. 无 sokeys 时不装 business SO hooks（本 sample `protect_so` 实际无 so）  
4. DexFile `process_vm_readv` 失败一律 memcpy 回退  

---

## 7. 一句话

**流水线 OK。Honor：启动 ANR + 闪屏卡死均已用 0.7.3-splash2 壳修掉；请再目视确认主界面。**
