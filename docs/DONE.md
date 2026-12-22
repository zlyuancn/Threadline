# DONE（已完成台账）

> 只增不改。收口时从 `TODO.md` 整条搬入，带完成日期、门禁结果与详情指针。

## 2026-12-22 发布 v0.6.0（Android 首次随 Release 发布）

- **版本**：`0.6.0`，提交 `b118f0c`，tag `v0.6.0` 已推送；`main` 从 `494d481` 前进到 `b118f0c`。
  同步位置：`package.json`、根 `Cargo.toml`、`src-tauri/Cargo.toml`、`src-tauri/tauri.conf.json`、
  `android/app/build.gradle.kts`（`versionName 0.6.0` / `versionCode 7`），两份 `Cargo.lock` 由 cargo 更新。
- **背景**：0.5.0 虽已落地 Android 端，但 Release 只有 Windows 包、README / CHANGELOG 也没说支持 Android；
  用户指出后拍板（决策 `docs/decisions/0007-android-public-signing-key.md`）：用仓库内公开密钥签名、
  Android 版本号与桌面统一、下一个版本带安卓。
- **改动**：
  - 生成公开签名密钥 `android/signing/threadline-release.keystore`（PKCS12 / RSA 2048 / 别名 `threadline`），
    `android/app/build.gradle.kts` 增加 `signingConfigs.release` 并接到 `buildTypes.release`。
  - `.github/workflows/release.yml` 的 build job 增加：JDK 17 → NDK 27.2.12479018（缺失时 sdkmanager 安装）→
    `rustup target add aarch64-linux-android` + `cargo-ndk 4.1.2` → `cargo ndk -t arm64-v8a -o tmp/data/jniLibs build -p tl-mobile --release --lib` →
    `gradlew :app:assembleRelease` → 产出 `Threadline_<版本>_arm64.apk`、计入 `SHA256SUMS.txt` 并附到 Release。
  - `README.md` / `README.en.md` 徽章与功能介绍加 Android，新增 Android 安装与配置迁移步骤、FAQ
    （日志位置更新、公开签名说明）、Android 源码构建说明；`CHANGELOG.md` 0.6.0 节；`scripts/release-footer.md`
    Android 包说明；`scripts/README.md` 补发布脚本索引；`docs/TODO.md` 安卓发版状态与 `AGENTS.md` 当前状态同步。
- **门禁**：`bash scripts/verify.sh` → `Local gate GREEN.`（EXIT 0）；本机另跑
  `android/gradlew.bat :app:assembleRelease` 通过，`apksigner verify --print-certs` 显示
  `CN=Threadline, OU=Release, O=zlyuancn, C=CN`（SHA-256 `1512f9bc…`），`aapt2` 读出
  `versionCode='7' versionName='0.6.0'`，APK 26,455,852 字节。旧 debug 签名测试包与新密钥不同，需先卸载。
- **发布**：Release 流水线 run `50971604156`（tag 触发）in_progress；`main` 推送同时触发 CI，完成后核对。

## 2026-12-22 发布 v0.5.0

- **版本**：`0.5.0`（语义化版本，自 `0.4.2` 起含新功能），提交 `c0d8a97`，tag `v0.5.0` 已推送；
  `main` 从 `48887bb` 前进到 `c0d8a97`。版本号同步：`package.json`、根 `Cargo.toml`、`src-tauri/Cargo.toml`、
  `src-tauri/tauri.conf.json`，两份 `Cargo.lock` 由 cargo 自动更新。
- **内容**（自 `v0.4.2` 起 40 个提交，Android 端未发版不随桌面版发布，其余文档/脚本/测试提交不计）：
  - 新增：服务器「内网 / 外网」双入口与侧栏网络位置切换 `2e42237` / `904ff03`，隧道表单两栏入口与地址跟随 `bb34bc7`；
    配置迁移 `.tlmobile`（导出 / 导入 / 局域网分享，旧 `.threadline` 入口下线）`2dc06cb`；
    可观测性日志（核心按天落盘、助手日志轮转、日志页双来源与导出、接口与业务打点）`fce616d`…`bf71c63`。
  - 修复：管理页采集超时与过期响应 `de2cb92` / `1e1d94e`，面板闪烁 `a76d2b8`，域名网关连接泄漏 `1c19b61`，
    按服务器的会话 / 入口锁 `8d208e2`。
- **门禁**：`bash scripts/verify.sh` → `Local gate GREEN.`（两套 workspace fmt/clippy/test、前端 191、vite build、
  msocheck、Android 交叉编译与 Gradle 单测）。跑门禁前停掉了本机正在运行的 Threadline / tl-core。
- **发布**：Release 流水线 run `50964973839`（tag 触发）已排队；正文由 `release-notes.ps1` 从 `CHANGELOG.md` 0.5.0 节生成。

## 2026-12-21 安卓通知栏折叠态「停止全部」紧凑按钮（A-17 点击通过）

- **背景**：A-17 通知摘要与动作早先已通过，但 HyperOS 折叠态不显示 `addAction` 按钮，真机点击验证一直未做；用户要求「在通知栏增加停止按钮」。
- **排查结论**（反编译 `MiuiSystemUI.apk` + 真机实验）：① MIUI 折叠逻辑 `FoldCoordinator` / `MiuiBaseNotifUtil.generateInnerNotifBean` 对 `notification.contentView != null` 的通知走 `canCustomFold` 折叠进「更多通知」；② Android 17 SystemUI `NotificationRowContentBinderImpl.validateView` 对 `containsCustomViews()` 通知要求视图树含 `notification_main_column`（框架 `0x0102047b` 或 SystemUI `0x7f0b086e`），否则 `Log.e("NotificationService", "R.id.notification_main_column view should not be null!")` 并抛异常丢弃通知；③ 自定义布局（含 `--stable-ids` 固定 id、运行时 `setInt(..., "setId", ...)`）仍会被折叠或重新填充时报错，放弃该路线并删除实验文件（`layout/notification_core.xml`、`drawable/notification_stop_bg.xml`、`stable-ids.txt`、`build.gradle.kts` 的 `androidResources`）。
- **最终实现**（`android/app/src/main/java/cn/zly/threadline/core/CoreService.kt`）：改用标准 `Notification.Builder` + `Notification.MediaStyle().setShowActionsInCompactView(0)`，`addAction` 配 `Icon.createWithResource(this, R.drawable.ic_notification_stop)`（电源图标）→ `PendingIntent.getService` 进 `ACTION_STOP_ALL`；`setCategory(CATEGORY_SERVICE)`、`setOngoing(true)`、`setOnlyAlertOnce(true)`、标题 `Threadline` + 摘要「正在运行 N / M 条服务」；渠道换 `threadline.core.v2`（`IMPORTANCE_DEFAULT`、静音、不震动、无角标）并删除旧 `threadline.core`（LOW 渠道无法由应用提升重要性）。
- **真机验证**（Redmi K80 Ultra / Android 17 / HyperOS）：`uiautomator` 读到卡片内可点击节点 `resource-id=android:id/action0`、`content-desc=停止全部`；截图确认折叠态卡片右侧直接显示电源按钮、未被收进「更多通知」；用户 22:18 点击后核心日志 `通知栏停止全部：停了 1 个会话`，通知摘要变「正在运行 0 / 31 条服务」；点击 PendingIntent 到 `stopAll` 全链路通过。
- **图标颜色限制**：HyperOS 统一给紧凑操作按钮着色，白填 `#FFFFFFFF`、红填 `#FFF44336`、额外 `.setColor(0xFFE53935)`（dumpsys 记录 `color=0xffe53935`）三种版本截图像素均为系统浅蓝紫 `RGB(190,196,238)`；Android 规范 action 图标只取 alpha 由系统着色，无法在应用侧指定红色。矢量保留红色填充，供不强制着色的 ROM。
- **文档 / 门禁**：`TESTPLAN.md` A-09 / A-17 与 `plans/2026-11-19-android-client-plan.md` A4.1 记录；`gradlew :app:testDebugUnitTest :app:assembleDebug` 通过；Rust 未改。改动 2026-12-21 收尾已按用户指示提交并推送 `github/main`；本轮临时产物已清理（保留 `tmp/data/jniLibs` 与 `tmp/scripts`）。

## 2026-12-18 网络位置地址跟随、外网切内网恢复、手机导入冲突与图标分组导出

- **桌面端隧道表单只留两栏地址**：`src/views/HomeView.vue` 删「主机」栏，只保留「内网入口」「外网入口」；`src/models/endpoints.ts` 新增 `primaryEndpoint`、`draftFromEndpoints(endpoints, fallbackHost?, fallbackPort?)`（旧配置无 `endpoints` 时把 `host:port` 回显到两条入口），至少填一条入口才能保存，`host:port` 由第一条有主机的入口派生。`endpoints.test.ts` 增 2 项。
- **卡片 / 管理页 / 设置页地址随网络位置切换**：`endpoints.ts` 新增 `currentEndpointAddress(server, mode)`（无 `endpoints` 回退 `host:port`，缺入口返回 null）；`HomeView.vue` 的 `selectedAddress`、`checkKnown` 与 `AllForwardsView.vue`、`ServerAdminView.vue`、`SettingsView.vue` 的服务器地址显示均改用当前入口。
- **修复外网切内网后转发不恢复**：根因是 `TunnelRunner.session_lock` 全局一把锁，连不上的 `srv_devb`（端口 33304 握手超时十几秒）堵住 `srv_deva` 的会话建立与转发恢复，守护重连与切换入口无互斥。`crates/tl-core/src/business/tunnel_runner.rs` 改为 `session_locks` / `endpoint_locks` 按 `server_id` 分锁（`async_lock_for`），`keeper_loop` 与 `switch_endpoint` 排队、拿锁后再确认会话状态；新增单测 `session_locks_are_independent_per_server`。
- **修复手机端导入端口冲突**：桌面多条转发都是 `127.0.0.1:443` 靠域名区分，手机端丢域名后 `in_app=false` 固定 `127.0.0.1`，`ntfy` 占 `127.0.0.1:443` 后 `agent` 报端口占用。`crates/tl-core/src/business/mobile_import.rs` 的 `create_forward` 在 mobile 且 `in_app=false` 时，若 `config_conflict("127.0.0.1", port, "", None)` 有冲突则 `allocate_loopback_host()` 另取回环地址；新增单测 `mobile_import_avoids_loopback_port_conflict_between_non_app_forwards`。
- **导出 / 分享带图标**：`BundleForward`（`crates/tl-protocol/src/bundle.rs`）新增 `#[serde(default, skip_serializing_if = "String::is_empty")] pub icon: String`；`mobile_export.rs` 复制 `forward.icon`，`mobile_import.rs` 的 `create_forward` 使用 `forward.icon.clone()`；`tl-mobile` 的 `TunnelInfo` 加 `icon`；安卓 `AppsScreen.kt` 新增 `AppIcon` / `decodeDataIcon`（解析 `data:image/...;base64,`，失败回退 `Glyph` 首字）。手机版本 0.1.3（code 4）。
- **手机端应用分组与顺序**：`TunnelInfo` 加 `group`；`BundleDocument` 加 `#[serde(default, skip_serializing_if = "Vec::is_empty")] pub app_groups: Vec<AppGroup>`；导出带 `services.tunnels.app_groups()?.items`；导入后按包内清单 `set_app_groups`（保留本地仍被引用的组）；`tl-mobile` 新增 `AppGroupInfo { name, order }` 与 `list_app_groups()`；`CoreRepository` 的 `CoreSnapshot.appGroups` 读 `listAppGroups()` 按 `order` 排序；`AppsScreen.kt` 按核心清单排序组（清单没有的按首次出现，「未分组」最后，多组或非未分组时显示组标题）。手机版本 0.1.5（code 6）。
- **验证与产物**：`cargo test -p tl-core -p tl-protocol -p tl-mobile` 通过（346 / 11 / 4 / 26）；`pnpm test` 191 项通过；`pnpm tauri build --no-bundle` 后已替换 `D:\ruanjian\threadline\` 的 `Threadline.exe` 与 `tl-core.exe`（备份 `*.bak-20261218-*`）；`gradlew :app:assembleRelease :app:assembleDebug` 通过，release 用 debug keystore 签名（`tmp/data/apk/Threadline-release.apk`），真机 `adb install -r` 安装 0.1.5 并确认应用图标 / 空列表 / 导出图标与分组顺序。
- **新待办（同日用户提出）**：`docs/TODO.md` 增「手机端域名访问（C 档 DNS，绝不 root）」排队待办与 A2.1「手机端添加应用转发（不支持添加 SSH 隧道）」；另记录下一项功能「HTTPS 本地 TLS 终止」。

## 2026-12-18 安卓包移除演示数据并补桌面图标

- **背景**：用户在新手机（REDMI K80 Ultra）装 debug 包后问「安装包怎么自带很多配置数据」「这个安装包没有图标」。
- **移除演示数据**：删除 `android/app/src/main/java/cn/zly/threadline/core/DemoData.kt`；`CoreRepository.readCore` 不再在 debug 空白时注入演示条目，`CoreSnapshot.demo` 字段、`AppsScreen` 的「演示数据」标注、`DebugAutomationReceiver` 的 `demo` 输出、`build.gradle.kts` 的 `buildConfig` 注释一并去掉；`docs/TESTPLAN.md` A-08 改为「不注入演示数据」（debug 与 release 空白时均空列表）。
- **补应用图标**：`AndroidManifest.xml` 的 `<application>` 原来没有 `android:icon` 且 `res/` 下无图标。新增自适应图标：`res/values/colors.xml`（`ic_launcher_background #2563EB`）、`res/drawable/ic_launcher_foreground.xml`（白色双节点连线矢量）、`res/mipmap-anydpi-v26/ic_launcher.xml`（background/foreground/monochrome），manifest 加 `android:icon` 与 `android:roundIcon`（minSdk 26，纯自适应图标即可）。
- **给用户的包**：`./gradlew :app:assembleRelease :app:assembleDebug` 通过；release 未签名，用 `apksigner` + 本机 debug keystore 签名（与 debug 包同签名，可覆盖安装），产物放 `tmp/data/apk/Threadline-release.apk`（26,310,891 B，原 `Threadline-debug.apk` 已删）；`aapt2 dump badging` 显示 `application-icon-*` 指向图标资源，APK 内无 `DemoData` / `DebugAutomationReceiver`。
- **未做**：`verify.ps1` 与真机复验（图标显示 / 空列表）待用户装后确认再补。

## 2026-12-18 桌面端配置迁移界面验证（G-01 / G-02 / G-03 / G-04 / G-08）与分享倒计时修复

- **G-01 导出到文件（通过）**：设置 → 配置迁移 →「导出…」保存框默认名 `2026-12-18-配置.tlmobile`；
  保存成功前界面不出现口令；导出后文件 1963 B、开头 `TLMB`，对话框显示「文件已保存 … 包含 2 台服务器 / 31 条服务 / 2 条凭据」，
  核心日志 `配置包已组装 servers=2 forwards=31 credentials=2`。
- **G-02 口令揭示与关窗拦截（通过）**：点「显示口令」出现 32 位口令（`ECJOEOIUOGSYHVDTRSAQ6YOR4GU2YJ74`）+ 口令二维码；
  未看口令直接关闭弹「口令还没看」（「仍然关闭 / 查看口令」）。
- **G-03 / G-04 文件导入预览与错口令（通过）**：导入同一文件，错口令被核心拒（400 `auth_failed`「口令不对，或文件已损坏」，
  日志 `配置包打开失败 code="auth_failed"`，不落盘）；正确口令预览显示「覆盖 2 台 deva、devb / 新增 0 台 / 保留 0 台 /
  凭据 2 条 / 将断开并按其新配置重连：deva」，未确认落盘。核心 `/mobile/preview` 复验同结果。
- **导出/分享包含「应用」转发**：`mobile_export::document` 导出所选 SSH 服务器名下的**全部**转发
  （`in_app=true` 与 `false` 都带，保留 `in_app` / `group` / `open_path` / `scheme` / `remote_scheme` 等字段），
  只排除内置「本机」条目；导出到文件与分享到局域网共用同一 `export`。当前配置 33 条转发中属于两台 SSH 服务器的 31 条全部在包里
  （其中 20 条 `in_app=true`）。
- **G-08 五分钟无操作自动关（发现并修复一个真 bug）**：原 `ShareLanDialog.vue` 在每秒轮询返回时也调 `touch()` 重置计时器，
  导致**永不自动关闭**；进入口令态还 `clearIdle()` 清掉计时器。修复：仅用户操作（`pointerdown`/`keydown`）或状态真正变化
  （`active`/`phase`/`address`/`passphrase` 变化）才续 5 分钟，轮询同状态不重置；口令态照常计时；
  新增底部倒计时（`m:ss`）与进度条（`role=progressbar`）。
- **G-08 自动化复验（通过，无人工）**：用 `agent-browser` 打开 vite 开发页连真实核心，点「开始分享」后界面显示
  「窗口将在 4:54 后自动关闭」、进度条 `aria-valuenow=98`，4 秒后变 `4:49` / `96`（轮询未重置）；
  核心日志 21:05:19 开始、21:10:19 关闭（正好 5 分钟），`GET /mobile/share` 回 `active:false`，端口 14620 已释放，弹窗隐藏。
- **验证**：`pnpm test` 22 文件 / 188 项、`pnpm build` 通过；`pnpm tauri build --no-bundle` 重新构建出 `src-tauri/target/release/Threadline.exe`
  （已修复分享倒计时）。⚠️ `D:\ruanjian\threadline\Threadline.exe` 仍是旧构建，需关闭桌面端后替换再重启。

## 2026-12-18 安卓后台保活引导（A-48）

- **背景**：用户担心切后台被电池优化 / MIUI 省电策略断开，且此前只有一条「允许后台运行」入口，省电策略 / 自启动 / 最近任务上锁全靠用户自己记。
- **改动**：
  - 新增 `android/app/src/main/java/cn/zly/threadline/ui/keepalive/KeepAliveRules.kt`（纯规则：小米系判定、步骤列表、完成/剩余计数，JVM 可测）与 `KeepAliveGuide.kt`（设置页清单 `KeepAliveSection` + 应用/隧道页提醒横幅 `KeepAliveBanner`）。
  - 清单步骤：① 电池优化「不优化」——按 `PowerManager.isIgnoringBatteryOptimizations` 自动检测（状态「已开启 / 未开启」，可点「去系统设置」）；小米/红米（MIUI / HyperOS）另加 ② 省电策略「无限制」、③ 允许自启动——MIUI 把这两项存在 `com.miui.powerkeeper` / 安全中心私有数据里，无公开查询接口，文案写「待确认 / 已确认」并在卡片注明「带勾选的步骤系统没有查询接口」，提供「打开应用信息」直达按钮与手动确认勾选。「最近任务上锁」不是必需项也不可探测，仅作卡片底部建议提示、不计入进度。手动确认存 SharedPreferences（`threadline` 的 `keepalive_<step>`），`ON_RESUME` 重新检查电池优化与确认状态。
  - `SettingsScreen` 用清单替换旧单条入口，并支持从横幅点「去设置」切到设置 tab 后滚到清单；`AppScaffold` 接横幅回调；`AppsScreen` / `TunnelsScreen` 顶部显示「后台保活还没设置好（还差 N 项）」横幅，全部完成后自动消失。
  - 新增单测 `KeepAliveRulesTest`（6 项：小米系判定 / 步骤列表 / 仅电池优化自动检测 / 自动与手动完成判定）；`docs/TESTPLAN.md` 新增 A-48。
- **验证**：`gradlew :app:testDebugUnitTest :app:assembleDebug` 通过；真机（Redmi K70E / Android 16）装 debug 包核对设置页「后台保活」清单显示「还有 2 项没设置」、首步「已开启（自动检测）」、手动项「待确认」与说明文案，应用页顶部显示横幅「后台保活还没设置好（还差 2 项）…去设置」；`scripts/verify.ps1` 全绿；`assembleRelease` 通过且 release dex 无 `DebugAutomationReceiver` / `tl_tab`。
- **人工真机复验（通过，A-48）**：用户把系统里省电策略设为「无限制」、自启动设为「允许」并在清单勾选两项（另在最近任务上锁）后：`shared_prefs/threadline.xml` 记录 `keepalive_miui_battery_policy=true`、`keepalive_miui_autostart=true`；应用页顶部横幅消失；`am force-stop` 杀进程重开后设置页显示「后台保活已设置好：切后台或息屏时系统不会限制隧道连接。」、电池优化「已开启」，确认记录持久化。
- **边界 / 未做**：非小米设备只有电池优化一项。实测 `dumpsys deviceidle whitelist` 可读到 `user,cn.zly.threadline,10304`（电池优化）；`cmd appops get` / `settings list` / `dumpsys package` 均无 MIUI 省电策略、自启动状态可读，故这两项只能手动确认。旧版遗留的 `keepalive_recent_tasks_lock=false` 键已不被读取（无害）。

## 2026-12-18 安卓扫码通道真机点检（A-32 / A-33 / A-34 / A-35 / A-36 / A-37 / A-38 / A-39）

- **环境**：Redmi K70E / Android 16 / arm64-v8a，Wi-Fi `zlyuan`（192.168.28.60），本机 `192.168.28.213`；
  临时 `tl-core`（`tmp/data/phone-e2e`，`--manual`）+ 临时二维码展示页 `tmp/scripts/qr-server.mjs`
  （127.0.0.1:18090，读 `tmp/data/qr-current.json` 画码，每 600ms 轮询），debug APK 覆盖安装。
- **A-32 扫码取包（通过）**：扫地址码 → 界面「局域网分享 · 618 B」，日志 `局域网取包成功：618 字节`，
  桌面分享自动切口令态（`phase=passphrase`）。
- **A-35 扫口令码自动解密（通过）**：扫口令码 → 未点「解密并预览」自动进入确认改动页
  （新增 1 台「本机测试」，随包带来 1 条登录材料）。
- **A-33 地址码一次性（通过）**：同一地址码再扫 → 提示「reason=地址已失效：请对方点「重新生成」后再扫」，
  不转圈。
- **A-36 错口令（通过）**：扫 32 位错误口令码 → 提示「口令不对，或文件已损坏。口令是电脑上显示的 32 位，
  可带连字符粘贴。」；界面停在原地不自动重试，`files/core` 无 `servers.json` 落盘。
- **A-37 扫错码不退出（通过）**：扫 `https://example.com/` → 扫码页提示「这不是 Threadline 的二维码
  （只认 http:// 局域网地址或 32 位口令）」，界面仍停在扫码页、相机继续工作。
- **A-34 非私网地址（通过）**：干净导入页（无已取到的包）扫 `http://8.8.8.8:1234/s/x` → 提示
  「reason=这个地址不在局域网内（仅支持同一局域网导入）」，界面仍「还没有配置包」。
  （注：已有包时再扫地址码会走「配置包已经取到了：接下来扫口令码，或手动粘口令」分支，不重新取包。）
- **A-38 相机权限与释放（通过，修复一处 UX 缺陷）**：
  - 撤销相机权限后进入扫码页 → 显示「没有相机权限就扫不了码…」与按钮「授予相机权限」，App 不崩。
  - **缺陷**：权限被系统标成 `USER_FIXED`（拒绝且不再询问）时再调权限申请会立刻返回拒绝，按钮看似无反应。
    **修复**（`ScanScreen.kt`）：拒绝且系统不再弹框时按钮改为「去系统设置授权」并跳 `ACTION_APPLICATION_DETAILS_SETTINGS`，
    页面说明同步改为「相机权限已被拒绝：点下面的按钮会跳到系统设置…」；加 `LifecycleEventObserver` 在
    `ON_RESUME` 重新检查权限，从设置授权回来直接进相机。
  - 复验：授权后进入相机预览，点「关闭」退出后 `dumpsys media.camera` 显示 `DISCONNECT`（20:20:51 CONNECT →
    20:20:55 DISCONNECT），状态栏相机指示熄灭。
  - 备注：MIUI 不允许 `adb shell pm revoke` 运行时权限（`SecurityException: REVOKE_RUNTIME_PERMISSIONS`），
    该步由用户在系统设置里手动关权限。
- **A-39 断网扫地址码（通过）**：手机开飞行模式扫地址码 → 立即提示「reason=连不上 192.168.28.213:13491
  （Network is unreachable (os error 101)）」，导入页仍「还没有配置包」，电脑端分享仍停在 address 阶段未被消费。
  （首次误扫到浏览器后台冻结页面留下的旧码 `8.8.8.8`，切前台后复扫通过。）
- **另一处修复（扫码页旋转丢状态）**：横屏扫码触发配置变化 → `MainActivity` 重建导致导入页已取到的包 / 口令 / 预览
  清空。`AndroidManifest.xml` 的 `MainActivity` 加
  `android:configChanges="orientation|screenSize|screenLayout|smallestScreenSize|keyboardHidden"` 后不再重建。
- **A-17 备注**：尝试给通知加 `NotificationCompat.BigTextStyle().bigText(summary)` 以期 MIUI 显示「停止全部」
  动作按钮，实测仍不显示；用户明确「别管他」不再验证。该 `BigTextStyle` 改动目前保留在 `CoreService.kt` 中。
- **门禁**：`scripts/verify.ps1` 全绿（`Local gate GREEN.`）；`gradlew :app:assembleRelease` 通过且 release dex
  无 `DebugAutomationReceiver` / `tl_tab` 等调试组件。
- **清理**：临时核心 / 二维码服务 / 测试 SSH / 测试 Web 进程均已停止；手机飞行模式已关、Wi-Fi 恢复；
  `run-as` 清空 `files/core`、`automation-result.txt`、`profileInstalled`。
- **仍人工 / 未做**：桌面端 G-01 / G-02 / G-08、日志页 L-09 / L-10、终端 U-42…U-44（不在本轮授权范围）；
  A-17 通知「停止全部」按钮点击（用户说不管）；HTTPS 本地 TLS 终止（下一项功能，已拍板）；Android 0.1.0 发版（暂不需要）。

## 2026-12-18 安卓真机点检补测（A-10 / A-16 非 in_app / A0 飞行模式）+ debug 自动化广播

