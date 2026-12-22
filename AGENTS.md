# Threadline（引线）· 项目 AI 入口

> 会话开始先读本文件；进度与待办见 `docs/TODO.md`。

```
架构：模型自组织架构（MSO）
本地副本：docs/mso/AGENTS.md —— 任何涉及架构的设计、写码、评审前先读它；不要重新联网下载
来源：https://github.com/zly-app/mso-arch（规则版本：5c432f9，2026-10-19）
方法论只读引用（升级 = 在下述路径 git pull 后比对版本戳）：
  C:\my\methodology\mso-arch\                     5c432f9
  C:\my\methodology\core-agent-wake\              9dcdcec
  C:\my\methodology\multi-project-workspace\docs\ f78fd6e
```

```
服务形态：Core–Agent–Wake 三进程模式（CAW）
落地方案：tl-core 常驻持有业务状态，tl-agent 只做外壳，tl-wake 是编进 Agent 的编排库
（README 的「架构」一节有完整说明）
```

## 项目是什么

Windows 桌面 SSH **本地端口转发**工具：把远端服务器的端口映射到本机端口（`-L`），支持多条隧道并行、开机自启、快捷唤起。产品名 Threadline / 引线。

## 两进程与产物

| 进程 | 产物 | 身份 | 职责 | 硬约束 |
|---|---|---|---|---|
| Core | `tl-core.exe` | SYSTEM（boot 档）/ 用户（manual、顶班、回退） | SSH 连接与转发数据面 + 回环控制 API | 零 GUI 依赖；登录前可服务；单实例互斥 |
| Agent | `tl-agent.exe` | 登录用户 | 托盘 + 控制面板（Tauri 2 + Vue 3）+ **启动编排**（确保核心在跑） | 不持锁、不占端口、不持久化服务状态；一切动作走 HTTP API |

原先的 `tl.exe`（Wake）已并入 Agent：`tl_wake::ensure_core()` 仍是一个独立库，
由助手在启动时和「启动服务」按钮里直接调用——用户双击的本来就是助手，
没必要再经一个只活几百毫秒的中转进程。开机自启路径不变（任务计划直接拉起核心）。

Agent **只**通过 `tl-protocol` 描述的 `/api/v1` 回环 HTTP 与 Core 交互（CAW C1），不新增任何 IPC。

## 目录与层

```
crates/tl-protocol/   控制 API 与磁盘契约（DTO，两侧共用；无业务规则）
crates/tl-core/       核心
  src/main.rs         应用壳（唯一壳文件）：命令行、tracing、组合根装配
  src/interface/      ① 接口层：HTTP 适配、鉴权、参数校验（零业务规则）
  src/business/       ② 业务层：用例编排（不藏判定规则）
  src/models/         ③ 模型层：credential / server / tunnel / runtime（数据与规则所有者）
  src/foundation/     底座：原子存储、DPAPI、日志、token、退避/超时/并发预算、注册层 Win32 封装
crates/tl-wake/       启动编排（库，无独立二进制）
crates/tl-mobile/     安卓端门面（UniFFI 导出，**零业务规则**；只做类型映射与运行时持有）
src-tauri/            Agent（B4 落地）
src/                  Vue 3 前端（views / api / models 三层）
android/              安卓 App（Gradle 工程：Kotlin + Activity/Compose；首发 spike 为 `SpikeActivity`）
tools/msocheck/       架构机检 R1-R6（分层与依赖方向 / 数据独占 / 前端收口 / 核心无头 / 壳不施放 / 环与终止保障）
docs/mso/             MSO 规则本地副本（只读基准）
docs/plans/           设计文档与实施计划
```

**安卓端对 CAW 的偏离**：手机不跑 HTTP 控制面（无 axum / 无 token / 无 `control.json`），
核心以**库**的形式编进 App，`tl-mobile` 经 UniFFI 直接调 Rust；状态仍由核心独占，UI 只是投影。
设计见 `docs/plans/2026-11-19-android-client-design.md`。

依赖方向恒为：壳 → 接口 → 业务 → 模型 → 底座。反向 import 由 `tools/msocheck` 在门禁里拦截。

## 铁律

