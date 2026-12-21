# 手机端添加应用转发（A2.1）设计

- 日期：2026-12-21
- 状态：**已落地（2026-12-21）**——按 §5 推荐方案实施：https 缺域名由界面必填（核心不加通用校验）、新增/编辑/删除一次做全、表单用 §2 精简字段集；真机 A-51 点检通过（期间修「编辑运行中转发未停 runner 导致点磁贴无法重启」并补核心回归测试，见 §7）
- 关联：`docs/TODO.md` A2.1；修订 `docs/plans/2026-11-19-android-client-design.md` 的 B 档边界与 `docs/TESTPLAN.md` M-06

## 1. 需求与边界

**要做的**：在手机上给**已经导入的服务器**新增 / 编辑 / 删除「应用转发」（端口转发），新建后立即可用、重启后保留、可随桌面端配置包重新导入。

**明确不做**：

- 不新增 / 编辑服务器（地址、入口端点、用户名、凭据、主机密钥指纹、keepalive 都不暴露写接口）；
- 不添加 SSH 隧道、不做主机密钥 TOFU 确认（沿用 2026-11-23 设计修订：包内指纹就是信任锚）；
- 不改桌面端控制面 / `tl-protocol` 契约，不改导入包格式；
- 不改变手机端「只连已有服务器」的会话模型，不做域名访问（C 档另立）。

**边界修订**：B 档「手机只消费，不配置」改为「**服务器与凭据只消费；应用转发可增删改**」。导入 / 扫码 / 导出链路原样保留，是批量配置的主通道。

## 2. 分层设计（规则留在模型，门面零规则）

| 层 | 改动 | 说明 |
|---|---|---|
| `models/tunnel` | `create_mobile`（已有，2026-12-21）+ 新 `patch_mobile` | 与桌面 `create` / `patch` 的差异只在**不分配 `domain_host`**（手机没有 hosts；域名仅作 TLS 证书 SAN），回环别名入口规则保持一致；新建时 `in_app` 固定开启，本地地址由核心从回环池分配（`allocate_loopback_host`） |
| `business/mobile_forward.rs`（新） | `create` / `update` / `remove` 用例编排 | 复用 `mobile_import` 的回环别名分配与端口冲突规则（把 `create_forward` 里的 host 选择抽成共用函数）；删除复用现有 `Services::remove_tunnel`（先停监听再删配置）；全程不触碰服务器 / 凭据写接口 |
| `crates/tl-mobile` | 新 UniFFI 导出：`create_forward(draft)` / `update_forward(id, draft)` / `remove_forward(id)` + `ForwardDraft` Record | 只做值类型 ↔ 核心请求映射；msocheck R7 禁止在这里写判定、`bail!`、直翻内部字段 |
| `android/` | 新增入口与表单（见 §3） | 仅调门面新接口；状态仍以核心 `listTunnels` 广播为准 |

### ForwardDraft（可编辑字段）

- `server_id`（新增时选择；编辑时**不可改**，避免跨服务器搬家）
- `name`（必填、唯一）
- `scheme`：`http` / `https` / `tcp` / `rdp` / `ssh`（核心模型已全支持，表单直接开放；校验沿用核心）
- `local_port`（1–65535；冲突由核心拦，界面显示原因）
- `remote_host`、`remote_port`
- `remote_scheme`：`scheme=https` 时默认 `http`（本地 TLS 终止 ②）；可切 `https`（透传 ③，界面标注手机端会因证书 SAN 不含回环地址而打不开）
- `domain`：可留空；`scheme=https` 时**界面标为必填并说明用途**（写入本地叶子 SAN，不需要能解析；见 §5 待拍板项 1）
- `open_path`、`note`
- 固定项（表单不暴露）：`in_app=true`、`auto_start=false`（点磁贴时按需拉起）、`local_host` 由核心分配、`rewrite_http_headers=false`、`icon/group` 沿用空值（桌面导入时已带的值在编辑时保留）

## 3. 手机端界面