- **背景**：上一轮收尾时 `am force-stop` 清掉了 MIUI 的无障碍授权，且 `settings put secure` 被 MIUI 拒；
  改用 shell 侧 `uiautomator runtest` 驱动时，`UiDevice.click` / `UiObject.click` 同样被
  `INJECT_EVENTS` 拦（`InputManagerGlobal.injectInputEvent → UiAutomationConnection.injectInputEvent`），
  于是补了 **debug-only 自动化广播入口**（不依赖无障碍与输入注入）：
  - `android/app/src/debug/java/cn/zly/threadline/DebugAutomationReceiver.kt`：导出广播，动作
    `import`（file + pass）/ `toggleServer`（name）/ `stopAll` / `dump`（核心快照），结果写
    `files/automation-result.txt` 供 `run-as` 读取；`verify.ps1` 的 debug 隔离禁名清单加入 `DebugAutomationReceiver`。
  - `MainActivity` 读 debug-gated `tl_tab` extra（`apps` / `tunnels` / `settings`）传给
    `AppScaffold(initialTab)`，release 恒为 null。release APK 实测不含 `DebugAutomationReceiver` /
    `TlAccessibilityService` / `ControlServer` / `tl_tab`。
- **A-10 核心失败可见（通过）**：`run-as` 删 `files/core` 并 `chmod 500 files` 后
  `am start --es tl_tab settings`：设置页顶部显示错误原文
  `reason=数据目录不可用（/data/user/0/cn.zly.threadline/files/core）：Permission denied (os error 13)`，
  页头与其余内容正常渲染（不白屏、不静默），logcat `核心启动失败：reason=数据目录不可用…`；随后恢复 `chmod 700 files`。
- **A-16 非 `in_app` 真机复验（通过）**：新包 `e2e4-2026-12-18.tlmobile` 含服务A/B/C（`in_app=true`）与
  服务D（`in_app=false`，桌面侧带 `domain=nas.example.com`、`domain_host=127.0.0.2`）。导入后落盘：
  A/B/C → `127.0.0.2` / `.3` / `.4`，D → `127.0.0.1:18084` 且 `domain=""`、`domain_host=""`；
  隧道页显示 `服务D 127.0.0.1:18084 → 127.0.0.1:18084`；服务器 `enabled=false` 不自动连。
- **A0 飞行模式 30s 恢复（通过）**：4 条服务 `running`（含 `auto_start=false` 的服务D）后
  `cmd connectivity airplane-mode enable`（Wi-Fi disabled）约 30s：核心日志
  `会话断开：暂停这些转发，重连后按名单恢复 forwards=4 ids=["tun___A","tun___B","tun___C","tun___D"]`，
  随后 `重连失败，按退避继续重试 retry_in_secs=1 / 2 / 4 / 8 / 16 / 30`（上限 30s）；期间隧道状态为
  `stopped` + `lastError=SSH 会话已断开：转发已暂停，重连后自动恢复`，通知 `0 / 4`。关闭飞行模式
  （Wi-Fi 自动恢复）后 26s：`SSH 会话已建立` → `会话已恢复` → `按掉线前的名单恢复转发 forwards=4` →
  4 条 `转发进入运行中（握手完成）`，通知 `4 / 4`，手机 `nc 127.0.0.2:18081` / `127.0.0.3:18082`
  均 `HTTP/1.1 200 OK`。注：会话级断线走的是「暂停转发 + 会话退避重连」，隧道状态呈 `stopped`（带暂停说明），
  退避体现在日志 `retry_in_secs` 与重连节奏；恢复名单按掉线前实际在跑的转发（不看 `auto_start`）。
- **门禁**：`scripts/verify.ps1` 全绿（`Local gate GREEN.`）；`gradlew :app:assembleRelease` 通过且 release dex
  无调试组件。新增临时脚本 `tmp/scripts/add-noninapp.py`（gitignore）。
- **清理**：临时 SSH / Web / 临时核心进程均已停止，端口 22 / 18081 / 18082 / 18921 已释放；手机 App 数据经
  `run-as` 清空（`files/core`、`automation-result.txt`、`e2e4.tlmobile`、`profileInstalled`），
  `/data/local/tmp` 与 `/sdcard/ui*.xml` 已删；`/sdcard/Download` 的旧测试包仍留待确认（见工作区 `docs/TODO.md` 待清理）。
- **仍人工 / 未做**：A-17 通知动作「停止全部」按钮点击、扫码通道 A-32…A-39、桌面端 G-01 / G-02 / G-08、
  日志页 L-09 / L-10、终端 U-42…U-44；HTTPS 本地 TLS 终止；Android 0.1.0 发版（release 未签名未发布）。

## 2026-12-18 安卓真机点检（A-13 / A-14 / A-15 / A-16 / A-17 / A-05）

- **真机环境**：Redmi K70E（`2311DRK48C`）/ Android 16 / arm64-v8a，Wi-Fi `zlyuan`（192.168.28.60），
  `adb devices` 在线；debug APK（含本轮全部改动）覆盖安装，清空 App 数据后全新导入。临时联调环境均在
  `tmp/scripts/`（已 gitignore）：`test-sshd.py`（asyncssh，22 端口，接受任意密码，主机密钥指纹
  `SHA256:IUt9pd1wvw6CzgJ0NAzLYUYYKVx/LMWUBuLT6zC0SxA`）、`test-web.mjs`（`127.0.0.1:18081/18082` 两个
  测试面板 + WebSocket 回声 + Cookie 写入）、临时 `tl-core`（独立数据目录 `tmp/data/phone-e2e` 经 `/mobile/export`
  出带凭据与指纹的包，含 3 条 `in_app` HTTP 服务）；`phone-ctl.mjs` 走 debug 无障碍通道驱动界面。
- **A-13 解除导入（通过）**：隧道卡头「⋯ → 解除导入」弹出二次确认「解除导入「本机测试」？会删除这台服务器、名下 3 条
  服务，以及只被它引用的本地登录材料。手机上不可恢复，电脑端不受影响。」；点取消后 `servers.json` / `tunnels.json`
  与界面均未变；确认后卡片消失、`servers.json` / `tunnels.json` 为空、`credentials.dat` 由 502 → 122 字节（凭据随删），
  核心日志 `已解除导入的服务器`。
- **A-14 进程重启恢复（通过）**：会话启用且 3 条服务 `running`（通知 `正在运行 3 / 3 条服务`）后
  `am force-stop cn.zly.threadline` 杀进程再启动；日志依次 `核心已启动（安卓）` → `建立 SSH 会话` → `启动转发`
  A/B/C → `启动恢复完成 failures=0` → 3 条全部 `转发进入运行中（握手完成）`；通知恢复 `3 / 3`；
  手机侧 `nc 127.0.0.2:18081` 取到 `HTTP/1.1 200 OK`（数据面确实恢复）。
- **A-15 内置浏览器（通过）**：应用页点「服务A」磁贴 → 自动启用会话 / 拉起服务并进入内置浏览器加载
  `http://127.0.0.2:18081`（服务未起时也能自动拉起）；页面内「进入第二页」链接可点、WebSocket 回声
  「收到 hello-服务A」；点地址栏弹 toast「本地入口地址，不可编辑」；点刷新触发重载（测试服务端收到 `GET /`）；
  返回键先 `goBack` 回上一页、到顶关闭回应用页；SSH 断开时页面就地显示「面板打不开 + net::ERR_CONNECTION_RESET
  + 地址」及关闭 / 重试按钮（不白屏），重试可恢复。
- **A-16 回环别名与 Cookie 隔离（通过）**：导入后两条 `in_app` 服务分别落盘 `127.0.0.2:18081` / `127.0.0.3:18082`
  （追加第三条 `.4:18083`）；两条面板分别打开不白屏、WebSocket 均通；服务A 写 Cookie `panel=服务A`，服务B 写
  `panel=服务B`，再回服务A 仍是 `panel=服务A`（互不顶掉）；服务端日志同时可见两 host 各自的 Cookie。
  `in_app=false` 固定 `.1` 与丢弃域名仍由 `mobile_import` 单测覆盖。
- **A-17 通知 / 保活 / 失败提示（通过，除动作点击）**：通知摘要随状态实时变化（`2 / 2` → 停一条 `1 / 2` →
  再启 `2 / 2` → 停会话 `0 / 2` → `3 / 3`），通知含动作「停止全部」（`dumpsys notification` 确认 action +
  PendingIntent）；设置页未豁免时显示可点「允许后台运行」入口并跳系统电池设置（无静默申请弹窗），
  `cmd deviceidle whitelist +cn.zly.threadline` 豁免后回前台显示「已忽略电池优化：系统不会因为省电限制后台连接。」；
  3 条服务失败时隧道页顶部出现「有 3 条服务连续连接失败，可能是系统后台限制或网络不可达。最近原因：SSH 握手失败：
  端口 22 没有回应 SSH 握手（对方不是 SSH 服务？），详情：Connection reset by peer (os error 104)」。
  **未自动验证**：通知动作「停止全部」的按钮点击——MIUI 通知折叠态无法展开、`adb shell input` 被
  `INJECT_EVENTS` 拦、`CoreService` 未导出 `am` 起不来，留人工在通知栏点一下（逻辑为 `CoreService.onStartCommand`
  收到 `STOP_ALL` 调 `CoreRepository.stopAll`，与已验的会话关闭路径一致）。
- **A-05 / A-27（通过）**：可达 SSH 上会话总开关关 → 组内全部停转发 / 断会话 / `servers.json enabled=false` /
  通知 `0 / 2`；再开 → 建会话、组内全部进入 `running` / 通知 `2 / 2`；导入后 `enabled=false` 不自动连接。
- **清理**：临时 SSH / Web / 临时核心进程均已停止；手机 `files/core` 与 `profileInstalled` 经 `run-as` 清空恢复
  首次启动状态（`am force-stop` 同时清掉了 MIUI 的无障碍授权，需要自动化点检时再手动开启）；
  `adb forward tcp:9099` 已移除。**本轮无代码改动**，只改文档；三批代码改动仍待提交。
- **仍未做 / 待人工**：A-17 通知动作点击、A-10（构造核心起不来）、扫码通道 A-32…A-39、A0 飞行模式 30s 恢复、
  桌面端 G-01 / G-02 / G-08、日志页 L-09 / L-10、终端 U-42…U-44；HTTPS 本地 TLS 终止（https 入口明确报不支持）；
  Android 0.1.0 发版（release 未签名未发布）。

## 2026-12-18 安卓 A3 / A4 / A5 代码侧收口

- **A3 内置浏览器**：新增 `ui/browser/BrowserUrl.kt`（纯件 + JVM 单测）与 `BrowserScreen.kt`（单页单实例 WebView：JS / DOM storage / `mediaPlaybackRequiresUserGesture=false`、不做请求代理、地址栏只读点击提示、刷新、返回先 `goBack` 再关闭、加载失败显示原因与重试、离开暂停并销毁）；`CoreRepository.ensureRunning` 点磁贴时按需启用会话 / 启动服务并轮询到 `running`（2.5 秒超时给原因），`AppsScreen` 磁贴显示「连接中…」。
- **回环别名分配**：`TunnelStore::allocate_loopback_host` 复用 `127.0.0.2–254` 池（跨 `domain_host`/`local_host` 查重，池满报错不回落 `.1`）；`mobile_import::apply` 按 `cfg(target_os = "android")` 走 `apply_with(mobile=true)`：`in_app` 服务分配独立回环地址、非 `in_app` 固定 `127.0.0.1`、丢弃域名入口（安卓不做域名）；桌面导入路径保持原语义。`network_security_config.xml` 逐条列出 `127.0.0.1`–`127.0.0.254`（254 条 + localhost）。
- **A4 前台服务**：`CoreService` 收集 `CoreRepository.state` 实时更新通知摘要「正在运行 N / M 条服务」，新增「停止全部」动作（`CoreRepository.stopAll` 停所有在跑服务并关已启用会话）；设置页「后台保活」检查电池优化豁免状态（回前台自动刷新），未豁免给出可点入口跳系统设置、不静默申请；隧道页 ≥3 条服务处于 error / backoff / needs_trust 时顶部提示「可能是系统后台限制」并带最近 `last_error`。
- **A5 门禁**：`ControlServer.kt` / `TlAccessibilityService.kt` / `SpikeActivity.kt` / `WebSpikeActivity.kt` 与 `accessibility_service_config.xml` 移到 `android/app/src/debug/`，对应清单声明移到 `src/debug/AndroidManifest.xml`（release 合并清单实测 0 处引用，debug 合并清单保留 3 处）；`tools/msocheck/msocheck.mjs` 新增 R7（`crates/tl-mobile/src` 禁止 `::internal`、`if`/`matches!`/`match` 状态判定、`bail!`，selftest 51 项）；`scripts/verify.ps1` 新增 `cargo ndk -t arm64-v8a -o tmp\data\jniLibs build -p tl-mobile --release --lib` 与 `gradlew :app:testDebugUnitTest` 两关，并加 `android debug-only isolation` 静态检查（`src/main` 下出现四个 debug 组件名或清单引用即红）。
- **门禁**：`scripts/verify.ps1` 全绿（`Local gate GREEN.`，退出码 0；含新增 NDK + Gradle 两关）；`gradlew :app:assembleDebug :app:assembleRelease` 通过；核心 `mobile_import` 9 项（新增回环分配 + 回收用例）、Kotlin JVM 单测（原 12 项 + `BrowserUrlTest` 2 项）通过。
- **未做 / 待真机**：HTTPS 本地 TLS 终止（https 入口当前给明确原因）；A-15 / A-16 / A-17 / A-14 真机点检（设备离线）；Android 仍未发版（0.1.0、release 未签名未发布）。

## 2026-12-18 安卓 A2 收尾：解除导入 + 进程重启恢复（代码侧）

- **解除导入**：核心新增 `business::mobile_import::remove_imported`（停并删名下全部服务 → `forget_server` 停守护/断会话 → `servers.remove` → 凭据仍被别的服务器引用则保留，否则删）；门面导出 `remove_server`；Kotlin `CoreRepository.removeServer` + 隧道卡头「⋯ → 解除导入」+ 二次确认（写明会删服务器、名下 N 条服务与本地登录材料）；`TESTPLAN` 新增 A-13。
- **进程重启恢复**：核心新增 `Services::on_mobile_startup`（与 `on_startup` 共用隧道广播桥，不碰桌面 hosts 自检；调 `runner.startup_autostart` 恢复已启用会话与 `auto_start` 服务）；门面导出 `startup_restore`（异步、立刻返回，不阻塞首屏）；`CoreRepository.start` 就绪后调用。此前 `subscribe` 只听 `Services` 级广播、没有隧道广播桥，keeper 退避/重连状态变化不会推给界面，此次一并补上。`TESTPLAN` 新增 A-14。
- **不做**：主机密钥 TOFU 确认弹窗——按 2026-11-23 设计修订「包内指纹是信任锚，手机端无 TOFU 确认环节」；包内无指纹时界面只展示核心错误原因，需在桌面端连接一次后重新导出。
- **单测**：核心 +3（解除导入级联删除 / 共用凭据保留 / 不存在报错，`mobile_import` 8 项全绿）；门面测试补 `remove_server`（服务器 + 服务 + 凭据删净、不存在报 Failed）与 `startup_restore` 调用（门面 4 项）。
- **门禁**：`scripts/verify.ps1` 全绿（core 全部含新增 3 项 / main 11 / wake 18 / protocol 26 / mobile 4、前端 22 文件 188 项、agent 25、msocheck 44）；`cargo ndk -t arm64-v8a -o tmp/data/jniLibs build -p tl-mobile --release --lib` + 重新生成 Kotlin 绑定 + `gradlew :app:testDebugUnitTest :app:assembleDebug`（12 项 Kotlin 单测，BUILD SUCCESSFUL）。
- **待真机**：A-13 / A-14（当前无设备在线）。

## 2026-12-18 安卓真机点检（A1.4 / A1.5 文件通道 / 日志）与两处缺陷修复

- **真机环境**：Redmi K70E（`2311DRK48C`）/ Android 16 / arm64-v8a，经 debug-only 无障碍调试通道（`adb forward tcp:9099 localabstract:tl-control`）驱动界面与读写设备日志；APK 覆盖安装用 `adb install -r`（无 SIM 卡时曾报 `INSTALL_FAILED_USER_RESTRICTED`，装过一次后放行）。测试包由临时 `tl-core`（独立数据目录）经 `/mobile/export` 生成、推到 `/sdcard/Download/`，走系统文件选择器导入。
- **点检通过**（`docs/TESTPLAN.md`）：A-01 / A-02 / A-03 / A-04 / A-06 / A-08 / A-09 / A-20 / A-21 / A-22 / A-23 / A-25 / A-26 / A-29 / A-30 / A-31 / A-41 / A-42 / A-43 / A-44 / A-45 / A-46 / A-47（导入 / 错口令路径；A-47 的局域网取包路径待扫码联调）。
  - A-43：预置 `core-2026-12-08.log` / `mobile-2026-12-10.log`（8/10 天前）在 App 重启后被清掉；`core-2026-12-15.log`、`mobile-2026-12-17.log`、当天两份与别人的 `agent.log` 保留。
  - 敏感串复查：日志全文搜不到各测试包口令、分享 token、密码明文；`credentials.dat` `strings` 无明文密码（A-29）。
- **缺陷 1（已修）**：`crates/tl-mobile/src/core.rs` 的 `endpoint_text()` 只从 `server.endpoints` 找，空数组（旧配置 / 没带入口的包）返回 `None`，界面显示「没有内网 / 外网入口」，与核心 `models::server::endpoint_for()`（空 `endpoints` 两种位置都回退 `host:port`）不一致。改为空入口回退 `host:port`；补单测 `endpoint_mapping_matches_core_fallback_rules`（空 → 两态 `host:port`；只配外网 → 内网仍为 `None`，不静默回退）。真机复验卡片显示 `192.168.28.213:22 · dev`。
- **缺陷 2（已修）**：导入后服务器 `enabled=false`（A-27 不自动拨号），手机端原先把组开关 / 单条开关直接调 `start_tunnel`，核心 `tunnel_runner` 以「隧道未启用：请先在「隧道」页启用这条隧道」拒绝，而 `tl-mobile` 没有会话级接口、手机界面也没有会话级开关（A2.2 才规划），导致导入的配置在手机上永远连不上。修法：`tl-mobile` 导出 `set_server_enabled(server_id, enabled)`（透传 `Services::set_server_enabled`，返回恢复启动的转发条数）；`CoreRepository.toggleServer` 改为会话级开关（开：`setServerEnabled(true)` 再拉起组内每条服务；关：先停组内服务再 `setServerEnabled(false)`），`setTunnelRunning` 启动单条前若会话未启用先启用；首次连接失败时刷新快照（`enabled` 意图已落盘、开关保持开）并展示原因；`TunnelsScreen` 卡头开关绑定 `server.enabled`，状态点按 `allRunning / server.enabled / stopped` 区分。Kotlin 绑定由 `uniffi-bindgen` 从 NDK release `.so` 重新生成。
- **真机复验（缺陷 2）**：点卡头开关 → `servers.json` 写入 `enabled=true`、核心日志出现真实连接尝试（测试机 `192.168.28.213:22` 不可达 → `Network is unreachable`）与 keeper 退避重试（1/2/4/8s）；再点 → 日志「会话停止」、`enabled=false`；单条服务开关 → 自动启用所属会话（`srv______ enabled=true`）并尝试连接；卡头开关 / 错误原因展示正常。
- **门禁**：`cargo fmt -p tl-mobile -- --check`、`cargo clippy -p tl-mobile --all-targets -- -D warnings`、`cargo test -p tl-mobile`（4 项）全绿；`gradlew.bat :app:testDebugUnitTest :app:assembleDebug` 通过（12 项 Kotlin 单测 + APK 29.75 MB）。
- **仍未做**：扫码通道 A-32…A-39 需真人用相机对电脑屏 / 权限弹窗点检；A-10（核心起不来）需构造失败环境；A-05 / A-27 的「可达 SSH 服务器上 running」需真实可达服务器复验；进程重启后已启用会话自动恢复属 A2/A4（手机 `init` 目前不调 `startup_autostart`）；桌面端 G-01 / G-02 / G-08 纯界面项待点。

## 2026-12-16 域名网关连接泄漏（modelhub.zly.m 大量请求失败）

- **起因**：用户报 `https://modelhub.zly.m/` 大量连接失败（样式 / 轮询 / SSE 请求成片 `net::ERR_*`），
  问是 Threadline 还是 modelhub 的问题。核查：modelhub 本机源站 `127.0.0.1:8732` 直连 40 并发全 200；
  `tl-core` 到源站有 **64 条** ESTABLISHED 连接而 `127.0.0.2:443` 上 **0 条**客户端连接——全是无主残留，
  正好等于单隧道上限 `MAX_CONNECTIONS = 64`。达到上限后 `serve_listener_inner` 对 accepted 连接直接 `drop`，
  客户端在 TLS 握手阶段就看到连接中止（`openssl s_client` 读到 0 字节后 `WSAECONNABORTED`）。
- **根因（本机缺陷）**：`pipe_through` 用 `tokio::join!` 等上下行两个方向都结束。浏览器关闭连接通常
  不带 `close_notify`，rustls 读方向返回 `UnexpectedEof` 错误，`pipe` / `pipe_http` 经 `?` 提前返回，
  没走到 `writer.shutdown()`；另一方向仍在 `read` 源站，而源站（Python `ThreadingHTTPServer`，
  HTTP/1.1 keep-alive）正等下一个请求——两边互等永不结束，源站连接与 `inflight` 计数永久泄漏。
  攒满 64 后新连接全部被丢弃（TLS 终止的域名网关 ② 都会受影响，modelhub 只是轮询/SSE 多、暴露快）。
  旁证：`tun_halogen` 的 `last_error` 正是 `peer closed connection without sending TLS close_notify: unexpected_eof`。
- **修法（`crates/tl-core/src/models/tunnel/engine.rs`）**：`pipe_through` 改用 `tokio::try_join!`——
  任一方向出错立即丢弃另一方向并释放两端连接；正常半关闭仍由 `pipe` / `pipe_http` 的 `shutdown()` 传播。
  新增 TLS 端到端回归测试 `abrupt_tls_client_disconnect_releases_keepalive_upstream`
  （客户端 TLS 握手后写请求、直接 drop 不发 `close_notify`，断言 keep-alive 源站连接在 2 秒内释放；
  临时改回 `join!` 实测该测试失败，修复后通过）。
- **验证**：经网关 20 并发请求全 200；连续 **80 次**「不带 `close_notify`  abruptly drop」全部成功，
  之后 `/` 仍 200，`tl-core → 127.0.0.1:8732` 残留连接 **0**；33 条隧道全部 running。
- **门禁**：`scripts/verify.ps1` 全绿（2026-12-16：fmt 两套 / clippy 两套 / core 340 + main 11 + wake 18 +
  protocol 26 + mobile 3 / 前端 22 文件 188 项 + `pnpm build` / agent 25 / msocheck 44）。
- **部署（本机 2026-12-16）**：旧核心经 `/api/v1/shutdown` 停机 → 备份旧件为
  `tl-core.exe.bak-20261216-155722` → 用 `target/release/tl-core.exe` 覆盖
  `D:
uanjian	hreadline	l-core.exe`（只换核心；`Threadline.exe` 未改）→ 启动助手 `--tray` 拉起核心。
  本次核心以 `manual`（用户身份）运行，下次开机自启回到 `ThreadlineCore` 计划任务（SYSTEM）。

## 2026-12-08 服务器管理页采集超时与「没有数据」（v0.4.2 回归修复）

- **起因**：用户报「正在用的管理页有异常」——deva 的管理页一直转圈、最后报错或显示「没有数据」。
  两条独立根因叠在同一页上。
- **根因 A（远端）**：deva 的 `~/.ssh/rc` 每个会话起一个 40 秒后台重试循环，握着该会话 stdout/stderr
  管道的写端，sshd 因此把 `EOF`/`close` 推迟约 40 秒。russh 0.64 探针实测：首包 10.8ms、
  `exit-status=0` 217.8ms（170 字节，含结束标记），而 `eof/close` 要 40.085s；管道两端对得上
  （`rc pid=373618 fd1=pipe:[960500]` ↔ `sshd-session: root@notty`），`sshd -T` 为
  `permituserrc yes` / `maxsessions 10`。devb 不受影响（0.06–0.53s）。**该文件按用户要求未改动**。
- **根因 B（本项目缺陷）**：`exec_capture` 把「通道关闭」当作唯一完成信号，于是 12 秒预算必然耗尽、
  整个 overview 500。更糟的是 russh 0.64 的 `Channel` 没有 `Drop`，超时后服务端通道泄漏——
  探针第 11 次 `channel_open_session` 直接 `Failed to open channel (ConnectFailed)`。
- **修法（`crates/tl-core/src/models/tunnel/engine.rs`，+285/−39）**：完成判据改为
  **「命令跑完 + 数据收齐」，永不等通道关闭**。新增 `EXEC_TAIL_DRAIN = 500ms`、`trait ExecMessages`、
  `push_capped`、`collect_exec`（`finished` + `drained` 两个标志，尾窗覆盖后到的那一半）、
  `exec_timeout_message`；`exec_capture` 各阶段共用一份预算，且**总是**显式 `channel.close()`。
  新增 5 项单测，含回归 `exec_keeps_exit_status_that_arrives_after_eof`。
- **根因 C（前端）**：store 没有防「上一台机器的慢响应覆盖新机器」，而模块清单只来自 `probe=full`
  且无重试。deva/aipc 一次请求要 12–23 秒，切机器后旧响应回来就把新机器盖成空。
  `src/models/serverAdmin.ts` 加机器 id 守卫 + `fullToken` 序号（`reset()` 递增），
  `src/views/ServerAdminView.vue` 加 `ensureModules()` 有界重试（5 次 @3s）、`stopTimers()` 清
  `modulesTimer`、采集失败时导航显示「清单没采到 + 重试」；`serverAdmin.test.ts` 补 3 项。
- **真机验证**（临时 `#[ignore]` 测试，验完已删）：deva 12/12 次调用全过、0.72–0.80s、
  `code=Some(0)`、输出完整、无通道泄漏；devb 0.27s 不变。部署后走真实 HTTP 复核：
  deva `overview?probe=full` 由 12s/500 变为 **1.07s/200**（10 个模块全 ready），
  devb 0.53s/200，aipc 0.45s/200（此前是它自己 SSH 端口不通，现已恢复）。
