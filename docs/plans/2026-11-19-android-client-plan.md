# 安卓端 实施计划

> **给执行者**：REQUIRED SUB-SKILL — `superpowers:executing-plans`，按任务顺序逐条执行。
> 设计与交互已定稿：`docs/plans/2026-11-19-android-client-design.md`；本计划只回答"先写哪个文件、写到什么程度"。

**目标**：Android 上跑一条到家里 sshd 的 `-L` 转发，用内置 WebView 打开家里面板，本地端口同时供第三方 App 使用。

**手机端只消费**：服务器 / 隧道 / 服务全部通过导入通道从桌面进来，App 里**没有任何编辑动作**
（没有新建服务器、没有编辑转发、没有填密码）。这条决定了 A2 比初版计划小得多——
「新建 / 编辑 + 主机密钥确认」整条已在 2026-11-23 设计修订中删除。

**架构**：Kotlin + Compose 做壳与 UI，Rust 共享核心（`tl-protocol` + `tl-core` 的 models / business / engine）编成 `.so`，
经 UniFFI 暴露给 Kotlin；不跑 HTTP 控制面，状态由核心独占，UI 只是投影。**同仓**：`android/` + `crates/tl-mobile`。

**技术栈**：Rust 1.99 / russh 0.64（`ring` 后端）/ tokio / UniFFI；Kotlin 2.x + Compose + AGP 8.x；`cargo-ndk` + NDK r27 LTS。
**版本策略**：AGP / Kotlin / UniFFI 落地时取各自最新稳定版并**钉死**在版本目录里；本文写的版本号只作参照。

---

## 前置约束

1. **只在本地 commit，不 push**（沿用 `docs/TODO.md` 决策：私有历史不推）。
2. **门禁**：每阶段末 `powershell -File scripts/verify.ps1` 全绿；A5 起它还包含 NDK 交叉编译与 Gradle 单测两关。
3. **分层**：`tl-mobile` 是纯门面，零业务规则；规则一律留在 `models`。msocheck R1–R7 拦截。
4. **安卓构建不编这些模块**：`interface/`（HTTP 适配）、`foundation/hosts.rs`、`foundation/registry.rs`、
   `business/hosts_sync.rs`、`business/gateway.rs`。用 `#[cfg(not(target_os = "android"))]` 表达，不写跨平台桩函数。
5. **B 档语义**：转发监听 `127.0.0.x` 对整机所有 App 可见，这是设计选择，不要"顺手收紧"成 App 私有。
6. **提交信息**：conventional commits，英文，例：`feat(android): run a -L forward from the app`。
7. **只消费**：界面不得出现"添加 / 编辑 / 输入密码"的入口。发现缺少信息时，正确做法是提示
   「请在桌面端补上并重新分享」，不是就地加一个表单。

---

## 阶段 E：环境准备（一次性，约 1 小时，含 3–4 GB 下载）

### Task E1：装 Android 工具链

**Files:** 无（只改机器环境）

**Step 1：确认当前缺失项**

```powershell
powershell -NoProfile -Command "& \"$env:USERPROFILE\.cargo\bin\rustup.exe\" target list --installed; java -version"
```

Expected: 只有 `x86_64-pc-windows-msvc`；`java` 找不到（本机现状即如此）。

**Step 2：装 JDK 17 与 Android SDK/NDK**

任选其一：

```powershell
# 路线 A：winget 装 JDK，再命令行装 SDK
winget install --id Microsoft.OpenJDK.17 -e
winget install --id Google.AndroidStudio -e     # 自带 SDK Manager
# 装完在 Android Studio 的 SDK Manager 里勾 NDK (Side by side) → r27 LTS
```

```powershell
# 路线 B：已有 Android Studio，只补 NDK
& "$env:LOCALAPPDATA\Android\Sdk\cmdline-tools\latest\bin\sdkmanager.bat" --list_installed
& "$env:LOCALAPPDATA\Android\Sdk\cmdline-tools\latest\bin\sdkmanager.bat" "ndk;27.2.12479018" "platforms;android-35" "build-tools;35.0.0"
```

**Step 3：写环境变量并验证**

```powershell
[Environment]::SetEnvironmentVariable('ANDROID_HOME', "$env:LOCALAPPDATA\Android\Sdk", 'User')
[Environment]::SetEnvironmentVariable('ANDROID_NDK_HOME', "$env:LOCALAPPDATA\Android\Sdk\ndk\27.2.12479018", 'User')
# 新开一个终端后
java -version   # Expected: openjdk version "17.x"
```

> 注意：`verify.ps1` 里刻意没依赖 PATH 里的 cargo（自己拼 `~/.cargo/bin`），新加的安卓关卡也照这个规矩写，
> 不要假设 `cargo` / `cargo-ndk` 在 PATH 上。

### Task E2：装 Rust 交叉目标与 cargo-ndk

**Files:** 无

**Step 1：装 target 与工具**

```powershell
& "$env:USERPROFILE\.cargo\bin\rustup.exe" target add aarch64-linux-android armv7-linux-androideabi
& "$env:USERPROFILE\.cargo\bin\cargo.exe" install cargo-ndk
```

**Step 2：验证**

```powershell
& "$env:USERPROFILE\.cargo\bin\cargo-ndk.exe" --version
```

Expected: 打印版本号（≥ 3.x）。

**Step 3：Commit** — 无代码改动，跳过。

---

## 阶段 A0：去风险 spike（3 天，任一任务失败即翻案）

> 本阶段的产物允许粗糙（无 Compose、无前台服务），唯一目的是把三个未知项钉死。
> **三项全绿才进入 A1；任一失败，先回写设计文档「风险」节，再决定退 `aws-lc-rs` 还是退 sshj。**

### Task A0.1：把 `russh + ring + tokio-rustls` 编成 Android `.so`

**Files:**
- Create: `crates/tl-mobile/Cargo.toml`
- Create: `crates/tl-mobile/src/lib.rs`
- Modify: `Cargo.toml`（workspace members 加 `crates/tl-mobile`）

**Step 1：写最小 crates**

```toml
# crates/tl-mobile/Cargo.toml
[package]
name = "tl-mobile"
version.workspace = true
edition.workspace = true
publish = false
description = "安卓端门面：把核心能力经 UniFFI 暴露给 Kotlin（零业务规则）"

[lib]
name = "tl_mobile"
crate-type = ["cdylib", "staticlib"]

[dependencies]
russh.workspace = true
tokio = { workspace = true }
tracing.workspace = true
uniffi = { version = "0.32", features = ["cli"] }

[build-dependencies]
uniffi = { version = "0.32", features = ["build"] }
```

```rust
// crates/tl-mobile/src/lib.rs
//! 门面层：只做类型映射与运行时持有。**禁止**在这里写任何判定规则。
uniffi::setup_scaffolding!();

#[uniffi::export]
pub fn build_info() -> String {
    format!("tl-mobile {} ({})", env!("CARGO_PKG_VERSION"), std::env::consts::ARCH)
}
```

**Step 2：交叉编译**

```powershell
cd d:\my\zlyuancn\project\threadline
& "$env:USERPROFILE\.cargo\bin\cargo-ndk.exe" -t arm64-v8a -o tmp\data\jniLibs build -p tl-mobile --release
```

Expected: `tmp/data/jniLibs/arm64-v8a/libtl_mobile.so` 存在，且 `> 2 MB`（含 russh/ring/tokio）。

**失败退路（按顺序试）**：
1. `ring` 的 C 部分编不过 → 换 `aws-lc-rs`（需 CMake + NASM，NDK 里可用）后重跑。
2. `aws-lc-rs` 也不行 → 记录到设计文档「风险」，翻案走 `sshj`（阶段 A0 作废，A1 改为纯 Kotlin 数据面）。

**Step 3：Commit**

