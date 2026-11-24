# 可观测性 / 日志（1+2+3）设计

> 日期：2026-11-24 · 状态：已拍板（用户「你看着办」，按本文执行）
> 来源待办：`docs/TODO.md`「可观测性 / 日志」第 1、2、3 项。第 5（安卓）仍未做；
> 第 4（界面拆分 / 导出）同日追加，设计见 §10。

## 1. 问题

- `tl-core` 的 `tracing_subscriber::fmt().init()` 只写 stdout；`tl-wake::spawn_detached` 用
  `DETACHED_PROCESS` 拉起核心、不接管输出，**核心日志全部丢弃**。
- 核心全 crate 仅 9 处 `tracing`，隧道退避/重连、主机密钥、端口冲突、分享与取包、
  配置包导入结果全无记录。
- `agent.log` 行首是 unix 秒、无轮转、`webview: rendering=` 刷屏。

结论：出故障时没有可查的证据链。

## 2. 目标与非目标

**目标**

1. 核心日志按天落到 `%PUBLIC%\Threadline\logs\core-<YYYY-MM-DD>.log`（本地日期），保留 7 天。
2. 隧道 / 分享 / 取包 / 配置包 / 4xx 的关键节点有记录，且**不含敏感信息**。
3. `agent.log` 行首改本地时间、单文件 1 MB 轮转保留 3 份、`rendering` 降为 debug。

**非目标（留在待办）**

- 设置页「核心日志」拆来源与一键导出（第 4 项）。
- 安卓端日志落文件与导出（第 5 项）。
- 结构化 JSON 日志、日志级别热切换、日志上报。

## 3. 决策：自写落盘，不引 `tracing-appender`

`tracing-appender` 的日切按 **UTC 午夜**，本机是 UTC+8，日志会在早上 8 点才换文件；
而本次要求就是「按本地时间排查」。为它再补时区覆盖不值得。

自写层只需要三件事：按本地日期换文件、追加写、清理超期文件。项目已有
`foundation::clock`（手写 civil-from-days）与 `foundation::http_get`（手写最小 GET）的先例，
这一层约 120 行、核心逻辑可单测，比新增依赖更契合现有风格。

## 4. 文件与时间契约

| 项 | 取值 |
|---|---|
| 目录 | `<data-dir>/logs`（默认 `%PUBLIC%\Threadline\logs`，跟随 `--data-dir`） |
| 文件名 | `core-<YYYY-MM-DD>.log`，日期为**本地日期**（Windows `GetLocalTime`） |
| 行内时间 | `2026-11-24 13:05:12`（本地），`tracing` 自定义 `FormatTime` |
| 保留 | 最近 7 个自然日（含今天）；打开新文件时清理一次 |
| 级别 | 默认 `info`，`RUST_LOG` 可覆盖（沿用现有行为） |
| 双写 | stdout + 文件；文件层 `with_ansi(false)` |
| 失败 | 建目录/打开文件失败只降级为仅 stdout，不阻止核心启动 |
| 并发 | 核心单实例锁保证同机只有一个核心进程；写句柄由 `Mutex` 串行化 |

`--log-dir` 参数继续只做兼容（任务计划命令行里有它），日志位置恒为 `<data-dir>/logs`。

`/logs` 接口与前端 `LogsView` 在本批（第 1–3 项）**未改**，后来在同日第 4 项里一并改了，
见 §10：`/logs` 只认 `core-*.log`，`LogsView` 改为经助手读双来源 + 导出。

## 5. 实现结构

- 新增 `crates/tl-core/src/foundation/logging.rs`
  - `daily_writer(dir: PathBuf) -> DailyWriter`：`MakeWriter` 工厂（`Arc` 内部状态可 clone）。
  - `DailyWriter` 实现 `MakeWriter`；内部 `Mutex<State>` + `Write` 实现。
  - 纯函数 `file_name(date: (i32, u32, u32)) -> String`、`expired(files, today, keep_days)`，
    便于单测。
  - 写入时比较缓存的「本地日」，变化就开新文件并清理超期文件；`write` 永远返回
    `Ok(buf.len())`（写失败静默丢弃，日志不能反过来弄坏业务）。
- `foundation/clock.rs` 增加：
  - `now_local() -> LocalStamp { year, month, day, hour, minute, second }`
    （Windows `GetLocalTime`；其它平台退回 UTC）。
  - `now_local_text() -> "YYYY-MM-DD HH:MM:SS"`。