- **门禁**：`verify.ps1` 全绿（fmt 两套 / clippy 两套 / test 两套 / 前端 vitest + build / msocheck 44）。
- **部署**：替换 `D:\ruanjian\threadline\` 下的 `tl-core.exe` 与 `Threadline.exe`（旧件留
  `*.bak-20261208-154514`），经旧核心 `/api/v1/shutdown` 优雅停机后拉起新核心与助手；隧道自动恢复。
  本次核心以 `stand_in`（用户身份）运行——触发 SYSTEM 计划任务需管理员权限，下次开机自启会回到 SYSTEM。

## 2026-11-24 可观测性 / 日志（待办第 5 项：安卓端落文件与导出）

- **起因**：安卓端 Rust 核心**没有装任何 tracing subscriber**——`tracing_subscriber::fmt().init()` 只在
  `tl-core/src/main.rs`，而手机不跑这个二进制，于是核心全部打点被丢弃；Kotlin 侧只有 logcat，
  用户拿到手机后无法自己取证，也无法把日志发给别人。
- **核心侧装配**：新增 `foundation::logging::init_file(log_dir)`（只装文件层，`try_init` 静默，
  重复 `init` 不 panic）；`tl_mobile::init` 建目录后调用它，再装配 `Services`，并打一行
  `核心已启动（安卓）`。文件是 `<data-dir>/logs/core-YYYY-MM-DD.log`（本地日期、保留 7 天），
  与桌面同一套 `DailyWriter`。
- **本地时间**：`clock::now_local()` 补 Android 分支，走 `libc::localtime_r`（系统时区与夏令时，
  等价桌面 `GetLocalTime`），失败退回 UTC；`libc` 只在 `cfg(target_os = "android")` 下提成直接依赖。
  `logging::init`（stdout + 文件）在安卓不编译，桌面不受影响。
- **App 侧**：`AppDirs` 收敛 `filesDir/core` 与 `logs/` 口径；`log/LogFiles.kt` 是纯件
  （命名 / 形状白名单 / 7 天清理 / 追加写 / 尾部 256 KB 读取 / 合并导出 / 4 MB 截断），
  `log/TlLog.kt` 一行同时写 `mobile-YYYY-MM-DD.log` 与 logcat、IO 失败静默吞掉。
  打点：App 进程启动、Keystore 桥安装失败、前台服务起停、核心就绪 / 启动失败、切网络位置、
  单条与批量启停、配置包预览 / 落盘、局域网取包（**不记地址 token**，地址带一次性口令）。
- **界面**：设置 → 诊断 → 日志页——核心 / App 双来源、文件（日期降序，今天标注）、
  行数 200 / 1000 / 2000、刷新、导出；内容等宽可选中、3 秒轮询（只读尾部，不整读）。
  导出 = 核心（旧→新）+ App（旧→新）合并一份 txt，每段 `===== 文件名 =====`，
  落 `cacheDir/log-export/threadline-logs-<时间戳>.txt`，经 `FileProvider` 走系统分享；
  没有日志时提示「没有可导出的日志」且不产生空文件。**读取与导出都不经过核心**
  （核心起不来时最需要日志）。
- **验证**：Kotlin JVM 单测 **12 项**（命名 / 白名单 / 7 天保留 / 尾部半行 / 合并顺序 /
  截断标注 / 空目录不建文件 / 导出名）；`tl-mobile` 宿主测试追加断言
  「`<data-dir>/logs/core-<今天>.log` 含启动行」；`cargo fmt` / `clippy -D warnings` / `cargo test` 绿；
  `cargo ndk -t arm64-v8a` 交叉编译通过；`gradlew :app:testDebugUnitTest`、`:app:assembleDebug`
  （28.38 MiB）、`:app:assembleRelease`（24.76 MiB，未签名）通过。
- **体积**：arm64 `.so` 8.01 → 10.39 MiB（`tracing-subscriber` 的 fmt 第一次被真正链接）。
  中途用 `LevelFilter` 替掉 `EnvFilter` 省了约 0.9 MiB；剩余属 fmt 管线本身，A5 收体积时
  可再评估关掉 `tracing-subscriber` 默认特性。
- **仍未做**：真机点检（TESTPLAN 第十三节 A-41…A-47：核心 / App 文件、本地时间、7 天保留、
  日志页切换、系统分享、敏感信息不入日志）；Gradle 与 msocheck-for-Kotlin 进 `verify.ps1` 仍属 A5.2。

## 2026-11-24 可观测性 / 日志（待办第 4 项：界面双来源与一键导出）

- **起因**：上一批留的第 4 项。旧「核心日志」读 `logs/` 里**最新修改**的文件，而 `agent.log` 往往更新，
  于是核心日志页显示的是助手日志；排障时还要自己去 `%PUBLIC%\Threadline\logs` 拷文件。
- **决策：读取与导出走助手，不改核心 HTTP 契约**——核心起不来时 `/logs` 是死的，而那时最需要日志；
  日志文件是共享目录里的诊断产物，不是核心业务状态。设计见 `2026-11-24-observability-logging-design.md` §10。
- **助手侧**（`src-tauri/src/logfile.rs` + 命令）：
  - `list_log_files` → `LogFiles { core: 日期降序的 core-YYYY-MM-DD.log, agent: agent.log/.1/.2 新→旧 }`；
    只认普通文件（`symlink_metadata`），不跟随符号链接 / 目录联接——`%PUBLIC%` 是同机可写的共享目录；
  - `read_log_file(name, tail)` → 先过纯文件名（无 `/`、`\`、`:`、通配符）再过形状白名单，只在
    `<data-dir>/logs` 下拼路径；**只读尾部 256 KB**（不整读，3 秒轮询不能是 O(文件大小)），默认 200 行、
    上限 2000；文件已被轮转时回一句「已轮转或过期，正在切换到最新一份」并触发清单重取；
  - `export_logs` → 全部保留日志分两段合并：**先核心（日期升序）再助手（`.2 → .1 → agent.log`）**，
    每份前 `===== 文件名 =====`；单文件超过 4 MB 截断并标注，读失败的文件写明「已跳过」而不是静默消失；
    系统保存框默认名 `threadline-logs-<YYYYMMDD-HHMMSS>.txt`；取消返回 `null`，目录为空报错且不产生空文件。
    合并与读文件都在 `spawn_blocking` 里。
- **核心**：`GET /logs` 只认定宽的 `core-YYYY-MM-DD.log`（新增 `foundation::logging::is_core_log`），
  挑最新按**文件名里的日期**而不是 mtime，与助手日志页同一口径；修掉「按 mtime 把 `agent.log` 当核心日志」，
  这是上一批记录里明确留下的行为未改项。
- **前端**：新增 `src/models/logs.ts`（来源名 / 文件标签 / 空状态口径）+ `LogsView.vue` 改为两来源切换、
  文件与行数下拉、导出；内容 3 秒、清单 15 秒刷新，`document.hidden` 时不读、in-flight 去重；
  清单错误与内容错误分开显示（一次成功的内容读取不会抹掉清单错误）；浏览器调试退回核心最新一份并提示。
- **验证**：助手 20 项（+7：清单只认已知名字、尾部截断、合并顺序与分段、文件名白名单、导出名、
  尾部读取、导出超限标注）；核心 333 项（+3：`is_core_log` 形状、`/logs` 在混合目录里仍读核心文件、
  按日期挑最新而不是 mtime）；前端 22 文件 / 185 项（+6）。
  `scripts/smoke-logging.ps1` 加「`/logs` 只读核心日志」一条，现 **6 项全绿**；`pnpm build`（vue-tsc + vite）通过。
- **审查**：独立审查（只读子上下文）结论「可交付」，无阻断；它提的 2 条重要项（整读大文件、导出无上限且
  静默跳过）与 7 条建议当场修掉：尾部读取、4 MB 截断标注、`spawn_blocking`、symlink 跳过、错误区分轮转、
  清单/内容错误分离、in-flight 去重、核心与助手「最新一份」口径统一、删掉未使用的 `LogTail.name` 与
  重复的 `LogFiles` 定义。
- **门禁**：`scripts/verify.ps1` 全绿（core 333 / 助手 20 / 前端 185 / msocheck 44）。
- **本地部署（本机 2026-11-24 已执行）**：`cargo build --release`（根，出 `target/release/tl-core.exe`）+
  `cargo build --release`（`src-tauri`，出 `tl-agent.exe`）→ 关停应用 → 备份旧两个 exe 为
  `*.bak-<时间戳>` → 用 `tl-agent.exe` 覆盖 `D:\ruanjian\Threadline\Threadline.exe`、
  `tl-core.exe` 覆盖同目录 `tl-core.exe` → 重新启动。**只跑门禁不覆盖安装目录，界面上看不到任何新东西**。
- **仍未做**：只剩 4 件系统集成层的小事要人点（TESTPLAN 第十二节末段：两个来源的切换控件、
  切文件后内容跟着变、系统保存框默认名、取消不落文件）——核心 / 助手两侧的规则已由单测与冒烟覆盖；
  安卓日志（待办第 5 项，挂在 A4）。

## 2026-11-24 可观测性 / 日志（待办第 1–3 项）

- **起因**：用户问「所有操作有日志吗？未来故障能否靠日志排查」。核查结论：核心的
  `tracing_subscriber::fmt()` 只写 stdout，而助手用 `DETACHED_PROCESS` 拉起核心、不接管输出
  → 核心日志全部丢弃；`logs/` 下只有 `agent.log`（行首 unix 秒、无轮转、`webview: rendering` 刷屏）。
  范围拍板为 **1+2+3**（界面的第 4 项与安卓的第 5 项留待办）。
  设计 `docs/plans/2026-11-24-observability-logging-design.md`，计划 `-plan.md`。
- **落盘（自写，不引 `tracing-appender`）**：`foundation/logging.rs` 的 `DailyWriter`
  （`MakeWriter` + `Write`，`Arc<Mutex<State>>`）按**本地日期**写 `logs/core-<YYYY-MM-DD>.log`，
  跨天换文件时清理超过 7 个自然日的 `core-*.log`；任何 IO 失败都返回成功、句柄置空等下次重开，
  **日志坏不能反过来坏业务**。`main.rs` 的 tracing 装配移到 `--data-dir` 解析与 `logs` 目录建好之后；
  `--fix-acl` / `--autostart` 一次性入口仍在装配之前（不落核心日志文件）。stdout + 文件双写，
  `RUST_LOG` 仍可覆盖级别。
- **本地时间**：`clock::now_local()` 走 `GetLocalTime`（非 Windows 退回 UTC），tracing 的 `FormatTime`
  用 `now_local_text()`；`clock` 补 `days_from_civil`，与既有 `civil_from_days` 互逆（roundtrip 单测）。
- **打点**：
  - 隧道（`business/tunnel_runner.rs`）：启停转发（入口 / 目标）、绑端口失败、进入 Running、
    `NetworkFailed` 原因与退避秒数、重试耗尽、待确认指纹、入口 TLS 构造失败、会话建立 / 失败
    （host:port + 用户名，**不含密码 / 私钥**）、会话断开后按名单暂停与恢复、切入口重建。
  - 分享与配置包：分享开始（ip / 端口 / 包字节 / 三类计数）、关闭、被取走一次、404 原因；
    取包成功字节数与失败原因（地址经 `mask_address` 脱敏成 `http://ip:port/***`）；`open` 的 code、
    `preview` 差异计数、`apply` 落盘计数与恢复数、`document` 组装计数。
  - 接口层：最外层响应中间件记 `method` + `path`（**不含 query**）+ 状态码；401 降为 debug
    （token 轮换期间必然出现），其余 4xx/5xx 为 warn。
  - 删掉 `share_lan::stop` 原先带 `token` 的 debug 行。
- **`agent.log`**：新增 `src-tauri/src/logfile.rs`——行首 `[YYYY-MM-DD HH:MM:SS]`（`GetLocalTime`）、
  写前按 1 MB 轮转保留 `agent.log` / `.1` / `.2`；`log_debug` 受 `THREADLINE_AGENT_DEBUG=1` 控制，
  `webview: rendering=` 改走它。
- **验证**：新增 `scripts/smoke-logging.ps1`（临时数据目录起真核心，5 项全绿：当天文件存在、启动行本地
  时间、错口令 `/mobile/apply` 落 `path=… status=400`、日志不含口令与 Bearer token、关停干净）；
  单测新增 5（`logging` 命名 / 过期 / 写入 / 不可写降级）+ 3（`clock` 日期互逆 / 本地时间格式）
  + 1（`share_lan` 地址脱敏）+ 1（`interface` 响应日志不改状态）+ 4（`logfile` 行格式 / 轮转 / 追加）。
- **门禁**：`powershell -File scripts/verify.ps1` 全绿（core 330 + main 11 + wake 18 + protocol 26 +
  mobile 3、前端 21 文件 / 179 项、`pnpm build`、clippy、fmt、msocheck）。
- **仍未做**：设置页「核心日志」拆「核心 / 助手」两个来源与一键导出（第 4 项）；安卓日志落文件与导出
  （第 5 项，挂在 A4）。`/logs` 仍读 logs 目录里最新的文件——`core-*.log` 出现后它可能读到核心日志，
  行为未改。

## 2026-11-24 桌面端「配置迁移」接口层端到端验证（并修掉一个真缺陷）

- **起因**：安卓侧只能做宿主验证后，用户追问「桌面端你验证了吗」。此前的验证都在 Rust 内部
  （`tl-mobile` 单测与 `share_lan` 单测），**没有**用真核心的 HTTP 接口跑过一遍。
- **做法**：新增 `scripts/smoke-migration.ps1`——起一个**独立数据目录**的临时 `tl-core`
  （`--manual --data-dir <temp>`，桌面 App 开着也不冲突：随机端口 + 不碰用户配置），用真 HTTP API
  跑 15 项：建服务器（带凭据）+ 建转发 → `/mobile/export`（`TLMB` 魔数 / 32 位口令 / 建议名 /
  servers·forwards·credentials 计数）→ `/mobile/preview`（同机导入 = 全 replace、0 add）→ 错口令被拒
  → `/mobile/share` 地址态（无口令）→ 本机真取包（`application/octet-stream` + `TLMB`）→ 状态切口令态
  （地址消失、口令 32 位）→ 用口令解密 → 同地址第二次 404 → 重开分享走 `/mobile/fetch` → 关窗（`DELETE`）
  后端口释放 → `/shutdown` 干净退出。**结果 15 项全绿**。
- **抓到的真缺陷（已修）**：`/mobile/preview`、`/mobile/apply` 在**口令打错**时返回
  `500 internal_error`——`mobile_import::open` 把 `BundleError` 擦成字符串，落到 `ApiFailure::from` 的
  兜底分支。修法：`open` 改为保留类型 `BundleOpenError`（+`open_error_code`），接口层新增
  `From<BundleOpenError>` → **400**，`code` 与手机门面 `MobileError::ImportRejected` 同一套词
  （`auth_failed` / `not_a_bundle` / `newer_version` / `corrupted`）。顺带给「没有可导出的服务器」
  与「没有找到局域网地址」两类**当前状态不满足**的失败补了 409（原先也是 500）。
  单测 +2（`bundle_open_error_maps_to_400_with_a_code`、`empty_state_preconditions_map_to_409`），core 320。
- **前端同批复核**：`pnpm test` 21 文件 / **179 项**全绿，`pnpm build`（vue-tsc + vite）通过。
- **仍未验**：G-01 / G-02 / G-08 三个纯界面项（保存对话框、口令揭示与关窗拦截、五分钟自动关）与全部观感，
  需要人点；G-09 的手机那一半随真机。`scripts/smoke-migration.ps1` 未并入 `verify.ps1`
  （它要求本机有私网地址，放进 CI 可能因环境不同而假红；A5.2 统一收口时再决定）。

## 2026-11-24 安卓端 A1.5：同一 WiFi 扫码导入（CameraX + ML Kit）

- **结果**：导入页多了一条通道——「扫电脑上的二维码」：扫地址码 → 核心取包 → 扫口令码自动填入 →
  自动解密 → 看差异确认。文件通道原样保留，两条通道共用同一套解密 / 合并实现。
  外网恢复后（`dl.google.com` 直连 200）才具备拉取相机与条码依赖的条件，这也是本项从 2026-11-23
  顺延下来的唯一原因。
- **取包在核心**：`share_lan::fetch` 拆成 `fetch_bytes`（交出校验过的原始字节）+ `fetch`
  （base64 包装，桌面 `/mobile/fetch` 用）；门面新增 `fetch_share_bundle(address) -> bytes`。
  判据仍只有一份：私网 IPv4 / `/s/` 路径 / 5 秒 / 4 MB / `octet-stream` / `TLMB` 魔数。
  附带好处：明文请求不经过 WebView，`usesCleartextTraffic="false"` 不会挡它。
- **扫码界面**（`ui/import/ScanScreen.kt`）：CameraX 预览 + ML Kit QR 识别（只开 `FORMAT_QR_CODE`、
  `KEEP_ONLY_LATEST`）；`onDispose` 解绑相机并关闭识别器，不在后台占地；相机权限被拒时给出
  「授予相机权限」与文件通道提示。归类只做形状识别（`http://` 开头 = 地址；归一化后 32 位 = 口令），
  扫错了留在页面继续扫。
- **导入页接线**：扫码结果按类型填进「配置包」或「口令」；两者任一到齐**自动解密**
  （同一组「包 + 口令」只试一次，换包或改口令才重试）；返回键先退扫码页，不会把关卡一起关掉。
- **依赖**：`camera-camera2` / `camera-lifecycle` / `camera-view` 1.4.1、
  `com.google.mlkit:barcode-scanning` 17.3.0（**bundled** 模型，国内 ROM 无 GMS 也能用）、
  `lifecycle-runtime-compose` 2.8.3（`LocalLifecycleOwner` 新位置）。
- **代价**：debug APK 15.47 → 27.11 MB（条码模型与 ML Kit 运行时随包）。
- **门禁（2026-11-24）**：`cargo fmt --check` / `cargo clippy --workspace --all-targets -D warnings` /
  `cargo test --workspace`（core 318、main 11、wake 18、protocol 26、mobile 3）/ `msocheck` 全绿；
  `cargo ndk -t arm64-v8a build -p tl-mobile --release`、`gradlew :app:assembleDebug`（27.11 MB）与
  `:app:assembleRelease`（未签名 24.37 MB）均通过。
- **宿主端到端（代替真机的数据面验收）**：`tl-mobile` 单测 `facade_shares_and_fetches_over_lan` 用**真分享服务**
  跑完手机那三步——绑本机私网地址起分享（地址态无口令）→ 门面 `fetch_share_bundle` 真发一次 HTTP 取回
  `TLMB` 密文 → 取走后状态切口令态 → 用该口令 `preview_bundle` 解开并算出差异 → 同一地址第二次取包拿到
  「已失效」。判据（私网 / `/s/` / 超时 / 体积 / 类型 / 魔数）与一次性 token 都在这条链上被真实执行过。
- **真机待验**：`docs/TESTPLAN.md` 第十节 A-32…A-40 中只剩相机、权限、界面文案与观感，
  以及 A-36…A-39 的错口令 / 扫错码 / 断网三条人机路径。

## 2026-11-23 配置迁移：文案不再限定「只给手机」

- **起因**：用户指出「导出配置到文件」的说明写成「导出一个供手机导入的加密文件」——
  `.tlmobile` 在电脑之间搬家时同样用，包本身不区分收件人。
- **改动**：面板与四个对话框的说明统一为「另一台设备（手机或电脑）」；二维码相关文案拆成
  「手机扫码 / 电脑直接复制口令」两句，不再让桌面用户以为自己必须扫码；预览页的「手机上已有的」改「本机已有的」。
- **文件名与对话框**：建议文件名 `2026-11-23-配置.tlmobile`（原「手机」），系统保存 / 打开对话框标题统一为
  「导出配置 / 导入配置」，过滤项「Threadline 配置」（去掉按扩展名分支）。
- **错误消息**：核心 `BundleError::NotMobileBundle` 与 `/mobile/fetch` 的校验消息
  「这不是手机配置文件」→「这不是 Threadline 配置文件」，前端预检、`TESTPLAN` A-23、设计文档错误态表同步。
- **门禁**：`verify.ps1` GREEN；真核心冒烟 `/mobile/export` 返回 `2026-11-23-配置.tlmobile`，
  拿 zip 字节灌 `/mobile/preview` 返回「这不是 Threadline 配置文件」。

## 2026-11-23 设置页：旧的 `.threadline` 导入 / 导出入口下线

- **起因**：用户指出设置页同时有「隧道管理 → 导出配置 / 导入配置」和「配置迁移」，两处讲的是同一件事。
- **改动**：设置页移除那两行与两个弹窗；删除随之无人引用的 `ProfileExportDialog.vue`、`ProfileImportDialog.vue`、
  `models/profile.ts`（含测试）、`models/preferences.ts`（含测试）、`api/profile.ts`。
  本机偏好（主题 / 热键 / 两个界面开关）曾随旧包走，`.tlmobile` 不携带它们——桌面偏好回到纯本地。
- **旧包兼容**：「从文件导入」先认魔数再要口令——`PK` → 「旧版 `.threadline` 桌面配置包，请在对方电脑用新版本
  重新导出」；非 `TLMB` → 「这不是手机配置文件」。避免用户输完 32 位口令才被告知打不开。
- **保留**：核心 `POST /profile/plan`、`/profile/import` 与协议类型未删（无 UI 消费者，留给脚本或将来复用）；
  `fflate` 依赖随之无人使用，暂留以免动 lockfile。
- **门禁**：`pnpm build` 通过、`vitest` 179（−27：`profile` 16 + `preferences` 11）、`msocheck` 通过。

## 2026-11-23 桌面侧栏：网络位置开关归位 + 切换超时放宽

- **归位**：`内网 ⇄ 外网` 原先独立占一行（「快速呼出」下面），用户要求挂在「所有转发」行尾。
  改为 `.rail-tab-row` 行内布局：导航文字在左、开关靠右；**只有开关自身可点**，行内其它区域仍是导航，
  避免点导航时误切网络位置（整行可点在独立按钮上成立，塞进导航行就不再成立）。
- **撞到的坑**：切位置时 3 条在跑的隧道要逐台重建会话，实测约 10 s，`http.put` 默认 15 s 被掐断，
  界面报「核心不可达或跨源被拦」——**实际已经切成功了**。新增 `http.putSlow`（默认 40 s）供
  `serversApi.setEndpointMode` 使用；普通 PUT 的超时不动。
- **验证**：`pnpm build` 通过、vitest 206 全绿；重启应用实机确认两态下开关都完整显示不被挤压，
  切内网耗时 10 s 且无报错横幅。

## 2026-11-23 安卓端 A1.6：桌面端「配置迁移」（4 个动作 + 加密导出 + 临时分享服务）

- **结果**：设置页新增「配置迁移」面板，四个平铺动作：从文件导入 / 从局域网地址导入 / 导出到文件 /
  分享到局域网。两条出包通道（文件、局域网）产出**同一种** `.tlmobile`，口令与格式只有一份实现，
  不存在「A 通道能解、B 通道解不开」。
- **核心端点**：`POST /mobile/export`、`/mobile/fetch`、`/mobile/preview`、`/mobile/apply`、
  `GET|POST|DELETE /mobile/share`。预览与落盘各解密一次（Argon2id 约 0.2 s），**中间不缓存明文**。
- **口令**：`foundation::bundle::generate_passphrase`——20 字节系统随机 → 32 位 base32（160 bit），
  与密文出自同一次调用。界面按 4 字符一组展示；`normalize_passphrase` 认带连字符/小写的输入。
- **分享服务**（`business/share_lan.rs`）：绑**私网地址 + 随机端口**（不监听 `0.0.0.0`），
  16 字节 hex 一次性 token；地址态不吐口令，被取走一次后 404 且相位切口令态；
  「重新生成」换 token + 新口令（旧会话代数 +1 立刻失效）；`DELETE` 关窗即停、端口释放；
  前端 1 秒轮询相位，5 分钟无操作自动关窗。
- **取包**：`POST /mobile/fetch` 由核心代取。判据集中在 `foundation/net_local` + `foundation/http_get`：
  只认 `http://` + 私网 IPv4、5 秒超时、4 MB 上限、只收 `application/octet-stream`、校验 `TLMB` 魔数。
- **前端**：`api/mobile.ts`；`models/migration.ts`（口令分组/归一化、base64 互转，口径同核心）；
  `models/qr.ts` + `QrCode.vue`；`MigrationPanel` / `ExportMobileDialog` / `ImportMobileDialog` /
  `ImportPreviewDialog` / `ShareLanDialog`。Tauri 两条对话框命令加可选 `extension`
  （`.threadline` / `.tlmobile`），默认行为不变。
- **拍板记录（两处计划外决定）**：
  1. **取包放核心**，不让 WebView 直连对方地址：页面源是 `tauri.localhost`，请求局域网 IP 会被 CORS 拦；
     放在核心也把「私网 / 超时 / 体积 / 类型」四条判据收成一处。
  2. **二维码不新增 npm 依赖**：本机 `node_modules` 是 pnpm 10 装的（`layoutVersion 5`），
     当前 pnpm 9.15 因 `virtual-store-dir-max-length` 拒绝增量安装，为一个二维码重建整棵依赖树不划算。
     改为 vendored `qrcode-generator` 1.4.4（MIT，`src/vendor/qrcode.ts`，只把尾部 UMD 换成 ESM 导出），
     M 级纠错（地址 v5 = 33×33，口令 v3），并用上游真实输出做参照矩阵锁住它。
- **门禁**：`scripts/verify.ps1` **Local gate GREEN**——fmt（含 `src-tauri`）/ clippy `-D warnings` / 核心 318 /
  门面 18 + 26 / 前端 206（+14：口令归一化、二维码参照矩阵）/ `pnpm build` / msocheck 全通过。