```powershell
git add Cargo.toml crates/tl-mobile
git commit -m "feat(android): cross-compile a minimal rust facade for android"
```

### Task A0.2：经 UniFFI 起一条真转发

**Files:**
- Create: `android/settings.gradle.kts`、`android/build.gradle.kts`、`android/app/build.gradle.kts`、`android/gradle.properties`
- Create: `android/app/src/main/AndroidManifest.xml`
- Create: `android/app/src/main/java/cn/zly/threadline/SpikeActivity.kt`
- Create: `crates/tl-mobile/src/api.rs`、`crates/tl-mobile/src/forward.rs`

**Step 1：导出最小 API（同步、阻塞在专用线程）**

```rust
// crates/tl-mobile/src/api.rs
#[derive(uniffi::Record)]
pub struct ForwardRequest {
    pub host: String,
    pub port: u16,
    pub username: String,
    pub secret: String,
    pub listen_host: String,
    pub listen_port: u16,
    pub remote_host: String,
    pub remote_port: u16,
}
```

`forward.rs` 里起一个 `tokio::runtime::Runtime`（`new_multi_thread().worker_threads(2)`）：
调用现成的 `models::tunnel::engine` 建会话、`serve_listener` 监听 `listen_host:listen_port`，
把 `TunnelState` 通过 `uniffi::export(callback_interface)` 或轮询接口 `forward_state(id)` 抛回 Kotlin。
**先不接 `Services`**——spike 只验证数据面，配置存储留到 A1。

**Step 2：生成 Kotlin 绑定**

```powershell
cargo ndk -t arm64-v8a -o android/app/src/main/jniLibs build -p tl-mobile --release
cargo run -p tl-mobile --bin uniffi-bindgen -- generate --library `
  target/aarch64-linux-android/release/libtl_mobile.so --language kotlin --out-dir android/app/src/main/java
```

Expected: 生成 `android/app/src/main/java/uniffi/tl_mobile/tl_mobile.kt`。
若 `:app` 编译报 `UnsatisfiedLinkError: libjnidispatch.so`，依赖必须改成 `implementation("net.java.dev.jna:jna:5.x@aar")`。

**Step 3：一个按钮打通**

`SpikeActivity` 一个按钮 → 调 `startForward(ForwardRequest(公网主机, 端口, 用户, 密码, "127.0.0.1", 8123, "192.168.x.x", 8123))`；
`adb logcat -s Threadline` 打印状态。

**Step 4：真机验证**

```powershell
adb install -r android\app\build\outputs\apk\debug\app-debug.apk
```

1. 点按钮 → logcat 出现 `running`；
2. 手机浏览器打开 `http://127.0.0.1:8123` → 看到家里的页面；
3. 拔掉 WiFi 30 秒再开 → 状态 `backoff` → `running`（验证 keeper 复用可行）。

> 凭据只在真机上手输一次，**不得写进仓库、不得写进 `strings.xml`**。

**Step 5：Commit** — `feat(android): open a -L forward through uniffi`

### Task A0.3：WebView 打回环别名

**Files:**
- Create: `android/app/src/main/java/cn/zly/threadline/WebSpikeActivity.kt`
- Create: `android/app/src/main/res/xml/network_security_config.xml`
- Modify: `android/app/src/main/AndroidManifest.xml`

**Step 1：明文白名单只放回环**

```xml
<network-security-config>
    <domain-config cleartextTrafficPermitted="true">
        <domain includeSubdomains="false">127.0.0.1</domain>
        <domain includeSubdomains="false">127.0.0.5</domain>
    </domain-config>
</network-security-config>
```

**Step 2：两条转发分别监听 `.1` 与 `.5`，各开一个 WebView 登录同一面板的不同账号**

Expected: 两个 WebView 登录态互不影响（cookie 按 host 隔离）；`WebSocket` 面板（如 HA）实时数据正常刷新。

**失败判据**：若 `127.0.0.5` 绑不上（个别 ROM），退路是同一地址不同端口 + 用 `CookieManager` 按实例隔离不可行 → 记录为「首发限制」，退回 B 档的 `127.0.0.1` 单地址。

**Step 3：Commit** — `feat(android): back a webview with a loopback alias`

---

## 阶段 A1：骨架（核心进 APK）

### Task A1.0：协议加「双入口」契约

**Files:**
- Modify: `crates/tl-protocol/src/lib.rs`
- Modify: `crates/tl-core/src/models/server/`（持久化与默认值）
- Test: 迁移测试（旧配置没有 `endpoints` 字段时必须能读）

**Step 1**：加两个类型，判断只认 `kind`，**不设任何字符串 label**：

```rust
pub enum EndpointKind { Lan, Wan }        // serde: snake_case

pub struct ServerEndpoint {
    pub kind: EndpointKind,
    pub host: String,
    pub port: u16,
}

pub struct ServerDto {
    // ……原有字段不变
    #[serde(default)]
    pub endpoints: Vec<ServerEndpoint>,
}
```

**Step 2**：三条语义必须写进测试

- `endpoints` 为空 → 唯一入口 = `host:port`，**lan / wan 两种模式都用它**（旧配置零迁移、任何模式都能连）
- `endpoints` 非空 → 按 `kind` 精确匹配；`host`/`port` 不再参与连接，只作展示兜底
- 同一 `kind` 出现多条 → 取第一条，其余忽略并记启动警告（不阻断）

**Step 3**：指纹不属于入口——两条入口必须得到同一指纹，不同则 `FingerprintMismatch`，**不静默接受**。

**Step 4**：验收——现有桌面配置（无 `endpoints`）读出来、连得上、行为与今天一致。

**Step 5：Commit** — `feat(protocol): dual endpoints per server`

### Task A1.1：`tl-core` 平台分流

**Files:**
- Modify: `crates/tl-core/Cargo.toml`（`uniffi` 不进这里；仅确认 `windows-sys` 已是 target 依赖）
- Modify: `crates/tl-core/src/lib.rs`、`foundation/mod.rs`、`business/mod.rs`
- Modify: `crates/tl-core/src/foundation/secret.rs`、`atomic.rs`

**Step 1：按清单加 `cfg`**

```rust
// lib.rs
#[cfg(not(target_os = "android"))]
pub mod interface;
pub mod business;
pub mod foundation;
pub mod models;

// foundation/mod.rs
#[cfg(not(target_os = "android"))]
pub mod hosts;
#[cfg(not(target_os = "android"))]
pub mod registry;

// business/mod.rs
#[cfg(not(target_os = "android"))]
pub mod gateway;
#[cfg(not(target_os = "android"))]
pub mod hosts_sync;
```

`Services` 里对 `hosts` / `gateway` 的字段同样 `cfg` 掉；`sync_hosts_quietly()`、`sync_hosts()`、`startup_check()` 在安卓构建里变成空实现**或整段 cfg 掉**（优先整段掉，不留空函数）。

**Step 2：编译通过是唯一验收**

```powershell
cargo check -p tl-core --target aarch64-linux-android
```

Expected: 0 error。首轮失败通常落在 `runtime` 与 `secret`，逐个按「能力 → 平台实现」表处理。

**Step 3：Commit** — `refactor(core): gate windows-only modules behind cfg`

### Task A1.2：`tl-mobile` 变成真门面

**Files:**
- Modify: `crates/tl-mobile/src/lib.rs`、`api.rs`、`forward.rs`
- Test: `crates/tl-mobile/src/forward.rs`（`#[cfg(test)]`，跑在宿主 Windows 上）

**Step 1：持有 `Services` 的全局实例**

```rust
static CORE: OnceLock<Arc<CoreHandle>> = OnceLock::new();
```