1. **模型归属先行**：新增逻辑先回答「属于哪个模型」，一句话判据（拥有什么数据、提供什么操作）说不清就停下重新设计。
2. **数据独占**：模型只读写自己的状态；跨模型调用只走对方 port，禁止直翻内部字段。
3. **业务层不藏规则**：「能不能启动这条隧道」「重连几次放弃」这类判定必须在模型里。
4. **终止保障用底座**：超时/退避预算/重入防护一律用 `foundation` 的组件，禁止模型自建私有重试轮子。
5. **CAW 不变量不可破**：核心零 UI、助手无状态、唤醒必退、注册⊥运行、降级必标记。
6. **凭据只在 Core 内解密**：Agent/Wake 不读 `credentials.dat`，也不接收明文凭据回显。
7. **门禁一条命令**：`bash scripts/verify.sh`（构建 + 测试 + 格式 + lint + 机检）全绿才提交。
   **不要手动挑步骤跑**：`src-tauri` 是独立 workspace，根目录的 `cargo fmt --all` /
   `--workspace` 完全看不到它，两套 workspace 必须各跑一遍；`verify.ps1` 已经覆盖
   两套的 fmt/clippy/test 加上前端与 msocheck。v0.2.1 首次发版就栽在这上面——本地只跑了
   根 workspace 的 fmt，CI 的「格式检查（Agent）」直接红，Release 没出包。
8. **不发散**：v1 只做 `-L` 本地转发；`-R`/`-D`/多用户不做。跨平台只开安卓一扇门（2026-11-19 立项，同仓 `android/` + `crates/tl-mobile`），且同样只做 `-L`。

## 当前状态

B0–B6 已完成并可运行：

- `tl-core`：底座（原子存储 / DPAPI / 退避 / 并发预算 / 文件锁 / 任务计划）+ 四个模型（credential / server / tunnel / runtime）+ SSH 引擎（russh，`-L` 转发）+ 19 个控制端点的 axum 服务 + 壳层 CLI 与退出码。
- `tl-agent`：Tauri 2 + Vue 3 面板（隧道 / 服务器与凭据 / 日志 / 设置）+ 托盘 + 单实例 + 发现契约注入。
- 启动编排：`tl_wake::ensure_core()`（探测 → 按注册层分流拉起 → 等就绪），由助手调用。
- 本机门禁全绿（core 333 + main 11 + wake 18 + protocol 26 + mobile 3 + agent 20、前端 22 文件 / 185 项、
  msocheck 44、clippy + fmt + 前端构建）；四条冒烟脚本全绿；NSIS 安装包已产出。
  安卓侧手动验（未进门禁）：Kotlin JVM 12 项（日志纯件）、`assembleDebug` / `assembleRelease` 通过。

剩余 B7 全部是真机验证（真实 SSH 服务器转发、UAC 自启、零登录会话、安装器实装）。

安卓端 **A0（去风险 spike）2026-11-21 真机通过**：`ring` 可交叉编译、UniFFI+JNA 在真机可用、
`-L` 转发真拿到页面、`127.0.0.x` 回环别名可绑且 WebView cookie 按 host 隔离。
技术路线成立，**不退 `aws-lc-rs`、不翻案 sshj**。设计文档已于 2026-11-23 修订（术语「服务器/隧道/应用」三层、
首屏=应用磁贴、首次接入=二维码带凭据、网络位置二态、配置迁移 4 个动作）；**A0–A5 代码侧已于 2026-12-18 全部落地**
（A1.0–A1.6、A2 解除导入与重启恢复、A3 内置浏览器 + 回环别名 + 明文白名单、A4 通知/保活/失败提示、A5 门禁收口），
其中文件导入、日志、界面骨架与扫码通道已真机通过。**A-05 / A-10 / A-13 / A-14 / A-15 / A-16 / A-17 /
A-32…A-39 与 A0 飞行模式恢复已于 2026-12-18 真机通过**（可达 SSH 会话总开关、核心失败原文可见、解除导入、
进程重启恢复、内置浏览器、回环别名与 cookie 隔离、非 `in_app` 固定 `.1` 且丢弃域名、飞行模式 30s 后按掉线前
名单恢复、通知摘要 / 电池优化引导 / ≥3 条失败提示、扫码取包 / 一次性地址 / 自动解密 / 错口令 / 扫错码 /
非私网地址 / 相机权限与释放 / 断网超时；通知动作「停止全部」按钮点击用户明确不再验证）。2026-12-18 另补
**后台保活引导**（A-48：设置页分步清单 + 应用/隧道页提醒横幅，电池优化自动检测、小米系省电策略/自启动/最近任务上锁
手动勾选）。**下一步只剩桌面界面点检**，进度见 `docs/TODO.md`「待办 → 安卓端」。**Android 自 v0.6.0 起随桌面 Release 同 tag 发布**
（`Threadline_<版本>_arm64.apk`，版本号与桌面一致；用仓库内公开密钥签名、仅保证可覆盖升级，见
`docs/decisions/0007-android-public-signing-key.md`）。无障碍不可用时的自动验证入口为
debug-only 广播 `DebugAutomationReceiver` + `tl_tab` extra（见 `docs/DONE.md` 2026-12-18 补测）。

注意：`android/` 里的 `SpikeActivity` / `WebSpikeActivity` 是**验证工具，不是产品界面**，
裸表单刻意暴露实现细节（监听地址、远端目标、指纹框），不得作为 UI 依据。