- **端到端冒烟（2026-11-23，真核心 + 真 HTTP，脚本 `tmp/scripts/verify-a16*.ps1`）**：
  导出得 3 台服务器 / 32 条服务 / 3 条凭据、base64 2936 字符、口令 32 位；用同包回灌预览
  `replaced=3 / added=0 / kept=0`、`disconnects=2` 正确；错口令返回「口令不对，或文件已损坏」；
  分享起在 `http://192.168.28.213:<随机端口>/s/<32hex>` 且 `passphrase` 为 `null`；未带 token 的 GET 返回
  200 + `application/octet-stream` + `TLMB` 魔数（1606 字节）；**用取到的包 + 界面上的口令再走一次 preview 解密成功**；
  同一地址第二次 GET 404；相位切 `passphrase`；`DELETE` 后 `Get-NetTCPConnection` 该端口 0 监听。
- **未做**：真机联调（文件通道可先验；局域网分享要手机端扫码组件，属 A1.5 扫码通道，外网不可达阻塞）。
  验收项见 `TESTPLAN.md` 第十一节 G-01…G-09。

## 2026-11-23 安卓端 A1.5：导入通道（文件 + 口令 + 预览确认）

- **结果**：手机端有了**唯一一条配置入口**——选 `.tlmobile` 文件 → 输 32 位口令 → 核心解密并算差异 →
  「新增 / 覆盖 / 保留 / 将被断开重连」确认页 → 落盘。导入后**不自动拨号**，用户到隧道页自己开。
- **包格式**（`tl-protocol::bundle` + `tl-core::foundation::bundle`）：
  `magic "TLMB" ‖ 版本(1B) ‖ salt(16B) ‖ nonce(12B) ‖ AES-256-GCM 密文+tag`，
  明文 `gzip(JSON: BundleDocument)`；`key = Argon2id(规范化口令, salt, m=64MiB, t=3, p=1, 32B)`。
  口令规范化（去空白/连字符、转大写）只在核心实现一份，两端必须同口径。
- **落地语义**（`business::mobile_import`，**按作用域替换**）：包里出现的 `server_id` → 该服务器及其服务
  整体以包为准；包里没出现的原样保留；覆盖前先停在跑的转发再删（不停会撞端口）；凭据只在包带的时候换，
  不带就沿用手机上已有的；覆盖保留本地 `enabled`，落盘后对原本启用的服务器恢复连接。
  应用页顺序按包内数组顺序，最后用一次 `reorder_app` 定序。
- **模型侧**：`ServerStore::upsert_imported` 按**包内 id** 落盘（同步语义靠 id 稳定认出同一台），
  同 id 保留本地 `enabled`，与别的 id 重名时自动加 `(2)` 并回报改名。
- **门面**：`preview_bundle` / `apply_bundle`（解密与合并都在核心，门面只映射）；
  新增 `MobileError::ImportRejected { code, reason }`，`code` 取
  `not_a_bundle` / `newer_version` / `auth_failed` / `corrupted`，Kotlin 按 code 分支，不解析文案。
- **界面**：`ui/import/ImportScreen.kt` 三步卡片（选文件 / 输口令 / 预览确认），口令带「显示」切换与
  位数提示，4 MB 上限，错误按 code 给出不同文案，`BackHandler` 先回列表。
- **单测**：协议 26（+1 老包兼容）、核心 299（+13：往返、口令规范化、错口令、篡改密文/盐、非本包、
  新版本、截断、首次导入、覆盖、保留、重名改名、enabled 保留）、门面 3（扩展既有测试覆盖
  preview → 错口令分类 → apply 落盘）。
- **门禁**：`cargo fmt --check` / `clippy -D warnings`（workspace + all-targets）/ `cargo test --workspace` /
  前端 `pnpm test` + `build` / `msocheck`（44 项自检）全绿；`cargo ndk -t arm64-v8a build -p tl-mobile --release`
  通过；`gradlew :app:assembleDebug` BUILD SUCCESSFUL。
  **agent 侧 clippy/test 未跑**：本机 Threadline 正在运行（锁 sidecar），`src-tauri` 本轮零改动。
- **计划修正（实作时定）**：① 解密/合并落在 `tl-core`（`foundation/bundle.rs` + `business/mobile_import.rs`），
  没有按计划初稿放进 `tl-mobile/src/import.rs`——门面禁止藏规则（A5 的 R7 会拦）；
  ② 「口令错」与「内容被改动」在密码学上不可区分（GCM 认证只有一个结论），合并为 `AuthFailed`，
  界面文案写成「口令不对，或文件已损坏」；③ 首版包里**不带图标**（手机磁贴用首字），`BundleForward` 无 `icon`。
- **未做（下一批）**：**扫码通道（同一 WiFi）与局域网拉包**——需要 CameraX + ML Kit，本机外网不可达
  （直连与代理均 000），Gradle 依赖下不来；入口文案已写明「下一步接入」，不做点了没反应的假按钮。
  另：桌面端 A1.6「配置迁移」未开工，所以目前没有真实的 `.tlmobile` 可导入（联调要等 A1.6）。

## 2026-11-23 安卓端 A1.4：Compose 三 tab 骨架

- **结果**：安卓端第一个产品界面落地——`MainActivity` → `AppScaffold` 三个 tab（应用 / 隧道 / 设置）。
  应用页是 2 列磁贴网格（首字图标 + 名称 + `host:port` + 状态点，只列 `inApp` 的服务）；
  隧道页按服务器分卡，卡头总开关对组内服务逐条启停、组内每行有自己的开关与错误行；
  设置页给网络位置二选一、导入入口、核心数据目录与版本。页头「内网 ⇄ 外网」开关与桌面同语义
  （外网紫、比会话开关小一号、切换即写入本地偏好）。
- **装配顺序**：`TlApp`（Application）`installKeystore(KeystoreCipherImpl())` →
  `CoreService`（前台服务，`dataSync` 类型 + 低优先级常驻通知）`init(filesDir/core)` + `subscribe` →
  `CoreRepository` 把核心状态投影成 `StateFlow`（`changed()` 只触发整体重拉）。UI 不读文件、不建 SSH 会话。
- **依赖**：Compose BOM 2024.10.01 + activity-compose 1.9.3 + material3，版本全部钉在
  `android/gradle/libs.versions.toml`；打开 `buildFeatures.compose/buildConfig`；
  `MainActivity` 成为 launcher，`SpikeActivity` / `WebSpikeActivity` 保留但不再导出。
- **演示数据**：debug 包且核心一条配置都没有时注入 `DemoData`（副标题标「演示数据」），
  release 不会出现；A1.5 的导入通道进来后自动让位。
- **门禁**：`gradlew :app:assembleDebug` BUILD SUCCESSFUL、无 warning，APK 17,664,753 字节（16.8 MiB）。
  Rust 与前端零改动，未跑 `verify.ps1`（Gradle 尚未纳入门禁，A5.2）。
- **未做**：真机点检（本机无设备在线），条目见 `TESTPLAN.md` 第九节；磁贴点击与「导入」当前只给提示
  （内置浏览器 A3、导入通道 A1.5）；卡片总开关是服务级映射，会话级要等 A2 的 keeper。

## 2026-11-20 发布 v0.4.2

- **版本**：`0.4.2`，提交 `5ae49f2`，tag `v0.4.2` 已推送；`main` 从 `b39b0d8` 前进到 `5ae49f2`。
- **内容**（自 `v0.4.1` 起 3 个提交）：新增「每条转发的 HTTP 头改写（默认关）」`c26ab88`、服务器管理
  「虚拟机」`7b6f246`；另修掉门禁脚本的 sidecar 过期问题 `b39b0d8`（仅开发侧）。用户可见的**没有修复项**，
  两条都是新功能。
- **门禁**：`scripts/verify.ps1` → Local gate GREEN（workspace 279 / 11 / 1 / 24 / 18 + agent 9、
  `clippy -D warnings` ×2、`fmt --check` ×2、`vue-tsc`、`vitest` 186、`vite build`、`msocheck`）。
- **发布**：Release 由 tag 触发，正文由 `scripts/release-notes.ps1` 从 CHANGELOG 生成；
  产物 `Threadline_0.4.2_x64-setup.exe` / `Threadline_v0.4.2_x64-portable.zip` / `SHA256SUMS.txt` 已附上，
  `Release` 流水线结论 success（约 24 分钟）。
- **遗留**：真机只覆盖 deva（libvirt 11.2.0）；「不在 libvirt 组」的横幅与 guest 侧内存口径仍记在 `TODO.md`。

## 2026-11-20 服务器管理：虚拟机（P4）

- **结果**：管理页「虚拟机」由占位转正 —— `virsh` 列表（主要 / 详细两档密度）、详情 / 磁盘 / 网络 / 串口控制台
  四页签、行内「⋯」动作（开机 / 优雅关机 / 重启 / 暂停 / 继续 / 强制断电 / 开机自启）与两套确认
  （强制断电要勾「我知道」）。资源环用 `RingGauge`：CPU 环是负载百分比，内存环是实占值。
- **门禁**：`cargo test --workspace` 279 / 11 / 1 / 24 / 18、`clippy -D warnings`（workspace + agent）、
  `fmt --check`（两套）、`vue-tsc`、`vitest` 20 文件 / 186 条、`vite build`、`msocheck` 全绿
  （`scripts/verify.ps1` → Local gate GREEN）。
- **真机冒烟**：`deva`（libvirt 11.2.0，3 台域）跑通列表 / 详情 / 磁盘 / 网络 / 串口控制台
  （`virsh console proxy` 实连）。过程中修掉三处只有真机才暴露的问题：
  ① `domstats` 不认 `--inactive`（带上报错被 `2>/dev/null` 吞掉，CPU / 磁盘 / 网速一起归零）；
  ② 缺 `--cpu-total`（默认不输出 `cpu.time`，CPU 环永远 `—`）；
  ③ 磁盘只靠 `domstats`（只覆盖运行中的域）→ 改为 `domblklist --details` + `domblkinfo`。
- **详情**：设计 `plans/2026-11-20-vm-admin-design.md`、实施记录 `plans/2026-11-20-vm-admin-plan.md`；
  模型 `crates/tl-core/src/models/server_admin/vms.rs`、前端 `src/views/admin/VmsPanel.vue`、
  `src/views/admin/VmConsole.vue`、`src/models/vms.ts`。
- **完成时的遗留**：①「不在 libvirt 组」的横幅文案没有受限账号实测；② guest 侧真实内存用量拿不到
  （这台机器 `dommemstat` 只回 `actual` / `rss`），界面展示宿主 RSS 并按分配量封顶；两项均记在 `TODO.md`。

## 2026-11-19

### 发布 v0.4.1

- **版本**：`0.4.1`，提交 `c2778a2`，tag `v0.4.1` 已推送；`main` 从 `f07198d` 前进到 `c2778a2`。
  Release 由 tag 触发（`.github/workflows/release.yml`），正文由 `scripts/release-notes.ps1` 从
  `CHANGELOG.md` 的 0.4.1 节生成，安装包 + 便携包 + `SHA256SUMS.txt` 随 Release 附上。
- **变更说明（面向从 0.4.0 升上来的用户）**：
  - 新增 — 服务器终端（管理页「终端」转正，单会话登录 shell，切模块不断开、返回隧道页断开）；
    页头切换服务器（管理页内换机器，停在当前模块）；「本机访问」（本机程序也能用域名打开）。
  - 变更 — 侧栏顺序按使用频率重排为 概览 / 终端 / 文件管理 / 容器管理 / 虚拟机 / 进程管理 /
    网络管理 / 防火墙 / 服务与自启 / 日志；窗口切后台/收托盘时停止界面渲染与卡片流光动画。
  - 修复 — 核心重启后第一次进容器控制台报「连不上核心」（WS 握手前先刷新一次令牌）。
- **门禁**：`cargo test --workspace` 257 / 11 / 1 / 24 / 18、`clippy` 与 `fmt` 两套 workspace、
  `pnpm typecheck`、`pnpm test` 155、`pnpm build`、`msocheck` 全绿；`pnpm tauri build` 产出
  `Threadline_0.4.1_x64-setup.exe`（7.55 MiB）。tag 流水线会再跑一遍完整门禁（含 agent 侧四关）。
- **未完成（不影响本次发布）**：U-42 / U-43 / U-44 真机验收仍待真实 SSH 服务器；B6（容器控制台改用
  共用纯件）记录在 `TODO.md`。

## 2026-11-18

### 新增：本机访问（把本机程序也接进域名访问）

- **需求**：本机在跑的程序（`127.0.0.1:3000` 这类）也要能用 `app.zly.m` 打开，不再为了一个本机服务去
  建一条 SSH 隧道绕一圈。用户口径：「本机相当于已经连上的一个 SSH 隧道」，且**入口侧不要特殊逻辑**。
- **形态**：`ServerDto` 新增 `kind: ssh | local`；`ServerStore::list()` 注入内置条目「本机」
  （`id = local`，恒已连接、恒启用，不写进 `servers.json`；非 Windows 构建不注入）。
  本机下的转发与普通转发同构（`server_id = local`），`remote_host/remote_port` 就是本机程序地址。
- **传输**：`engine::serve_listener` 的会话参数换成 `Upstream::{Ssh, Direct}`；`Direct` 用
  `TcpStream::connect` 连目标（同一 10 秒预算），之后共用现有管线——入口 TLS 终止、HTTP Host 改写、
  流量计数、并发上限全部复用；keepalive 心跳只在 `Ssh` 时跑。
- **状态口径**：本机转发绑上端口即 `Running`；目标端口没开只影响那一次连接（`last_error` 记一句话），
  不进退避、不把整条转发标红。`session_connected("local") = true`，`disconnect_session` 明确拒绝。
- **模型纪律**：本机条目的改名 / 删除 / 启停 / 改配置 / 确认主机密钥一律拒绝；`connect_params` 直接报
  「不需要 SSH 会话」。文件里手改出的 `kind: local` 读取时归一成 `ssh`，防止伪造第二个本机。
  分享包（导入预判与落地）全程跳过内置条目。
- **前端**：侧栏把「本机」置顶并标「内置」，卡片收起连接开关 / 管理 / 编辑 / 删除，新增「本机恒已连接」；
  新建转发的服务器下拉多一项「本机（跑在这台电脑上的程序）」，远端地址默认 `127.0.0.1`；
  隧道排序弹窗不列本机（它永远在最前）。
- **门禁**：`cargo test --workspace` 251 + 11 + 24 + 18 全过（新增 6 项：本机注入不落盘 / 拒绝一切写操作 /
  伪造条目归一 / Direct 出口端到端回显 / 本机转发不起 SSH 会话即 Running / 接口契约与 409）；
  `cargo fmt --check`、`cargo clippy -D warnings`、`msocheck`（分层与依赖方向）、`pnpm typecheck`、
  `pnpm test`（142）、`pnpm build` 全绿。
- **未做（记在 `TODO.md`）**：真机上把一个真实本机程序接上域名跑通（含 hosts 与 https 本地终止两档）。

## 2026-11-13

### 发布：v0.2.1

- **内容**：检查更新与主动升级（`check_update` / `download_update` / `install_update`，静默安装后由
  NSIS `POSTINSTALL` 拉起新版）；域名入口的 HTTP 头改写（上行 `Host` 换成转发里填的远端地址、
  下行 `Location` 换回 https）；再次唤起（托盘 / 热键 / 双击）回到「应用」页。
- **历史形态修正**：`scripts/release.ps1` 原来用 `git commit-tree` 造**孤儿提交**，每次发版强推后
  远端只剩一个 commit，看不出任何演进。已改为推完整历史：以 `v0.1.0`（`6868a52`）为基线构造根
  提交（`24075c4`），把之后的 19 个提交逐个重放（`git rebase --onto`），`git diff` 与重写前为空。
  远端 `main` 现为完整历史，`v0.2.1` tag 指向 `cb51ac8`。脚本的 `-DryRun` 输出同步更新。
- **本地部署**：`d:\ruanjian\threadline` 静默安装到 0.2.1，`FileVersion = 0.2.1`，进程正常。
- **未验证**：GitHub Actions 出包状态。本机到 `api.github.com` 的通道中断（代理返回 000、
  直连同样失败；而 `baidu` 经代理 200、SSH 推送 `20.205.243.166` 正常）。CI 由 GitHub 侧执行，
  不受本地网络影响，恢复后可在 Actions 页确认。

### 重构：仓库布局扁平化（去掉 `project/` 中间层）

- **背景**：工作区根本该是「各项目独立仓库并列」，但 threadline 被放进 `project/threadline/`，
  内层 `.git` 又从未建立——项目文件由外层仓库跟踪、路径多一层。连带后果：发版必须
  `git subtree split` 才能推到 GitHub（远端是扁平结构）。
- **改法**：项目文件提到 `threadline/`（= GitHub 仓库根，路径与远端一致）。
  `TODO.md` / `DONE.md` / `TESTPLAN.md` / `decisions/` / `knowledge/` / `archive/` / `plans/`
  全部回到项目内的 `docs/`——第一次搬到了工作区根，误判为"跨项目文档"，实际内容全属于本项目，
  已纠正。工作区根只留 `README.md`、`AGENTS.md`、`scripts/verify.sh` 这类工作区级文件。
- **引用清理**：19 处 `project/threadline/...` 改写为项目内相对路径。
- **git 视角**：176 个 rename，历史完整保留（旧路径仍可在历史里查）。
- **验证**：`vite build`、`msocheck`、`cargo test --workspace` 164+10+24+18 全过、`pnpm build` 正常。
  工作区 `scripts/verify.sh` 的调用路径已改（本机无 bash，未实跑）。
- **新增** `scripts/release.ps1`：一条命令构造单提交快照 + 打 tag + 推 main，
  结构扁平后不再需要 `git subtree split`；`-DryRun` 已验证。
- **备份**：`d:\my\zlyuancn\threadline-backup-20261113`（不含 node_modules/target/dist）。

### 新增：配置导入导出（`.threadline` 包）

**需求**：把一组「隧道 + 转发」分享给团队。只导结构，不含密码/私钥；两级勾选；导入前逐条预览
新建/跳过/覆盖；图标作为文件随包；主题与快捷键可选导出。设计与计划见
`docs/plans/2026-11-13-profile-import-export-design.md`、`...-plan.md`。

**改法**：
- Core：`ServerDto` 增加派生字段 `needs_credential`（`serde(skip)`，列表/创建/编辑/启停四个返回点统一重算）；
  允许空凭据的连接存在，但拒绝启用与连接，并把「还没填密码」翻成不可重试结局（不进 keeper 退避循环）；
  新增 `TunnelStore::config_conflict`（配置级端口/域名冲突，与 create/patch 同一套规则）；
  连接 id 按现有集合去重（中文名 slug 相同不再撞 id）；新增 `POST /profile/plan` 与 `POST /profile/import`。
- UI：零依赖 ZIP 读写（`src/models/zip.ts`，写 stored、读 stored+deflate，带条目数与总量上限）；
  `profile.ts` 负责勾选收集、打包、图标校验（128KB）与路径过滤；`preferences.ts` 负责主题/快捷键差异与写回；
  设置页「隧道顺序」改「隧道管理」，新增导出/导入两个弹窗；侧栏与启停提示补「待填密码」。
- 覆盖语义：只改名称/主机/端口/用户名/认证方式/保活，**不动 `credential_id` 与 `host_key_fingerprint`**。

**验证**：Rust `cargo test -p tl-core` 164 项、`cargo test -p tl-protocol` 10 项、clippy 通过；
前端 `vitest` 70 项（新增 zip 5 / profile 13 / preferences 7）、`vue-tsc --noEmit`、`vite build`、
`msocheck` 通过。TESTPLAN 增 U-16 / U-17。导出的包另用 **Windows 自带 `Expand-Archive`** 打开验证过
（解出 `profile.json` / `README.txt` / `icons/*.png`），确认是标准 zip 而非"只有自己读得通"。

**端到端（真实核心 + HTTP，2026-11-13）**：临时数据目录起 `tl-core --manual`，依次打
`profile/plan → profile/import → /servers → /servers/{id}/enabled → 再次 plan/import → 覆盖导入`。
抓出并修掉两个单测覆盖不到的缺陷：

1. `needs_credential` 原本用 `#[serde(skip)]`，它**连序列化一起跳过**——`/servers` 响应里根本没有
   这个字段，界面永远看不到「待填密码」。改为 `#[serde(default)]`：落盘冗余一份，读回由 `decorate`
   按 `credential_id` 重算覆盖（`crates/tl-protocol` 的测试改为断言字段**必须出现**在 JSON 里）。
2. 覆盖导入只增加 `created_forwards`、不加 `created_servers`，界面会显示「写入 0 条连接」，看起来像失败。
   统一为「写入 = 新建 + 覆盖」计数，同时去掉导入面板里无意义的「导入后保持停用」开关
   （包里没有密码，启用必然 409，开关只会制造"关掉就该自动连"的误解）。

实测确认（超出单测范围的行为）：拒绝启用返回 `409 credential_missing` 且带中文原因；重复导入落到
`failed` 而不是写出脏数据；覆盖导入**不改** `credential_id`、也**不用**文件里的 `SHA256:evil` 顶掉
已信任的 `SHA256:known`；转发的 `local_port` 与 `auto_start` 按文件更新。

### 发布：v0.2.0

- 版本号 `0.1.0 → 0.2.0`：`package.json`、根 `Cargo.toml`（`workspace.package`）、`src-tauri/Cargo.toml`、
  `src-tauri/tauri.conf.json` 四处一致；界面角落与导出包的 `app_version` 改为由 vite `define` 注入，
  版本号只留 `package.json` 一个真相。
- `CHANGELOG.md` 补 0.2.0：新增配置导入导出与「待填凭据」状态；修复凭据被无谓重建与连接 id 撞车；
  变更项记录原生文件对话框的回归修复。
- 发布历史用 `git subtree split -P threadline` 拆成扁平结构（105 个提交，`package.json` 在根，
  与 GitHub 现有布局一致），annotated tag `v0.2.0` 打在该提交上（`29ea917`）。
- GitHub Actions `Release`（run 43376934401）：门禁 job 与构建 job 均 success，Release 已发布
  https://github.com/zlyuancn/Threadline/releases/tag/v0.2.0 ，资产 3 个（安装包 / 便携包 / `SHA256SUMS.txt`）。
- 推送通道踩坑：本机 `ssh` 无法解析 `github.com`（系统 DNS 正常、`Test-NetConnection` 22 通），走 IP
  `20.205.243.166`；`zly-app` 密钥只读（`Permission to ... denied to zly-app`），有写权限的是
  `~/.ssh/zlyuancn-tl`。已写入本机 `.git/config`（`remote github` + `core.sshCommand`），**不入库**。
- 本机安装升级到 0.2.0（`d:\ruanjian\threadline`），`FileVersion` 与启动均验证通过。
- **遗留**：GitHub `main` 仍是 v0.1.0 的单快照提交、与本地历史无共同祖先，更新需强推
  `git push --force github release/v0.2.0:main`；未执行，等明确授权。

### 修复：同一条转发在首页卡片与应用磁贴上的默认图标不一致

**用户报**：`mypc远程桌面`（RDP，本机 3389）在首页「端口转发」卡片上是 TCP 的「两条线」图标，
在「应用」页磁贴上却是显示器图标。

**根因**：协议图标写了两份。`ForwardTile` 有完整的 `Record<LocalScheme, string>`（http/https/ssh/rdp/tcp），
`ForwardCard` 只有 `web ? 地球 : TCP` 两种兜底——RDP/SSH 一律落成 TCP 图形。

**改法**：
- `src/models/forwardIcon.ts` 导出唯一的 `PROTOCOL_GLYPHS` / `protocolGlyph(scheme)`，卡片与磁贴同源取图。
- `ForwardCard` 用 `schemeOf(view)` 决定图标并加 `is-<scheme>` 配色类；`styles.css` 补齐 ssh 青 / rdp 橙 /
  tcp 中性（web 仍是薄荷），与磁贴同一套语义。
- 单测 +3：五种协议齐全、rdp/ssh 不与 tcp 共用图形、http 与 https 同图。

**验证**：`vitest` 45 项通过（`forwardIcon` 6 项）、`vue-tsc --noEmit`、`vite build`、`msocheck` 通过；
Rust 侧无改动故未重跑。

## 2026-10-20

### 修复：「启动服务」后隧道显示未连接，其实是**查询失败被当成了没连上**

**用户补充的复现条件**：问题出现在「停止服务 → 启动服务」之后。

**根因（比"缺提示"更根本）**：
- `servers.refresh()` 里写的是 `sessionViews[i]?.connected ?? false`——
  会话查询**失败**（核心刚重启、token 已轮换）被折叠成 `false`，界面于是断言"未连接"。
  实际隧道可能已经连上了，只是这一次没问到。
- HTTP 客户端对 401 没有任何反应：核心每次启动都会轮换 token，之后所有请求继续 401，
  界面只能靠 F5 恢复。

**改法**：
- 会话状态改成**三态**（`connected` + `known`）：查到才更新，查不到保留上一次；
  从未查到过则显示「状态未知」，而不是"未连接"。
  合并逻辑抽到 `src/models/sessionState.ts`，vitest 覆盖 4 条（含"失败不能写成 false"）。
- HTTP 客户端遇 401：重新注入 bootstrap（token）后**重试一次**，不再整页卡死。
- 隧道行新增「状态未知」标签（悬停说明"核心可能正在启动或不可达"）。

**验证**：前端 16 项测试通过（新增 4 项）；`pnpm build` 通过；门禁全绿。

- 门禁：cargo test 147 项 + agent 4 项 + frontend 16 项 + msocheck 44 项 + clippy + fmt + 构建全绿。

## 2026-10-20

### 修复：隧道「未连接」时没有任何原因

**用户报**：隧道行只显示「未连接」，开关是开的，但看不出为什么没连上（端口行反而有原因）。

**根因**：`session_error` 这个概念根本不存在。端口行的原因是 `last_error`（转发层），
隧道会话建立失败只在 `ensure_session` 里被翻成 `Err` 返回给调用方，**从未落到任何可读的地方**。

**改法**：
- `ServerDto` 增加 `session_error`（`skip_serializing_if = "Option::is_none"`，运行时字段不落盘）。
- `ServerStore` 增加内存表 `session_errors`：`set_session_error` / `clear_session_error`，
  `list()` 时填进 DTO —— 与隧道 `last_error` 同一套思路。
- `TunnelRunner::ensure_session`：失败时记 `engine::describe(&outcome)`；
  连上后**清除**，避免挂着一个过期的失败理由。
- 界面：隧道行「未连接」下面就地显示原因，悬停看全文。