`CoreHandle` 内部：`tokio::runtime::Runtime` + `Arc<Services>` + `data_dir`。导出：
`init(data_dir: String)`、`list_servers() -> Vec<ServerDto>`、`list_tunnels() -> Vec<TunnelView>`、
`start_tunnel(id)`、`stop_tunnel(id)`、`import_bundle(bytes, passphrase)`、`subscribe(cb)`。

**门面不导出任何 `create_*` / `patch_*`**：手机端只消费，配置只能从导入通道进来。
漏出一个创建接口，UI 迟早会调，而 msocheck 查不出「调用时机是否合理」。

**Step 2：测试只测映射，不测规则**

```rust
#[test]
fn forward_state_maps_to_the_same_strings_as_desktop() {
    // 保证 Kotlin 侧拿到的状态词与桌面一致：stopped/connecting/running/backoff/error
}
```

**Step 3：Commit** — `feat(android): expose the core services through the facade`

### Task A1.3：凭据与原子存储的平台实现

**Files:**
- Modify: `crates/tl-core/src/foundation/secret.rs`
- Modify: `crates/tl-core/src/foundation/atomic.rs`

**Step 1：`secret.rs` 三分支**

| 平台 | 实现 |
|---|---|
| Windows | 现有 DPAPI（不动） |
| Android | `uniffi` 回调进 Kotlin：`Keystore` 里生成 AES-256-GCM 主密钥，Rust 只持密文与 nonce，加解密那一刻回调 Kotlin |
| 其它 | 编译期报错（`compile_error!`），不留明文陷阱 |

> 为什么回调而不是自己调 JNI：Keystore 的 `Cipher` 只要在 Kotlin 里跑，Rust 侧就少一套 JNI 样板；密钥永不离开 Keystore。

**Step 2：`atomic.rs` 加 unix 分支**

```rust
#[cfg(not(windows))]
fn replace(src: &Path, dst: &Path) -> std::io::Result<()> {
    std::fs::rename(src, dst) // 同目录 rename 已是原子替换
}
```

**Step 3：单测**

`#[cfg(test)]` 里断言「写一半失败不破坏原文件」（用只读目录制造失败）。

**Step 4：Commit** — `feat(core): keystore-backed secrets and rename-based atomic writes`

### Task A1.4：Compose 骨架（3 个 tab，假数据）

**Files:**
- Create: `android/app/src/main/java/cn/zly/threadline/TlApp.kt`
- Create: `android/app/src/main/java/cn/zly/threadline/CoreService.kt`
- Create: `android/app/src/main/java/cn/zly/threadline/ui/AppScaffold.kt`
- Create: `.../ui/apps/AppsScreen.kt`、`ui/tunnels/TunnelsScreen.kt`、`ui/settings/SettingsScreen.kt`

**Step 1**：`CoreService`（`startForeground` + 常驻通知）里 `init(data_dir)`；UI 用 `StateFlow` 投影核心状态。
**UI 不读文件、不建 SSH 会话。**

**Step 2**：三个 tab 先接**假数据**（与 `tmp/proto/android-ui.html` 同构：应用磁贴 / 隧道会话卡 / 设置），
先把布局与信息层次钉死；真实数据要等 A1.5 的导入通道进来。

**Step 3**：验收——装机后能切 3 个 tab，应用页是磁贴网格，无 ANR，旋转不丢 tab。

**Step 4：Commit** — `feat(android): three-tab shell with fake data`

### Task A1.5：导入通道（两条路 + 凭据解密）

**这是本阶段最大的一块**：手机端「只消费」全靠它，界面里所有数据都从这条通道进来。

> **实施修订（2026-11-23，已落地文件通道）**
> 1. **改位置**：解密/合并放 `tl-core`——`foundation/bundle.rs`（格式 + Argon2id + AES-GCM + gzip）与
>    `business/mobile_import.rs`（预览 + 作用域替换）。原稿写 `crates/tl-mobile/src/import.rs` 违反
>    「门面零规则」（A5 的 R7 专拦这个），门面只留 `preview_bundle` / `apply_bundle` 两个映射。
> 2. **改错误分类**：`WrongPassphrase` 与 `AuthFailed` 合并成 `AuthFailed`。GCM 认证只给「这组密钥+密文
>    不成立」一个结论，密码学上分不开是口令错还是被改了一个字节；分开报只是给用户假信息。
>    界面文案：**「口令不对，或文件已损坏」**。`newer_version` / `not_a_bundle` / `corrupted` 仍各自独立。
> 3. **包不带图标**：`BundleForward` 无 `icon`，手机磁贴用首字（首版压包体，后续加字段即可兼容）。
> 4. **扫码通道顺延到 2026-11-24（已完成）**：2026-11-23 本机外网不可达（直连与代理均 000），
>    相机与条码依赖下不来，先落文件通道；次日外网恢复后补上，接口与包格式如本节所定未变。
> 5. **取包也放核心**（2026-11-24）：`share_lan::fetch` 拆成 `fetch_bytes` + `fetch`（base64 包装），
>    门面导出 `fetch_share_bundle(address) -> bytes`。Kotlin 侧不写第二套 HTTP，
>    「私网 / 5 秒 / 4 MB / octet-stream / TLMB」判据只有一份；明文请求不过 WebView，
>    也就不受 `usesCleartextTraffic="false"` 影响。界面只做**形状识别**（`http://` = 地址、
>    归一化 32 位 = 口令），扫错码留在扫码页继续扫。
> 6. **ML Kit 用 bundled 变体**：`com.google.mlkit:barcode-scanning`（模型进 APK），
>    不用需要 GMS 下载模型的 unbundled 版本——国内 ROM 多数没有 GMS。
>    代价是 debug APK 15.47 → 27.11 MB。

**Files:**
- Create: `crates/tl-protocol/src/bundle.rs`（包内明文契约 + 预览/结果结构）
- Create: `crates/tl-core/src/foundation/bundle.rs`（`seal` / `open` / 口令规范化）
- Create: `crates/tl-core/src/business/mobile_import.rs`（差异预览 + 作用域替换）
- Create: `android/.../ui/import/ImportScreen.kt`（文件通道；`ScanScreen.kt` 待扫码依赖可用后加）
- Modify: `crates/tl-core/src/models/server/mod.rs`（`upsert_imported`）

**Step 1：载荷与解密（先写 Rust，宿主上跑单测）**

```
明文 = gzip(JSON: ProfileDocument + credentials[])
载荷 = 版本(1B) ‖ salt(16B) ‖ nonce(12B) ‖ AES-256-GCM 密文+tag
key  = Argon2id(口令, salt, m=64MiB, t=3)
```

单测三条必须过：正确口令解得开；**错误口令返回 `WrongPassphrase` 而不是 panic**；
**改一个字节必须 `AuthFailed`**（GCM 认证标签生效）。

**Step 2：局域网二维码**

- 扫码（CameraX + ML Kit）→ 得到 `http://<ip>:<port>/s/<token>`
- **校验 host 必须是私有网段**（`10./172.16–31./192.168.`），否则拒绝——防扫到公网地址把包发出去
- `GET` 下载：超时 5 秒、体积上限 4 MB、只接受 `application/octet-stream`

**Step 3：文件导入**

- `ACTION_OPEN_DOCUMENT` 选 `.tlmobile`，先校验 magic `TLMB`，再走 Step 1 同一套解密
- 文件头版本号不认识 → 明确提示"这个文件来自更新的版本"，不说"文件损坏"

**Step 4：合并落盘（作用域替换，见设计文档）**

- 包里出现的 `server_id` → 该服务器与其服务列表**整体替换**
- 包里没出现的 → 本地保留
- 凭据用 Keystore 重新加密后落盘；同 id 覆盖时先删旧凭据

**Step 5：验收**

- 桌面出地址码 → 手机扫 → 再扫口令码（自动填入）→ 3 秒内应用页出现磁贴
- 错口令：停在扫码页给"口令不对"，**不留半完成状态**
- 同一份包导入两次：第二次提示"已更新"，服务不重复
- 断网时扫通道①的码：明确说"连不上这台电脑，确认在同一 WiFi"，而不是转圈