- `crates/tl-core/src/main.rs`
  - `init_tracing` 改为 `init_tracing(&log_dir)`，移到 `--data-dir` 解析与 logs 目录创建之后；
    `hosts sync` / `--autostart` / `--fix-acl` 一次性入口仍在前面分流，只走 stderr。
  - 用 `tracing_subscriber::registry()` 组合 EnvFilter + stdout 层 + 文件层。
- `crates/tl-core/src/foundation/mod.rs` 导出 `logging`。

## 6. 打点表

红线（写在代码注释与本文）：**口令、密文、凭据明文、分享 path token、Bearer token 永不入日志**。
分享地址只记 `ip:port` 与 `/s/***`。

| 位置 | 级别 | 字段 |
|---|---|---|
| `tunnel_runner::start` | info | 转发 id/name、入口 `host:port`、目标 `host:port` |
| `tunnel_runner::start` 失败 | warn | 原因（bind 失败 / 会话失败 / 隧道未启用） |
| `tunnel_runner::stop` | info | 转发 id |
| `listener_loop` 进入 Running | info | 转发 id |
| `listener_loop` `NetworkFailed` | warn | 转发 id、原因、退避秒数 |
| `listener_loop` `RetryExhausted` | error | 转发 id |
| `listener_loop` `NeedsTrust` | warn | 转发 id、指纹（指纹不是秘密，界面也展示） |
| `listener_loop` 入口 TLS 构造失败 | error | 转发 id、原因 |
| `keeper_loop` 重连成功 | info | server id |
| `keeper_loop` 退避 | warn | server id、等待秒数 |
| `keeper_loop` 放弃（不可重试） | warn | server id、结局 |
| `ensure_session` 成功 | info | server id、`host:port`、用户名 |
| `ensure_session` 失败 | warn | server id、结局描述 |
| `share_lan::start` 成功 | info | ip、端口、包字节数、servers/forwards/credentials 计数 |
| `share_lan::start` 失败 | warn | 原因 |
| `share_lan::stop` | info | 代数（**不再记 token**，现有该字段删除） |
| `serve_bundle` 取走 | info | 成功一次 / 404 原因（失效、已用过） |
| `fetch_bytes` | info / warn | 成功字节数 / 失败原因（地址脱敏） |
| `mobile_import::preview` | info | 新增/覆盖/保留/断连计数 |
| `mobile_import::apply` | info | 新增/覆盖/保留计数 |
| `mobile_export::document` | info | servers/forwards/credentials 计数 |
| 接口层中间件 | warn（401 为 debug） | `method`、`path`（不含 query）、`status` |

## 7. agent.log

- 行首 `[2026-11-24 13:05:12]`：`GetLocalTime`（`src-tauri` 加 `Win32_System_Time` feature）。
- 轮转：写前检查 `agent.log` 大小 ≥ 1 MB → `agent.log.2` 删除、`.1 → .2`、`agent.log → .1`。
- 降噪：`webview: rendering=` 走 `log_debug`（`THREADLINE_AGENT_DEBUG=1` 才写）；
  `SetIsVisible failed` 等异常保持原级别。
- 轮转与时间格式化抽成 `src-tauri/src/logfile.rs` 纯函数，配单测（不依赖 Tauri 运行时）。

## 8. 验证

1. 单测：`logging` 的文件名、过期判定、真实目录写入与跨日切换（注入假日期）；
   `clock::now_local_text` 格式；`logfile` 的轮转与行首格式。
2. 冒烟（PowerShell，临时 `--data-dir`，不碰用户配置）：
   - 启动核心 → 等 `core-<今天>.log` 出现且含「核心已启动」；
   - `POST /mobile/apply` 错口令 → 日志出现 `400`；
   - 关闭核心 → 正常退出。
3. `scripts/verify.ps1` 全绿（两套 workspace + 前端 + msocheck）。
4. 人工：打开助手面板触发一次最小化/还原，确认 `agent.log` 行首是本地时间且
   `rendering` 默认不再写入。

## 9. 风险

- **SYSTEM 与用户身份交替写同一文件**：`%PUBLIC%\Threadline` 的继承 ACE 允许 `INTERACTIVE: Modify`，
  追加模式可写；若仍失败，写入器静默丢弃，不影响核心。