**验证**（`scripts/e2e-session-error.py`，指向必然连不上的 `127.0.0.1:1`）：
```
session_error: 端口 1 没有回应 SSH 握手（对方不是 SSH 服务？），详情：由于目标计算机积极拒绝，无法连接。 (os error 10061)
SESSION ERROR: GREEN
```

- 测试：新增 1 条（错误随列表带出、连上后清除）。
- 门禁：cargo test 147 项 + agent 4 项 + frontend 12 项 + msocheck 44 项 + clippy + fmt + 构建全绿。

## 2026-10-20

### 重构：三进程 → 两进程（Wake 并入 Agent）

**动机**：`tl.exe`（Wake）不独占任何资源，全部工作就是"探一下核心、必要时起个进程"，
属于可以内联的启动编排。多一个二进制的成本是实际的：用户要记住双击哪个、打包多一份、文档多一节。

**做法**：`crates/tl-wake` 保留但**不再产出二进制**，只提供 `ensure_core(data_dir)`；
助手在两个时机调用它——启动时（后台线程，不阻塞窗口）与「启动服务」按钮。

**为什么不合并另外两个方向**：
- Agent 并入 Core：SYSTEM 自启会话里起不了界面，且界面崩溃会带走全部转发。
- Core 并入 Agent：转发挂在带界面的进程里，"零登录会话仍要服务"直接消失。

保留"无头核心 + 有界面客户端"这条边界，比减少进程数更重要。

**连带改动**：
- `externalBin` 只留 `binaries/tl-core`；`bundle-sidecars.ps1` 不再暂存 `tl.exe`。
- 删除 `scripts/smoke-wake.ps1`；`audit-lifecycle.ps1` 改为直接起核心，
  断言契约与 healthz（7 项仍全绿）。
- 移除 `wake_candidates` 及其测试；文档（AGENTS/README）改为两进程表述，并新增
  `docs/plans/2026-10-20-two-process-design.md` 记录取舍。

**验证**：核心未运行时只启动助手 → 8 秒内 `tl-core.exe` 出现，
`agent.log` 记录 `startup: core ensured` 与 `core alive -> true`；
生命周期巡检 `LIFECYCLE AUDIT GREEN`。

**踩坑记录**：给 `audit-lifecycle.ps1` 加中文注释后脚本**静默失效**——
Windows PowerShell 5.1 按 ANSI 读 .ps1，中文注释的尾字节把下一行"吃掉"了
（`Start-Process` 整句被并进注释），表现为"命令执行了但什么都没发生"。
已改回纯 ASCII 注释，并把这条写进 `docs/knowledge/guides/windows-platform-traps.md`。

- 门禁：cargo test 146 项 + agent 4 项 + frontend 12 项 + msocheck 44 项 + clippy + fmt + 构建全绿。

## 2026-10-20

### 修复：核心启动后，已启用的隧道没有自动恢复连接

**用户遇到**：核心重启后，隧道开关是「启用」，但状态「未连接」，端口报错——需要手动点一下才好。

**根因**：启动恢复（`startup_autostart`）对每条启用的隧道**只尝试一次**连接，
失败就算了。而启动那一刻恰好撞上本机安全软件对新二进制的拦截（HTTP 403），
于是一次失败 → 永久停在"启用但未连接"。语义上也不对：
开关表示"我希望它连着"，就该一直尝试。

**改法：会话守护（keeper）**
- 每条启用的隧道挂一个守护任务：会话不在就重连，连上后每 5 秒巡检一次；
  失败按退避重试（上限 30s）。
- **只对网络类失败重试**：指纹待确认 / 指纹不一致 / 认证被拒属于"人没处理"，
  重试一万次也不会变，反而会把服务器惹到封 IP —— 直接停下等人。
  （`wants_retry()` 有单测锁定这条边界。）
- 关掉开关时 `stop_keeper` 主动取消，避免守护把连接又拉回来。
- 确认指纹之后调 `after_host_key_accepted`：把守护和"启用"的端口重新拉起，
  否则用户刚处理完的那次失败已经把守护停掉，界面仍显示未连接。

**验证**（`scripts/e2e-keeper.py`，真实服务器）：
```
--- 模拟核心重启 ---     重启后自动连上: True
--- 模拟会话被断开 ---   断开后 connected: False -> 守护自动重连: True
KEEPER: GREEN
```

- 门禁：cargo test 146 项 + agent 6 项 + frontend 12 项 + msocheck 44 项 + clippy + fmt + 构建全绿。

## 2026-10-20

### 改进：握手失败时区分「对方不是 SSH」与「本机安全软件拦截」

**现象**：面板报「端口 33303 上不是 SSH 服务（收到：HTTP/1.1 403 Forbidden）。请确认主机与端口是否正确」，
但同一时刻用 Python 直连同一目标拿到的是 `SSH-2.0-OpenSSH_10.0`。

**定位结论（多次复现）**：
- 同一时刻、同一目标，`python.exe` 正常、`tl-core.exe` 收到 HTTP 403 → **按进程拦截**，与端口无关。
- **每次重新构建**出新的 `tl-core.exe`，拦截就会重新出现；过一会儿（安全软件重新评估后）同一条探测又变成 `ok`。
  这解释了为什么"时好时坏"：不是网络抖动，而是可执行文件的**哈希变了要重新放行**。

**改法**（不试图绕过安全软件，只把话说清楚）：
- `diagnose_connect_error` 嗅到横幅以 `HTTP/` 开头时，不再说"请确认主机与端口"，
  改为：「这不是 SSH 服务的响应。多半是本机安全软件拦截了这个程序，请把 `<当前 exe 的完整路径>` 加入白名单后重试。」
- 其它两种仍然分别报"不是 SSH 服务"与"没有回应握手"。

**验证**：重建后探测从 403 变为 `ok`（连接、指纹、登录全部通过）；恢复后的 `deva` 与 `HA` 均正常。

- 门禁：cargo test 145 项 + agent 6 项 + frontend 12 项 + msocheck 44 项 + clippy + fmt + 构建全绿。

## 2026-10-20

### 修复：新建的隧道重启后消失（版本号写 1、作废阈值判 2）

**用户遇到**：刚建好的隧道，重启后没了。

**根因（我自己引入的）**：v2 为了"旧数据不迁移"加了启动时留档逻辑
`if schema_version < 2 { 改名备份 }`，但两个 Store 写入时用的常量仍是
`SCHEMA_VERSION = 1`。于是**每次启动都把上一轮刚写的配置当旧数据作废一次**，
表现为"重启即丢配置"。更糟的是备份文件名固定，第二次留档会把第一次的覆盖掉。

**改法**：
- `tl_protocol::SCHEMA_VERSION = 2` **单一定义**；两个 Store 与启动时的作废判断都用它，
  从结构上消除"写 A、判 B"的漂移。
- 备份文件名带时间戳，重复留档不再互相覆盖。
- 新增测试 `written_file_declares_the_current_schema_version`：断言写盘版本等于共享常量且 ≥2。
- 从留档恢复用户配置：`scripts/restore-config.py` 把 `*.bak` 重新盖回（版本号改成 2），
  其中 `HA` 转发原来指向已不存在的 `srv_deva_5796`，重指到现存隧道。

**验证**（`scripts/e2e-persist.py`）：
```
before restart: tunnels=['deva'] forwards=['HA']
after  restart: tunnels=['deva'] forwards=['HA']
PERSIST: GREEN
```

- 门禁：cargo test 145 项 + agent 6 项 + frontend 12 项 + msocheck 44 项 + clippy + fmt + 构建全绿。

## 2026-10-20

### 修复：合并页面时把「确认主机密钥」的入口弄丢了

**用户遇到**：开隧道开关只弹一个 `主机密钥待确认：SHA256:…` 的错误，没有任何地方能确认指纹，
首次连接就此死锁。

**根因**：v2 把两张表合并成一页时，隧道行的「主机密钥」列连同「信任/拒绝/核对本机」一起被删掉了，
但后端仍然坚持"未知指纹必须先确认"——功能还在，入口没了。

**改法**：
- 隧道行状态列改为**三态**：待确认主机密钥（显示指纹 + 信任并记录 / 拒绝 / 核对本机）＞ 已连接 ＞ 未连接。
- 「信任并记录」之后**自动打开隧道**（用户本来就是要连它），并提示恢复了几个端口。
- 「核对本机」用 `~/.ssh/known_hosts` 做参照物，结果分三档：一致（绿）/ 不一致（红，勿信任）/ 无记录或哈希格式（灰）。
- 开关失败且原因是待确认时，不再甩库报错，改为一次提示「指纹已显示在状态列，点信任并记录」。
- 错误码：`待确认` 与 `拒绝了该认证方式` 归为 **409 conflict**（原来落到 500）。

**验证**（`scripts/e2e-trust-flow.py`，真实服务器）：
```
未信任时开隧道 -> 409 conflict「主机密钥待确认：SHA256:…」
GET /hostkey   -> pending_fingerprint 可见
accept         -> 200
再开           -> 走到认证阶段（密码是故意填错的），trusted_fingerprint 已落盘
```

- 门禁：cargo test 144 项 + agent 6 项 + frontend 12 项 + msocheck 44 项 + clippy + fmt + 构建全绿。

## 2026-10-20

### 重构（v2 界面与模型）：取消独立「凭据」、隧道与端口混合展示、深色紧凑主题

用户要求：① 去掉凭据单独管理，创建隧道时一起创建；② 隧道和端口转发混合显示；③ 界面太丑。
确认过的取舍：**旧数据不迁移，直接作废**（留档为 `*.v1.bak`）。

**模型**：
- `CreateServerRequest` 增加 `username` / `kind` / `secret` / `passphrase`；
  `ServerDto` 增加 `username`（列表与表单直接用），`credential_id` 退化为内部引用。
- `Services::create_server` 在创建隧道时**顺带创建登录材料**（DPAPI 加密，名称带内部前缀），
  创建失败会回滚，不留孤儿记录；`patch_server` 在改用户名或换密钥时重建材料并切换，
  旧材料随之清理。
- 界面上不再有「凭据」页/接口调用；`credentials` 仅作为内部存储存在。
- 旧版 `servers.json` / `tunnels.json` 在启动时按 `schema_version < 2` 改名留档，从空白开始。