**Step 6：口令获取（两条通道共用）**

- **扫口令码**：复用 Step 2 的扫码器，识别到 32 个 base32 字符即当作口令
- **粘贴**：一个输入框，接受带不带连字符的 32 字符
- **口令先存内存**：扫到口令时文件可能还没到，反之亦然——两者任一到齐即触发解密
  （对应设计文档「顺序可以反」）

**Step 7：预览确认（不能省）**

解密成功不立刻写盘，先算差异并展示「新增 N 台 / 覆盖 M 台（列名字）/ 保留 K 台」+
「⚠ 覆盖不可撤销」+「将被断开重连的会话」，用户确认后才落盘。

**Step 8：Commit** — `feat(android): import configuration over lan or file`

### Task A1.6：桌面端「配置迁移」（4 个动作）

**这是手机侧 A1.5 的对面**——没有这一项，A1.5 的扫码验收无从联调。

**Files:**
- Modify: `src/views/SettingsView.vue`（拆出独立面板「配置迁移」）
- Create: `src/components/MigrationPanel.vue`（4 个动作）
- Create: `src/components/ShareLanDialog.vue`（地址码 / 口令码 / 状态机）
- Create: `src/components/ExportMobileDialog.vue`（导出 + 点击才显示口令）
- Create: `src/components/ImportPreviewDialog.vue`（新增 / 覆盖 / 保留 + 确认）
- Modify: `crates/tl-core/src/business/profile.rs`（`export_mobile_bundle`）
- Create: `crates/tl-core/src/business/share_lan.rs`（临时 HTTP 服务）

**Step 1：出包（Rust，凭据不出核心）**

`export_mobile_bundle(server_ids, forward_ids, include_credentials) -> (bytes, passphrase)`：
读凭据明文 → gzip → Argon2id(`m=64MiB, t=3`，**固定参数**) → AES-256-GCM → `TLMB` 头。
**凭据明文不返回前端**，前端只拿 `(bytes, passphrase)`；口令由核心随机生成 32 字符 base32。

**Step 2：4 个动作的面板**

按设计文档「配置迁移」节：从文件导入 / 从局域网地址导入 / 导出配置到文件 / 分享配置到局域网。
「包含登录凭据」对第 3、4 项都生效；**无论是否含凭据都加密**。

**Step 3：分享到局域网（临时服务）**

绑局域网 IP + 随机端口；`id` 16 字节随机（32 hex）；`GET /s/<id>` 返回密文，**取走一次即失效**；
返回成功后 emit 一次事件（`share:scanned`）→ 前端从地址态切口令态（60 秒）；
关闭对话框立即停止监听；5 分钟无操作自动关窗。

**Step 4：口令展示（两处时机不同）**

- 第 3 项：**文件保存成功后**才出现「显示口令」按钮，**点击才展开**二维码 + 文本 + 复制；
  未点击就关窗要拦一次（提示该文件将无法打开）
- 第 4 项：地址 + 二维码 + 复制地址同时给；被访问后切口令码 + 文本 + 复制；
  可**提前**「重新生成」，每次地址都不同，旧地址立刻 404

**Step 5：导入（第 1、2 项）**

选文件 / 粘地址 → 取包 → **粘贴口令（不扫码、不相册）** → 解密 → **预览差异** → 确认 →
按作用域替换合并；被覆盖且正在运行的会话提示「将断开并重连」。

**Step 6：验收**

- 桌面分享 → 手机 A1.5 扫码导入成功（联调打通）
- 同网电脑 B 粘贴地址 → 触发 A 切口令态 → 粘贴口令 → 预览 → 导入成功
- 桌面导出文件 → 手机走文件导入成功（**与网络无关**）
- 关闭分享对话框后端口立即释放（无常驻监听）

**Step 7：Commit** — `feat(desktop): configuration migration with lan share and encrypted export`

---

## 阶段 A2：只读界面（应用磁贴 / 隧道 / 网络位置）

> **手机端只消费**：没有「新建服务器」、没有「编辑转发」、没有「填密码」的界面。
> 这条砍掉了初版计划里的「新建 / 编辑 + 主机密钥确认」（**该编号已废弃、不再复用**）——凭据随导入包进来，
> 指纹也随包带过来。

### Task A2.1：应用磁贴

**Files:** `ui/apps/AppsScreen.kt`、`ui/apps/Tile.kt`

**Step 1**：磁贴 = `in_app = 开` 的服务，排序按 `app_order`；副标题显示**远端目标** `host:port`
（不显示 `127.0.0.x`——那是实现细节）。
**Step 2**：点磁贴 → 该服务所在会话未连则先连（磁贴转「连接中」）→ 就绪后进浏览器；失败就地显示原因。
**Step 3**：长按 → 底部菜单「打开 / 复制本地地址」（只有这两项）。
**Step 4**：缺当前网络位置入口 → 磁贴置灰 + 红点，点击给一句解释（不静默失败）。
**Step 5**：空状态 = 「扫桌面二维码导入」大按钮。
**Step 6：Commit** — `feat(android): app tiles that bring their tunnel up`

### Task A2.2：隧道页

**Files:** `ui/tunnels/TunnelsScreen.kt`

**Step 1**：按服务器分组（1:1），卡头 = 名称 + `user@host:port`（**当前模式对应的入口**）+ 指纹摘要 + 状态徽标 + **会话级开关**。
**Step 2**：卡内列服务：状态点 + 名称 + `host:port`，**只读**（没有服务级开关）。
**Step 3**：开关走门面 `start_tunnel` / `stop_tunnel`；断线由核心 `keeper` 自动重退避，UI 只显示状态。
**Step 4**：右上角常驻「导入 / 同步」图标（点开二选一：扫二维码 / 从文件导入）。
**Step 5**：卡头长按（或卡内「…」）提供「解除导入」：二次确认，连带删除该服务器的会话、服务与本地凭据
（同步语义里不删整台服务器，只能从这里删）。
**Step 6**：真机验证：飞行模式 30 秒 → `backoff` → `running`，恢复的是掉线前在跑的那批。
**Step 7：Commit** — `feat(android): session-level tunnel switches`

### Task A2.3：网络位置开关（内网 / 外网）

**Files:** `ui/common/NetworkModeSwitch.kt`

**Step 1**：`内网 [ ○ ] 外网` 开关，应用页标题栏与隧道页各一个，同一状态、两处同步
（比会话开关小一号、紫色，避免混淆）。
**Step 2**：切换 → 断开所有在跑的会话 → 按新 `EndpointKind` 重连 → 写客户端 prefs。
**Step 3**：某台缺该入口 → 不可用 + 提示，**不静默回退**（用户以为连上了、实际走另一条路径是最坏的）。
**Step 4：补偿（去掉 Auto 的代价）**：连接超时的提示里带**「切到外网 / 切到内网」按钮**，
不让用户自己去标题栏找开关。
**Step 5**：验收——外网模式下列表的「公司跳板」（只配了 wan）可用、切到内网变灰并提示原因。
**Step 6：Commit** — `feat(android): global lan/wan switch with dual endpoints`

---

## 阶段 A3：内置浏览器

### Task A3.1：WebView 宿主（单页单实例）

**Files:** `ui/browser/BrowserScreen.kt`、`ui/browser/BrowserHost.kt`