- **入口**：
  - 应用页：顶部「+」，打开表单时选服务器；
  - 隧道页：每张服务器卡头「⋯」菜单加「添加应用转发」（预选该服务器）；每条服务行加编辑入口（如行尾「⋯ → 编辑 / 删除」）。
- **表单**：单页纵向字段（名称、所属服务器、协议、本地端口、远端地址、远端端口、协议为 https 时显示远程协议与域名、打开路径、备注），保存按钮走核心校验；失败把核心原文展示在表单下方，不关闭表单。
- **删除**：二次确认（文案说明只删这一条转发，不动服务器与其它服务），确认后停掉并移除；若在跑先停。
- **空状态**：没有导入服务器时不显示「+」（提示先导入配置包）。

## 4. 校验、冲突与交互规则

- 服务器不存在 / 不是 SSH 服务器：核心拒绝，界面按原文提示；
- 名称重复：沿用 `available_forward_name` 吗？**新建走表单**时直接报「名称已存在」让用户改，不静默加后缀（自动改名只留给导入）；
- 端口冲突：核心 `config_conflict` / `ensure_unique_in` 拒绝，原因里带冲突对象；应用转发使用独立回环别名，不同 `127.0.0.x` 上同端口互不冲突；
- 编辑在跑的服务：核心 `patch_mobile` 按现有 `patch` 语义停掉监听并回到 `stopped`，界面提示「已保存，点磁贴重新连接」；
- 重新导入同一服务器：沿用「按 `server_id` 作用域整体替换」——手机上手工加的服务会被包内列表替换；导入确认页文案补充这一提示；
- 进程重启后保留：落在 `tunnels.json`，`startup_restore` 已覆盖（`auto_start=false` 时不自动拨号，点磁贴/开关才起）；
- 既有「只读」测试 `M-06` 改为「门面不含服务器 / 凭据写接口，仅允许应用转发增删改」并加 grep 断言。

## 5. 拍板项（按推荐方案实施）

1. **`scheme=https` 缺域名时怎么办？** → 方案 A：界面要求填域名（仅作本地证书 SAN，不需要可解析），核心不新增通用校验；桌面导入的存量无域名 https 仍按原 `Plain` 语义兼容。
2. **首发是否包含「编辑 + 删除」？** → 方案 A：新增 / 编辑 / 删除一次做全；删除复用 `remove_tunnel`。
3. **表单字段范围** → 按 §2 的精简集合（不做图标、分组、HTTP 头改写、`in_app` 开关）。

## 6. 验收

- 单测：核心（`create_mobile` / `patch_mobile` 不分配 `domain_host`、回环别名分配与端口冲突、`mobile_forward` 增改删与导入覆盖语义）、门面映射（R7 通过）、`M-06` 门面导出清单校验；
- Kotlin JVM 单测：表单草稿 → `ForwardDraft` 映射与纯校验（若放在纯件）；
- 真机项（写入 `docs/TESTPLAN.md`）：新建 http 应用转发后磁贴立即可达、重启保留；新建 https 本地 TLS 终止应用转发可打开；名称重复 / 端口冲突给出核心原文；编辑端口后需重新点开；删除只影响该条；重新导入覆盖手工条目并如常提示。

## 7. 实施记录（2026-12-21，代码侧完成）