**界面**：
- 单一页面「端口转发」：树形表格，隧道为父行、其下端口为子行；隧道行带「加端口」。
- 新建隧道表单直接含用户名、认证方式、密码/私钥（私钥可一键读本机），不再有"先建凭据"这一步。
- 深色 + 紧凑主题：深底 (#0d1015)、低饱和强调色、更小行高与字号，
  Element Plus 走 `html.dark` + CSS 变量覆盖（`--el-component-size-small`、表格 padding 等）。

**验证**（`scripts/e2e-inline.py`，真实服务器）：
```
POST /servers { username, kind, secret }（不再有 credential_id） -> 201，返回 username=root
POST /servers/{id}/probe -> stage=auth「服务器拒绝了该认证方式」
   ← 证明登录材料确实由隧道自建并被使用（能连上、走到认证这一步）
旧数据留档：servers.json.v1.bak / tunnels.json.v1.bak
```

- 门禁：cargo test 144 项 + agent 6 项 + frontend 12 项 + msocheck 44 项 + clippy + fmt + 构建全绿。

## 2026-10-20

### 修复：开关开着、状态已停止，界面不给原因

**用户质问**：「状态和开关都不一样，你怎么验证通过的？」

开关=意图、状态=现实，这个两分本身是刻意的；**问题在于现实与意图不符时，界面没有就地解释**：
原因当时只写在「最近错误」列（表格最后，需要横向滚动），而该列内容还可能是**过期错误**
（隧道关掉后，旧错误仍留着），看起来就更像自相矛盾。

- 状态列就地显示原因，并且**优先报当前阻塞点**：
  - 隧道没启用 → 「隧道「deva」未启用」
  - 隧道正常才回落到上次错误（避免拿过期错误当现在的原因）
  - 隧道信息未加载时不瞎猜
- 判定逻辑抽到 `src/models/forwardStatus.ts`，用 vitest 覆盖 5 条
  （运行中不说话 / 未启用优先 / 回落到错误 / 不编造 / 缺数据不崩）。
- 隧道列不再重复标记，原因只有一处，避免两处信息打架又对不上。

**顺带承认的验证盲区**：之前的 `e2e-*.py` 验证的都是**后端契约**
（409、`last_error`、连接数 0），**没有覆盖「界面看着是否自洽」**，
所以"验证通过"与"用户看到的矛盾"可以同时成立。这类 UI 判定现在有了单测。

- 门禁：cargo test 144 项 + agent 6 项 + frontend 12 项 + msocheck 44 项 + clippy + fmt + 构建全绿。

## 2026-10-20

### 修复：隧道未启用，端口转发却照跑（开关变成了空话）

**用户发现**：所有隧道都是「未启用」，端口转发却显示「运行中」而且真的能访问。

**根因**：启动端口转发时**无条件**调用 `ensure_session`，也就是"要跑就顺手建会话"，
完全没有看隧道层的意图。于是隧道开关停在 `false`，会话和监听却已经建好——
开关和现实各说各话。

**改法**（意图必须是硬约束，而不是展示字段）：
- `ConnectParams` 带上 `enabled`；`TunnelRunner::start` 在建会话**之前**检查，
  未启用则直接拒绝：状态保持 `Stopped`，`last_error = 隧道未启用：请先在「隧道」页启用这条隧道`，
  返回 409 `conflict`——**不会偷偷建会话**。
- `set_last_error` 改为对"从未启动过"的条目也生效（`or_insert_with(Runtime::new)`），
  否则这种拒绝在界面上毫无痕迹（用户点了启动什么也看不到）。
- `ServerStore::patch` 不再处理 `enabled`（纯配置路径），改由 `set_enabled` +
  业务层编排；`PATCH /servers/{id}` 里若带 `enabled`，接口会转交
  `set_server_enabled`，保证"改开关 = 连带建立/断开会话"。
- 界面：端口转发表在「隧道」列显示「隧道未启用」标记，省得用户以为是自己填错了。

**验证**（`scripts/e2e-gate.py`，真实服务器）：
```
隧道未启用时启动端口 -> 409 conflict，state=stopped，
                        last_error=隧道未启用：请先在「隧道」页启用这条隧道
                        本核心到服务器 ESTABLISHED = 0（没有偷偷建会话）
打开隧道后            -> state=running，ESTABLISHED = 1
GATE: GREEN
```

- 测试：新增 1 条（未启动过的条目也要能看到拒绝原因）。
- 门禁：cargo test 144 项 + agent 6 项 + frontend 7 项 + msocheck 44 项 + clippy + fmt + 构建全绿。

## 2026-10-20

### 改进：隧道也有「启用」开关（两级意图：隧道=保持会话，端口=保持监听）

**用户提出**：既然隧道能复用，隧道本身就该有开关表示是否启用；端口那层仍然各自有开关。

**语义（与端口转发同一套）**：
- 隧道「启用」= 用户希望这条 SSH 会话保持连接；**持久化**，连不上不会把开关弹回去。
- 端口「启用」= 用户希望这个本地端口保持监听；同样持久化。
- 关闭隧道 → 会话断开、挂在上面的端口全部停止，但**各端口的启用意图保留**；
  重新打开隧道 → 会话恢复，并自动拉起该隧道下所有"启用"的端口。
- 隧道未启用时，挂在上面的转发不会自动启动，`last_error` 写明「隧道未启用：这条转发不会自动启动」。

**改动**：
- 契约：`ServerDto.enabled`（`#[serde(default)]`，老文件读回 false，升级不会变成"全部自动连"）、
  `CreateServerRequest.enabled`、`PatchServerRequest.enabled`；
  新增 `POST /servers/{id}/enabled`（返回 `session_connected` + `affected_forwards`）。
- 编排：`Services::set_server_enabled` = 落盘意图 → 开：建会话 + 恢复启用的端口；关：断会话（连带停端口）。
- 启动恢复：`startup_autostart` 先连启用的隧道，再拉起启用的端口；隧道没启用的端口跳过并记原因。
- 界面：隧道表新增「启用」开关；「会话」列退化为纯状态（已连接/未连接），
  原先那个单独的「断开」按钮删掉——一个控件一种含义，避免"开关说开着、按钮说断开"。

**验证**（`scripts/e2e-tunnel-switch.py`，真实服务器）：
```
打开隧道 -> {session_connected: true, affected_forwards: 3}，3 条转发 running，连接数 1
关闭隧道 -> {session_connected: false, affected_forwards: 3}，全部 stopped，连接数 0
          各转发 auto_start 仍为 true（意图保留），隧道 enabled=false
TUNNEL SWITCH: GREEN
```

- 测试：新增 2 条（启用落盘/patch、老文件缺 `enabled` 反序列化为 false）。
- 门禁：cargo test 143 项 + agent 6 项 + frontend 7 项 + msocheck 44 项 + clippy + fmt + 构建全绿。

## 2026-10-20

### 重构：一条隧道只建一条 SSH 会话，多条端口转发共用

**用户提出**：多条转发应共享同一条 SSH 隧道；关掉隧道，挂在上面的端口全部关；
隧道连着的时候，随时可以加端口。

**原来**：`engine::serve` 把"连 SSH"和"监听本地端口"绑在一起，**每条转发各自登录一次**。
N 条转发 = N 条 SSH 连接，既浪费，也容易触发服务器/云防火墙的连接数限制。

**改法**：
- `engine` 拆两层：`open_session`（建会话/握手/指纹/认证）与 `serve_listener`
  （在已有会话上 accept → `direct-tcpip`），新增 `SessionHandle` 别名。
- `TunnelRunner` 增加 `sessions: server_id → Session{handle, cancel}`；
  `ensure_session` 按需建立、后续复用。建会话用 `session_lock` 串行化——
  两条转发同时启动时若不加锁会各建一条，留下孤儿会话（实测踩到过）。
- `disconnect_session(server_id)`：停该隧道下所有转发 → 取消监听 → 主动 `disconnect`。
  监听循环在重连返回后也检查取消标记，避免"断开后又偷偷建一条"。
- 新增 API：`GET /servers/{id}/session`（`connected` + `attached_forwards`）、
  `POST /servers/{id}/session/disconnect`（返回顺带停掉的转发数）。
- 界面：隧道表新增「会话」列（已连接/未连接）+「断开」，提示连带停掉的转发数。
- **顺带修**：握手失败改用与探测同一套诊断（嗅横幅），不再把 rusc 的
  `invalid SSH version string` 直接抛给用户，而是"端口 X 上不是 SSH 服务（收到：……）"。

**验证**（`scripts/e2e-shared-session.py`，真实服务器）：
```
两条转发启动后，本核心到服务器的 ESTABLISHED 连接数 = 1
session: {connected: true, attached_forwards: 3}
disconnect -> {stopped_forwards: 3}，两条转发均 stopped，连接数回到 0
SHARED SESSION: GREEN
```
（脚本最初把用户自己开着的 `ssh.exe` 也统计进去，已改为只统计 `tl-core` 进程的连接。）

- 门禁：cargo test 141 项 + agent 6 项 + frontend 7 项 + msocheck 44 项 + clippy + fmt + 构建全绿。

## 2026-10-20

### 重构：「启用」开关只表示用户意图；转发失败必须报错

- **语义拆分**（用户提出的问题）：之前一个开关同时承载"用户想要它开着"和"当前是否连上"，
  导致连不上时用户不知道开关到底代表什么。
  - 开关 = **意图**，持久化（`auto_start`）；打开即连接、关闭即断开；
  - **启动失败不回滚意图**——连不上是网络/目标的问题，不该篡改"我想要它开着"；
  - 状态列才是现实（运行中/重连中/错误），核心重启时按意图自动恢复（已验证：重启后 `homeassistant` 自动回到 running）。
- **失败必须可见**：
  - `let _ = forward_one(...)` 把单次转发错误吞掉了 → 现在通过 `on_error` 回调写进
    `last_error`（**不改状态**：会话还在，只是那个目标连不上），界面「最近错误」列直接显示。
  - 打开通道原来没有超时：目标把包丢掉时会**永久挂起**，用户只感觉"连上了没反应"。
    加 `CHANNEL_OPEN_TIMEOUT = 10s`，超时报「服务器在 10 秒内没有确认通道（目标不可达或被防火墙丢弃）」。
- 验证（对真实服务器）：
  - 目标端口明确拒绝 → `last_error = 无法连接 127.0.0.1:1（服务器侧）：Failed to open channel (ConnectFailed)`，状态仍为 running；
  - 目标被丢包（192.168.28.98:16100）→ 10 秒后按超时报错，而不是无限挂起。
- 门禁：cargo test 154 项 + frontend 7 + msocheck 44 + clippy + fmt + 构建全绿。

### 修复：信任指纹后点「启动」无效（两个真 bug）+ 首次跑通真实转发

**用户现象**：点启动后状态仍是旧的；信任指纹后再点启动报 `非法状态迁移：NeedsTrust + Start`。

- **bug 1（状态机）**：`NeedsTrust` 只允许 `TrustAccepted/TrustRejected/TrustTimeout/Stop` 离开，
  **不允许 `Start`**。而用户的真实流程是「首连 → 待确认 → 信任并记录 → 再点启动」，
  最后一步必然 500。补 `(NeedsTrust, Start) → Connecting`，并加测试锁定这条路径。
- **bug 2（任务登记泄漏）**：`TunnelRunner::start` 开头「已在 tasks 里就直接返回」，
  但任务自己结束（待确认 / 认证失败 / 重试耗尽）时**从不摘除登记**。
  于是第一次启动卡在 `NeedsTrust` 之后，再点启动全部变成空操作——"点了没反应"就是它。
  改为在 spawn 的任务尾部自行 `tasks.remove(id)`。
- **首次跑通真实转发**（此前全部是"未验证"）：
  - 建转发 → 启动 → `running`；从本机连该端口并发出 `GET / HTTP/1.0`，
    经 SSH 通道到服务器出网访问 `1.1.1.1:80`，收到 **381 字节 `HTTP/1.1 301 Moved Permanently`**。
  - 这验证了 `bind → accept → channel_open_direct_tcpip → copy_bidirectional` 整条链路。

### 诊断：`HTTP/1.1 403 Forbidden` 不是配置错误，是**本机安全策略按路径拦截**

- 现象：面板"测试连接"报 `端口 33303 上不是 SSH 服务（收到：HTTP/1.1 403 Forbidden）`，
  但同一台机器上 `ssh -p 33303` 能正常登录。
- 实测矩阵（同一时刻、同一目标 `1.14.74.129:33303`）：

  | 客户端 | 结果 |
  |---|---|
  | `ssh.exe`（用户终端） | 登录成功 |
  | PowerShell / Python / Node 直连 | `SSH-2.0-OpenSSH_10.0` |
  | `tl-core.exe` 从 `target\debug\` | HTTP 403（网关拒绝页，含 `code:190001`） |
  | 同一份 `tl-core.exe` 从 `%TEMP%` | `SSH-2.0-OpenSSH_10.0`，探测 `stage=ok` |
  | 安装版从 `%LOCALAPPDATA%\Threadline\` | HTTP 403 |

- 结论：**可执行文件的启动位置决定是否被拦截**，与代码、与目标服务器无关。
  这是本机安全客户端（环境里有 iOA / SmartVPN 等）按路径放行/拦截的结果。
- 处置建议：把安装目录加入安全软件白名单；开发期从 `%TEMP%` 启动可复现"未被拦截"的行为。
- 待办：`channel open` 失败（远端目标不可达）目前只表现为连接被重置，应在状态里给出原因。

### 修复：端口转发地址过长时溢出到行外

- **现象**：`本地 → 远端` 里的长地址在 `<code>` 里换行，但行高没跟着长，第二行画到了行框外面（与下一行重叠）。
- **改法**：不再依赖自动换行。该列改为**两行固定布局**（`本地 …` / `远端 …`），每行 `white-space: nowrap` + 省略号，
  悬停 `title` 看完整值。行高因此是确定的，不会被内容撑破。
- 顺带把隧道页的「地址」列也改成同样的单行省略（`用户@主机:端口` 同样可能很长）。
- 门禁：cargo test 145 项 + agent 6 项 + frontend 7 项 + msocheck 44 项 + clippy + fmt + 构建全绿。

### 改进：非 SSH 端口给出可读原因；端口转发开关改为「启用/关闭」

- **用户反馈的 `invalid SSH version string`**：那不是说配置有错，而是**那个端口上跑的不是 SSH**。
  原来的报错直接抛 russh 的库信息，没人看得懂。现在分两种情况给结论：
  - 对方主动发了非 SSH 横幅（SMTP 之类）→ 「端口 X 上不是 SSH 服务（收到：220 smtp...）」
  - 对方**静默**（HTTP 这类"客户端先开口"的协议）→ 「端口 X 没有回应 SSH 握手（对方不是 SSH 服务？），详情：...」
  - 实现：先单独开一条连接嗅横幅（读完即关，不影响随后的 russh 握手），静默与否决定错误措辞。
- **测试连接后直接把指纹变成「待确认」**：探测走到握手阶段就 `observe_host_key`（只观测、不信任），
  列表里立刻能"信任并记录"，不必先启动一条转发。
- **端口转发开关改名**：`随服务启动` → 列头「启用」、开关内文字「启用/关闭」，
  对话框提示改为「启用后服务启动时自动连上；关闭则只能手动启动」。
- 验证：新增 2 条单测（外来横幅 / 静默），并写了 `scripts/probe-nonssh.py` —— 起一个真 HTTP 服务器让探测去打，
  输出 `端口 57649 没有回应 SSH 握手（对方不是 SSH 服务？）`，脚本判绿。
- 门禁：cargo test 145 项 + agent 6 项 + frontend 7 项 + msocheck 44 项 + clippy + fmt + 构建全绿。

### 改进：隧道支持「测试连接」；端口转发的自启项改名

- **「开机自启」改名「随服务启动」**：端口转发行上的这个开关从来不是"开机自启"，
  而是"核心启动时自动拉起这条转发"。真正的开机自启在设置页（任务计划），两者层级不同。
  列头与对话框标签一起改，避免继续误导。
- **新增 `POST /servers/{id}/probe`**：真的连一次，回答"这条配置到底通不通"，分阶段返回：
  - `tcp` 地址/端口错、没开服务、防火墙
  - `ssh` TCP 通但不是 SSH 服务 / 握手失败
  - `fingerprint` 主机密钥与记录不一致（探测也不允许悄悄连上去）
  - `auth` 认证被拒（用户名/密钥/密码错）
  - `ok` 全通（未信任指纹时会提示"保存指纹后才能正式启用"）
  - 实现：`engine::probe` 做 TCP → 握手 → 指纹比对 → 认证，**不绑端口、不转发**；
    `Services::probe_server` 组装参数后调用；界面在隧道行加「测试连接」按钮并展示阶段
- 验证：`probe-patch.ps1` 新增一条 —— 对已关闭端口 `127.0.0.1:1` 探测，返回 `tcp` 阶段并带真实 OS 错误。
- 门禁：cargo test 143 项 + agent 6 项 + frontend 7 项 + msocheck 44 项 + clippy + fmt + 构建全绿。

### 改进：隧道 / 端口转发 / 凭据 都能编辑了（并修掉两个后端缺陷）

- **界面**：三类实体都加了「编辑」入口。对话框预填现值、标题区分新建/编辑；
  凭据编辑时锁定类型与登录用户（属身份，改了会影响已有隧道），密钥留空表示不修改。
- **后端补强**（写探针时才发现）：
  1. `PatchCredentialRequest` 原先只有 `secret`，无法只改名 → 改为 `{ name?, secret?, passphrase? }`；
     `secret` 省略即不动密钥材料，空 patch 与空名都报错。
  2. **错误码分类错**：`不能为空`、`必须` 被判成 **409**（资源冲突），等于把"用户填错参数"报成"引用冲突" → 改判 **400**。
  3. **响应形状不一致**：`POST /tunnels` 返回扁平 `TunnelStatus`，`GET /tunnels` 却返回 `{definition, status}`。
     新增 `TunnelModel::view()`，创建/修改/启停统一返回 `TunnelView`。
- **新增 `scripts/probe-patch.ps1`**：对活核心跑 9 条断言（三类实体改名/改端口、400 校验、可重复运行的自清理），
  当前全绿——"接口存在"不再等于"接口能用"。
- 门禁：cargo test 141 项 + agent 6 项 + frontend 7 项 + msocheck 44 项 + clippy + fmt + 构建全绿。

### 修复：界面还是旧版 —— 启动的是冒烟脚本留下的陈旧 agent 副本

- **现象**：界面仍是「隧道 / 服务器与凭据」的旧文案、离线时仍显示「停止服务」、横幅是旧的报错模板。
- **根因**：`smoke-wake.ps1` 为了满足"三者同目录"，把 agent **拷贝**了一份到 `target\debug\tl-agent.exe`。
  那份副本再也不会更新，而用户启动的正是它——与之前 sidecar 陈旧是同一类错误。
- **修复**：
  - Wake 自己解析真实构建（安装态找同目录，开发态找 `<项目根>/src-tauri/target/debug/tl-agent.exe`），**不再需要拷贝**。
  - 冒烟脚本删掉拷贝逻辑；陈旧副本已删除。
  - 门禁新增硬检查：`target\debug\tl-agent.exe` 存在即失败，杜绝再次出现。
- 验证：`tl.exe` 启动后进程路径为 `src-tauri\target\debug\tl-agent.exe`，`agent.log` 记录
  `core alive -> true (menu: start=false, stop=true, bootstrap_injected=true)`。

### 修复：托盘「退出助手」不关核心；状态变化时不刷新 token；新增生命周期巡检

- **退出留孤儿**：`退出助手` 原先只 `app.exit(0)`，核心继续在后台跑，且再没有托盘可以停它。
  现在先 `POST /shutdown`（失败也照样退出，但会记日志）→ 等 400ms 让核心落盘 `stopped` → 退出。
- **token 轮换后 401**：核心每次启动都换 token，但前端只在「没有 token」时才重新注入。
  核心重启后旧 token 仍在窗口里，表现为「起来了但一直连不上」。现在**状态切换时**
  （探活发现 alive 变化）就重新注入，`agent.log` 里能看到 `bootstrap_injected=true/false`。
- **新增 `scripts/audit-lifecycle.ps1`**：把外部可驱动的状态转换全部跑一遍并断言不变量——
  冷启动、健康校验、二次唤醒复用、优雅停止、重启换身份、崩溃后契约陈旧但探活失败。
  当前 7 项全绿。定位方式从"用户发现"改成"改完自己跑"。

### 改进：主机密钥确认给出可用参照物（本机 known_hosts 比对）

- **问题**：让用户确认 `SHA256:xxx` 却不给参照物，等于走过场——普通用户没有第二次计算的途径。
- **改法**：新增 Tauri 命令 `known_hosts_fingerprint(host, port)`，读 `~/.ssh/known_hosts`，
  解析该主机（含 `[host]:port` 非默认端口写法）的 key，按 OpenSSH 规则算 `SHA256:base64` 指纹。
  「待确认」状态下点「核对本机记录」得到三态结论：
  - ✓ 与本机记录一致（可以直接信任）
  - ✗ 与本机记录不一致（红色警告，请勿信任）
  - 本机没有记录 / 记录是 `|1|` 哈希格式（无法比对）
- 界面同时给出两条取信途径：本机 known_hosts（终端 ssh 过一次即有）、服务器上 `ssh-keygen -lf`。
- **立场**：仍然不做隐式 TOFU，但把「确认」从空口要求变成可操作的比对。
- 门禁：cargo test 141 + frontend 7 + msocheck 44 + clippy + fmt + 构建全绿。

### 修复：主机密钥列把「未连接」误显示成「未信任」

- **问题**：新建的隧道从没连过，界面照样显示「未信任」并给出「信任并记录 / 拒绝」两个按钮。点下去必然失败——核心那边根本没有待确认的指纹（`accept_host_key` 会报「没有待确认的主机密钥」）。这是死按钮。
- **改法**：按三态显示，数据来自 `GET /servers/{id}/hostkey`（含内存态的 `pending_fingerprint`）：
  - **已信任** —— 显示指纹前 24 字符
  - **待确认** —— 显示待确认指纹 + 「信任并记录 / 拒绝」（此时才有意义）
  - **未连接** —— 纯提示「启动一条端口转发后才会观测到指纹」，不给按钮
- 指纹在首次握手后被观测到（进 `NeedsTrust`），确认后才落盘；不一致则直接进错误态、绝不自动接受。
- 门禁：cargo test 141 + frontend 7 + msocheck 44 + clippy + fmt + 构建全绿。

### 修复：点「刷新」仍闪黑窗 —— 跑的是旧 sidecar

- **现象**：`/whoami` 会闪一个控制台窗口（面板刷新按钮和三秒轮询都会碰到）。
- **定位过程**：
  - 延迟测量：`/healthz` 69ms、`/whoami` **243ms**、`/autostart` **234ms**、`/tunnels` 1.8ms —— 证明 `whoami` 确实在起 `schtasks.exe`。
  - 文件时间戳比对：`target\debug\tl-core.exe` = 10:00，而 `src-tauri\binaries\*.exe` 与运行中的 `src-tauri\target\debug\tl-core.exe` = **09:46**。
- **根因**：`CREATE_NO_WINDOW` 的修复在源码里，但**打包用的 sidecar 是旧副本**。我只重建了 `target\debug`，没有重新暂存到 `src-tauri\binaries`，Tauri 打包时照抄旧文件，于是跑的一直是没有该标志的旧核心。
- **修复**：
  - `scripts/bundle-sidecars.ps1` 重写：自动挑最新的 profile 目录，并打印每个 sidecar 的构建时间戳（以后一眼能看出是不是旧的）。
  - `tauri.conf.json` 增加 `bundle.beforeBuildCommand`，**每次打包前强制重新暂存**，这类"改了代码但发的是旧二进制"的问题不会再发生。
- **验证**：重建并重启后做 A/B 对照（各 6 秒、30ms 采样 conhost）：空闲 27 个、连续 `whoami` 期间 26 个 —— 没有新增控制台窗口。
- **顺带修复**：门禁里的 `cargo test (agent)` 在应用运行时必然失败（`tauri-build` 要覆盖被运行中 `tl-core.exe` 占用的 sidecar）。现在检测到应用在跑时明确跳过并提示，而不是报红。
- 门禁：cargo test 141 + frontend 7 + msocheck 44 + clippy + fmt + 构建全绿（agent 测试因应用运行中按设计跳过）。

### 改进：凭据支持自定义名称

- `CredentialSummary` / `CredentialItem` / `CreateCredentialRequest` 增加 `name`；
  旧文件缺少该字段时 `#[serde(default)]` 兜底，不需要迁移代码。
- 服务端在 `name` 为空时用 `username` 填充——列表里出现空白项没有意义。
- 界面：凭据表新增「名称」列（空则回退用户名）；新建对话框新增「名称」输入，占位提示「生产机 root」；
  隧道的凭据下拉框显示 `名称（用户名 · 类型）`，同名用户不再混淆。
- 按 TDD 补 3 条测试：名称持久化并出现在摘要、空名回退用户名、老条目反序列化。
- 门禁：cargo test 141 项 + agent 2 + frontend 7 + msocheck 44 + clippy + fmt + 构建全绿。

### 改进：凭据可一键导入本机私钥；登录用户改为「凭据唯一提供」

- **一键导入**：凭据对话框在「私钥」类型下加「填入本机私钥」按钮 → Tauri 命令 `read_local_private_key`
  依次找 `~/.ssh/id_ed25519`、`id_rsa`、`id_ecdsa`，把内容填进文本框并显示来源路径。
  - 立场澄清：这**不是**回到"运行时引用 `~/.ssh` 路径"（那在 SYSTEM 身份下读不到），
    只是把用户本来要手动粘贴的内容帮他填上，随后仍由核心 DPAPI 加密托管。
- **用户名默认 `root`**：新建凭据时预填，可改。
- **去掉隧道上的「登录用户」**：`ServerDto` / `CreateServerRequest` / `PatchServerRequest` 移除 `user` 字段，
  运行时登录用户取自凭据的 `username`（`to_login(material)`），从此只有一处真相。
  - 旧 `servers.json` 里的 `user` 字段会被 serde 忽略，不需要迁移代码。
  - 隧道列表的地址列现在显示「凭据用户名@host:port」。
- 门禁：cargo test 139 + agent 2 + frontend 7 + msocheck 44 + clippy + fmt + 构建全绿。

### 改进：开机自启开关自动提权（不再要求用户手动开管理员终端）

- **问题**：核心以用户身份运行时，改 per-machine 任务计划必然返回 `409 privilege_required`，界面只能提示「请以管理员身份重试」——用户得自己去开管理员终端，体验断掉。
- **改法**：
  1. 核心照旧拒绝（它确实无权，也不该偷偷提权）。
  2. 助手收到 `privilege_required` 后，弹一次确认 → `ShellExecuteW(..., "runas", ...)` 拉起 `tl-core --autostart on|off`（一次性进程：不抢锁、不绑端口）。
  3. 一次性进程把结果写 `autostart.result.json`，助手轮询该文件（上界 120s，覆盖用户慢慢点 UAC 的情况），再 `GET /autostart` 复核。
  4. **不假装成功**：提权执行成功但核心读不到 SYSTEM 任务状态时，如实提示「以重启后的实际行为为准」。
- 备注：`ShellExecuteW` 需要 `Win32_UI_Shell` + `Win32_UI_WindowsAndMessaging` 两个特性（后者因为签名引用 `SHOW_WINDOW_CMD`）。
- 门禁：cargo test 139 + agent 2 + frontend 7 + msocheck 44 + clippy + fmt + 构建全绿。

### 调整：界面术语改为「端口转发 / 隧道 / 凭据」

- 原「隧道 / 服务器 / 凭据」改为「**端口转发**（一条 `-L` 规则）/ **隧道**（一条 SSH 连接）/ **凭据**」。
- 菜单拆成五项：端口转发 · 隧道 · 凭据 · 日志 · 设置（原先「服务器与凭据」合并成一页）。
- 新增 `views/PortForwardsView.vue`（原 `TunnelsView`）、`views/TunnelsView.vue`（原 `ServersView`）、
  `views/CredentialsView.vue`；`ServersView.vue` 删除。
- 内部标识符（`server` / `tunnel`、`/servers`、`/tunnels`、DTO 名）**保持不变**，理由与映射见
  `decisions/0002-terminology.md`。
- README 同步新术语，并修掉其中已废弃的「boot/manual 档位切换」描述（v4 起只有自启开关）。
- 门禁：cargo test 139 + agent 2 + frontend 7 + msocheck 44 + clippy + fmt + 构建全绿。

### 改进：异步按钮统一「转圈 + 防重复 + 超时」

- 新增 `src/models/asyncAction.ts`：`withTimeout` + `useAsyncAction`（`pending` / `error` / `run`），`run` 在进行中再次调用直接返回 `false`，不会发出第二次请求。
- 按 TDD 先写 7 条测试（重复点击只执行一次、失败后恢复可点、超时文案、成功清空错误、超时透传原错误等），`vitest` 接入门禁。
- 接入位置：
  - 顶部「启动/停止服务」：转圈 + 禁用，文案变「正在启动… / 正在停止…」，上界 **30s**
  - 顶部「刷新」：转圈 + 禁用，上界 15s
  - 隧道行内「启动/停止/删除」：按行转圈，同一时刻只允许一个行操作，上界 20s
  - 隧道「创建」、服务器/凭据「删除」「信任/拒绝」：转圈 + 禁用，上界 15–20s
  - 设置页「开机自启」开关：加载中禁用
- HTTP 层也加了兜底：每个请求带 `AbortSignal.timeout(15s)`，核心卡死时不会把界面吊住。
- 门禁新增 `frontend test (vitest)` 一步。
- 门禁：cargo test 139 项 + agent 2 项 + frontend 7 项 + msocheck 44 项 + clippy + fmt + 构建全绿。

### 修正：停止服务后按钮仍是「停止服务」

- **问题**：点「停止服务」后核心已退出，按钮标签不变（仍是"停止服务"），且没有任何路径能把服务重新拉起来——只能去双击 `tl.exe`。
- **改法**：
  - 按钮随连接态翻转：在线 → 「停止服务」（`POST /shutdown`）；离线 → 「启动服务」。
  - 「启动服务」走 Tauri 命令 `start_core`，由它拉起 `tl.exe`（唤醒入口），把"如何确保核心在跑"这件事仍然留给 Wake，助手不复制这套逻辑。
  - 离线横幅从"无法连接本机核心"改成"核心未运行 · 点右上角「启动服务」即可拉起"。
  - 托盘菜单项改为单一开关「启动 / 停止服务」，点击时按实际状态决定方向。
- **连带修复**：核心每次启动都会**轮换 token**，拉起新核心后前端仍持旧 token 会 401。新增 Tauri 命令 `refresh_bootstrap`：启动循环与每次离线轮询前重新读取 `control.json` 注入，因此「外部双击 tl.exe 拉起核心」也能自动恢复。
- 门禁新增 `cargo test (agent)` 一步（`src-tauri` 是独立 workspace，原先不在门禁覆盖内）。
- 门禁：cargo test 139 项 + agent 2 项 + msocheck 44 项 + clippy + fmt + 前端构建全绿。

### 修正：心跳轮询用错了接口

- **问题**：面板每 5 秒拉一次 `/whoami`。但 `/whoami` 是**身份信息**（版本、运行方式、降级标记、自启状态），只在启动/切开关时变；而它内部要查任务计划（起进程）。把"身份"当"心跳"是设计偷懒，也是闪窗的放大器。
- **改法**（CAW C5「核心不推、助手主动探测」仍然遵守，只是探测对象换对）：
  - 心跳只轮询 `/tunnels`（纯内存状态，零进程），5 秒一次；失败即判核心离线，退避到 **15 秒**。
  - `/whoami` 只在**启动、手动刷新、掉线恢复**时取一次。
  - 掉线恢复时会补一次全量（核心可能换了实例，身份信息已变）。
- 验证：采样 20 秒，`schtasks` 进程出现 **0 次**（修复前约 4 次/20 秒）。
- 门禁：cargo test 139 项 + msocheck 44 项 + clippy + fmt + 前端构建全绿。

### 修复：每隔几秒闪一次黑框

- **现象**：面板开着时黑框不停地闪。
- **根因**：面板每 5 秒轮询 `/whoami`，而 `/whoami` 每次都会执行 `schtasks.exe` 查任务计划。核心以 `DETACHED_PROCESS` 运行（自身没有控制台），子进程 `schtasks.exe` 是控制台程序且未指定 `CREATE_NO_WINDOW` → Windows 每次都给它新开一个控制台窗口，闪一下。
- **修复**：`tl-core` 的 `registry::schtasks` 与 `tl-wake` 的 `schtasks` 统一加 `CREATE_NO_WINDOW`（`0x0800_0000`）；`spawn_detached` 已有 `DETACHED_PROCESS`，全仓库再无其它会开控制台的进程。
- 验证：`/whoami` 仍正常返回 `autostart.enabled=false / privilege_required=true`，三进程链路 `tl.exe` 退出码 0。
- 门禁：cargo test 139 项 + msocheck 44 项 + clippy + fmt + 前端构建全绿。

### 修复：双击后出现控制台黑窗

- **现象**：面板旁边挂着一个 `tl-agent.exe` 的命令行黑窗。
- **根因**：`#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]` —— 只有 release 才切 GUI 子系统，而日常双击的正是 debug 构建。
- **修复**：`tl-agent` 改为**无条件** `windows_subsystem = "windows"`；`tl.exe`（Wake）同样处理，双击不再闪黑框。
  - Wake 仍可从终端调用并输出到 stderr（GUI 子系统只表示"不主动创建控制台"，继承的句柄照常可用）。
- 验证：PE OptionalHeader.Subsystem —— `tl.exe` = 2、`tl-agent.exe` = 2（`tl-core.exe` 保持 3，它由 `DETACHED_PROCESS` 拉起，不创建控制台）。

### 修复：陈旧 `control.json` 让 Wake 误判「核心不可达」（退出码 4）

- **现象**：杀掉旧核心后重跑 `tl.exe`，新核心明明起来了，Wake 却报不可达、退出码 4、面板没被拉起。
- **根因**：Wake 先 `read_control` 拿到**上一个核心**留下的契约（同端口、旧 `instance_id`），然后拿这份**一次性快照**去探测；新核心写回自己的契约后快照仍是旧的 → `instance_id` 永远不匹配 → 判 `NotOurs` 直到预算耗尽。
- **修复**：`wait_until_healthy` 改成接受数据目录、**每轮重读** `control.json`；删掉 `wait_for_control`（它正是产生快照的来源）。
- 按 TDD：新增三条测试——陈旧契约会被重读后判定可达、无核心时超时、端口活着但不是我们时如实报 `NotOurs`。
- 验证：保留陈旧 `control.json` 直接跑 `tl.exe` → 退出码 **0**，`tl-core` 与 `tl-agent` 均起来。
- 门禁：cargo test **139 项** + msocheck 44 项 + clippy + fmt + 前端构建全绿。

### 修复：面板报「无法连接本机核心（TypeError: Failed to fetch）」

- **现象**：核心与助手都在跑、`control.json` 正常、`healthz` 直连返回 200，但面板一直显示「核心不可达」。
- **根因**：核心监听 `127.0.0.1:18921`，而 WebView 页面源是 `http://tauri.localhost` —— **跨源**。axum 没发 `Access-Control-Allow-Origin`，浏览器在 JS 层直接拒绝，抛 `TypeError: Failed to fetch`（连响应体都拿不到，看起来像"核心没启动"）。
- **修复**：`interface` 最外层加 CORS 层，允许 `http://tauri.localhost` / `https://tauri.localhost` / `tauri://localhost` / `127.0.0.1:5173` / `localhost:5173`，方法含 `OPTIONS`，头含 `Authorization`、`Content-Type`。
  - 顺序关键：CORS **必须在鉴权中间件外层**，否则预检（不带 token）会被拦成 401，浏览器仍报 CORS 失败。
  - 安全边界未放宽：仍只监听回环、仍要求 Bearer。
- 前端错误信息改为带真实请求地址，并区分「未注入发现契约」与「跨源被拦/不可达」，下次能一眼定位。
- 按 TDD：先写两条测试（预检需 200 + 允许头、普通响应需带允许头）确认失败，再实现。
- 验证：`OPTIONS /api/v1/whoami`（带 `Access-Control-Request-Headers: authorization`）返回 200、`allow-origin=http://tauri.localhost`、`allow-headers=authorization,content-type`；重启后 Agent 面板恢复。
- 门禁：cargo test **138 项** + msocheck 44 项 + clippy + fmt + 前端构建全绿。

## 2026-10-19

### 方法论落地与设计拍板

- 读入三份方法论并按规则定稿项目形态：CAW `41f698a`、多项目工作区 `f78fd6e`、MSO `5c432f9`。
- 产品名 **Threadline / 引线**；工作区 `C:\my\threadline`；项目 `threadline`；二进制 `tl` / `tl-core` / `tl-agent`。
- 拍板：CAW 三进程；开机自启做成**一个开关**（运行期可切、不停正在跑的服务）；停止服务 = 现在退出且不影响自启；Wake 在核心缺失时拉起用户身份 Core；v1 仅 `-L`；凭据由使用者填写 + machine-scope DPAPI；不采用 CAW R11 合并形态。
- 详情：`plans/2026-10-19-threadline-design.md`、`plans/2026-10-19-caw-install.md`。

### 方法论回灌

设计阶段暴露出 7 处 CAW 规则歧义与 3 处 MSO 缺口，已修正并推送上游：

- CAW `41f698a`：R7 档位=注册层配置、R5 交接执行者、R10 监督者形态与用户停止语义、I8 限定事件式监督、I4 单实例原语、AP9 补读侧 + AP9/AP10 注册物所有权、平台映射与清单。
- MSO `5c432f9`：核心纪律 1 环级终止保障、§6 机检自检与代码级声明。
- 记录：`decisions/0001-caw-ambiguities-and-readings.md`。

### 工具链

- Rust 1.99.1（rustup）+ VS 2022 Build Tools（C++ 工作负载 + Windows SDK，MSVC 14.44）。

### B0 工作区与项目骨架

- 外层工作区：`AGENTS.md`、`README.md`、`docs/{TODO,DONE,TESTPLAN}.md`、`decisions/`、`scripts/verify.sh`。
- 项目骨架：Cargo workspace（`tl-protocol` / `tl-core` / `tl-wake`）、MSO 规则副本 `docs/mso/AGENTS.md`。
- 契约 `tl-protocol`：发现契约 `control.json`、19 个端点 DTO、6 个磁盘文件类型，14 项 golden 单测。
- 架构机检 `tools/msocheck/msocheck.mjs`：R1-R6 + `--selftest` 43 项。
- 门禁 `scripts/verify.ps1`（fmt + clippy + test + 机检自测 + 机检）；`bash scripts/verify.sh` 全绿。

### B1 底座与四个模型

- `foundation`：
  - `store` 原子 JSON 读写（临时文件 + fsync + rename）
  - `token` CSPRNG → Base64URL
  - `retry` 有界退避（1→2→4→8→16→30 封顶，默认 10 次）
  - `limiter` 并发预算（超限立即拒绝，不排队）
  - `lock` 单实例文件锁（跨身份可用，句柄关闭即释放）
  - `secret` DPAPI machine-scope 绑定（`seal`/`open`，两身份可解）
  - `registry` 任务计划封装（字段级前置校验 + 创建/删除/启用/禁用/查询）
- `models`：
  - `credential`：加密落盘、摘要无密钥、`material` 进程内取用、引用阻断
  - `server`：引用校验、主机密钥**显式信任**（不隐式 TOFU）、连接参数
  - `tunnel`：六态状态机（相位约束）+ 定义 CRUD + 端口占用登记 + 事件入口
  - `runtime`：`control.json` 发现契约、自启开关（含提权判定）、降级集合
- 门禁：`bash scripts/verify.sh` 全绿（**cargo test 82 项** + msocheck selftest 43 项 + clippy + fmt）。
- 详情：`plans/2026-10-19-threadline-design.md` §7。

### B2 SSH 引擎

- `models/tunnel/engine.rs`：
  - 连接：`russh` 0.64（**ring** 后端，避开 aws-lc-sys 需要的 NASM）；keepalive 30s × 3 由 config 驱动，另有 30s 轮询 `is_closed()` 主动判死
  - 主机密钥：握手回调采集指纹；**未知 → `NeedsTrust`（未转发任何字节就断开）**；不一致 → `FingerprintMismatch`（绝不自动接受）
  - 认证：密码（`authenticate_password`）/ 私钥 + 可选口令（`PrivateKeyWithHashAlg`），失败原因区分「格式无法解析 / 口令错误 / 服务器拒绝」
  - `-L` 转发：`bind_local` 先抢端口 → accept → `channel_open_direct_tcpip` → `copy_bidirectional`；并发上限 64（超限立即关闭）
  - **监听不释放**：`serve` 把 `TcpListener` 归还调用方，退避期间端口仍在本进程手上；`reject_one` 负责退避期新连接快速失败
  - 结局 → 状态机事件映射（`to_event`），失败阶段区分建连（`HandshakeFailed`，可退避）与转发（`NetworkLost`）
- 状态机补 `FingerprintMismatch` 事件（→ `Error`，等人工处理）。
- 门禁：**cargo test 89 项**（新增 7 项：Debug 脱敏、端口冲突、非法主机、退避期拒绝、映射正确性、映射后事件合法性）+ msocheck 43 项 + clippy + fmt。
- 未做：真实 sshd 验证（无服务器可用），已登记为待环境验证项。
- 详情：`plans/2026-10-19-threadline-design.md` §8。

### B3 控制 API、业务编排与壳层装配

- `business`：
  - `TunnelRunner`：启动（模型推进 → 取值 → 绑定 → 交给引擎）、停止、批量停止、开机自启；**引擎只跑单次，退避循环在这里**（退避预算用底座 `Backoff`，耗尽进 `Error`）
  - 退避期保持监听 + `engine::reject_one` 快速拒绝新连接
  - `Services`：`on_startup` / `shutdown`（先停数据面再写 stopped）/ `whoami` / `autostart_status` / `set_autostart`
- `interface`：19 个端点 + Bearer 中间件（常量时间比较）+ 统一错误体（字段级错误带 `field`）+ 日志尾部读取
- 壳层 `main.rs`：CLI（`--boot/--manual/--stand-in/--fallback`、`--data-dir`、`--autostart on|off`）、单实例文件锁、控制端口顺延（18921–19020）、写出发现契约、优雅退出、退出码 2/3/5/7
- **`--autostart` 一次性模式**：不抢锁、不绑端口、不写 `control.json`，结果写 `autostart.result.json` 供 Agent 读取
- 门禁：**cargo test 113 项** + msocheck 44 项（新增一条：框架 `tokio::spawn` 不算违规）+ clippy + fmt
- **端到端冒烟**（`scripts/smoke.ps1`，真进程 + 真 HTTP）：healthz 免鉴权可达、受保护端点无 token 返回 401、`whoami` 报 `manual` 与 `user:` 身份、隧道列表为空、引用不存在的凭据返回 409、`/logs` 可用、`/shutdown` 返回 202 且进程 10s 内退出码 0、退出后 `control.json` 变为 `stopped` —— **全绿**
- 详情：`plans/2026-10-19-threadline-design.md` §5。

### B4a Vue 控制面板

- 三层结构：`src/views/`（只渲染）、`src/api/`（**唯一 HTTP 出口**，`client.ts` 封装 fetch + 类型化 `ApiFailure`）、`src/models/`（Pinia store，界面规则集中在这里）
- 契约镜像：`src/api/types.ts` 手写对齐 `tl-protocol` 的 DTO
- 页面：隧道（列表/启停/新建/开机自启/错误原因）、服务器与凭据（凭据录入支持私钥粘贴 + 可选口令；主机密钥显式信任/拒绝）、日志（3 秒轮询 + 尾部截断提示）、设置（自启开关 + 核心信息 + 降级清单）
- 顶部状态条：核心在线/不可达、运行方式、降级标记、停止服务
- 门禁加入前端构建：**`pnpm build`（vue-tsc 类型检查 + vite 打包）通过**，`dist/` 产物 1.05 MB（Element Plus 全量引入，v1 接受）
- 踩到的坑：`verify.ps1` 里一句中文注释把 Windows PowerShell 5.1 的 ANSI 解析搞崩（自己定的"ps1 必须纯 ASCII"规矩）—— 已改回英文注释
- 详情：`plans/2026-10-19-threadline-design.md` §7.4。

### B4b Tauri 壳（Agent）

- `src-tauri`：Tauri 2.12 + `tray-icon` + `tauri-plugin-single-instance`；`[workspace]` 空声明让它独立于 `crates/*` 的依赖解析
- 托盘：打开面板 / 停止服务 / 退出助手；左键点击弹窗；**关窗 = 收进托盘**（退出服务 ≠ 退出助手）
- **停止服务走 API**：托盘菜单直接 `POST /api/v1/shutdown`（手写最小 HTTP 请求，不引额外依赖）—— 这是 CAW C4「低权限助手用 token 停提权核心」的落地
- **单实例**：第二次启动把 `--show` 转发给已运行实例并弹窗，自己退出（冒烟实测退出码 0）
- **发现契约注入**：从 `control.json` 读端口 + token，`window.__THREADLINE__` 注入 WebView；有界重试（最多 10s，绝不无限等）
- 图标：`scripts/make-icon.ps1` 用 System.Drawing 画「引线 + 两端点」（1024×1024），`pnpm tauri icon` 生成全尺寸（含 ico）
- 编译：dev 构建 3m02s（首次），增量 16s
- **Agent 冒烟**（`scripts/smoke-agent.ps1`）：真 core + 真 agent 启动、agent 存活、第二实例转发后退出 0、core 仍在服务 —— **全绿**
- 详情：`plans/2026-10-19-threadline-design.md` §2。

### B5 唤醒入口 `tl.exe`

- 按 TDD 做：先写 13 项测试 + `todo!()` 空实现，确认全部 panic（RED），再实现（GREEN）。
- 决策与执行分离：
  - `plan(probe, task)` 纯函数：`Healthy` → 不打扰；`Absent/NotOurs` + 任务启用 → `TriggerTask`；否则 `SpawnManual`
  - `plan_after_trigger_failed(task)`：自启开着却起不来 → `SpawnStandIn`（降级），否则 `SpawnManual`
  - `NotOurs` 单独成态：**端口被别的程序占着不算"核心在跑"**（`instance_id` 比对不上）
- 手写最小 HTTP（只发一个 `GET /healthz`）与 `schtasks /query /xml` 解析，不引异步栈
- 拉起用 `DETACHED_PROCESS | CREATE_NEW_PROCESS_GROUP`，Wake 绝不等子进程
- **TDD 过程中抓到的真 bug**：拉起核心后立刻读 `control.json`（那时还没写），导致第一次 wake 误报"核心不可达"退出码 4。补 `wait_for_control`（先等发现契约出现，再探测健康），并补两条测试（文件出现即返回 / 无文件超时）锁定行为。
- **Wake 冒烟**（`scripts/smoke-wake.ps1`）：第一次 `tl.exe` 退出 0 并把核心拉起、`healthz` 通、**第二次 `tl.exe` 复用同一核心**（`instance_id` 不变）—— 全绿。
- 踩到的坑：PowerShell `Start-Process -Wait` 会等待**整个进程树**（含被拉起的常驻核心），误以为 Wake 卡死；冒烟脚本改用 `WaitForExit(ms)` 只等自身。
- 门禁：**cargo test 136 项**（新增 23 项）+ msocheck 44 项 + clippy + fmt + 前端构建。
- 详情：`plans/2026-10-19-threadline-design.md` §3.4。

### B6 打包与安装器

- **sidecar 打包**：`tauri.conf.json` 加 `bundle.externalBin = ["binaries/tl-core", "binaries/tl"]`；`scripts/bundle-sidecars.ps1` 把 `target/debug/{tl-core,tl}.exe` 暂存成 Tauri 要求的 `*-x86_64-pc-windows-msvc.exe` 命名。安装后三者同目录，正是 `tl.exe` 查找兄弟进程的前提。
- **安装包产出**：`pnpm tauri build --debug --bundles nsis` 成功，得到 `Threadline_0.1.0_x64-setup.exe`（5.31 MiB）；生成的 `installer.nsi` 里确实包含两个 sidecar（4 处引用）。
- **Agent 程序名兼容**：安装态 Tauri 会把主程序名改成 `Threadline.exe`，Wake 原先只找 `tl-agent.exe` → 会"核心起来了但面板打不开"。补 `sibling_exe_any`，按 `tl-agent.exe` / `Threadline.exe` / `threadline.exe` 依次查找。
- 踩到的坑：Tauri CLI 在非交互 shell 里找不到 `cargo`（rustup 装到 `%USERPROFILE%\.cargo\bin` 但没进 PATH），打包前必须显式 prepend PATH。
- 回归：Wake 冒烟在改名兼容改动后仍全绿。
- 详情：`plans/2026-10-19-threadline-design.md` §3.1 与 `docs/TESTPLAN.md` U-04/U-05。

## 2026-10-20

### 界面重做：侧栏 + 大标题 + Hero 结论卡 + 端口卡片网格

**起因**：用户判定"完全不美观"，且明确指出前两轮只是在配色上打转，要的是换设计、换交互。

**做法**：
- **信息架构**：顶栏分段导航 → 侧栏（品牌 / 导航带计数 / 底部服务开关 / 状态脚注）；
  主区从"表格"改成"页面级大标题 + Hero 结论卡 + 端口卡片网格"。
- **Hero**：一句话结论（已就绪 / 尚未连接 / 等待确认密钥）+ 本机 ⇄ 服务器示意图 +
  三格指标（会话状态 / 运行中的转发 / 监听范围）。
- **端口卡片**：状态胶囊 + 自动开关、`本机 → 远端` 映射条、URL 行（可复制）、失败原因（限高三行）、
  操作行（打开本地页面 / 编辑 / 删除）。
- **设计系统**：墨绿玻璃质感（`#071316` 底 + 顶部青色光晕 + 半透明卡片 + 柔和外阴影），
  薄荷→青渐变只用于主操作与已连接；按钮、开关、卡片全部手写，不再套 Element 默认观感。

**新增能力**：
- `open_external` 命令（`rundll32 url.dll,FileProtocolHandler`，仅放行 http/https）→ 「打开本地页面」；
- 复制转发地址（`navigator.clipboard`）。

**顺带修掉的两个真问题**：
- 已启用但没连上时，主按钮显示「断开连接」（语义相反）→ 改为「重新连接」
  （先 `disconnectSession` 再 `setServerEnabled(true)`）。
- `beforeBuildCommand` 不含前端构建 → `pnpm tauri build` 会静默打包**上一版界面**。
  改为 `scripts/prebuild.ps1`（sidecar + `pnpm build`）。

**验证**：抓图逐屏确认（侧栏 / 页头 / Hero / 示意图 / 指标 / 错误条 / 端口卡片 / 卡片底部操作行）；
`localUrl` 新增 5 条单测（含通配地址 → `127.0.0.1`）。

- 门禁：cargo test 147 项 + agent 4 项 + frontend 21 项 + msocheck 44 项 + clippy + fmt + 构建全绿。

## 2026-10-21

### 界面二次调整：侧栏承载隧道、Hero 精简、转发区分协议、快捷键呼出

**用户反馈**：停止服务放侧栏底部容易误触；隧道应放左侧、设置类入口放下方；
Hero 区无意义信息太多；新建转发应区分 http/https 与 tcp（tcp 不需要"打开本地页面"）。

**改动**：
- **侧栏**：品牌 → `SSH 连接` + 计数 → 「+ 新建连接」虚线按钮 → 隧道卡片（头像 / 名称 /
  状态点 / 转发数）→ 底部「N 条隧道正在运行」→ **快速呼出 Ctrl+Alt+D** → 日志 / 设置 → 版本脚注。
  「停止服务」大卡片移除，改为设置页的「核心服务」面板（二次确认），侧栏离线时只提供「启动服务」。
- **主区**：Hero（示意图 + 三格指标）整体删除，换成 SSH SERVER 卡片：
  `SSH SERVER` 小标 + 连接状态 + 大号 `user@host:port` + 一句话说明 + 标签（保活 / 转发数 / 指纹前缀）
  + 编辑 / 断开 / 删除。信息量与"能不能用"直接相关。
- **转发规则加本地协议** `scheme`（tcp / http / https，默认 tcp）：只有 http/https 显示
  URL 行与「打开本地页面」；TCP 显示"纯 TCP 转发，用客户端连接 127.0.0.1:port"。
  老配置没有该字段，反序列化按 tcp 处理。
- **全局快捷键**：`Ctrl+Alt+D` 呼出/收起面板。用 `RegisterHotKey` + `GetMessageW`
  直接走 user32，不引入 `tauri-plugin-global-shortcut`（少一个依赖与权限声明）。

**验证**：
- 端到端：`POST /tunnels` 带 `scheme=http` → 列表读回 `http`；界面 HTTP 卡片出现 URL 与「打开本地页面」，
  TCP 卡片只有 TCP 提示（`scripts/check-scheme.py`）。
- 快捷键：连按两次 `Ctrl+Alt+D`，窗口可见性 True → False。
- 单测：`localUrl` 6 项（新增 https）；核心新增 3 项（旧配置默认 tcp、非法 scheme 拒绝、patch 生效）。

- 门禁：cargo test 149 项 + agent 4 项 + frontend 22 项 + msocheck 44 项 + clippy + fmt + 构建全绿。

## 2026-10-21

### 快捷键可配置 + 会话恢复后自动补启转发 + 卡片渐变与流光边框

**四个反馈**：快捷键要能改且能报冲突；隧道连上了端口却没自动连；端口卡片太扁平；
已连接的卡片要边框流光。

**1) 快捷键可配置（含冲突检测）**
- 后端 `hotkey` 模块改成"专职线程持有注册"：`RegisterHotKey` + `GetMessageW`，
  改绑通过 `PostThreadMessage` 投给该线程，由它自己注销/注册（跨线程注销是错的）。