**Step 1**：**只保留一个 WebView**，切换服务直接 `loadUrl` 新地址（不做多标签、不保留页面状态）。
离开页面时 `pauseTimers`，别在后台渲染。
**Step 2**：禁用 `shouldInterceptRequest`（拦不住 WebSocket）；开启 `javaScriptEnabled`、`domStorageEnabled`、
`mediaPlaybackRequiresUserGesture=false`（noVNC 需要）、`mixedContentMode` 保持默认。
**Step 3**：返回键先 `goBack()`，已在首页则关闭浏览器回应用页。
**Step 4**：地址栏只读（点了提示"本地入口地址，不可编辑"），右侧刷新按钮重载当前地址。
**Step 5：Commit** — `feat(android): single-webview browser for app services`

### Task A3.2：回环地址自动分配

**Step 1**：`in_app = 开` 的服务**导入时**就分配一个独立 `127.0.0.x`（复用 `domain_host_for` 的池子）。
池空 → 明确报错，**不静默回落到 `.1`**（回落就等于两个面板共享 cookie，登录态会互相顶掉）。
**Step 2**：`in_app = 关` 的服务仍监听 `127.0.0.1:<port>`，端口唯一性规则与桌面一致。

**Step 3：明文白名单必须跟着分配池走**

`network_security_config` **不支持 CIDR**，只能逐条写 IP。所以分配池上限是多少，白名单就要列多少条
（`127.0.0.1`–`127.0.0.254`）。漏列的表现是**白屏且无报错**，极难排查。

- 若逐条枚举太丑：改为运行时用 `WebView.getSettings().setMixedContentMode` + 在 `shouldInterceptRequest` 之外
  的路径放行（**不要**因此引入请求代理，那会拦不住 WebSocket）
- 验收：把服务分配到 `.2` / `.3` / `.9` 各打开一次，都不出现白屏

**Step 4**：验收——两个面板分别用 `127.0.0.2` / `127.0.0.3` 打开，各自登录后回到对方页面，
**登录态互不影响**（这是本设计的核心价值，必须真机验证）。
**Step 5：Commit** — `feat(android): assign a loopback alias per app service`

---

## 阶段 A4：生存能力

### Task A4.1：通知与进程恢复
**Step 1**：`START_STICKY` + 通知里的「停止全部」动作。
**Step 2**：`adb shell am kill` 后 10 秒内服务重建、已启用转发自动恢复。

**A4.1 通知实现记录（2026-12-21）**

- HyperOS / MIUI 折叠通知不渲染普通 `addAction`；自定义 `RemoteViews` 通知又会被系统通知过滤折叠进「更多通知」（原生 `canCustomFold` 要求 `contentView != null`），且 Android 17 SystemUI `validateView` 要求自定义视图树内存在 `notification_main_column`（缺失直接丢弃通知）——自定义布局方案放弃并移除。
- 最终用标准 `Notification.Builder` + `Notification.MediaStyle().setShowActionsInCompactView(0)`：紧凑视图直接显示 action 图标按钮（`android:id/action0`，`content-desc=停止全部`，红色电源矢量 `ic_notification_stop`），折叠态即可点击；`setCategory(CATEGORY_SERVICE)`；`setOnlyAlertOnce(true)`。
- 渠道换新 id `threadline.core.v2`（`IMPORTANCE_DEFAULT`、静音、不震动、无角标），并删除旧 `threadline.core`（LOW，应用无法提升既有渠道重要性）。
- 实测：折叠态卡片正常显示、不在「更多通知」；用户点击日志 `通知栏停止全部：停了 1 个会话`，摘要变 `0 / 31`。系统会统一给紧凑按钮图标着色，红色填充与 `setColor` 均不改变图标颜色。

### Task A4.2：Doze 与厂商后台
**Step 1**：检测「电池优化」未豁免时给一条可点提示，跳系统设置（**不静默申请**）。
**Step 2**：连续断线 3 次时在列表顶部给「可能是后台限制」的说明，带 `last_error`。

### Task A4.3：日志
**Step 1**：`filesDir/logs/mobile-YYYYMMDD.log`，设置页「导出」走 `FileProvider`（不发网络）。
**Step 2：Commit** — `feat(android): survive backgrounding and export logs`

**A4.3 执行记录（2026-11-24，与可观测性第 5 项同批）**

- **落盘位置改为 `<data-dir>/logs`**（`filesDir/core/logs`），核心写 `core-YYYY-MM-DD.log`、
  App 写 `mobile-YYYY-MM-DD.log`，与桌面同一布局；原计划的 `filesDir/logs/mobile-YYYYMMDD.log`
  作废——导出要合成一份，同目录只需扫一处。设计见
  `2026-11-24-observability-logging-design.md` §11。
- **核心日志此前在安卓上全部丢失**：`tl-core` 的 tracing 只在桌面 `main.rs` 装配，手机不跑它。
  现在 `tl_mobile::init` 调 `foundation::logging::init_file`（只写文件、固定 info 级别），
  `clock::now_local()` 的安卓分支走 `libc::localtime_r`（本地日期切文件）。
- **App 侧**：`log/LogFiles.kt`（纯件，12 项 JVM 单测）+ `log/TlLog.kt`（文件 + logcat，
  IO 失败吞掉）；`AppDirs` 收敛目录口径。
- **界面**：设置 → 诊断 → 日志页（核心 / App 双来源、文件 / 行数、3 秒刷新、导出），
  导出合并成一份 txt 经 FileProvider 系统分享；无日志时明确提示、不产生空文件。
- **验证**：`cargo ndk -t arm64-v8a` 通过；`gradlew :app:testDebugUnitTest` 12 项、
  `:app:assembleDebug` 28.38 MiB、`:app:assembleRelease` 24.76 MiB（未签名）；
  arm64 `.so` 8.01 → 10.39 MiB（tracing-subscriber 首次真正链接，A5 可再收）。
- **待真机**：TESTPLAN 第十三节 A-41…A-47。

---

## 阶段 A5：门禁与验收

### Task A5.1：msocheck 覆盖 `tl-mobile`

**Files:** `tools/msocheck/msocheck.mjs`
**Step 1**：`SRC_DIRS` 增加 `join(ROOT, 'crates', 'tl-mobile', 'src')`。
**Step 2**：新增 R7（门面不得藏规则）：`tl-mobile` 源码里禁止出现 `crate::models::*::internal`、禁止 `if` 里出现
`state ==` 之类的状态判定（用正则限定：`internal`、`bail!` 之外的 `match ... state` 形态）。
**Step 3**：`node tools/msocheck/msocheck.mjs --selftest` 与全量检查均绿。
**Step 4：Commit** — `chore(msocheck): cover the mobile facade with r7`

### Task A5.2：`verify.ps1` 增两关

```powershell
Step 'cargo ndk (arm64)' { & $cargoNdk -t arm64-v8a -o tmp\data\jniLibs build -p tl-mobile --release }
Push-Location (Join-Path $root 'android')
try { Step 'gradle unit tests' { cmd /c 'gradlew.bat :app:testDebugUnitTest' } } finally { Pop-Location }
```

Expected: 全绿；`verify.ps1` 仍是 ASCII-only（Windows PowerShell 5.1 读 ANSI）。

### Task A5.3：文档收口

- `docs/TESTPLAN.md`：按本计划「验收」12 条 + 设计文档「验收」7 条逐条落成可判定项。
- `AGENTS.md`：两进程说明补一句「安卓端不跑 HTTP 控制面，核心以库形式进程内运行（CAW 偏离，见设计文档）」。
- `docs/TODO.md`：A0–A5 完成项整条搬进 `DONE.md`。
- **Commit** — `docs(android): record the client's acceptance and caw deviation`

---

## 验收（与设计文档一致，不另立标准）

**导入**

1. 同网：桌面出地址码 → 手机扫 → 再扫口令码（自动填入）→ 3 秒内出现磁贴。
2. 外网：桌面导出 `.tlmobile` → 微信传手机 → 扫口令码 → 导入成功，磁贴与服务齐全。
3. 错口令：停在原页面并提示「口令不对」，**不留半完成状态**；同一份包导入两次提示「已更新」，服务不重复。

