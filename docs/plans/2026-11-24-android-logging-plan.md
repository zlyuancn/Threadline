# 安卓日志落文件与导出（第 5 项）实施计划

> 设计：`2026-11-24-observability-logging-design.md` §11（同批第 5 项）。
> 执行方式：本会话直接实施，每步跑对应测试；全部完成跑 `scripts/verify.ps1` + 安卓构建。
> 前置事实：安卓端核心日志目前**全部丢弃**（没有 subscriber）；Kotlin 只有 logcat。

## Task 1：Rust 底座（安卓本地时间 + 只写文件的日志装配）

**Files**
- Modify: `crates/tl-core/src/foundation/clock.rs`
- Modify: `crates/tl-core/src/foundation/logging.rs`
- Modify: `crates/tl-core/Cargo.toml`（`cfg(target_os = "android")` 加 `libc`）
- Modify: `crates/tl-mobile/src/core.rs`

**Step 1**：`clock::now_local()` 的 `not(windows)` 分支先试 Android 的 `localtime_r`，
失败再退回 UTC；抽 `utc_fallback()` 供两处复用。
**Step 2**：`logging::init_file(log_dir)`：只装 EnvFilter + 文件层，`try_init` 静默；
`/logs` 的 `MAX_TAIL` 之类的桌面接口不参与。
**Step 3**：`tl_mobile::init` 建目录后调 `init_file(&dir.join("logs"))`，再装配 `CoreHandle`，
打一行 `核心已启动（安卓）`。
**Step 4**：宿主测试——`facade_reads_the_data_dir_and_maps_records` 里追加断言：
`<dir>/logs/core-<今天>.log` 存在且含「核心已启动」。
**Step 5**：`cargo test -p tl-core -p tl-mobile`、`cargo clippy`、`cargo fmt --check`。

## Task 2：Kotlin 日志纯件与门面

**Files**
- Create: `android/app/src/main/java/cn/zly/threadline/AppDirs.kt`
- Create: `android/app/src/main/java/cn/zly/threadline/log/LogFiles.kt`
- Create: `android/app/src/main/java/cn/zly/threadline/log/TlLog.kt`
- Modify: `android/app/src/main/java/cn/zly/threadline/TlApp.kt`
- Modify: `android/app/src/main/java/cn/zly/threadline/core/CoreService.kt`
- Modify: `android/app/src/main/java/cn/zly/threadline/core/CoreRepository.kt`

**Step 1**：`AppDirs` 收敛数据目录口径（`filesDir/core` 与 `logs` 子目录），
`CoreService` / `TlApp` / 日志页共用一处。
**Step 2**：`LogFiles`（纯 JVM，无 Android import）：`mobileFileName` / `isMobileLog` / `isCoreLog` /
`expired` / `appendLine` / `timestamp` / `tail` / `merge`。
**Step 3**：`TlLog`：`init(dir)`、`i/w/e`，写文件 + logcat，IO 失败静默；行首本地时间。
**Step 4**：接线：TlApp 装桥失败、CoreService 起停、CoreRepository 关键失败与状态。
**Step 5**：单测（`android/app/src/test/java/.../LogFilesTest.kt`）：文件名、7 天清理、
尾部读取只认白名单、合并顺序与分段、4 MB 截断标注、导出名形状。

## Task 3：日志页与导出

**Files**
- Create: `android/app/src/main/java/cn/zly/threadline/ui/logs/LogScreen.kt`
- Create: `android/app/src/main/res/xml/file_paths.xml`
- Modify: `android/app/src/main/AndroidManifest.xml`（FileProvider）
- Modify: `android/app/src/main/java/cn/zly/threadline/MainActivity.kt`
- Modify: `android/app/src/main/java/cn/zly/threadline/ui/AppScaffold.kt`
- Modify: `android/app/src/main/java/cn/zly/threadline/ui/settings/SettingsScreen.kt`
- Modify: `android/app/build.gradle.kts`、`android/gradle/libs.versions.toml`（JUnit4）

**Step 1**：日志页：来源切换 / 文件 / 行数 / 刷新 / 导出；内容区等宽、可选中；
页面可见时 3 秒刷新，返回键回设置。
**Step 2**：导出在 IO 线程合并成 txt → `cacheDir/log-export/` → `FileProvider` 系统分享；
空目录给「没有可导出的日志」。
**Step 3**：设置页「日志」入口（说明「核心与 App 的运行记录，可查看与导出」）。

## Task 4：构建、门禁与文档

**Step 1**：`cargo ndk -t arm64-v8a -o tmp/data/jniLibs build -p tl-mobile --release --lib`；
`gradlew :app:testDebugUnitTest`、`:app:assembleDebug`、`:app:assembleRelease`。
**Step 2**：`powershell -File scripts/verify.ps1`（先关掉运行中的 Threadline）。
**Step 3**：文档：设计 §11、本计划、`docs/TODO.md`（删第 5 项、刷新续接点）、
`docs/DONE.md`（条目）、`docs/TESTPLAN.md`（第十三节 M-2x）、`docs/SESSION_LOG.md`。
**Step 4**：本地 commit（按决策 0003 不推送）。