- 失败（`ERROR_HOTKEY_ALREADY_REGISTERED = 1409`）会把旧注册**回滚**并返回中文原因；
  非法组合（没有修饰键、键名不认识、F25 之类）在解析阶段就拒掉。
- 持久化到 `<data-dir>\agent.json` 的 `hotkey` 字段；启动时按它注册。
- 设置页新增「全局快捷键」面板：点「修改快捷键」进入录制，按下组合即保存，Esc 取消；
  侧栏的键帽跟着变。
- 单测 4 项：解析（大小写/顺序无关）、无修饰键拒绝、错键名拒绝、F12 可用。

**2) 隧道连上后端口不自动连**
- 根因：`keeper_loop` 重连成功只把 SSH 会话拉回来，**没有恢复**挂在它下面的转发；
  会话掉线期间停在 Error/Stopped 的转发不会自己回来。
- 修法：会话恢复分支里调用 `resume_auto_start_forwards`，只补启
  "auto_start 且当前不在 Running/Connecting"的转发。
- 选择逻辑抽成纯函数 `forwards_to_resume` 并单测（5 种状态组合 + 别的隧道不受影响）。

**3) 端口卡片不再扁平**：卡片改用径向 + 线性双层渐变，加内高光与外阴影；
映射条也从纯色块改成渐变。

**4) 已连接卡片加流光**：`::before` 画 `conic-gradient` 描边，用 `mask` 只留 1px 边框，
配合 `@property --tl-angle` 让光沿边框旋转；隧道「已连接」与转发「运行中」才挂 `.is-live`，
`prefers-reduced-motion` 下退化为静止渐变。

**验证**：抓图确认隧道与端口都以 `is-live` 渲染；间隔 1.2s 连拍两张，文件哈希不同（动画在跑）；
设置页快捷键面板显示后端返回的当前组合。

- 门禁：cargo test 150 + agent 6 + frontend 22 + msocheck 44 + clippy + fmt + 构建全绿。

## 2026-10-21

### 配置目录权限：普通用户只读 → 提供一次性提权修复

**背景**：确认"不放弃登录前启动"后，数据目录必须留在 `%ProgramData%\threadline`
（SYSTEM 在用户登录前要读配置），因此不能改成 `%APPDATA%`。但该目录由管理员/SYSTEM 创建，
交互用户只剩 `ReadAndExecute`——普通权限运行助手时改配置会写失败。

**改动**：
- 核心新增一次性模式 `--fix-acl`：以提权身份跑
  `icacls <data-dir> /grant <USERDOMAIN\USERNAME>:(OI)(CI)M /T`，结果写 `acl.result.json`。
  `/T` 是为了把已存在文件的显式 ACL 一并修正（新建文件才自动继承）。
- 助手新增命令 `data_dir_status`（建删临时文件做可写探针）与 `fix_data_dir_acl`
  （走既有 UAC 通道：`ShellExecuteW runas` 拉起 `tl-core --fix-acl`，轮询结果文件）。
- 界面：数据目录不可写时在顶部给出横幅 + 「修复权限」按钮，而不是等用户点保存才报错。
- 单测：`--fix-acl` 参数解析与默认关闭。

**验证**：
- `tl-core --fix-acl` 执行后 ACL 变为 `TENCENT\zlyuanzhang : Modify`（实际为当前用户）；
  `runas /trustlevel:0x20000` 受限令牌写探针从"失败"变为"成功"。
- 重启界面后不出现只读横幅。

- 门禁：cargo test 151 + agent 6 + frontend 22 + msocheck 44 + clippy + fmt + 构建全绿。

## 2026-10-21

### 数据目录迁到 `%PUBLIC%\Threadline`：跨身份可写，不再需要 ACL 手术

**问题**：`%ProgramData%\threadline` 由谁创建就归谁——管理员建则交互用户只读，
SYSTEM 建则用户只有 `Write`（缺 `Delete`，原子替换失败）。而要保留"登录前启动"，
数据就必须是 SYSTEM 与登录用户共写。

**实测三种创建者的继承结果**（详见 `docs/knowledge/guides/windows-platform-traps.md` 第 14 条）：

| 目录 | 创建者 | 用户得到 | 保存配置 |
|---|---|---|---|
| ProgramData | 管理员 | ReadAndExecute | ❌ |
| ProgramData | SYSTEM | Read+Write（无 Delete） | ❌ |
| ProgramData | 用户 | FullControl（CREATOR OWNER） | 仅自己建的文件 |
| **Public** | 任意 | **INTERACTIVE: Modify** | ✅ |

**改动**：
- 核心与助手的默认数据目录改为 `%PUBLIC%\Threadline`（`--data-dir` 仍可覆盖）。
- 首次启动做一次性迁移：把老 `%ProgramData%\threadline` 下的
  `servers.json` / `tunnels.json` / `credentials.dat` / `agent.json` 复制到新位置，
  **只补缺失文件、不覆盖**，旧目录原样保留备查。
- 助手读取快捷键时也回退读老位置（它可能先于核心启动，迁移还没跑）。
- 任务计划命令行不含 `--data-dir`，自动跟随新的默认值。
- `scripts/` 下 18 个 e2e/诊断脚本与 `audit-lifecycle.ps1` 的路径同步更新。

**验证**：
- 重启后 `C:\Users\Public\Threadline` 出现 4 个迁移文件 + 新 `control.json`，
  目录与文件的 ACL 均为 `INTERACTIVE: Modify (inherit)`。
- 用计划任务以 SYSTEM 写入一个文件，再用受限令牌（`runas /trustlevel:0x20000`）
  `move /Y` 覆盖它 —— 内容成功变为用户写入的值。
- 界面正常加载迁移后的隧道与转发。

- 门禁：cargo test 152 + agent 6 + frontend 22 + msocheck 44 + clippy + fmt + 构建全绿。

## 2026-10-21

### 会话掉线后的「僵尸转发」：界面显示运行中，背后已经没有 SSH 会话

**现象**：隧道行显示「未连接」，其下的转发却显示「运行中 · 暂无连接」。两行状态互相矛盾。

**根因**：转发的状态由 `listener_loop` 维护，而它只在 `serve_listener` 返回后才处理结局。
`serve_listener` 绝大多数时间挂在 `accept()` 上——**没人连进来就永远不会返回**。
于是 SSH 会话悄悄断掉（keepalive 失败 / 对端关闭）时：

- `session_connected()` 因为 handle 已关闭而返回 false → 隧道行显示「未连接」
- 转发任务还持有监听、状态仍是 `Running` → 卡片显示「运行中」
- 本地端口仍然被占着，新连接会先被接受、再失败

**修法**（`business/tunnel_runner.rs`）：
- 新增 `paused` 表：记录"会话断开时被暂停的转发"。
- `keeper_loop` 发现会话不可用 → 先 `pause_forwards_for(server)`：取消监听任务、
  释放本地端口、状态回落 `Stopped`，并写明原因「SSH 会话已断开：转发已暂停，重连后自动恢复」。
- 重连成功 → `resume_paused_forwards`：按**掉线前真在跑的那批**恢复（不看 `auto_start`，
  因为它们不是用户关掉的），再补 `resume_auto_start_forwards` 兜住其它自启项。
- 用户显式断开（`disconnect_session`）会清空该名单，避免"我主动断了却被自动拉回来"。

**验证**：
- 显式断开：`stopped_forwards: 1`，转发状态 `stopped` + 原因；约 5 秒后守护重连，
  转发自动回到 `running`（说明恢复链路本身是通的）。
- 意外掉线路径依赖真实网络抖动，无法在本机可靠复现，已登记为 TODO（拔网线/飞行模式验证）。

- 门禁：cargo test 152 + agent 6 + frontend 22 + msocheck 44 + clippy + fmt + 构建全绿。

## 2026-10-21

### 级联启动做成明确契约：核心起来 → 连启用的隧道 → 连这些隧道下启用的端口

**用户给的目标语义**（此前只是"碰巧成立"，各处口径不一）：

1. 核心连上后，自动连接**启用**的隧道
2. 隧道连上后，自动连接**启用**（`auto_start`）的端口

**审计出的三处缺口**：

| 入口 | 之前 | 现在 |
|---|---|---|
| 新建转发（`POST /tunnels`） | 只写模型，不启动；要用户再拨一次开关 | 带 `auto_start` 就立刻连上 |
| 修改转发（`PATCH /tunnels/{id}`） | 只改模型：旧监听按老配置继续跑，状态却回 `Stopped` | 先停 → 改 → 需要就按新配置重启；改失败则把旧配置接回去 |
| 启动编排（`startup_autostart`） | 不管会话是否就绪，直接硬起端口（必然失败并留下 Error） | 只起"隧道已连上"的那些；其余写「等待隧道连接后自动启动」，由守护连上后统一恢复 |

**改动**：
- `Services::create_tunnel` / `patch_tunnel` 取代接口层直接调模型，级联规则收在业务层。
- `TunnelRunner::is_running` 暴露"监听任务是否在跑"这一事实，供修改时判断要不要重启。
- `startup_autostart` 增加会话就绪判断，明确"端口跟着已连上的隧道走"。

**验证**（`scripts/check-cascade.py`，端到端）：
```
create(auto_start)      -> running   ✅
patch(remote_port)      -> running   ✅   （此前会停在 stopped）
patch(auto_start=false) -> stopped   ✅
CASCADE: GREEN
```
另：核心重启后 `deva` 已连接、`HA` 自动回到 running（启动级联生效）。

- 门禁：cargo test 152 + agent 6 + frontend 22 + msocheck 44 + clippy + fmt + 构建全绿。

## 2026-10-21

### 转发卡片：备注、远端在前、协议改名、搜索、竖排 tab、"所有转发"页

**用户提的六点**，逐条落地：

1. **备注**：新建/编辑转发时在「名称」下面填备注；卡片在名称后面以 `· 备注` 显示。
   契约层加 `note`（默认空串，老配置兼容），超过 120 字拒绝（备注只用于展示与搜索，
   不给人贴日志的地方）。
2. **远端在前**：卡片映射条改成 `远端 … → 本机 …`，表单里也把「远端」移到「本地」之前，
   读起来是"服务器上的服务映射成本机端口"。