**连接**

4. 经公网（外网模式）连上家里 sshd，磁贴点开即进内置浏览器并加载出页面。
5. 断网 30 秒恢复后自动回到 `running`，恢复的是掉线前在跑的那批。
6. 服务器返回的指纹与**导入包里记录的**不一致 → 拒绝连接并提示（手机端不做 TOFU 确认，
   包里的指纹就是信任锚——它在桌面端核对过）。
7. 内网 ⇄ 外网开关：切换后所有会话断开并按新入口重连；缺该入口的服务器置灰并说明原因，**不静默回退**。

**浏览与共存**

8. 两条服务分别用 `127.0.0.2` / `127.0.0.3` 打开，各自登录后回到对方页面，**登录态互不影响**。
9. 第三方 App 与系统 Chrome 能连 `127.0.0.x:port`（B 档语义，有意为之）。
10. 息屏 30 分钟隧道仍在；杀进程后从通知回来状态一致。

**工程**

11. `scripts/verify.ps1` 全绿（含 R1–R7、NDK 交叉编译、Gradle 单测）。
12. **release 包不含** `TlAccessibilityService` / `ControlServer`（A5 门禁，debug-only）。

## 风险与退路

| 风险 | 触发点 | 退路 |
|---|---|---|
| `ring` 编不过 NDK | A0.1 | 换 `aws-lc-rs`；再不行翻案 sshj（A1 改纯 Kotlin） |
| UniFFI/JNA 落地问题 | A0.2 | 用 `jna@aar`；绑定生成改 `--library` 模式；最差退手写 JNI |
| `127.0.0.5` 绑不上 | A0.3 | 记为首发限制，退回单一 `127.0.0.1`（cookie 隔离改为"面板各自退出登录"人工规避） |
| 厂商 ROM 杀后台 | A4 | 前台服务 + 电池优化引导 + 失败原因可见，不承诺"永不掉线" |
| `tl-core` cfg 分流撕出编译错误 | A1.1 | 一次只 gate 一个模块，`cargo check --target` 每步都跑 |

---

## 执行记录（2026-11-19 首次落地）

**已发生的事实，后续执行者直接采信，不要重新踩**：

1. **`tl-core` 在安卓下只有一处硬阻塞**：`foundation/secret.rs` 的 `compile_error!`。把 DPAPI 的实现整块留在
   `cfg(windows)`、给 `cfg(target_os="android")` 一个**明确返回 Err** 的分支（不写明文兜底）之后，
   `cargo ndk -t arm64-v8a check -p tl-core` 一次过，`interface`（axum）/ `hosts` / `registry` / `atomic` 都不需要额外 gate。
   所以 A1.1 的 cfg 面比设计预估的小得多；真正的缺口只剩 Keystore 桥与 `atomic.rs` 的 unix 分支。
2. **UniFFI 的 Error 变体字段不能叫 `message`**：会与 Kotlin `Throwable.message` 撞车，
   生成的 `FfiConverter` 里报 `Overload resolution ambiguity between candidates: val message: String`（编译期，不是运行期）。
   统一改用 `reason`。
3. **`cargo-ndk` 4.x 的 `cargo-ndk.exe` 不能直接执行**（会打印 "This binary may only be called via `cargo ndk`"），
   必须写成 `cargo ndk -t arm64-v8a -o <dir> build -p tl-mobile --release --lib`。
   带 `--lib` 是为了不把 `uniffi-bindgen` 这个 bin 也编进安卓目标。
4. **本机工具链走的是免安装路线**（不装 Android Studio、不触发 UAC）：JDK 17 用 zip 解压到 `D:\ruanjian\jdk17`，
   `cmdline-tools` 解压到 `%LOCALAPPDATA%\Android\Sdk\cmdline-tools\latest`，再 `sdkmanager` 装
   `platform-tools` / `platforms;android-35` / `build-tools;35.0.0` / `ndk;27.2.12479018`；Gradle 8.10.2 解压在 `D:\ruanjian\gradle`。
   `sdkmanager --licenses` 在 PowerShell 管道里喂 `y` 不生效（仍报 "8 of 8 licenses not accepted"），
   直接写 `%ANDROID_HOME%\licenses\android-sdk-license`（三行 SHA1）后 `sdkmanager` 才肯非交互安装。
5. **`.so` 不进源码树**：`cargo ndk -o tmp/data/jniLibs`，Gradle 用
   `sourceSets["main"].jniLibs.srcDirs(file("../../tmp/data/jniLibs"))` 指过去；`tmp/` 已被 gitignore。
6. **`libjnidispatch.so` 缺失的写法**：`implementation(libs.jna) { artifact { type = "aar" } }`（版本目录里 `jna = 5.14.0`）。
   构建产物 `app-debug.apk` 里能看到 `lib/arm64-v8a/libtl_mobile.so`（6.33 MB）与 `libjnidispatch.so`（0.16 MB）。
7. **UniFFI 生成的 Kotlin 绑定入库**（`android/app/src/main/java/uniffi/tl_mobile/tl_mobile.kt`），
   否则 clone 后 Gradle 直接编译失败；重生成命令见 Task A0.2 Step 2，参数照抄即可。

## A0 真机验证记录（2026-11-21，Redmi K70E / Android 16 / SDK 36 / arm64-v8a）

**结论：技术路线成立，A0 三项全过。**

| 验收 | 结果 |
|---|---|
| `.so` 经 JNA 加载 + UniFFI 调用 | ✅ logcat `tl-mobile 0.4.0 (aarch64)` |
| 首次连接核对主机密钥 | ✅ App 报出 `SHA256:b7oYvUZXEnf15wAJxyTcbSofKEHMTDk5QrdcBwDHl90`，与本机 `ssh` 握手抓到的逐字符一致 |
| `-L` 真转发 | ✅ `started 127.0.0.1:8123 state=running`；手机侧 `GET /` 拿到目标机 `HTTP/1.1 200` + 页面正文 |
| 回环别名 | ✅ `127.0.0.2` `127.0.0.5` 均可 bind；两条别名转发同时 `running` |
| WebView + cookie 隔离 | ✅ WebView cookie 库里是两条独立 host 记录，不需要独立进程/数据目录 |

**新踩的坑（后续直接绕）**：

1. **HyperOS 的「USB 安装」「USB 调试（安全设置）」都要 SIM 卡**，无卡时打不开：
   `adb install` 报 `INSTALL_FAILED_USER_RESTRICTED`；`pm install` 起初同样被拒，后来（同账号装过一次之后）
   自行放行，属于**不稳定通道**——真机迭代不能依赖它，可靠路径是 push 到 `/sdcard/Download` 后手动点 APK。
2. **没有「USB 调试（安全设置）」就没有 `input` 注入**：`adb shell input tap/text` 不可用，
   所有表单输入必须人工。**spike 界面因此改成「参数预填、只留密码」**——这条习惯要带到所有的真机调试脚本里。
3. **服务器是 OpenSSH 10.2p1 时，Windows 自带 `ssh-keyscan` 会报
   `choose_kex: unsupported KEX method sntrup761x25519-sha512@openssh.com`**（客户端太老，不认识后量子 KEX），
   但 `ssh` 本人握手正常；**russh 0.64 同样握手正常**——说明双方都退到了 `curve25519-sha256`。
   结论：手机端不需要实现 sntrup761，不必为此焦虑。
4. **断线不会被空闲检测到，但会被下一次活动检测到**：关 WiFi 后 `nc` 得 `Connection refused`（监听已被释放），
   说明 `serve_listener` 已返回、状态转 `error`；**没有自动重连**，因为重退避在 `business::tunnel_runner`，
   spike 没接。A1/A2 接 `Services` 时补上，并补测「飞行模式 30s → `backoff` → `running`」。