- **日志体积**：保留 7 天 + `info` 级，正常使用每天几十 KB；打点刻意避开每次连接的数据面明细。
- **重复记录**：接口层中间件与 `ApiFailure` 都有错误信息，本次只在中间件记一次，
  `ApiFailure` 不再单独打点，避免双份。

## 10. 第 4 项：日志界面与导出（2026-11-24 追加）

**目标**：日志页拆成「核心 / 助手」两个来源 + 一键导出，解决两件事：
① 以前"核心日志"读的是 `logs/` 目录里**最新修改**的文件，`agent.log` 常常更新，
于是核心日志页显示的是助手日志；② 排障时要把日志发给别人，只能自己去 `%PUBLIC%\Threadline\logs` 拷。

**决策：读取与导出都走 Agent，不改核心 HTTP 契约。**

理由：**核心起不来的时候最需要日志**，那时 `/logs` 是死的。日志文件不是核心的业务状态，
而是两个进程共享目录里的诊断产物；Agent 本来就在写 `agent.log`，读同一目录不违反 CAW
（不新增 IPC、不碰 `control.json` / `credentials.dat`）。

**文件与读取**

| 项 | 取值 |
|---|---|
| 目录 | `<data-dir>/logs`（与核心写入口径相同） |
| 核心 | `core-YYYY-MM-DD.log`，日期降序；受核心 7 天保留约束 |
| 助手 | `agent.log`、`.1`、`.2`，新→旧 |
| 白名单 | 名字必须是单纯名称（无 `/`、`\`、`:`、通配符），且形状必须是上面两类；只在 logs 目录下拼路径 |
| 文件类型 | 只认普通文件（`symlink_metadata`）：`%PUBLIC%` 同机可写，不能跟随符号链接/目录联接读别处 |
| 读取量 | 每次只读**文件尾部 256 KB** 再取最后 N 行；不整读（日志无体积上限，3 秒轮询不能是 O(文件大小)） |
| 单次行数 | 默认 200，上限 2000（与核心 `/logs` 的 `MAX_TAIL` 同口径） |
| 刷新 | 内容 3 秒（in-flight 去重）、文件清单 15 秒；`document.hidden` 时不读 |

**导出**

- 范围：logs 目录里**全部保留日志**（核心 7 天 + 助手 3 份），合并成一个 `.txt`；
- 顺序：**先核心（日期升序），再助手（`.2 → .1 → agent.log`）**，两组各自旧→新；
  不排全局时序——核心按天、助手按大小轮转，时间轴本来就对不齐，强行交错反而难读；
- 单文件超过 **4 MB** 截断并写一行标记；读失败的文件写「（读取失败，已跳过）」，不静默消失；
- 每段前一行 `===== <文件名> =====`；读取与合并都在 `spawn_blocking` 里；
- 落点：系统保存对话框（`rfd`），默认名 `threadline-logs-<YYYYMMDD-HHMMSS>.txt`；取消返回 `null`；
- 目录为空 → 报「没有可导出的日志」，不产生空文件。

**界面**

- 标题行：来源切换（核心 / 助手）、文件下拉、行数下拉、刷新、导出日志；
- 文件标签由 `src/models/logs.ts` 统一翻译：核心显示日期（今天单独标注），助手显示「当前 / 上一份 / 上上份」；
- 底部一行写明当前文件、是否截断、刷新频率、保留规则；
- 浏览器调试（无 Tauri）退回旧行为：只能看核心最新一份、无导出，并明确提示。

**关联修正**：核心 `GET /logs` 只认定宽的 `core-*.log`（`foundation::logging::is_core_log`），
挑最新按**文件名里的日期**而不是 mtime（与助手同一口径），不再把更新的 `agent.log` 当成核心日志返回。
冒烟加一条断言锁住。

**审查补正（同日）**：独立审查提的两条重要项已并入本文——整读大文件改为尾部 256 KB、
导出加 4 MB 单文件上限与失败标注；另修：symlink 跳过、轮转错误提示与清单重取、清单/内容错误分离、
3 秒轮询 in-flight 去重、删掉未使用的 `LogTail.name` 与重复的 `LogFiles` 类型定义。

**非目标**：日志级别热切换、按关键字过滤、把历史文件打个 zip（txt 足够发微信/邮件）。

## 11. 第 5 项：安卓日志落文件与导出（2026-11-24 追加）

**现状**：安卓端 Rust 核心**没有装任何 tracing subscriber**——`tracing_subscriber::fmt().init()` 只在
`tl-core/src/main.rs` 里，手机不跑这个二进制，于是核心全部打点被丢弃；Kotlin 侧只有 `android.util.Log`，
日志只到 logcat，用户拿到手机后无法自己取证，也无法把日志发给别人。

**目标**：手机上一个日志文件目录 + 设置页可查看、可导出一份 txt。

### 文件与目录

| 项 | 取值 |
|---|---|
| 目录 | `<data-dir>/logs`（`data-dir = filesDir/core`，即 `filesDir/core/logs`） |
| 核心 | `core-YYYY-MM-DD.log`（沿用 `foundation::logging`，本地日期、保留 7 天） |
| App | `mobile-YYYY-MM-DD.log`（Kotlin 写，本地日期、保留 7 天） |
| 行首 | `YYYY-MM-DD HH:MM:SS`（本地），与桌面同一口径 |

**与原 A4.3 的偏差**：计划里写的是 `filesDir/logs/mobile-YYYYMMDD.log`；改为与核心日志**同目录**。
理由：导出要把两边合成一份，同目录只需扫一个地方，也避免「核心日志在 `core/` 下、App 日志在上一层」
这种半年后没人记得的分叉。`filesDir/core` 本来就是 App 私有目录，边界没有变化。

### 核心侧装配

- 新增 `foundation::logging::init_file(log_dir)`：**只装文件层**（不装 stdout 层）。
  安卓的 stdout 不接 logcat，双写没有收益；`try_init` 失败（已装过）静默返回，不 panic。
- `tl-mobile::init` 在装配 `Services` 前调用它，并打一行 `核心已启动（安卓）`（与桌面同词）。
  门面仍只做装配，不含任何判定规则。

### 本地时间

`clock::now_local()` 补 **Android 分支**：走 `libc::localtime_r`，由系统算好时区与夏令时
（与 Windows 的 `GetLocalTime` 同一语义）。其它非 Windows 平台继续退回 UTC。
不采用「Kotlin 把时区偏移传给 Rust」：多一个跨语言参数就多一处会漂移的口径，而 `localtime_r`
正是系统给的标准答案。`libc` 只在 `cfg(target_os = "android")` 下引入（已在依赖树里）。

### App 侧（Kotlin）

- `log/LogFiles.kt`：**纯件**（不 import 任何 Android 类，可跑 JVM 单测）——
  文件名、7 天清理、追加写、尾部读取、合并导出（顺序 / 分段 / 4 MB 截断标注）、文件名形状白名单。
- `log/TlLog.kt`：Android 面门面（`i` / `w` / `e`），一行同时写 `mobile-*.log` 与 `android.util.Log`；
  任何 IO 失败静默吞掉（日志坏不能反过来坏 App）。
- 接线点（只记状态与结果，**不记口令、凭据明文、分享 token**）：
  `TlApp` Keystore 桥安装失败；`CoreService` 启动 / 销毁；`CoreRepository` 核心就绪与失败、
  切位置结果、单条服务启停失败、配置包预览 / 落盘失败、取包失败。

### 查看与导出

- 设置页新增「日志」→ 独立日志页：来源切换（核心 / App）、文件选择（日期降序，今天标「今天」）、
  行数（200 / 1000 / 2000）、刷新、导出。
- 读取只认形状白名单（`core-YYYY-MM-DD.log` / `mobile-YYYY-MM-DD.log`，纯文件名），
  只读**尾部 256 KB** 再取最后 N 行（与桌面同口径）；页面可见时 3 秒刷新一次。
- 导出 = 全部保留日志合并成一个 txt：**先核心（日期升序）再 App（日期升序）**，
  每段前 `===== 文件名 =====`，单文件超 **4 MB** 截断并标注；产物落 `cacheDir/log-export/`，
  经 `FileProvider` 走系统分享（微信 / 邮件 / 文件），**不发网络**；
  文件名 `threadline-logs-<YYYYMMDD-HHMMSS>.txt`，目录为空时报「没有可导出的日志」。

**非目标**：`android_logger` 桥（Rust → logcat）、日志级别热切换、上传、zip、按关键字过滤。