3. **「本地协议」→「协议」**：字段含义没变，只是叫法对齐用户语言。
4. **搜索**：端口转发标题右侧、`+ 新建转发` 左边加搜索框；匹配名称、备注、IP、端口。
5. **左侧导航**：日志/设置从两个并排按钮改成**竖排 tab**（左侧强调条 + 文字，无按钮边框）。
6. **新增「所有转发」tab**（在日志之前，且是默认页）：跨隧道铺平展示全部转发，按隧道分组，
   顶部搜索可匹配名称/备注/IP/端口/**隧道名与主机**；卡片点「编辑」会切到该隧道详情页
   （表单只有一处，避免两份弹窗）。

**顺带的结构整理**：
- 抽 `components/ForwardCard.vue`：首页与「所有转发」共用同一张卡片，样式与行为不会漂移。
- 抽 `models/forwardView.ts`：`isWeb / urlOf / pillOf / dotOf / connLabel / matchesQuery`
  变成纯函数，vitest 覆盖 5 条（含"通配地址 → 127.0.0.1"与四类搜索命中）。

**踩坑**：用正则批量删函数时把整个 `.vue` 吃掉了一半（`function x(...) {` 的匹配跨过了
多层大括号），靠 `git checkout` 恢复。之后改成**括号配对**扫描：先配平参数列表的 `(`，
再配平函数体的 `{`，可行且不再误伤。

- 门禁：cargo test 153 + agent 6 + frontend 27 + msocheck 44 + clippy + fmt + 构建全绿。

## 2026-10-21

### 侧栏底部那组元素要压到左下角（回归修复）

用户截图指出「运行状态 / 快速呼出 / 导航 tab / 版本」紧贴着隧道卡片，而不是停在左下角。

**根因**：`.rail` 是 flex 列，靠中间的 `<span class="spacer">` 撑开剩余空间。
但前几轮改样式时，`.spacer { flex: 1 }` 这条规则被误删了——元素顺序没错，撑开的力没了。
**修法**：加回 `.rail .spacer { flex: 1 1 auto; min-height: 16px }`，并注明它存在的理由。

**教训**：按"区域替换"改 CSS 时，被替换区间的边界规则（这里是 `.spacer`）最容易连带丢掉；
改完应该用渲染结果复核，而不是只看 diff 是否合理。

## 2026-10-21

### 「新建连接」只跳到 deva，不弹对话框

**现象**：在侧栏点「新建连接」，界面切到隧道详情页并停在那条隧道上，新建弹窗没有出现。

**根因是时序，不是事件绑定**：按钮做两件事——切 tab、发一个自增信号；主区 `watch` 这个信号开弹窗。
但默认页是「所有转发」，点击时 `HomeView` **还没挂载**：`watch` 在挂载后才建立，初始值已等于新值，
变化事件永远不会到来，信号就丢了。切 tab 生效了，所以表现成"跳到隧道页"。

**修法**：把"事件"改成"待办"。
- store 记 `createRequests` / `createHandled` 两个计数，`hasPendingCreate()` 判断是否还有没兑现的请求。
- 主区 `onMounted` 先补一次 `openIfRequested()`，之后 `watch` 接后续请求，处理完 `markCreateHandled()`。
- 单测 3 条：待办产生/消费、以及"连点两次只开一次"的边界（第二次仍算待办）。

**验证**：临时按真实时序（先切 tab、3 秒后发请求）注入一次，截图确认弹出「新建隧道」；
验证后移除临时代码。

## 2026-10-21

### 删除隧道时被"服务器仍被隧道引用：tun_HA_5796"挡下

**现象**：点删除，弹出内部术语 + 内部 id，用户既看不懂也不知道下一步做什么。

**两个问题**：
1. 文案泄漏了代码里的命名（server=隧道、tunnel=转发）和 `tun_xxx` 这样的 id。
2. 交互是死路：隧道下有转发就被拦，用户得先去别处一条条删。

**改法**：
- **界面级级联**：删除隧道前先看它下面有几条转发，确认框直接写清
  「删除隧道「deva」，会同时删除它下面的 1 条端口转发（HA）。继续？」；
  确认后按"先删转发、再删隧道"的顺序执行，最后刷新列表。
- **后端文案**：拦截信息改为
  「这条隧道下还有 1 条端口转发（strata），请先删除它们」——带数量与名称，
  不再出现内部 id（`check-delete-guard.py` 验证返回体）。

**没验到的**：确认框本身（`window.confirm`）无法用截图/注入点击验证，只能靠代码走查；
后端拦截与级联顺序均已用接口验证。

## 2026-10-21

### http/https 转发可以自定义「打开本地页面」的路径

**需求**：点「打开本地页面」常常要落到具体页面（如 `/lovelace/0`），而不是永远停在根路径。

**改动**：
- 契约新增 `open_path`（默认空串，老配置兼容），仅对 http/https 有意义。
- **写入时归一到"以 / 开头"**：填 `lovelace/0` 与 `/lovelace/0` 都存成后者——
  存的时候统一，拼接处就不用各自补斜杠（那种补法迟早漏一处）。超过 200 字拒绝。
- 表单在「协议」下面新增「打开路径」，前缀直接显示
  `http://127.0.0.1:<本地端口>`，只填路径部分；选 TCP 时该字段隐藏。
- 卡片 URL 行与「打开本地页面」都走同一个 `urlOf`，带上路径。

**验证**：
- 核心新增 1 条单测（归一化、空值、超长拒绝）；前端 `urlOf` 新增 1 条（带路径、缺前导斜杠、空与 "/"）。
- 端到端：给现有 http 转发 PATCH `open_path=lovelace/0` → 读回 `/lovelace/0`，
  界面 URL 行显示 `http://127.0.0.1:18080/lovelace/0`（截图确认，同页另一条未配置的仍是根路径）。

## 2026-10-21

### 本地端口冲突时"静默失败还提示端口已添加"

**现象**：新建转发填了一个已被占用的本地端口，弹窗关闭、提示"端口已添加"，但列表里没有。

**根因在 store 的成功/失败判定**：

```
create()  →  guard(api.create)      // 失败，lastError = "端口已被占用"
          →  refresh()              // 成功，lastError = ''   ← 把失败信息抹了
```

界面随后读 `lastError`，看到空串，就按成功处理。而 `refresh()` 里那句
`lastError = ''` 本意是"列表拉取成功说明连接是通的"，却顺手把上一个动作的错误也清了。

**改法**：
- `refresh()` 不再清 `lastError`（拉取成功不代表上一个写操作成功）。
- `guard()` 在**动作开始时**清空，保证"上一次的错误"不会被当成这一次的结果。
- servers store 同样处理（它更早，`guard` 里成功后还调了一次 refresh）。

**顺带把文案说清楚**：后端从 `本地端口已被其它隧道占用：18080`
改成 `本地端口 18080 已被转发「strata」占用，换一个端口`——点名是哪条规则占着，
用户不用自己一条条找；"隧道/转发"的用词也与界面一致。

**验证**：
- 接口：重复端口 POST → 409 + 上述文案（`scripts/check-port-conflict.py`）。
- 前端：新增 2 条 store 单测——"新建失败后刷新不能抹掉错误"、"下一次动作会清掉上一次错误"。

## 2026-10-21

### 删除运行中的端口转发"静默失败"

**现象**：转发在跑时点删除，没有任何反应（既没删掉，也没提示）。

**根因**：`canRemove` 把 `running` / `connecting` 判为不可删，卡片据此把按钮 `disabled` 了。
按钮变灰 + 无提示 = 看起来像坏了。而这个限制本身已经过时——后端 `remove_tunnel`
早就先 `stop_tunnel` 再移除，运行中的转发是能删的。

**改法**：
- `canRemove()` 不再按状态拦截（保留函数位置，写清为什么不再拦）。
- 卡片删除按钮只受 `busyKey` 约束。
- 删除前若处于 `running` / `connecting`，弹确认框：
  「「strata」正在运行，删除会先停止这条转发。继续？」（隧道详情页与「所有转发」页都加）。

**验证**（`scripts/check-delete-running.py`）：
```
state before delete: running
delete status: 204
still listed: False
reuse same port: 201   ← 端口确实释放了
```

## 2026-10-21

### 收尾：静默失败全量排查 + 沉淀

今天连修两个"界面不说话"的 bug（端口冲突后仍提示成功、运行中的转发删除按钮变灰无反应），
根因不同但同类，于是做了一次全量排查并把可复用的判定写成文档。

**排查结果**（`grep ':disabled='` 全项目）：剩余 14 处禁用条件全部是
「操作进行中」（`busyKey` / `saving` / `serviceBusy` / `refreshPending`）或
「环境不支持」（`!isTauri()`），没有第二处"因业务状态禁用且不给解释"。

**沉淀**：新增 `docs/knowledge/guides/ui-failure-modes.md`
- 三种静默形态：① 按钮被禁用且无解释 ② 错误信息被后续成功调用抹掉 ③ 无依据的成功提示
- 每条都给判定规则（例如"状态类禁用应改为允许 + 确认框，或至少给可见原因"）
- 附一份改完界面后必须过的清单（5 条）
- 说明本项目的验证手段：逻辑层单测 / 接口层脚本 / 临时注入截图（用完即删）

**收尾时又抓到一条"会随环境变红"的测试**：
`standalone_autostart_status_is_readable` 断言 `!status.enabled`，读的是这台机器的真实任务计划。
开发机装上自启任务后，全量测试直接红，但代码没问题。改成只断言"查询不报错 +
用户身份需提权"，并写明**不要断言机器状态的具体值**。

→ 教训归到同一类：**断言要落在自己的逻辑上，不要落在环境上**。

## 2026-10-21

### 把本项目的形态/存储经验回写进方法论 CAW（`41f698a` → `10a41fd`）

**动机**：两进程、数据目录、私钥存储这三块都是踩过坑才定下来的，留在项目内部只能帮到本项目。

**回写内容**（`git@git.zly.m:methodology/core-agent-wake.git`，`10a41fd`）：
- 新增 `PRACTICES.md` / `PRACTICES.zh-CN.md`：进程形态决策表（三/两/单进程，含"Wake 并入助手"
  的成立条件与四条安全规则）、数据目录按**创建者**区分的 ACL 实测表、凭据加密范围与代价，
  每条都附验证命令。
- `AGENTS`：新增 **R12**（数据目录必须对"所有可能运行核心的身份"可写，`Write` 而无 `Delete`
  视为不可写，原子写/可写探针/只补缺失的迁移）、**R13**（凭据范围与运行身份一致；机器级加密
  必须配收紧 ACL 或声明单用户前提；不读 `~/.ssh`），并补两条验收清单与术语。
- `INSTALL`：Step 1 增加三个决策问题（运行时机 / 单机还是共用 / 进程形态），
  **收到答案后必须先给一次推荐**（附推荐表）；Step 2 要求把选择与"为什么不是另外两种"写进设计文档；
  Step 3 增加"数据与凭据"落地步骤。
- `README`：顶部链接 PRACTICES，并加"两进程变体"一段（消失的是进程，不是职责）。

**项目内的对齐**：本项目据此定稿为两进程 + `%PUBLIC%\Threadline` + machine-scope DPAPI，
"同机其他用户可读凭据"作为单用户机器前提登记在 TODO；版本戳同步为 `10a41fd`。

## 2026-10-21

### 开机自启时，登录后也要把助手拉起来

**问题**：`开机自启` 只登记了 SYSTEM 任务（`tl-core --boot`），登录前拉起核心；
登录后没有任何东西把**助手**带起来——托盘不见，用户以为没生效。

**为什么不能由核心顺手拉起**：`HKCU` 是**每用户**的。以 SYSTEM 运行的核心去写 HKCU，
写的是 SYSTEM 自己的 hive（CAW AP9/AP10 明确禁止），表面成功、实际不生效。
所以这条必须由**跑在用户会话里的助手**自己维护。

**改法**：
- 助手新增 `sync_logon_entry(enabled)`：写/删
  `HKCU\Software\Microsoft\Windows\CurrentVersion\Run` 的 `Threadline` 值，
  命令行为 `"<助手 exe 绝对路径>"`（不带参数 → 登录后只出托盘）。
- **启动时自动同步一次**（`watch` 运行时状态里的 `autostart.enabled`）：
  开关开着就补上、关了就删掉；用户手工删过注册表项也会自愈。
- 设置页开关成功后立即同步，提示改为「…；登录后助手会自动启动」。
- 新增一次性命令 `tl-agent.exe --sync-logon on|off`：不启界面、不碰核心，
  用于自动化验证与"注册表项被外部删掉后一键修回"。

**验证**：
- 单测：`logon_entry` 的写/读/删往返 + 重复删除幂等（用独立值名，不碰正式项）。
- 端到端：`--sync-logon on` 后 `reg query ... /v Threadline` 能看到
  `"C:\\my\\threadline\\project\\threadline\\src-tauri\\target\\debug\\tl-agent.exe"`；
  `--sync-logon off` 后该值消失（测试写入的项已清理）。

**注意**：本次没有重启助手（避免顺带拉起核心），所以正式的启动项会在你下次手动启动时写入。

## 2026-10-21

### 登录自启只出托盘，不弹窗

**问题**：窗口配置没有 `visible: false`，且 `--show` 从未被解析——任何方式启动都会弹窗。
登录自启本来就不该打断用户。

**改法**：
- 窗口默认 **`visible: false`**（webview 照常加载，只是不显示）。
- 启动时区分两种意图：带 `--tray` → 只留托盘；**无参数（双击图标）→ 显示窗口**。
- 登录启动项命令改为 `"<助手 exe>" --tray`；已存在的旧项（无 `--tray`）在下次启动时
  因字符串不一致被自动改写（同步逻辑比对的是完整命令行）。
- 单测断言命令必须带 `--tray` 且路径带引号。

**验证**：
- 单测 8 项通过（含新增的 `logon_command_starts_in_the_tray_only`）。
- `--sync-logon on` 后注册表实读为
  `"...\tl-agent.exe" --tray`；`off` 后消失。

**待你确认**：这次的窗口可见性只在代码与配置层验证过——按你的要求没有启动核心，
所以没有真机跑一次"登录后只出托盘"。下次启动时可以这样看：登录后托盘有图标、无窗口。

## 2026-10-27

### 隧道排序弹窗 + 实时网速 + 端口自动跟随/随机

**1) 隧道排序**（设置页 → 「调整顺序」弹窗）
- 拖动行改序，每行另有两个按钮**一键置顶 / 置底**（长列表里拖到顶太难受）。
- 后端新增 `PUT /servers/order`（`ReorderServersRequest { ids }`）：顺序就是 `servers.json`
  的数组顺序，**没提交的 id 追加在末尾并保持原相对顺序**，不会因为部分提交把隧道弄丢。
- 单测：部分提交 / 完整倒序 / 未知 id 忽略三种情况。

**2) 实时网速**（端口 / 隧道 / 全部隧道三级）
- 协议 `TunnelStatus` 增加 `bytes_up` / `bytes_down`（单调递增累计值）。
- 引擎把 `copy_bidirectional` 换成 `split` + 单方向搬运循环，边搬边累加——
  `copy_bidirectional` 只在连接结束时给出总数，界面上永远是 0。
- 计数存在 `TunnelStore`（`traffic_of` / `reset_traffic`），转发重启时归零，避免把上一段算进新连接。
- 界面：`models/traffic.ts` 每次刷新采样、按间隔算速率（<400ms 的采样跳过，防抖）；
  端口卡片显示 `↑ ↓`、隧道卡片显示合计、侧栏底部显示全局合计。全 0 时整段不渲染。

**3) 端口联动与随机**
- 远端端口改动时，若本地端口**没被手动改过**，自动跟随（用 `localPortTouched` 记住意图，
  而不是比较两个数字是否相等——那样手动填成同一个值会被误判）。
- 本地端口旁加「随机」按钮：在 20000~59999 里挑一个未被其它转发占用的端口。

**验证**：
- 排序：`PUT /servers/order` 倒序提交后列表按新顺序返回，随后还原（`scripts/check-reorder.py`，GREEN）。
- 流量：通过转发真实打一次请求，`+up=365 +down=2978`（`scripts/check-traffic.py`）；
  `pipe` 的计数逻辑另有内存双工单测（写入 11 字节必须数到 11）。
- 界面截图：卡片 `↑ 1.23 KB/s ↓ 31.3 B/s`、侧栏底部合计速率，底栏改成两行避免挤压。

- 门禁：cargo test 157 + agent 8 + frontend 33 + msocheck 44 + clippy + fmt + 构建全绿。

### 修复：隧道顺序弹窗"拖不动"

**根因**：在 `dragover` 里直接 `splice` 换位——被拖的那个 `<li>` 会被从 DOM 上摘下来重新插入，
Chromium（含 WebView2）判定"拖拽源消失"，整次拖拽当场中断。表现就是按下去毫无反应。

顺带发现第二处：弹窗若在隧道列表加载完之前打开，会是一个**空列表**（`openOrder` 只在点击那一刻快照）。

**改法**：
- 拖拽整体改成**指针事件**（`pointerdown` → `pointermove` 算落点 → `pointerup` 才换位），
  不再依赖浏览器对 `draggable` 的实现；拖动时源行半透明、目标行高亮。
- 加一个 watch：弹窗打开着而列表到位了，就补一次填充。
- 行内 `user-select: none`，避免拖拽变成选中文字。

**验证**：截图确认弹窗里两行隧道（名称 / user@host / 置顶置底按钮）正常渲染；
拖拽的指针逻辑无法用注入点击验证，改由代码走查 + 手动确认。

### 修复：拖动时出现"禁止"光标；侧栏隧道补速率

**禁止光标的根因**：上一版修 HTML5 拖拽时，CSS 里留了 `-webkit-user-drag: element`。
它会让浏览器**再起一次原生拖拽**，与我们自己的指针拖拽打架；原生拖拽找不到合法放置目标，
光标就变成"禁止"。改成 `-webkit-user-drag: none`，并在行上加 `@dragstart.prevent` 兜底。

**侧栏速率**：隧道行在 `user@host` 下加一行 `↑ … ↓ …`，用 `tunnelSpeed(server.id)`，
全 0 时不渲染（避免每条都挂一行 0）。

**验证**：持续请求 napcat 转发制造流量后截图——侧栏 `↑ 1.06 KB/s ↓ 1.76 KB/s`、
卡片与底部合计同步显示。

**顺带发现的环境问题**（不是代码缺陷）：`mypc远程桌面` 那条转发报
`本地端口绑定失败 (os error 10048)`——6551 端口被 VS Code 占用。现在可以用「随机」按钮换端口。

### 速率双色 + 拖动实时换位（带 FLIP 动画）

**速率配色**：上行（↑）薄荷绿、下行（↓）天蓝。之前上行下行同色，同一个数字换个箭头最容易看错。
卡片 / 隧道卡片 / 侧栏 / 底部合计四处统一用 `.rate-up` / `.rate-down`。

**拖动实时换位**：上一版只在 `pointerup` 换位，拖的过程中列表纹丝不动，看起来像没反应。
现在 `pointermove` 越过相邻行中线就立刻换位——能这么做正是因为拖拽已改由指针事件驱动，
不存在"原生拖拽源被移除就中断"的问题。

**FLIP 动画**：数组换位是瞬时的，行会"跳"。换位前按 id 记录每行 `offsetTop`，
换完补一个反向 `translateY` 再 transition 回 0，看起来就是在平滑移动（160ms）。
用 `offsetTop` 而不是 `getBoundingClientRect`：后者含 transform，动画期间会把位移算进测量。

**验证**：截图确认四处速率均已按上/下行分色；拖动动画无法用注入事件验证，由代码走查 + 手动确认。

### 修复：拖动到某个高度时位置高频跳动

**根因是反馈回路**：每一帧都按"当前 DOM 里各行的中线"算落点，而换位又改变这些中线。
指针正好压在某个中线上时，这一帧算出「往下」，换位后同一高度又算出「往上」，
于是一帧一个来回，表现为原地抖动。

**改法**：拖动开始时把**每个槽位的中线 Y 采一次**存起来（`slotCenters`），之后只按这份
固定坐标把指针 Y 单调映射到槽位下标——槽位不随内容移动，映射没有回路，自然不抖。
拖动结束清空。

代价：槽位高度按开始拖动时的布局算，行高不一致时会有几像素误差；
本弹窗每行都是"名称 + user@host"，高度一致，可以接受。

### 修复：刚按下没移动，第一行就跳了一格

**根因**：落点按"指针越过了几个中线"算。多数人点在行的偏下位置，指针**天生就在该行中线以下**，
于是第一次 `pointermove` 就把落点算成下一格——手指还没动，顺序先变了。

**改法两步**：
1. 按下时记下 `pressOffset = 指针 Y − 该行中线`，之后用 `指针 Y − pressOffset`（即**被拖行的中线**）
   参与判断。刚按下时它正好等于自己所在槽位，落点稳定。
2. 判断基准从中线改成**相邻中线的中点（边界）**。以中线为准时"换过去"和"换回来"的阈值不对称，
   往回拖要退将近一整行才生效，手感发黏。

### 修复：保存隧道顺序报「核心不可达或跨源拦截 · Failed to fetch」

**根因**：新接口用了 `PUT /servers/order`，而 CORS 的 `allow_methods` 里只有
GET/POST/PATCH/DELETE/OPTIONS。浏览器对 PUT 会先发 OPTIONS 预检，预检里没有 PUT
就判定跨源失败 → 前端只拿到 `TypeError: Failed to fetch`。

**为什么脚本测不出来**：`check-reorder.py` 直连核心、不带 Origin，根本不走 CORS。
我上一轮就是这么"验证通过"的——这是这次最该记住的教训：**跨源接口不能只用脚本直连验收**。

**改法**：`allow_methods` 加 `Method::PUT`；并给 `check-reorder.py` 增加一次真实的
OPTIONS 预检断言（带 `Origin` 与 `Access-Control-Request-Method: PUT`，
检查响应里的 `access-control-allow-methods` 含 PUT）。

**验证**：
```
preflight allow-methods: GET,POST,PUT,PATCH,DELETE,OPTIONS
PREFLIGHT: GREEN
REORDER: GREEN（倒序提交后按新顺序返回，随后还原）
```

### 主题切换（四套配色）

设置页新增「外观」面板，四套深色主题：**墨玉**（原配色）/ **深海** / **紫夜** / **炭火**。

**做法**：
- `styles.css` 拆成两层：`:root` 只放结构变量（圆角、Element Plus 映射），配色全部下移到
  `:root, [data-theme='jade']` 与 `[data-theme='ocean'|'violet'|'ember']` 四段。
  加主题 = 复制一段、只改色值。
- 散落在规则里的硬编码颜色收敛成 token：34 处 `rgba(52,211,153,x)` 之类改成
  `color-mix(in srgb, var(--mint) x%, transparent)`，底色叠色改用 `var(--bg)`，
  `#05221c` → `var(--on-accent)`、`#f7d47a` → `var(--warn-text)`、`#fca5a5` → `var(--bad-text)`。
  否则换主题时绿色边框会残留在紫色界面上。
- `models/theme.ts`：只保存"选了哪个"并写 `<html data-theme>`；色值唯一来源是 CSS，
  不在 JS 里再存一份（两处写迟早不一致）。选择存 `localStorage`。
- `main.ts` 在挂载前套用，避免首屏先闪默认色。`--el-*` 映射只在 `:root` 写一次。

**验证**：
- 临时把默认主题设为 ocean 构建，截图确认整屏（侧栏、卡片、按钮、弹窗主色）都跟随；
  重启后仍是 ocean —— 说明 `localStorage` 持久化生效。
- 最后清掉 WebView 数据、还原代码重建，截图确认回到默认「墨玉」。
- `confirm`：`pnpm build`（含 `vue-tsc`）通过；门禁全绿。

### 修复：端口卡片上的流光不见了（主题重构引入）

**根因**：做主题时把散落的 `rgba(52, 211, 153, 0.05)` 批量改写成
`color-mix(in srgb, var(--mint) 0.05%, transparent)`——**把 alpha 当成了百分数**。
0.05 的透明度变成 0.05%，等于全透明，那圈 conic-gradient 流光就看不见了。

受影响的不只流光：58 处转换全都偏小 100 倍（边框、外发光、悬浮底色都一起变淡），
只是它们本来就极淡，肉眼不易察觉，而流光靠的正是这点亮度，于是最明显。

**改法**：统一把系数 ×100（`0.05 → 5%`、`0.45 → 45%`、`0.85 → 85%`），
58 处一次性修正，取值区间回到 5%~95%。

**验证**：放大截图核对"运行中"隧道的卡片顶边——可见沿边框转动的紫→粉弧光，
确认 `@property --tl-angle` + conic-gradient 的动画恢复；门禁全绿。

**教训**：批量正则替换颜色时，`rgba(..., a)` 的 `a` 是 0~1，
`color-mix(..., N%)` 的 `N` 是 0~100，必须显式换算，且改完要挑一个"看得见的地方"验证
（流光就是那个地方）。

### 修复：点一个卡片的开关，影响到其它卡片

**根因**：两条转发的 `id` 完全相同（实机数据里 `测试x` 与 `测试` 都是 `tun____9396`）。
id 生成是 `tun_{slug}_{pid % 10000}`——同一进程里 pid 部分是常量，而中文名的 slug 会被
整段替换成 `_`，于是"改名后重建同名转发"必然撞车。id 一撞：前端 `v-for` 的 key 重复
（Vue 复用实例，视觉上点一个动两个），后端按 id 的 PATCH/start 也会打到同一条。

**改法**：
- `new_id(name, taken)` 接收现有 id 集合，base 被占用就追加 `_2`、`_3`…，保证唯一；
- 新增 `dedupe_ids()`：`load()` 时修复历史脏数据（保留第一条，其余重新分配）并回写，
  只改 id、不动名字与端口；
- 单测两条：slug 相同时 id 不重复；文件里带重复 id 时加载后唯一且条目不丢。

**验证（实机）**：
```
tun_mypc_____2948   mypc远程桌面
tun_santang_492     santang
tun____9396         测试x
tun____9396_2       测试      ← 自动修复
IDS: GREEN
```
再调 `PATCH /tunnels/{id}` 只翻其中一条的 `auto_start`：
`自己变了=True  另一条被连带改了=False`（ISOLATION: GREEN，跑完自动还原）。
界面截图：四张卡片各自显示自己的自启状态（测试x 关、测试 开）。

### 开关去标签 + 语义核对 + 轮询提速

**去标签**：卡片头部不再写「自启」。这个开关就是"这条转发开不开"，旁边挂「自启」会让人以为是
第二个概念（要不要随隧道启动）。语义改由 `title` 说明：启用 → 隧道连上就启动、下次打开保持；
停用 → 不启动。同时补 `aria-label`。

**语义核对**：开关绑定 `def.auto_start`（持久化），点击 = 立即 `start`/`stop` + 写回该字段，
所以"当前状态"和"下次启动保持"是同一份数据，不会分叉。
已知边界：隧道本身未启用时打开开关，意图会保存但实际起不来，卡片显示「已停止」+ 黄色提示
「隧道 [x] 未启用」。（是否要"顺带启用隧道"需要产品决定，见下。）

**轮询提速**：`POLL_ONLINE_MS 5000 → 1200`，失联仍 5s，页面不可见 5s；
窗口从后台切回时立刻补一次（`visibilitychange`）。
依据：实测 `GET /tunnels` 中位 **2.3ms**、p95 3.8ms——延迟完全由间隔决定，不是接口慢。
（`scripts/check-latency.py` 可复测。）

### 实时化：核心主动推送（SSE）

**为什么做**：`GET /tunnels` 往返中位 2.3ms，而轮询间隔 5s——延迟 100% 来自"等下一次问"，
不是接口慢。压间隔只能治标（1.2s 仍然是人能感知的滞后）。

**做法**：
- 核心：`TunnelStore` 内置 `broadcast` 通道，状态迁移（`apply`）、错误（`set_last_error`）、
  增删改都敲一下；新增 `GET /events`（SSE），**只推"变了"不带载荷**，
  界面收到就重拉 `/tunnels`。这样核心不必维护增量补丁，界面也不会因漏事件长期跑偏。
- 界面：手写 `api/events.ts` 消费事件流——**不用 `EventSource`**，因为它无法设置
  `Authorization` 头，而把 token 塞进 URL 会进日志。用 fetch 读流自己解析 `\n\n` 分帧。
  断线指数退避重连（500ms→5s 封顶），页面卸载时 `close()`。
- 事件连发（connecting→running）用 **120ms 合并窗口**收敛成一次拉取。
- 轮询降级为"保险丝"：在线 5s、失联 5s、页面不可见 5s。

**验证**：
- `scripts/check-sse.py`：改一条转发 → **事件到达 5ms**（对比轮询 1200ms）。
- 端到端：用 API 翻某条转发的 `auto_start`，**0.9s 后截图**，卡片已从「已停止」变「运行中」、
  顶部计数 2→3，证明"推送→重拉→渲染"整条链通。
- 文字量：新增 `tokio-stream`（BroadcastStream）依赖。

### 开关语义确认（选 A）

保持现状：开关 = 这条转发的启用意图，落 `auto_start` 持久化；点击立即启停。
隧道本身未启用时打开开关，意图保存但实际起不来，卡片显示「已停止」+ 黄色提示
「隧道 [x] 未启用」，隧道启用后会自动补起。

### 修复：偶发 500「原子替换失败 os error 2」

**现象**：连续改同一条转发时，第二次 PATCH 有时返回
`{"code":"internal_error","message":"原子替换失败：tunnels.json.tmp -> tunnels.json"}`。
一开始误以为是杀毒/索引器占用（Windows 常见），加了 rename 重试反而没好转——
把 os error 带进消息后才看清是 **2（文件不存在）**，不是 5/32（共享冲突）。

**根因**：临时文件名是固定的 `<file>.tmp`。两个写入方并发时，A 先 rename 把 tmp 搬走，
B 再来 rename 就找不到自己的 tmp —— 报 os error 2。上一次的"偶发"其实就是并发概率。

**改法**：
- `temp_path()` 加进程号 + 自增序号，临时文件唯一；
- `is_transient()` 只认 5/32/33（共享冲突）才重试，NotFound 不重试（重试也找不回）；
- rename 失败消息带上 `os error` 码，下次一眼能分清两类原因；
- 新增并发单测：8 线程 × 5 次写同一文件，全部成功、最终文件合法、不留 tmp。

**验证**：`check-sse.py` 连跑 10 次，10/10 GREEN、无 500（此前 8 次里挂 2~3 次）。