5. **`adb exec-out run-as <pkg> cat app_webview/Default/Cookies | base64`** 是验证 cookie 归属的可靠手段
   （debug 包可直接读私有目录，无需 root）。

## 调试通道：无障碍服务（2026-11-23，debug-only）

**动因**：这台 Redmi（HyperOS）的「USB 安装」「USB 调试（安全设置）」在无 SIM 卡时被系统禁用，
`adb shell input tap/text/keyevent` 一律抛 `SecurityException: Injecting input events requires INJECT_EVENTS`。
真机验证需要「点按钮、填密码」，所以加了一条免 root 的替代通道。

**实现**（文件都在 `android/app/src/main/java/cn/zly/threadline/`）：

| 文件 | 作用 |
|---|---|
| `TlAccessibilityService.kt` | 无障碍服务，`onServiceConnected` 时启动控制口 |
| `ControlServer.kt` | `LocalServerSocket("tl-control")`，行式 JSON：`ping` / `windows` / `dump` / `click` / `tap` / `setText` / `global` |
| `res/xml/accessibility_service_config.xml` | `canRetrieveWindowContent` + `canPerformGestures` + `flagRetrieveInteractiveWindows` 等 |

用法：`adb forward tcp:9099 localabstract:tl-control`，之后向 `127.0.0.1:9099` 写一行 JSON、读回一行 JSON。

**实测结论**（详细版见工作区 `docs/plans/2026-11-21-android-a11y-automation.md`）：

- 能读界面树（系统设置 10 节点 / 桌面 101 节点）、跨 App `ACTION_CLICK`、`dispatchGesture` 坐标点击、
  `ACTION_SET_TEXT` 写输入（写入后能读回同一字符串）、`GLOBAL_ACTION_BACK/HOME`；
- **硬限制**：`开发者选项` 这类系统窗口 `active+focused` 但 `getRoot()==null`，无障碍完全不可访问
  （`uiautomator dump` 反而能读，说明是无障碍权限模型隔离）；
- **易踩**：`service.windows` 里 `com.miui.home`（TYPE_SYSTEM, layer=2）排在 `active` 的 settings 之前，
  直接取 `windows.firstNotNullOfOrNull { it.root }` 会读到桌面并误判「页面不可访问」——必须按
  `rootInActiveWindow` → `isActive` → `isFocused` → 最大 `layer` 的 `TYPE_APPLICATION` 兜底；
- **易踩**：覆盖安装 APK 会清空无障碍授权（`Enabled services: {}`），行为不稳定（两次里一次清空）；
  `am force-stop` 后服务也不会自动恢复绑定；
- **A5 口子**：这些文件必须挪出 release 构建（`src/debug` 或 `debugImplementation`），否则商店包会带一个
  可被 adb 接管界面的服务。

## Task A1.0 执行记录（2026-11-23）

**做了什么**（协议 + 核心 + 导入导出透传，桌面 UI 留到下一步）：

| 层 | 改动 |
|---|---|
| `tl-protocol` | 新增 `EndpointKind { Lan, Wan }`（serde snake_case，`Default = Lan`）与 `ServerEndpoint { kind, host, port }`；`ServerDto` / `CreateServerRequest` / `ProfileServer` 加 `endpoints: Vec<…>`（`serde(default)`，空时不序列化、不落盘）；`PatchServerRequest` 加 `endpoints: Option<Vec<…>>`（`Some(vec![])` = 清空） |
| `tl-core` `models::server` | 创建/覆盖写入前 `normalize_endpoints()`：去空白、拒绝空主机与 `port == 0`、同一 `kind` 只留第一条并 `tracing::warn`（不阻断保存）；`endpoint_for(server, mode)` 纯函数选入口；`ServerStore` 持「当前网络位置」**内存态**（`set_endpoint_mode` / `endpoint_mode`，默认 `Lan`，不落盘）；`connect_params()` 一律经它取 `host:port` |
| `tl-core` `business::profile` | 导入 `create` 带 `endpoints`；`overwrite` 用 `Some(endpoints)` 整组替换（包没带就清空，符合「整台替换」语义） |
| 前端 | `api/types.ts` 加 `EndpointKind` / `ServerEndpoint` 与三处请求字段；`models/profile.ts` 导出时带 `endpoints`（空则省略）；`ProfileImportDialog` 导入时原样回传 |

**验收**：`cargo test`（core 285 / protocol 25）、`clippy -D warnings`、`fmt --check`、`vitest`（187）、
`vue-tsc + vite build`、`msocheck --selftest`(44) + 架构检查全绿；`src-tauri` 独立 workspace 亦能编译。

**四条语义与对应测试**：

1. 旧配置（无 `endpoints`）→ 两种位置都用 `host:port`，落盘不凭空多字段
   （`legacy_config_without_endpoints_still_connects_in_both_modes`、协议 `servers_without_endpoints_stay_readable`）；
2. 非空 → 按 `kind` 精确匹配（`endpoint_is_chosen_by_the_current_network_location`）；
3. 缺当前位置的入口 → 报错「这台服务器没有『外网』入口，请在桌面端补一条」，不静默回退
   （`missing_endpoint_for_current_location_is_refused_not_silently_falling_back`）；
4. 同一 `kind` 多条 → 取第一条（`duplicate_endpoints_keep_the_first_and_do_not_block_saving`）；
   另补 `endpoints_are_validated_and_replaceable` 与 `fingerprint_is_per_sshd_not_per_endpoint`。

**当时留的缺口（同日已补齐，见下节）**：`set_endpoint_mode` 起初没有调用方（核心 HTTP 接口与桌面开关在下一步），
因此默认恒 `Lan`、旧配置行为与实现前一致；手机端 A1.2 门面再把它导出去。

## Task A1.0 桌面侧执行记录（2026-11-23）

**做了什么**（用户在侧栏「所有转发」右侧标了红框，拍板「网络位置开关放这里」）：

| 层 | 改动 |
|---|---|
| `tl-protocol` | `SetEndpointModeRequest { mode }` / `EndpointModeResult { mode, reconnected, failed[] }` / `EndpointSwitchFailure { server_id, name, reason }` |
| `tl-core` `interface` | `PUT /api/v1/endpoint-mode`（顶层静态段，避开 `/servers/{id}`）；空核心返回 `reconnected: 0`，不假装重连过什么 |
| `tl-core` `business::tunnel_runner` | `switch_endpoint(server_id)`：先把在跑的转发记进 `paused` 并停监听 → `drop_session` 换掉会话（抽出来的私有方法，`disconnect_session` 同步复用）→ 按新入口 `connect_session`，成功就 `resume_paused_forwards`；失败把清单留在 `paused` 交守护重试，并把原因写到每条转发的 `last_error` |
| `tl-core` `business` | `Services::set_endpoint_mode`：先记位置；只重建**已连着**的会话（没连上的交给守护自然重试）；缺入口的服务器被断开并把原因写进 `session_error`；`previous == mode` 直接返回 0（幂等） |
| 前端 | `desktopPrefs` 加 `endpointMode`（`localStorage`，默认 `lan`，含非 store 读取器）；`serversApi.setEndpointMode`；侧栏 `快速呼出` 与导航之间加「内网 ⇄ 外网」二态开关（整行可点、外网紫 #a78bfa、轨道 34×18 比会话开关小一号）；启动 / 核心重启 / 切换三处推给核心，切换后按结果提示「重连 N 条」或逐条报原因；侧栏地址跟着当前位置显示（缺入口时显示「没有外网入口」而不是拿另一条冒充） |
| 服务器表单 | 「主机」下加「内网入口」「外网入口」（host + port），两条都空＝用主机端口；折叠/回显抽到纯件 `models/endpoints.ts`（`buildEndpoints` / `draftFromEndpoints` / `hasInvalidPort`），带一行说明「只填一条时另一边没有入口，不会退回上面的主机」 |