| 层 | 文件 | 内容 |
|---|---|---|
| 模型 | `crates/tl-core/src/models/tunnel/mod.rs` | `create_mobile` / `patch_mobile`（不分配 `domain_host`）+ 2 项单测 |
| 业务 | `crates/tl-core/src/business/mobile_forward.rs`（新） | `ForwardDraft`、`create` / `update` / `remove`；`create` 用 `allocate_loopback_host()` + `create_mobile`，`update` 拒绝换服务器并走 `patch_mobile`，`remove` 复用 `remove_tunnel`；6 项单测 |
| 门面 | `crates/tl-mobile/src/core.rs`、`api.rs` | 导出 `create_forward` / `update_forward` / `remove_forward` + `ForwardDraft`；`TunnelInfo` 补 `domain` / `remote_scheme`；facade 测试覆盖增改删流程 |
| 绑定 | `android/app/src/main/java/uniffi/tl_mobile/tl_mobile.kt` | 重新生成（含新导出） |
| UI | `ui/forward/ForwardRules.kt`（新）+ `ForwardRulesTest.kt`（5 项） | 表单纯规则：端口 1–65535、协议集合、https 必填域名与远端协议 |
| UI | `ui/forward/ForwardFormScreen.kt`（新） | 单页表单；编辑时服务器选择禁用；https 展开远端协议 + 域名；失败显示核心原文不关表单 |
| UI | `ui/apps/AppsScreen.kt`、`ui/tunnels/TunnelsScreen.kt`、`ui/AppScaffold.kt`、`MainActivity.kt`、`core/CoreRepository.kt` | 应用页「+」、隧道卡「添加应用转发」、服务行「编辑 / 删除」+ 删除确认；`createForward` / `updateForward` / `removeForward` suspend 包装；编辑保存后 toast「已保存，点磁贴重新连接」 |
| 门禁 | `scripts/verify.ps1` | 新增 `facade export surface (M-06)`：精确断言绑定里的顶层 `fn_func_*` 集合 |
| 测试 | `docs/TESTPLAN.md` | M-06 改写；新增 A-51（真机 + 单测） |

验证：`cargo fmt --check`、`cargo clippy --workspace --all-targets -- -D warnings`、`cargo test --workspace` 全绿（core **356**、main 11、mobile 4、protocol 26、wake 18）；`msocheck --selftest` 51 项与架构检查通过；`gradlew :app:testDebugUnitTest` 38 项（LogFiles 12 + BrowserUrl 3 + LocalTlsTrust 6 + ForwardRules 5 + RootCaRules 6 + KeepAlive 6）；`assembleDebug` 通过。
注：设计原写「导入确认页文案补充手工条目会被覆盖的提示」——本轮未改导入确认页文案，A-51 仍按核心替换语义验收；若需文案提示另开小项。

### 7.1 真机 A-51 点检与修复（2026-12-21）

- **修复（真机揪出）**：编辑一条正在运行的应用转发后，点磁贴无法打开、数秒后弹旧错误「无法连接…Connection reset by peer」。
  根因：`mobile_forward::update` 直接调模型 `tunnels.patch_mobile`，绕过了 `TunnelRunner`——模型把状态置回 `stopped`，
  但 runner 的 `tasks` 仍残留旧监听任务；之后点磁贴 `start_tunnel` 在 `TunnelRunner::start()` 开头命中
  「tasks 已含该 id」幂等短路直接返回 `Ok(())`，新端口永不绑定。修复：`mobile_forward::update` 改为 async，
  编辑前若 `runner.is_running(id)` 先 `runner.stop(id).await`，改失败按旧配置 `runner.start(id).await` 恢复，
  成功后调 `sync_hosts_quietly`；`tl-mobile::update_forward` 用 `runtime.block_on` 包装。新增核心单测
  `update_while_running_stops_old_listener_and_can_restart_on_new_port`（本机转发起监听 → update 改端口 →
  断言 runner 已摘任务且状态 `stopped` → 再 `start_tunnel` 按新端口起来并真实可连）。
- **真机结果（Redmi K80 Ultra / Android 17）**：新建 http/https 转发落盘（`in_app`、回环别名、`domain` 小写、
  `domain_host` 为空）、磁贴可开且 WebSocket 正常；空名称 / https 缺域名被界面拦；重名显示核心原文不关表单；
  编辑改名称/端口/域名保存 → `stopped` + toast「已保存，点磁贴重新连接」→ 点磁贴打开新地址正常；
  隧道页逐行菜单删除经二次确认只删该条（服务器与其它服务仍在）。
- ⑥ 重新导入覆盖手工条目由核心 `mobile_import` 单测覆盖（`reimport_replaces_the_scope_and_keeps_the_old_credential`）。