**验收**：`cargo test`（core 286 / protocol 25）、`clippy -D warnings`、`fmt --check`、`vitest`（192）、
`vue-tsc + vite build`、`msocheck --selftest`(44) + 架构检查全绿；`src-tauri` 独立 workspace 编译通过。

**新增测试**：`endpoint_mode_switch_reports_what_it_did`（接口级：切到 `wan` 返回 200 + `reconnected: 0`）、
`models/endpoints.test.ts` 5 项（空 / 单边去空白 / 双边各自端口 / 回显不虚构 / 非法端口）。

**真机项**：`docs/TESTPLAN.md` 第七节 E-01…E-07（重点：切换后「在跑的转发」全部恢复、缺入口不回退、
位置持久化与核心重启后重新推送）。

## Task A1.2 执行记录（2026-11-23）

**做了什么**（门面从「spike 只起一条转发」变成「持有核心服务集」）：

| 文件 | 改动 |
|---|---|
| `crates/tl-mobile/src/core.rs`（新） | `CoreHandle { runtime, services, data_dir }` + 进程级 `OnceLock`；装配 `CredentialStore` / `ServerStore` / `TunnelStore` / `RuntimeStore`（`run_mode = Manual`、`identity = user:android`）→ `Services::new`；`init` 幂等 |
| 同上（导出） | `data_dir` / `list_servers` / `list_tunnels` / `start_tunnel` / `stop_tunnel` / `set_endpoint_mode` / `subscribe(CoreListener)`；**不导出 `create_*` / `patch_*`** |
| `crates/tl-mobile/src/api.rs` | 三个 `uniffi::Record`：`ServerInfo`（含 `endpoint_lan` / `endpoint_wan` 已格式化成 `host:port`）、`TunnelInfo`（含 `state` / `last_error` / `app_order`）、`EndpointSwitch { mode, reconnected, failures }` |
| `crates/tl-mobile/src/forward.rs` | `state_word()` 挪进 `core.rs` 共用，spike 的 `start_forward` 保留（A5 再决定去留） |
| `crates/tl-core/src/lib.rs` | `interface` 改为 `#[cfg(not(target_os = "android"))]`——手机的 core 不跑 HTTP 控制面 |
| `android/…/uniffi/tl_mobile/tl_mobile.kt` | 按 NDK 产物重新生成（`cargo run -p tl-mobile --bin uniffi-bindgen -- generate --library target/aarch64-linux-android/release/libtl_mobile.so --language kotlin --out-dir android/app/src/main/java`） |

**验收**：`cargo test`（core 286 / protocol 25 / mobile 2）、`clippy -D warnings`、`fmt --check`、msocheck 全绿；
`cargo ndk -t arm64-v8a build -p tl-mobile --release` 通过；`gradlew :app:compileDebugKotlin` 与 `:app:assembleDebug`
均通过（debug APK 15.47 MB，arm64 `libtl_mobile.so` 8.01 MB）。新增单测
`facade_reads_the_data_dir_and_maps_records`：直接往数据目录写 `servers.json` / `tunnels.json`，验证
「磁盘 → Kotlin 形状」这条链（入口格式化、`needs_credential`、状态词 `stopped`、切位置幂等、非法位置报错）。

**踩到的点**：

1. **只能有一个 `#[test]`**：`CORE` 是进程级 `OnceLock`，`init` 全局只生效一次；多测试并行会互相踩。
2. `TunnelDto` 的 `auto_start` **没有 serde 默认值**，测试夹具必须显式给；其余字段都有默认，所以夹具用 JSON 建
   （手写结构体只会把测试和字段增减绑死）。
3. UniFFI 0.32 的函数名是 **camelCase**（`listServers` / `setEndpointMode`），`init` 生成成 ``fun `init` ``；
   回调接口是 `CoreListener`，Kotlin 侧实现 `changed()` 即可。
4. 绑定**必须**从 NDK 产物生成：宿主的 `target/debug/*.dll` 不是 ELF，`--library` 读不了。
5. 体积：A0 只有数据面（6.33 MB `.so` / 7.43 MB APK）；接上 `Services` 后 8.01 MB / 15.47 MB。
   摘掉 `interface` 只省 0.24 MB——大头是 `tl-core` 的 models/business 与 JNA。**A5 需要单独做体积收口**
   （strip / `opt-level = "z"` / 只发 arm64 / 视情况裁 axum 之外的未用依赖）。

## Task A1.3 执行记录（2026-11-23）

**做了什么**（凭据加密在安卓上真正可用；`atomic.rs` 的 unix `rename` 分支此前已在）：

| 层 | 改动 |
|---|---|
| `tl-core` `foundation/secret.rs` | 平台无关的 `KeystoreBridge { seal, open }` 契约（放这里而不是安卓专属，是为了让门面适配器在宿主上也能编译与单测）；安卓 `imp` 持 `OnceLock<Box<dyn KeystoreBridge>>`，`install` / `installed`，**没有桥就 `Err`，绝不落明文**；`keystore_installed()` 桌面恒 `true` |
| `tl-mobile` `api.rs` | `#[uniffi::export(callback_interface)] trait KeystoreCipher { seal, open }`（返回 `Result<_, MobileError>`） |
| `tl-mobile` `core.rs` | `CipherBridge` 适配器（`cfg(any(android, test))`，纯转发 + 错误原文映射）；`installKeystore(cipher)`（重复安装报错：换主密钥等于旧密文全废）；`init` 在安卓上先查桥，没装直接报「先调 installKeystore(cipher) 再 init(dataDir)」 |
| `tl-mobile/Cargo.toml` | 加 `anyhow`（适配器把 `MobileError` 翻成 `anyhow::Error`，`tl-core` 侧只认 `anyhow`） |
| `android/…/KeystoreCipherImpl.kt`（新） | Keystore 持 AES-256-GCM 主密钥（别名 `threadline.credentials`，`setKeySize(256)`、`ENCRYPTION_PADDING_NONE`）；密文布局 `nonce(12) || 密文+tag`；主密钥 `by lazy` 只加载一次，每次调用各建 `Cipher`（非线程安全）；失败抛 `MobileException.Failed`（含「主密钥可能已被系统作废，需重新导入配置」） |
| Kotlin 绑定 | 从 NDK 产物重生成，`KeystoreCipher` / `installKeystore` 均在；`gradlew :app:compileDebugKotlin`、`:app:assembleDebug` 通过（debug APK 15.51 MB） |

**验收**：`cargo test`（core 286 / protocol 25 / mobile 3）、clippy `-D warnings`、fmt、msocheck 全绿；
`cargo ndk … build -p tl-mobile --release` 与 `gradlew :app:assembleDebug` 通过。

**新增测试**：`cipher_bridge_forwards_and_keeps_the_reason`（假 cipher：密文≠明文、可还原；失败时错误原文带出去）。

**顺序约束（写进代码注释与测试计划 M-08）**：`installKeystore(...)` **必须先于** `init(dataDir)`——
凭据文件读写都经它，装晚了 `init` 直接报错；重复安装直接拒绝，不静默换主密钥。

**踩到的点**：

1. 适配器只在安卓与测试里存在，宿主普通构建里 `use ... KeystoreCipher` 会报 unused import → 该 `use` 单独加
   `#[cfg(any(target_os = "android", test))]`。
2. UniFFI 回调返回 `Result` 时，Kotlin 侧方法带 `@Throws(MobileException)`；**不要**从回调里抛原生异常
   （会走到 unexpected 分支），一律构造 `MobileException.Failed`。
3. Keystore 密钥被系统作废（改锁屏/恢复出厂）时只能「解不开」，不能重建密钥后假装成功——否则旧密文会被
   当成「空凭据」悄悄丢掉。解密失败一律上抛，由核心标「凭据不可读」。
