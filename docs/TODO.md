# TODO（进行中 / 待办）

> 本文件只放**未完成**的工作。收口时整条搬入 `DONE.md`。
> 完成清单：`docs/DONE.md`；决策记录：`docs/decisions/`；回归战报：`docs/archive/`。

## 路线图

| 批次 | 状态 | 详情 |
|---|---|---|
| B7 收口（环境验证 + 安装实装） | 🚧 进行中 | `docs/TESTPLAN.md` |
| 安卓端 A0–A5（`-L` + 内置浏览器） | 🚧 A0 已完成（2026-11-21 真机通过）；**A1 文件导入 / 日志 / 界面骨架真机通过（2026-12-18）；A2 / A3 / A4 / A5 代码侧同日全部落地（解除导入、重启恢复、内置浏览器 + 回环别名 + 明文白名单、通知摘要 / 停止全部 / 电池优化引导、R7 机检 / verify 增 NDK+Gradle / debug 文件挪出 release）；A-05 / A-10 / A-13 / A-14 / A-15 / A-16 / A-17 / A-32…A-39 与 A0 飞行模式恢复真机同日通过；2026-12-21 代码侧再落两项：HTTPS 本地 TLS 终止 + 设置页安装根证书引导、A2.1 手机端添加应用转发（增删改）；同日真机点检 A-49 / A-50 / A-51 通过（A-51 揪出并修复「编辑运行中转发后点磁贴无法重连」）；A-52 发现 Android 11+ 禁止应用调起 CA 安装，已改为导出根到「下载」+ 设置手动安装引导并真机复验通过（Chrome 装根后正常加载、受信任凭据出现 `Threadline Local Gateway Root`、重复点击只保留一份文件）；手机端域名访问（C 档 DNS）同日拍板放弃（决策 0006）；通知「停止全部」改为标准 MediaStyle 紧凑按钮已真机通过（折叠态直接显示电源按钮，用户点击实测停会话、摘要变 0 / 31；HyperOS 会统一着色，红色不可指定）；剩 Android 发版** | `docs/plans/2026-11-19-android-client-design.md`、`docs/plans/2026-11-19-android-client-plan.md` |
| 服务器管理 P2 · 终端 | 🚧 代码侧完成（2026-11-19），真机待验 | `docs/plans/2026-11-19-server-terminal-design.md`、`docs/plans/2026-11-19-server-terminal-plan.md` |

代码侧 B0–B6 已全部完成（见 `DONE.md`）。剩下的都是**只能在真机上做**的验证。

## 待办

### 下一项功能（2026-12-18 拍板）：安卓端 HTTPS 本地 TLS 终止

> 用户明确「下一次要做的功能就是这个」，排在发版与其余事项之前，属 A3 内置浏览器补全。

- [x] **安卓端 HTTPS 本地 TLS 终止（2026-12-21 真机点检 A-49 / A-50 通过）**
  - **现状（已修）**：手机端导入改为保留 `domain`（作本地叶子证书 SAN）、不再分配 `domain_host`（`TunnelStore::create_mobile`，入口仍走 `local_host` 回环别名）；
    本地网关根是核心运行时生成（Keystore 封存），无法静态打包进 `network_security_config`，改为门面导出 `gatewayRootPem`，
    内置浏览器在 `onReceivedSslError` 用 `LocalTlsTrust` 验链与 SAN 后仅对「回环入口 + `SSL_UNTRUSTED` + 叶子由本机根签发」`proceed`；
    `BrowserUrl` 放行 `https://127.0.0.x:port`。入口模式判定沿用核心 `entry_mode`（`scheme=https` + `remote_scheme=http` + 域名 → `Terminate`），
    终止引擎复用 `build_entry_tls`；`tcp/rdp/ssh` 与 `http` 入口不变。
  - **仍未支持**：`③ https→https` 透传或任何非本机网关根签发的证书（含公网可信证书，SAN 不含 `127.0.0.x`）——WebView 会拒绝并显示可读原因（A-50）。
  - **验收**：单测已新增（核心 `mobile_import` 2 项 + 模型 1 项 + 运行器 1 项；Kotlin `BrowserUrlTest` 3 项、`LocalTlsTrustTest` 6 项）；
    真机项见 `docs/TESTPLAN.md` A-49 / A-50（2026-12-21 真机通过：`https终止` 的 `127.0.0.2:18091` 在 WebView 正常显示「服务A」+ WebSocket 收到 hello，无证书错；`https透传` 显示可读「HTTPS 证书校验失败：证书不受信任…」不白屏）。
  - **影响**：存量手机端已导入的服务 `domain` 为空，需重新导入配置包才会获得本地 TLS 终止能力。

### ~~排队待办：手机端域名访问（C 档 DNS，不 root）~~（2026-12-21 拍板放弃）

> 用户 2026-12-21 明确「还是放弃域名吧」。理由：Android 普通应用不能绑定 80/443，原方案「本地 443/80 终止 → 域名不带端口直达」不可行；
> 免端口需 VPN TUN 内自建用户态 TCP 转发，工作量与风险不成比例。记录见 `docs/decisions/0006-mobile-drop-domain-access.md`。
> 同次拍板**放宽「不做装根」边界**：允许在设置页引导用户主动安装本机网关根（系统界面确认、不静默安装），供 Chrome 等第三方 App 访问
> `https://127.0.0.x` 转发；已落地为设置页「HTTPS 转发证书（按需）→ 安装本地根证书」（`MainActivity`）。
> **2026-12-21 真机发现**：Android 11+（实测 Android 17）已禁止 `KeyChain.createInstallIntent()` 安装 CA，只弹无安装按钮的「必须在设置中安装」提示；
> 已改为导出根 PEM 到系统「下载/`threadline-root-ca.crt`」（重复点击清理旧导出只留一份）并弹系统设置步骤引导（Android 10 及以下保留系统确认弹窗），
> 验收 `TESTPLAN.md` A-52 **2026-12-21 真机通过**（用户在系统设置手动装根后「受信任的凭据 → 用户」出现 `Threadline Local Gateway Root`，
> Chrome 打开 `https://127.0.0.2:18091` 由装根前「您的连接不是私密连接」变为正常显示服务A + WebSocket）。
> 手机端入口仍只用 `127.0.0.x:port`；域名继续作为本地 TLS 叶子证书 SAN 保留。

### 安卓端（2026-11-19 立项；A0 构建侧已通，真机项待验证）

设计与计划：`docs/plans/2026-11-19-android-client-design.md`、`docs/plans/2026-11-19-android-client-plan.md`。
定位 **B 档**：App 内 `-L` 转发 + 内置 WebView，并让第三方 App 共用本地端口；不做 hosts / 域名 / 装根 / 自启 / 服务器管理；
C 档（DNS 劫持）留后续。技术栈：Kotlin + Compose + Rust 共享核心（UniFFI），**同仓** `android/` + `crates/tl-mobile`。

- [x] **E1 工具链（2026-11-19 完成）**：JDK 17（`D:\ruanjian\jdk17\jdk-17.0.21.1+2`，解压免安装）+ Android SDK
  （`%LOCALAPPDATA%\Android\Sdk`：platform-tools 37.0.1、platforms;android-35、build-tools 35.0.0、NDK 27.2.12479018）
  + Gradle 8.10.2（`D:\ruanjian\gradle`，工程内已生成 wrapper）。用户环境变量 `JAVA_HOME` / `ANDROID_HOME` / `ANDROID_SDK_ROOT` / `ANDROID_NDK_HOME` 已写。
- [x] **E2 交叉目标（2026-11-19 完成）**：`aarch64-linux-android` + `armv7-linux-androideabi`；`cargo-ndk 4.1.2`。
- [x] **A0.1 交叉编译（2026-11-19 完成）**：`russh 0.64 + ring + tokio-rustls` 经 `cargo ndk` 编出 `libtl_mobile.so`
  （release 6.33 MB，APK 7.43 MB）——`ring` 的 C 部分在 NDK 下无阻碍，**不需要退 `aws-lc-rs`，也不需要退 sshj**。
- [x] **A0.2 UniFFI 起一条 `-L`（2026-11-21 真机通过）**：`crates/tl-mobile` 门面（`start_forward` /
  `Forward.state|stop|traffic|lastError`）+ Kotlin 绑定（`android/app/src/main/java/uniffi/tl_mobile/tl_mobile.kt`，生成物入库）
  + spike APK。真机（Redmi K70E / Android 16 / arm64）实测：
  - `libtl_mobile.so` 经 JNA 加载成功，`build_info()` 返回 `tl-mobile 0.4.0 (aarch64)`；
  - 首次连接回显指纹 `SHA256:b7oYvUZXEnf15wAJxyTcbSofKEHMTDk5QrdcBwDHl90`，**与本机 `ssh` 握手抓到的一致**；
  - 信任后 `started 127.0.0.1:8123 state=running`，手机侧 `GET /` 经 SSH 拿到目标页 `HTTP/1.1 200` + 页面正文。
- [x] **A0.3 WebView 打回环别名（2026-11-21 真机通过）**：两条别名转发 `127.0.0.2:8124` / `127.0.0.5:8125`
  同时 `running`；两个 WebView 各自加载，WebView cookie 库里是**两条独立 host 记录**，cookie 按 host 隔离成立，
  不需要独立进程或独立数据目录。`127.0.0.2`–`127.0.0.5` 均可 `bind`。
- [x] **A0 遗留：断线恢复（2026-12-18 真机通过）**：飞行模式约 30s → 会话断开并暂停 4 条转发
  （`暂停这些转发，重连后按名单恢复 forwards=4 ids=[A,B,C,D]`，含 `auto_start=false` 的服务D）→
  重连失败按退避 `retry_in_secs=1/2/4/8/16/30`（上限 30s，期间隧道态为 `stopped` + 暂停说明、通知 `0 / 4`）→
  关飞行模式后 26s `SSH 会话已建立` → `会话已恢复` → `按掉线前的名单恢复转发 forwards=4` → 4 条全部 `running`，
  通知 `4 / 4`，`nc 127.0.0.2:18081` / `127.0.0.3:18082` 均 `HTTP/1.1 200 OK`。明细见 `DONE.md` 2026-12-18 补测。
- [x] **A0 结论：技术路线成立**——`ring` 可交叉编译、UniFFI+JNA 在真机可用、`-L` 数据面可跑、回环别名+WebView 可用。
  **不需要退 `aws-lc-rs`，也不需要翻案退 sshj。**
- [x] **设计文档修订（2026-11-23 完成，commit `697232a`）**：术语统一为「服务器 / 隧道 / 应用（磁贴）」三层、
  首屏=应用磁贴、首次接入=桌面二维码扫码带凭据；同批定下网络位置二态开关（去掉 Auto）、配置迁移 4 个平铺动作、
  两条导入通道与 32 字符口令。产物：设计文档 §产品形态与术语 / §桌面端配套：配置迁移。
- [x] **A1.0 协议双入口（2026-11-23 完成）**：`EndpointKind` / `ServerEndpoint` 进 `tl-protocol`；
  `ServerDto` / `CreateServerRequest` / `PatchServerRequest` / `ProfileServer` / `ProfileImportServer` 全部带
  `endpoints`（`serde(default)` + 空不落盘）。核心：创建/导入时规范化去重、`Some(vec![])` 清空、
  `endpoint_for()` 按网络位置选路、缺入口报「这台服务器没有『外网』入口，请在桌面端补一条」（不静默回退）、
  当前位置是**内存态**（`set_endpoint_mode`，不落盘）。单测：协议 1 项、核心 6 项、前端 1 项。
- [x] **A1.0 桌面侧（2026-11-23 完成）**：核心新增 `PUT /endpoint-mode`（`SetEndpointModeRequest` →
  `EndpointModeResult`），切位置时只重建**正在连着**的会话（`runner.switch_endpoint`：先暂停在跑的转发 →
  换会话 → 连上按原清单恢复、连不上留给守护重试并写明原因）；前端侧栏加「内网 ⇄ 外网」二态开关（整行可点、
  外网紫、比会话开关小一号），位置存 `localStorage`（默认内网），启动 / 核心重启 / 切换时推给核心，
  侧栏地址跟着当前位置显示；服务器表单加「内网入口」「外网入口」（两条都空＝用主机端口）。
  单测：core 286（+1 接口）、前端 192（+5 入口折叠）。真机项见 `docs/TESTPLAN.md` E-01…E-07。
- [ ] **A1.0 真机点检**：按 `docs/TESTPLAN.md` 的 E-01…E-07 跑一遍，重点看「切换时在跑的转发全部恢复」
  与「只填一条入口时另一边报错不回退」。
- [x] **A1.2 门面（2026-11-23 完成）**：`crates/tl-mobile/src/core.rs` 持 `Services` + tokio 运行时 + 数据目录
  （`init` 幂等），导出 `data_dir` / `list_servers` / `list_tunnels` / `start_tunnel` / `stop_tunnel` /
  `set_endpoint_mode` / `subscribe(CoreListener)`；`ServerInfo` / `TunnelInfo` / `EndpointSwitch` 三个 Record 在
  `api.rs`，映射只在门面（`TunnelState` 词与桌面同一份）。**不导出任何 `create_*` / `patch_*`**（手机只消费）。
  同批把 `tl-core` 的 `interface` 从安卓构建里摘掉（`#[cfg(not(target_os = "android"))]`，设计「对 CAW 的偏离」）。
  Kotlin 绑定已按 NDK 产物重新生成（`uniffi-bindgen --library … .so`），`gradlew :app:assembleDebug` 通过
  （debug APK 15.47 MB，arm64 `.so` 8.01 MB）。单测：`facade_reads_the_data_dir_and_maps_records`（1 项）。
  尚未接线到界面：`init` 的调用方是 A1.4 的 `CoreService`。
- [x] **A1.3 Keystore（2026-11-23 完成）**：`secret.rs` 加平台无关的 `KeystoreBridge` 契约（`seal`/`open`），
  安卓分支只经桥转发、**没有桥就报错**（不落明文）；`install_keystore()` + `keystore_installed()`。
  门面侧：`KeystoreCipher` 回调接口（`#[uniffi::export(callback_interface)]`）+ `CipherBridge` 适配器 +
  `installKeystore(cipher)`（重复安装报错——换主密钥等于旧密文全废）；`init` 在安卓上先检查桥是否装好，
  没装直接报「先调 installKeystore 再 init」。Kotlin：`android/…/KeystoreCipherImpl.kt`（Keystore 持
  AES-256-GCM 主密钥、别名 `threadline.credentials`、密文布局 `nonce(12) || 密文+tag`、密钥被系统作废时抛
  `MobileException.Failed` 让核心标「凭据不可读」）。`atomic.rs` 的 unix `rename` 分支此前已在。
  单测：`cipher_bridge_forwards_and_keeps_the_reason`（转发 + 错误原文）；真机项 `TESTPLAN` M-07。
- [x] **A1.4 真机点检（2026-12-18 通过）**：按 `docs/TESTPLAN.md` 第九节，真机已通过 A-01 / A-02 / A-03 / A-04 / A-05（可达 SSH 上会话总开关：关停全部并断会话、开建会话且组内全部 running）/ A-06 / A-08 / A-09 / A-10（构造 `files` 不可写 + 无 `core` 目录 → 设置页顶部显示核心错误原文，不白屏不静默）。明细见 `DONE.md` 2026-12-18。
- [x] **A1.5 文件通道（2026-11-23 完成）**：选 `.tlmobile` → 输 32 位口令 → 核心解密算差异 →
  「新增 / 覆盖 / 保留 / 将被断开重连」确认 → 按 `server_id` 作用域替换落盘。包格式 `TLMB + salt + nonce +
  AES-256-GCM`（Argon2id m=64MiB/t=3），解密与合并落在 `tl-core`（`foundation/bundle.rs` +
  `business/mobile_import.rs`），门面只映射；`ServerStore::upsert_imported` 按包内 id 落地。
  计划的三处修正（合并位置、`AuthFailed` 合并、首版不带图标）记在 `DONE.md`。
  单测：协议 26 / 核心 299 / 门面 3。
- [x] **A1.5 真机点检（2026-12-18 通过）**：按 `docs/TESTPLAN.md` 第十节，真机已通过
  A-20 / A-21 / A-22 / A-23 / A-25 / A-26 / A-29 / A-30 / A-31（文件通道）与
  A-32 / A-33 / A-34 / A-35 / A-36 / A-37 / A-38 / A-39（相机扫码与权限路径）；A-24 / A-40 为代码单测项。
  明细见 `DONE.md` 2026-12-18 扫码通道节。
- [x] **A1.6 桌面端「配置迁移」（2026-11-23 完成）**：设置页新增「配置迁移」面板，四个平铺动作
  两进两出（从文件导入 / 从局域网地址导入 / 导出到文件 / 分享到局域网）。
  核心新增六条端点：`/mobile/export`、`/mobile/fetch`、`/mobile/preview`、`/mobile/apply`、
  `GET|POST|DELETE /mobile/share`；出包与解密复用 A1.5 的 `foundation/bundle.rs` +
  `business/mobile_import.rs`（`mobile_import::open` 解密后预览/落盘各解一次，不缓存明文）。
  口令由核心生成（`bundle::generate_passphrase`：20 字节随机 → 32 位 base32，160 bit）。
  分享服务落 `business/share_lan.rs`：**只绑私网地址**（`foundation/net_local` UDP 选路探测）+ 随机端口，
  16 字节 hex 一次性 token；地址态不吐口令、被取走一次即 404 并切口令态；「重新生成」换 token + 新口令，
  旧会话代数 +1 立刻失效；关窗 `DELETE` 即停并释放端口。取包由核心代取（WebView 直连会被 CORS 拦）：
  私网校验 / 5 秒超时 / 4 MB 上限 / 只收 `application/octet-stream` / 校验 `TLMB` 魔数
  （`foundation/http_get.rs` 手写最小 GET，不引 reqwest）。
  前端：`api/mobile.ts`、`models/migration.ts`（口令分组与归一化，口径同核心）、`models/qr.ts` +
  `components/QrCode.vue`（vendored `qrcode-generator` 1.4.4，M 级；地址 v5 33×33、口令 v3）、
  `MigrationPanel` + `ExportMobileDialog`（保存成功后才给「显示口令」，未看口令就关窗会拦一次）+
  `ImportMobileDialog` + `ImportPreviewDialog` + `ShareLanDialog`（1 秒轮询相位、5 分钟无操作自动关）。
  Tauri `save_profile_package` / `open_profile_package` 增可选 `extension`（`.threadline` / `.tlmobile`）。
  单测：核心 318（+19：口令格式 / 出包闭环 / 取包校验 / 一次性地址 / 重新生成 / 端口释放）、前端 206（+14：口令与二维码）。
  两处计划外决定记在 `DONE.md`（取包放核心、QR 不新增 npm 依赖）。
- [ ] **A1.6 真机联调**：桌面导出 → 微信发到手机 → App 导入；再走一次「局域网分享 → 手机扫码取包」。
  两条通道的组件都已就位，缺的只是真机。验收项见 `docs/TESTPLAN.md` 第十一节 G-01…G-09。
  手机端扫码通道 A-32…A-39 已于 2026-12-18 真机通过（临时分享服务 + 二维码页）；桌面界面侧仍待人工。
  桌面侧的数据面已用 `scripts/smoke-migration.ps1` 验过（15 项，见续接点）。
- [ ] **桌面端「配置迁移」界面点检**：TESTPLAN 第十一节 G-01（保存对话框默认名、保存前不出现口令）/
  G-02（显示口令与口令二维码、没看口令就关窗要拦一次）/ G-08（五分钟无操作自动关）。纯界面项，需人点。
- [ ] A2 转发管理：列表、增删改、启停、退避重连（复用现有模型；2026-12-18 已补门面
  `set_server_enabled` 并把隧道卡头组开关接成会话级）。**同日补齐**：① 「解除导入 / 删除服务器」——门面
  `remove_server`（核心 `mobile_import::remove_imported`：删服务器 + 名下服务 + 只被它引用的本地凭据）
  + 隧道卡头「⋯」菜单与二次确认（TESTPLAN A-13）；② 进程重启恢复——门面 `startup_restore` → 核心
  `on_mobile_startup`（隧道广播桥 + `startup_autostart`），`CoreRepository.start` 就绪后异步调用（A-14）。
  **不做**：主机密钥 TOFU 确认弹窗——按 2026-11-23 设计修订「包内指纹是信任锚，手机端无 TOFU 确认环节」；
  包内无指纹时界面只展示核心给出的错误原因，需在桌面端连接一次后重新导出。A-13 / A-14 已于 2026-12-18 真机通过。
- [x] **进程重启后已启用会话自动恢复（A2/A4，2026-12-18 真机通过）**：`am force-stop` 杀进程再启动 → 日志
  `核心已启动（安卓）` → `建立 SSH 会话` → `启动转发` 3 条 → `启动恢复完成 failures=0` → 全部 `running`；
  通知恢复 `3 / 3`，`nc 127.0.0.2:18081` 取到 HTTP 200（TESTPLAN A-14）。
- [x] **A2.1 手机端添加应用转发（端口转发；不支持添加 SSH 隧道）（2026-12-21 代码侧完成 + 真机 A-51 通过）**
  - **需求**：手机端要能自己新建 / 编辑 / 删除应用转发（绑定到已有服务器的 `in_app` 本地端口转发服务），
    但**不支持在手机上添加服务器 / SSH 隧道**——服务器与凭据仍只能经导入 / 扫码带到手机。
  - **设计**：`docs/plans/2026-12-21-mobile-add-forward-design.md`（按推荐项实施：https 缺域名界面必填、增删改一次做全、精简字段集）。
  - **已落地**：
    - 模型 `TunnelStore::create_mobile` / `patch_mobile`（不分配 `domain_host`；`domain` 保留作 TLS SAN；回环别名由核心分配）；
    - 业务 `business/mobile_forward.rs`：`ForwardDraft` + `create` / `update`（拒换服务器；async：编辑运行中的转发先 `runner.stop`，失败按旧配置恢复）/ `remove`（复用 `remove_tunnel`），6 项单测；
    - 门面 `create_forward` / `update_forward` / `remove_forward` + `ForwardDraft`；`TunnelInfo` 补 `domain` / `remote_scheme`；
      绑定已重新生成，facade 测试覆盖增改删流程；
    - Kotlin：`ForwardRules`（纯规则，5 项单测）+ `ForwardFormScreen`（新建 / 编辑；https 显示远端协议与域名，缺域名界面拦下；
      失败显示核心原文不关表单）；应用页右上角「+」+ 隧道页卡「添加应用转发」+ 服务行「编辑 / 删除」（删除二次确认）；
      编辑保存后提示「已保存，点磁贴重新连接」；
    - 门禁：`scripts/verify.ps1` 新增 `facade export surface (M-06)` 精确白名单断言；`TESTPLAN.md` M-06 改写、新增 A-51。
  - **真机发现并修复**：编辑运行中的转发后点磁贴无法打开（`update` 绕过 runner 只改模型，`tasks` 残留旧监听导致 `start()` 幂等短路；最后弹旧 `lastError`）。改为经 runner 先停再改，新增核心回归单测「update_while_running_stops_old_listener_and_can_restart_on_new_port」；重装真机复验编辑保存 → 点磁贴按新端口（18095）打开正常。
  - **未改**：导入确认页未加「手工条目会被包内列表替换」文案提示（替换语义本身不变）；需要的话另开小项。
  - **真机项**：`TESTPLAN.md` A-51（新建可达 / 重启保留 / https 本地终止 / 重复与冲突原文 / 编辑重连 / 删除只删一条已真机通过；重新导入覆盖由核心 `mobile_import` 单测覆盖）。
- [ ] A3 浏览器入口（**2026-12-18 代码侧完成**）：`ui/browser/BrowserScreen.kt` 单页单实例 WebView（JS / DOM storage / 无手势媒体、
  不做请求代理、地址栏只读 + 刷新、返回先 `goBack`、失败显示原因、离开暂停并销毁）；`CoreRepository.ensureRunning`
  点磁贴自动开会话 / 起服务并等 `running`；`mobile_import::apply_with(mobile=true)` 给 `in_app` 服务分配独立
  `127.0.0.x`（池满报错不回落 `.1`）、非 `in_app` 仍 `.1`、手机端丢掉域名入口；`network_security_config`
  逐条列出 `127.0.0.1`–`127.0.0.254`；`BrowserUrl` 纯件 + JVM 单测。HTTPS 本地 TLS 终止 2026-12-21 代码侧已补（见上「安卓端 HTTPS 本地 TLS 终止」）。
  A-15 / A-16 已于 2026-12-18 真机通过（点磁贴自动拉起 + 内置浏览器链接/WebSocket/刷新/返回/失败重试、
  两条面板 `127.0.0.2` / `.3` cookie 隔离；非 `in_app` + 域名包真机复验：服务D 落盘 `127.0.0.1:18084`、
  `domain`/`domain_host` 均为空）。
- [x] A4 前台服务（**2026-12-18 代码侧完成；2026-12-21 A-17 动作点击通过**）：通知实时摘要「正在运行 N / M 条服务」
  + 折叠态紧凑「停止全部」按钮（`CoreService` 标准 `Notification.MediaStyle().setShowActionsInCompactView(0)`，
  action → `CoreRepository.stopAll`；渠道 `threadline.core.v2` DEFAULT 静音并清理旧 LOW 渠道；用户点击实测日志
  `通知栏停止全部：停了 1 个会话`、摘要变 0 / 31；HyperOS 折叠态直接可见，按钮图标由系统着色、无法指定红色）；
  设置页电池优化引导（不静默申请、回前台自动刷新状态）；≥3 条服务连续失败时隧道页顶部提示后台限制并带最近原因；
  日志导出 2026-11-24 已落地。A-14 / A-17 已于 2026-12-18 真机通过；明细见 `DONE.md`。
- [x] **后台保活引导（2026-12-18 完成，A-48）**：设置页「后台保活」改为分步清单（电池优化自动检测；
  小米/红米加省电策略「无限制」、允许自启动，带直达按钮与手动确认勾选、文案标「待确认/已确认」并注明无查询接口，
  SharedPreferences 持久化；最近任务上锁只作建议提示不计进度），未完成时应用页 / 隧道页顶部显示提醒横幅，
  点「去设置」跳到设置页清单；单测 `KeepAliveRulesTest` 6 项。明细见 `DONE.md`。
- [x] **调试通道（2026-11-23，debug-only）**：`TlAccessibilityService` + `ControlServer`（`LocalSocket` + `adb forward`
  行式 JSON），解决「MIUI 无 SIM 卡时 `adb shell input` 被 `INJECT_EVENTS` 拦死」。能读界面树、按文本/坐标点击、
  写输入、全局导航（实测：系统设置页 10 节点、桌面 101 节点；点「返回」真跳转；写 `VISIBLE-CHECK-123` 能读回）。
  用法：`adb forward tcp:9099 localabstract:tl-control`，命令见 `ControlServer.kt` 头注释。详见
  `docs/plans/2026-11-19-android-client-plan.md`「调试通道」节。**三条边界**：① 部分系统窗口 `getRoot()==null`
  （实测开发者选项）完全不可访问；② 覆盖安装 APK 会清空无障碍授权（需引导重开）；③ `rootInActiveWindow` 常为 null
  且 `windows` 里桌面排最前，取根须按 active → focused → 最大 layer 兜底。
  **A5 门禁已收口（2026-12-18）**：四个 debug 专用源文件与 `accessibility_service_config.xml` 已移到
  `android/app/src/debug/`，清单声明移到 `src/debug/AndroidManifest.xml`；release 合并清单实测 0 处引用。
  **补充（2026-12-18 补测）**：无障碍授权丢失且 `uiautomator` 注入也被 MIUI 拦时，改用 debug-only 广播
  `DebugAutomationReceiver`（`import` / `toggleServer` / `stopAll` / `dump`，结果写 `files/automation-result.txt`）
  + `MainActivity` 的 debug-gated `tl_tab` extra（`apps`/`tunnels`/`settings`）；`verify.ps1` 禁名清单已含
  `DebugAutomationReceiver`，release APK 实测不含该组件与 `tl_tab`。
- [x] A5 门禁（2026-12-18 完成）：msocheck 纳入 `crates/tl-mobile` 并新增 R7（门面禁止 `::internal` / 状态判定 / `bail!`，
  selftest 51 项）；`verify.ps1` 增 `cargo ndk -t arm64-v8a … build -p tl-mobile --release --lib` 与
  `gradlew :app:testDebugUnitTest` 两关并全绿；`assembleDebug` / `assembleRelease` 通过。Android 仍未发版
  （版本 0.1.0，release APK 未签名未发布）。
- [x] **门禁已补跑（2026-11-19 GREEN）**：关掉桌面 App 后 `scripts/verify.ps1` 全绿——
  core 262 + main 11 + wake 18 + protocol 24 + mobile 1、前端 156、agent 9、msocheck 44。
  仍缺 NDK/Gradle 两关（A5.2，`verify.ps1` 尚未接）。

### 阻塞中（需要用户/环境侧处理）

- [ ] **把安装目录加入安全软件白名单**（iOA / SmartVPN 等）。
  现状：`tl-core.exe` 从 `%LOCALAPPDATA%\Threadline\` 或 `target\debug\` 启动时，出网连接被打断并返回
  HTTP 403 网关页；从 `%TEMP%` 启动则正常。未加白名单前面板无法连接任何外部 SSH。
  证据与矩阵见 `knowledge/guides/connection-failure-triage.md`。

### 需要真实 SSH 服务器

- [x] **[环境]** 真实 sshd 打通一条隧道（T-01）—— 已验证：经转发访问 `1.1.1.1:80` 收到
  `HTTP/1.1 301 Moved Permanently`（381 字节），`bind → accept → direct-tcpip → 双向拷贝` 全链路成立。
- [ ] **[环境]** 断线恢复：拔网/重启 sshd，观察 `Backoff` → `Running` 且监听不丢（T-06）
- [ ] **[环境]** keepalive 失效：静默服务器后 ≤90s 从 `Running` 转 `Backoff`（T-09）
- [ ] **[环境]** 首次连接的主机密钥确认（T-12）
- [ ] **[环境]** 指纹不匹配拒绝（T-13）

### 待开工（设计已定，按计划推进）

- [~] **容器管理**（引擎只认 docker）。设计 `docs/plans/2026-11-17-container-admin-design.md`，
  计划 `docs/plans/2026-11-17-container-admin-plan.md`，原型 `tmp/misc/container-admin-prototype.html`。
  - [x] P3a 只读：列表（两档密度）+ 详情抽屉 + 日志跟随 + 资源档
  - [x] P3b 生命周期 + 删除（行内「⋯」菜单、可选删镜像、回执）
  - [x] P3c 控制台：`engine::open_pty` + WebSocket 帧 + 三档 exec + xterm.js（异步 chunk，不进首屏）
  - [x] 真机冒烟：`devb` 上全过（只读 18 / 控制台 4 / 写操作 13 / debug 档 3 / 删镜像 8），
        写操作与 debug 都用自建 `tl-wt-*` 容器与副本镜像 tag，用户容器未动
  - [ ] 调试图依赖本机有 `busybox`：国内直连 docker.io 会超时，需要镜像加速或手动
        `docker pull …/busybox && docker tag … busybox:latest`；要不要在界面里给出这句提示待定
  - [ ] `scripts/verify.sh` 的 agent 侧需先关掉运行中的 Threadline
- [x] **虚拟机管理**（P4，2026-11-20 收口，条目见 `DONE.md`）。设计 `docs/plans/2026-11-20-vm-admin-design.md`，
  实施记录 `docs/plans/2026-11-20-vm-admin-plan.md`，原型 `tmp/misc/vm-admin-prototype.html`。
  只做 `virsh` 列表 / 生命周期 / 串口控制台；创建 / 删除、磁盘扩容、快照、迁移、VNC 不做。
  - [x] 模型层：列表 / 详情 / 动作 / 自启四段脚本、`domstats` 分段解析、动作白名单与域名白名单 + 单测
  - [x] 概览探测：`@@virsh` → 模块 `Ready` / `Unavailable`，侧栏紧跟容器管理（名字仍是「虚拟机」）
  - [x] 业务与接口：列表 / 详情 / 动作 / 自启 / 串口控制台 WS（占用键 `server:vm:<name>`）
  - [x] 前端：`models/vms.ts`（两拍差分算 CPU% 与网速）、`VmsPanel.vue`（两档密度、四页签、
        「⋯」菜单、两套确认）、`VmConsole.vue`；`RingGauge` 加 `text` / `sub`
  - [x] 真机冒烟（`deva`，libvirt 11.2.0 / 3 台）：列表、两档密度、抽屉四页签、行内菜单、
        优雅关机确认、串口控制台（`virsh console proxy` 真连上）。期间修掉：`domstats` 不支持
        `--inactive`（导致 CPU/磁盘/网速归零）、缺 `--cpu-total`（CPU 永远 `—`）、磁盘只靠
        `domstats`（关机的域没有）→ 改为 `domblklist` + `domblkinfo`
  - [ ] 「不在 libvirt 组」的横幅只在代码里，没有受限账号实测
  - [ ] guest 侧真实内存用量：这台机器 `dommemstat` 只回 `actual` / `rss`（无 `unused`），
        当前展示的是宿主 RSS（含 qemu 开销，按分配量封顶并标注）

### 本机访问（代码已完成，剩真机验证）

- [ ] **[环境]** 把本机一个真实程序接上域名跑通：`app.zly.m` → `127.0.0.1:3000`，含 hosts 写入与
      「https 入口 + 本地 CA 终止回源 http」两档；顺带确认核心重启后 `auto_start` 的本机转发自动恢复。
- [ ] 观察项：本机目标端口没开时，浏览器看到的是「连接被重置」——要不要额外给一句话错误页（现在只有
      `last_error` 记一句「无法连接 127.0.0.1:3000（本机）」）。
- [ ] 视需要更新 README 功能表与 `docs/images/` 截图（侧栏多了「本机」内置条目）。

### HTTP 头改写开关（2026-11-19 代码完成，真机待验）

- [x] 每条转发新增 `rewrite_http_headers`（**默认关**），表单「HTTP 头改写」；关闭时 `Host` /
      `X-Forwarded-*` / `Location` 全部原样（完全透明），打开后与旧版一致。只有能看到明文的入口
      （① http→http、② https→http）可开，③ 透传与 tcp 类置灰。判定唯一口径在
      `models::tunnel::http_rewrite_enabled`。设计：`docs/plans/2026-11-19-http-rewrite-toggle-design.md`。
      单测：模型 1 项（六种组合）；导入导出透传该字段。
- [x] **细则可调 + 预览 + 还原（2026-11-19）**：`HeaderRewrite { host, forward_headers,
      rewrite_location, extra }` 随转发保存。界面：编辑区常显——`Host` 三态、两个开关（各占一行，
      写明「打开＝…」）、任意条自定义头（同名覆盖）、实时预览表（`Host x → y`、
      `Location 远端 → 域名`；不发/不改的行改用一句话说明，不画 `— → —`）、「还原默认」。
      总开关关闭时整块只读并照实显示「原样透传 / 不加 / 不改写」。
      校验在模型层：头名 RFC 7230 token、值不能含控制字符、最多 32 条、空名跳过、`Host` 不许重复添加。
      单测：模型 1 项（规范化/拒绝/老配置默认）、引擎 3 项（三态 + 开关 + 自定义头覆盖/追加、
      自定义 Host 的 Location 回写、远端返回 https 链接的 Location 回写）、
      前端 11 项（预览与表单↔契约互转，含「自定义留空＝自动」）。
- [x] **自查修掉的两个真问题（2026-11-19）**：① 自定义 Host 后，远端拿这个名字生成的 `Location`
      匹配不到，浏览器会跳到只在远端成立的名字；② 远端相信 `X-Forwarded-Proto` 生成 `https://`
      链接时整条不回写（只认 `http://`）。两者都先写红测试再修，位置 `rewrite_head` 响应分支。
- [x] **表单三态改成显式字段**：`host` 由值反推会把「选了自定义但还没填」误判成「保留原值」，
      现在 `host_mode` 独立存储，契约出口统一在 `toDtoRewrite`（自定义留空 ⇒ `null` ＝自动）。
- [x] **数据面自动化验证（2026-11-19）**：用临时核心实例（独立 `--data-dir`，不碰用户配置）+ 真 HTTP
      API + 真监听跑通两种入口 —— ① 明文直通、② 本地 TLS 解密（真 TLS 握手）。
      关闭：远端收到原样 `Host: <域名>`、无 `X-Forwarded-*`；打开：`Host` 换成远端地址、
      `X-Forwarded-Proto` 随入口是 `http`/`https`、`X-Forwarded-Host` 留原域名。
      脚本 `tmp/scripts/e2e-rewrite.ps1`（临时物，不进仓库）。
- [ ] 界面点检：开关在 ①/② 可点；tcp/rdp/ssh **整行不显示**；web 但未填域名或 ③ 时置灰、只显示原因。
      （2026-11-19 修过一版：置灰时曾同时显示「默认关闭」长句，看起来自相矛盾。）

### 端口弹窗布局（2026-11-19）

- [x] 字段太多：拆成「基本 6 行 + 两个可折叠分区」——
      常显：名称 / 所属隧道 / 协议 / 本地 / 远端 / 启用；
      「访问方式」默认收起：访问域名、HTTP 头改写、打开路径；
      「更多设置」默认收起：备注、分组、图标、添加到应用。
      两个分区标题右侧直接写当前值摘要（`未使用域名` / `home.example.com · 改写 HTTP 头` / `备注 · 分组`），
      收起也不瞎；编辑已有转发时按内容自动展开，不会把已填的值藏起来。
- [x] 描述性文字太多：静态解释全部挪进行内「?」气泡（`components/InfoTip.vue`，hover / 键盘聚焦都可看），
      表单里只留**状态与错误**——端口冲突、非法组合、开关为什么置灰、启用后会不会立即连接。
      收起的是：协议三种模式、域名会写 hosts、头改写具体改什么、端口建议 443/80、图标会压到 128px。
- [ ] 观感点检：折叠区高度、标题栏对比度、窄屏下摘要是否被截断、气泡在弹窗边缘是否翻边。

### 体验与健壮性（可自行推进）

- [ ] 打开通道超时（现固定 10s）做成可配置：慢速网络下需要更长。
- [ ] 转发目标长期不回包时，状态里给出「疑似目标不可达」的提示（现在只有超时后的 last_error）。
- [ ] 凭据编辑目前不能改类型/登录用户（属身份），若确需变更应给出"新建并切换"的引导。

### 桌面壳层（2026-11-16 完成）

- [x] 设置 → 全局快捷键加开关「呼出时回到「应用」页」（默认开）。开：热键 / 托盘 / 再次启动都回到
      「应用」；关：停在上次所在页。冷启动无论开关都先显示「应用」（它就是这个应用的首屏）。
      偏好存 `localStorage`（与主题同层），核心与助手都不参与。
- [x] 进入服务器管理页时左侧栏自动收起（宽度过渡到 0 + `inert`），返回隧道页自动展开。
      管理页自带模块导航，再叠一条侧栏会把内容挤成两条细缝。

### 应用页布局（编辑模式，2026-11-16 完成）

- [x] 应用页「编辑」开关：拖动磁贴改顺序与归属、组头按钮（置顶/上移/下移/置底）调整分组顺序、
      点组名就地改名、删组（成员回落未分组）、新建空组、磁贴上的分组下拉可选已有或直接输入新名字建组。
      设计：`docs/plans/2026-11-16-app-page-edit-mode-design.md`。
      数据：`TunnelDto.app_order`（只影响应用页排列）+ `app_groups.json`（组顺序与空组），
      成员归属仍是转发自己的 `group`。接口：`GET|PUT /app-groups`、`POST /app-groups/rename|delete`、
      `PUT /tunnels/app-order`。**不碰端口转发**：实测 39 条转发在改布局前后全部 running。
      单测：核心 11 项、前端 14 项。
- [ ] 多选批量移动 / 批量改分组（一次拖一个够用时不做）。
- **坑位记录**：应用页拖拽**必须用指针事件**（`pointerdown/move/up` + `elementFromPoint`），
  不能用 HTML5 `draggable`。Windows 上 Tauri 接管了原生拖放（`dragDropEnabled` 默认开），
  `draggable=true` 的元素收不到 `dragstart`，表现是"怎么拖都不动"。
  同类实现：首页排序弹窗的 `.order-item`。

### 服务器管理（管理页）

- [x] **P1 概览（2026-11-16 完成）**：隧道卡片「管理」→ 独立管理页；`GET /servers/{id}/admin/overview`
      借隧道已有会话执行**一条只读** `sh` 脚本（`/proc` + `df -kP` + `ps -eo` + `docker ps`，内含 0.3s
      二次采样算网络/磁盘速率），核心解析成 CPU / 内存 / 负载 / 磁盘 / 网络 / 磁盘 IO / Top 进程 / 容器，
      单块失败只进 `degraded` 不影响整页；模块清单由**核心**给（`ready` / `planned` / `unavailable`），
      未实现模块只有导航项与"规划中"说明，不放半成品按钮。设计：`docs/plans/2026-11-16-server-admin-design.md`。
      单测：核心 15 项（脚本只读性 + 解析 + 清单）、前端 13 项（格式化口径）。
- [x] **概览分档刷新 + 环形仪表（2026-11-16 完成）**：无开关，进页面即开始。
      核心按 `?probe=live|disk-io|disks` 出三段脚本，前端各档独立递归 `setTimeout`：
      CPU/内存/流量 1s、磁盘 IO 5s、磁盘容量 10s（实测 284 / 264 / 61ms，完整 758ms）。
      每秒那条**不跑 `df`**——挂了网络盘时 `df` 会把整条命令拖住。
      **不看就不采**：判据 = 有 serverId + 窗口有焦点 + `document.hidden` 为假 + 停在概览模块，
      任一不满足就清三档定时器；焦点回来各补一拍。焦点靠 `getCurrentWindow().onFocusChanged`，
      不能只靠 `document.hidden`（Tauri 隐藏窗口不一定触发 visibilitychange）。
      展示：CPU/内存/磁盘全部用**环形表**（`RingGauge.vue`，≥70% 黄、≥90% 红），
      去掉负载、Top 进程、容器三块；每块默认 2 行，「全部 N 个」可点开（展开状态不落盘）。
- [x] **概览第二轮打磨（2026-11-16 完成）**：
      - 系统信息改成键值表：主机名 / 发行版本 / 内核 / 架构 / **主机地址**（`hostname -I` 取第一个
        非回环，失败退回 `ip -4 -o addr`）/ **启动时间**（前端用 `now - uptime` 算）/ 运行时间（精确到秒）。
      - CPU / 内存 / 磁盘 IO 卡片背景画**最近 1 分钟**分时图（`Sparkline.vue`）。历史只存在内存，
        离开页面即清；X 轴按固定槽位右对齐，不满一分钟时左边留空，不伪装成满格。
      - 磁盘**按盘而不是按挂载点**：新增 `lsblk -b -P` 采集（`BlockDisk`），取 TYPE=disk 的物理盘，
        排除 `zram`/`loop`/`rom`；分区用量按名字前缀归到所属盘。`df` 里没被物理盘认领的
        **根分区与 Unraid 阵列（shfs）**补成额外行——否则阵列占用在概览里完全看不见。
        排序按已用绝对量降序（21 GB 的 1% 阵列排在 28% 的 11 GB 系统盘前面），未挂载的沉底。
      - **GPU**：与 CPU / 内存并排成三列。采集优先 `nvidia-smi --query-gpu`（唯一能同时拿到
        显存与温度的通用途径），否则退回 `/sys/class/drm/card*/device/gpu_busy_percent` +
        `uevent` 的 `DRIVER=` 映射成「AMD 显卡 / Intel 核显」。两来源单位不同（MB vs 字节），
        行内带 `nvidia|` / `sysfs|` 前缀，解析侧据此折算成 kB。没有 GPU 时后端返回空数组，
        前端连卡片都不渲染（不留空位）。实测热态 `probe=live` 仍是 280–300ms，GPU 段可忽略。
      - **内存环分段**：已用 / 缓存 / Buffers 三段不同颜色（`RingGauge` 新增 `segments`，
        每段一个 `<circle>` 靠 `stroke-dashoffset` 错开）。坑：核心的 `used_kb` 是
        `total − MemAvailable`，与 cached/buffers **直接相加会超过 100%**，必须先扣已用再把
        缓存放进剩余空间，否则环会画重。实测 22.28 GB 机器：已用 17.85 + 缓存 3.33 + Buffers 0 = 95.1%。
      - **磁盘卡合并**：占用（`block_disks`）与读写（`disk_io`）按设备名 join 成一张卡，
        一块盘一行（环 + 名字 + 容量 + `R/W` + 自己的曲线），卡占整行；网络同样一项一行。
      - **ZFS 识别**：`lsblk` 加采 `FSTYPE`，并用 `zpool list -vHp -o name,size,alloc` 取池清单
        （不缩进 = 池，缩进 = 成员，设备名去 `/dev/` 前缀）。成员盘自己没有挂载点，光看 `df`
        会以为"未挂载"，现在显示「池 deva · 1.9 TB / 5.6 TB」。`zpool` 不可用时退到
        `FSTYPE=zfs_member` 标成「池 zfs」。实测：3 块 1.9 TB NVMe → 池 `deva` 5.6 TB / 已用 1.9 TB。
      - **内存分源**：跟着 10 秒那一档采（`@@memdetail`）——VM 取 `ps -eo rss,comm` 里
        `qemu|kvm` 的 RSS 合计，容器取 cgroup（兼容 v2 的 `system.slice/docker-*.slice/memory.current`、
        `cgroup/docker/*/memory.current` 与 v1 的 `memory/docker/*/memory.usage_in_bytes`），
        ZFS 取 `/proc/spl/kstat/zfs/arcstats` 的 `size`。实测 deva：VM 4.12 GB、容器 2.98 GB、ARC 4.01 GB。
        两个坑：① ARC 在 Linux 上**算在 used 里**（`MemAvailable` 不含它），必须从 used 扣，
        与 used 相加会把环画到 96% 而实际只有 84%；② `Cached` 里含 **tmpfs/shmem**，
        那部分删不掉也回收不了（实测 deva 的 Shmem 有 3.12 GB，几乎等于全部 Cached），
        所以「缓存」= `Cached + Buffers − Shmem`，否则"能腾多少"会虚报。
      - **刷新频率收敛为两档**：原本担心"刷新本身有负载"才拆成 1s / 5s / 10s，实测完全不是——
        每档 280–300ms 里 200ms 是固定采样窗口的 `sleep`，命令本身只花几毫秒。于是把磁盘 IO
        并进 1 秒档（`/proc/diskstats` 只是一次 cat），只剩两档。容量仍然留在 10 秒，理由换成
        了真正成立的那条：`df` 会逐个问挂载点，挂 NFS/SMB 时等于每秒朝远端查一次容量。
        实测 live 297–305ms、disks 125ms。
- [ ] **P2 进程管理**：全量进程列表 + 结束进程（写操作，需二次确认与独立契约）。
- [ ] **P2 文件管理**：SFTP 列目录 / 下载 / 上传 / 删除；大文件必须流式，不能一次性读进内存。
- [x] **P2 终端 + 页头切换器（代码侧，2026-11-19 完成）**：设计 `docs/plans/2026-11-19-server-terminal-design.md`，
      计划 `docs/plans/2026-11-19-server-terminal-plan.md`。管理页「终端」模块转正：单会话登录 shell
      （`bash -l` 优先、无则 `sh`），复用 `engine::open_pty` 与容器控制台的帧协议；接口层抽
      `pty_bridge`（容器控制台与终端共用）、鉴权 query-token 扩到 `/admin/terminal`；前端纯件
      `models/ptySession.ts` + xterm 接线 `ptyTerminal.ts`。管理页内切模块不断开（`v-show` 常驻）、
      返回隧道页断开；概览三态不再连坐其它模块（点「刷新」不会拆掉终端）。同批：页头服务器切换器
      （剔除「本机」、>6 台出过滤框、切换后停在当前模块），`App.vue` 的 `adminServerId` 仍是唯一真相。
      `shell::pick_shell(login)` 顺带收敛了容器控制的 `PICK_SHELL`（字符串逐字不变 + 单测断言）。
      门禁：`cargo test -p tl-core` 257 项、前端 151 项、`vue-tsc` / `vite build` 全绿。
- [ ] **[环境] 终端与切换器真机验证**：按 `docs/TESTPLAN.md` 的 U-42 / U-43 / U-44 逐条跑；
      重点看全屏程序排版、切走切回不变 20 列、返回隧道页后远端 shell 无残留（`ps -p <PID>`）。
- [ ] **B6 容器控制台共用纯件**（可选，有回归风险）：`ContainerConsole.vue` 改用
      `PTY_THEME` / `parseServerFrame` / `createTerminal`（只换纯件，生命周期逻辑不动），
      改完需真机回归 exec / root 两档。本轮未做——没有真机环境时不动已验证路径。
- [ ] **P3 容器管理 / 网络管理 / 防火墙**：启停与日志；网卡路由与监听端口；ufw/firewalld/iptables 规则查看。
- [ ] **P4 服务与日志**：systemd 单元启停、journalctl 跟随。
- [ ] **[环境] 真机验证概览**：真实 Linux 服务器上跑一遍，确认无 docker、多挂载点、`ps` 不支持 `--sort`
      三种情况都只降级不报错。

### 域名访问（hosts + 回环入口）

- [x] 设计已定稿（2026-11-12）：`docs/plans/2026-11-12-domain-access-design.md`。
      方向：域名回环 IP 池 + hosts 托管区块 + 保存即同步（失败留「待提权」，UAC 由 Agent 拉起
      `tl-core hosts sync`）；HTTPS 按「本地协议 × 远端协议」三格：① http/http 直通、② https/http 本地 CA 终止、
      ③ https/https 透传（参考 joyshare 的入口/回源解耦）；**「本地 http + 远端 https」直接禁止**；② 只支持 HTTP/1.1；
      域名自动并入 WinINET `ProxyOverride`（Agent 以登录用户身份写，免提权）。B1–B7 已按此落地。
- [x] **B0 前置探针（2026-11-12 完成）**：UAC 提权写 hosts 成功且安全客户端未拦截（写入后按原始字节还原，SHA256 一致）；
      无交互桌面下 `Import-Certificate` 写 CurrentUser Root 报「此操作中不允许使用 UI」，证实「无桌面降级为下载」必需；
      有桌面的 certutil 装根链路留到 B6c 真机补测。
- [x] **B1 模型与契约（完成）**：`TunnelDto` 加 `domain` / `domain_host` / `remote_scheme`（`Option`，缺省由 `scheme` 推导）；
      `effective_addr` 统一口径、`entry_mode` 三格判定（拒绝「本地 http + 远端 https」）、域名校验与回环池分配；
      `ports` 键改 `(host, port)`；`patch` 用旧地址快照释放、`remove` 先取地址再删。单测 8 项。
- [x] **B2 底座（完成）**：`foundation/hosts.rs`（按字节渲染托管区块、冲突检测、损坏区块只摘自己的行、令牌提权判定、flushdns）、
      `foundation/atomic.rs`（`ReplaceFileW` 保 ACL + 占用重试 + 同路径串行）、`foundation/timeout.rs`；`store` 收敛到 atomic。单测 11 项。
- [x] **B3 业务与 API（完成）**：`business/hosts_sync.rs`（sync/status/clear/启动自检/代理管理集）、`Services` 级 `/events`、
      `business::remove_tunnel`、`GET /hosts`、`POST /hosts/sync|clear|proxy-result|proxy-clear`。集成测试覆盖 `/hosts` 与 proxy-result 落盘。
- [x] **B4 提权链路（完成）**：`tl-core hosts sync --data-dir` 子命令（前置分流、只认默认数据目录、重解析点校验、写 `hosts.result.json`）；
      Agent `sync_hosts` 命令（runas + 结果轮询 + UAC 取消提示）。
- [x] **B5 代理绕过（完成）**：`tl-protocol::proxy_override`（分号 reconcile、保留用户项与 `<local>`、幂等、超长拒绝，8 项单测）；
      Agent `wininet.rs`（读写 HKCU、保持 `REG_SZ`/`REG_EXPAND_SZ`、双广播、`ProxyEnable`/`AutoConfigURL` 检测）与 `sync_proxy_override` 命令；
      `tl-agent` 新增 `tl-protocol` 依赖（已在 `src-tauri/Cargo.toml` 注明理由）。
- [x] **B6a CA 底座（完成）**：`foundation/tls_ca.rs`（ECDSA P-256、`pathlen:0`、根 10 年、叶子 7 天、SAN 限定、
      DPAPI machine 落盘、按 SAN 集缓存、剩余 1 天提前重签）；3 项单测含「重启后根复用」。
- [x] **B6b ② 链路（完成）**：`tls_acceptor_for`（`ResolvesServerCert` 运行时轮换、ALPN 只 `http/1.1`）、
      `serve_listener` 增加 `entry_tls`、握手 10s 超时与 `inflight` 回滚、`build_entry_tls` 构造失败**不退回明文**；
      duplex 端到端测试验证「本地根验通 + 只协商 http/1.1」。
- [x] **B6c CA 接口与 Agent（完成）**：`GET /gateway/ca`、`root.pem`、`reset`、`trust-result`；`GatewayService` 落盘信任状态、
      指纹不匹配的上报直接丢弃；Agent `install_gateway_ca` / `gateway_ca_trust` / `export_gateway_ca`（`certutil -user`，无窗口）。
- [ ] **B6c 真机补测**：装根时点「是/否」两条路径、`certutil -verify` 复核叶子验链、无桌面会话下载兜底。
- [x] **B7 前端（完成）**：HomeView 两个下拉（本地/远端）+ 禁止组合 + 域名模式下本地地址只读 + 入口端口按格默认；
      ForwardCard 域名徽标与入口地址（URL 优先域名，80/443 省略端口）；`App.vue` 顶部横幅（冲突 / 待写入 / 代理未同步）
      且事件到达后重拉 hosts；SettingsView 新增「域名访问」「本地网关证书」两块（同步/清理/装根/查库/下载/重新生成）。
- [x] **本机端到端验证（2026-11-12 完成）**：
      - CA 跨重启验链：重启后用「同私钥 + 同 DN」重建的 issuer 签出的叶子，能被磁盘上的旧根验通（`rcgen 0.13` 的补偿假设成立）；
      - Core 真机 API：指纹 64 hex、`trusted=null`、`root.pem` 200（602 字节）、`trust-result` 204 且回读生效、`GET /hosts` 指向真实 hosts；
      - 有域名配置时 `GET /hosts` 正确给出 `domain → 127.0.0.2`、`pending/needs_elevation`，`POST /hosts/sync` 返回 **409**；
      - `tl-core hosts sync --data-dir <非默认>` 退出码 2 且 hosts 字节不变（安全边界）；
      - `ProxyOverride` 真实注册表写入 + 还原（`THREADLINE_TEST_HKCU=1` 守卫）。
- [x] **装根真机链路（2026-11-12 完成）**：`certutil -user -addstore Root` 装根 → `certutil -user -store Root <SHA-1>` 返回 0 →
      `POST /gateway/ca/trust-result` 204 → 回读 `trusted=true`；随后 `-delstore` 删除，根库无残留、hosts 仍 31 字节。
- [x] **真机缺陷修复（2026-11-12）**：`certutil -store Root` 按 **SHA-1** 匹配，Core 原先只给 SHA-256 → 界面永远「未信任」。
      新增 `GatewayCaStatus.thumbprint_sha1`（查库用，展示仍 SHA-256）；`install_gateway_ca` 改为「装完用 SHA-1 查库」判定成功，
      不再只看 certutil 退出码（退出码 0 但未进库的环境存在）。
- [x] **三格真实链路（2026-11-12 完成，devb `192.168.28.99:33304`）**：
      - ① `http://plain.zly.m:18080` → 明文直通，返回远端内容，`up=81/down=205`；
      - ② `https://tls.zly.m` → 本地终止：`--cacert root.pem` 验通、`ALPN: server accepted http/1.1`、解密后回源明文；
        不带根时 `SEC_E_UNTRUSTED_ROOT`（证明叶子确由本地根签发）；
      - ③ `https://pass.zly.m` → 透传：`ALPN: server did not agree`（由远端决定），证明本地未终止；
      - 禁止组合（本地 http + 远端 https）→ **400**；三条隧道同机 `running`、端口/回环分配互不冲突。
- [x] **域名共享（2026-11-17 完成）**：`git.zly.m` 既要网页端（443）又要 SSH（22）提交推送。
      域名从「独占键」降为「共享键」：同域名的多条转发共用同一个 `domain_host`，唯一性只看 `(host, port)`；
      `domain_host_for()` 统一 create / patch / 导入预判的分配口径，hosts 与代理例外按域名去重；
      `ConflictKind` 与「域名已被转发占用」的判定一并删除（`find_conflict` 只回地址冲突）。单测 3 项新增/改写。
- [ ] **观察项**：curl 的 Schannel 后端对本地根叶子报「吊销状态未知」（`--ssl-no-revoke` 后正常）。
      浏览器通常对显式安装的根不强制吊销检查，需在有桌面的 Edge/Chrome 上确认一次；若不通过，再评估给叶子加 CRL DP 的代价。
- [ ] **仍需外部环境**：卸载清理（安装器未构建）。

### 需要管理员权限 / 重启

- [x] **[环境] UAC（2026-11-17 完成）**：`tl-core --autostart on|off` 实测——提权执行后
      `autostart.result.json` 回传 `ok=true`，任务 `ThreadlineCore` 落盘（BootTrigger + SYSTEM + HighestAvailable +
      `"D:\ruanjian\threadline\tl-core.exe" --boot --log-dir "C:\Users\Public\Threadline\logs"`），**开机自启功能本身有效**
      （当日 08:58 核心即以 `run_mode=boot` / `identity=user:MYPC$` 起来）。
- [x] **[环境] 权限边角（2026-11-17 完成）**：标准用户 `schtasks /query /tn ThreadlineCore /xml ONE` 报 `Access is denied`，
      `C:\Windows\System32\Tasks\ThreadlineCore` 也读不了。原 `registry::query` 把**任何非零退出**都当「任务不存在」，
      于是用户身份的核心恒报 `autostart.enabled=false`：提权开启成功、回读仍显示「关闭」，看起来就像自启坏了。
      改法：查询失败分「明确找不到」与「读不到」两类；读不到时 `AutostartStatus.task_readable=false`，
      `enabled` 用 `autostart.state.json`（上次成功设置的方向，核心与提权进程两处都写）兜底，界面注明「读不到 / 取自上次结果」。
      **连带影响**：助手启动时按 `autostart.enabled` 同步 `HKCU\...\Run` 登录项，读不到 → 恒 false → **登录项被删**，
      表现成「开机核心起来了、登录后没托盘」。现在 `task_readable=false` 且 `enabled=false` 时不再动登录项
      （显式开关操作仍走自己的 `sync_logon_entry` 路径）；`sync_logon_entry` 幂等，下次启动会自愈。
- [ ] **观察项**：`schtasks /create` 生成的默认设置有 `DisallowStartIfOnBatteries=true`，
      笔记本用电池开机会不拉起核心（本机台式机无影响）。要支持笔记本得改用 XML 创建并显式关掉电池限制。
- [ ] **[环境] 零登录会话**：注销后 SYSTEM 核心仍在服务（`healthz` 可达）
- [ ] **[环境] 顶班**：自启开启但 SYSTEM 核心没起来时，Wake 拉起 `--stand-in` 并打降级标记
- [ ] **[环境] 安装器**：跑 `Threadline_0.1.0_x64-setup.exe` 实装、验证三 exe 同目录、卸载无残留

### 跨身份实测

- [ ] H1 文件锁：SYSTEM 进程持锁时用户身份进程能判出「已有核心」而非「打不开」
- [ ] H2 DPAPI：SYSTEM 写→用户读、用户写→SYSTEM 读
- [ ] H8 `%ProgramData%\threadline` 目录 ACL 允许用户身份核心写 JSON

## 暂缓 / 不做

- ~~远程转发 `-R`~~（❌ v1 不做，仅 `-L`）
- ~~SOCKS5 `-D`~~（❌ v1 不做）
- ~~引用 `~\.ssh` 私钥路径~~（❌ 凭据由使用者填写并机器级托管）
- ~~CAW R11 单进程合并~~（❌ 有桌面会话，分离可成立；合并即 AP1）
- ~~CAW R10 周期重拉 / 顶班后自动接棒~~（❌ 与「停止服务即停止」冲突；接棒推迟到下次开机）
- ~~运行期切换运行身份~~（❌ 只切「是否开机自启」这一个开关）
- ~~`install.json` 由安装器写入交互用户 SID~~（⏸ v1 未实现，凭据 ACL 退化为组授权并打 `credential_acl_relaxed` 标记）

## 续接点（新会话先读这里）

- **仓库**：单仓 `C:\my\threadline`（工作区文档 + `threadline`）。唯一远程是 `github`
  （`git@github.com:zlyuancn/Threadline.git`），`main` 跟踪 `github/main`。
  `git.zly.m` 那个私有远端已于 2026-11-18 从 remote 中移除——它在本机配置成拉取型镜像，
  push 会被拒（`Mirror Repository zlyuancn/threadline is read-only`），留着只会让
  `git status` 长期显示 ahead 并诱导误推。
- **测试环境状态**：本机门禁全绿（2026-12-18 重测：core 346 + main 11 + wake 18 + protocol 26 + mobile 4、
  前端 22 文件 / 191 项、agent 25、`pnpm build`、clippy、fmt、msocheck、`cargo ndk arm64`、
  `gradlew :app:testDebugUnitTest` 14 项、debug 隔离；同日修复域名网关 TLS
  连接泄漏并部署 `D:uanjian	hreadline	l-core.exe`，见 `DONE.md` 2026-12-16）；
  四条冒烟脚本（`smoke.ps1` 控制面、`smoke-agent.ps1` 托盘与单实例、`smoke-migration.ps1` 配置迁移端到端
  ——15 项、`smoke-logging.ps1` 日志落盘 / 4xx 打点 / `/logs` 只读核心日志——6 项；都起临时核心、
  不碰用户配置、App 开着也能跑）——`smoke-wake.ps1` 已随两进程改造删除。
  **界面点检未做**：桌面日志页只剩 4 件系统集成层小事要人点（TESTPLAN 第十二节末段）——
  核心/助手两侧的规则已由单测与冒烟覆盖，不用重跑。
  安卓侧（2026-12-18 重测，已进门禁）：Kotlin JVM 单测原 14 项（日志纯件 12 + 浏览器地址 2）；
  **2026-12-21 安卓代码侧两项**（HTTPS 本地 TLS 终止 + A2.1 应用转发增删改）：core **356**（HTTPS 4 项 + A2.1 7 项：
  `mobile_forward` 6 + `patch_mobile` 1）、mobile 4（门面测试内加网关根断言与增改删流程）、
  Kotlin JVM 单测 **38 项**（LogFiles 12 + BrowserUrl 3 + LocalTlsTrust 6 + ForwardRules 5 + RootCaRules 6 + KeepAlive 6）；
  `cargo fmt --check` / `clippy -D warnings` / `cargo test --workspace` 全绿、
  `msocheck --selftest` 51 项与架构检查通过、`cargo ndk -t arm64-v8a` 交叉编译通过、
  `gradlew :app:testDebugUnitTest` 通过、`assembleDebug` 通过；`scripts/verify.ps1` 新增 `facade export surface (M-06)` 步，
  完整 verify 仍因桌面 `Threadline.exe` 在运行在 agent 侧前中止（其余步骤逐项跑过）。
  （历史 2026-12-18 记录：`gradlew :app:testDebugUnitTest` 14 项、
  `cargo ndk -t arm64-v8a` 交叉编译、`assembleDebug` / `assembleRelease`（后者用 debug keystore 签名，产物
  `tmp/data/apk/Threadline-release.apk`）通过，release 合并清单实测无 debug 组件；arm64 `libtl_mobile.so`
  约 **10.39 MiB**（核心日志装配真正链接了 `tracing-subscriber` 的 fmt；改用 `LevelFilter` 替 `EnvFilter`
  已省约 0.9 MiB）；桌面端 `D:\ruanjian\threadline\` 的 `Threadline.exe` 与 `tl-core.exe` 已替换为最新构建
  （备份 `*.bak-20261218-*`）；手机真机（Redmi K80 Ultra / Android 17 / HyperOS 4，`S46THYOZPFNBTWOZ`）
  已装 0.1.5（code 6）。
  NSIS 安装包已产出并**实际安装过一次**（`%LOCALAPPDATA%\Threadline\`，两 exe + uninstall）。
- **已真机验证**：真实 sshd 打通并跑通数据面（T-01）；主机密钥确认 → 信任 → 重新启动的完整用户流程；
  2026-12-18 安卓真机 A-05 / A-10 / A-13 / A-14 / A-15 / A-16 / A-17 / A-32…A-39 / A0 飞行模式恢复 /
  A-48 保活引导通过；桌面 G-01 / G-02 / G-03 / G-04 / G-08 通过。
- **未做**：断线恢复与 keepalive 失效（T-06/T-09）、UAC 自启实测、零登录会话实测、卸载残留检查、
  本机程序接域名的真机链路；日志页 L-09/L-10、终端 U-42…U-44、桌面 G-09 等人工项。
  - **下一步**：2026-12-21 真机点检：A-49 / A-50 / A-51 / **A-52 全部通过**（A-51 修复编辑后无法重连的 bug 并加回归单测；A-52 改为导出根证书到下载 + 设置手动安装引导，用户装根后 Chrome 正常打开、受信任凭据出现该根，并修复重复导出产生 `(1)` 副本）；同日通知栏「停止全部」改为标准 `MediaStyle` 紧凑按钮
    （`setShowActionsInCompactView(0)`，折叠态直接显示电源图标按钮，`uiautomator` 节点 `action0` / `content-desc=停止全部`），
    用户 22:18 点击实测日志 `通知栏停止全部：停了 1 个会话`、摘要变「正在运行 0 / 31 条服务」；**A-17 动作点击通过**，
    `gradlew :app:testDebugUnitTest :app:assembleDebug` 通过。**剩余真机 / 人工项：无**。
    ① 安卓端 HTTPS 本地 TLS 终止通过；② A2.1 应用转发通过；③ 设置页装根引导通过；④ 手机端域名访问（C 档 DNS）2026-12-21 用户拍板**放弃**（决策 `0006-mobile-drop-domain-access.md`）。
  提交：以上全部改动 2026-12-21 收尾已按用户指示提交并推送 `github/main`。
  Android 发版：2026-12-22 起随 v0.6.0 Release 发布 `Threadline_0.6.0_arm64.apk`（版本号与桌面统一，
  仓库内公开密钥签名，决策 `0007-android-public-signing-key.md`）；旧 debug 签名测试包需先卸载。
  通知实现注意（2026-12-21）：HyperOS 会把带自定义 `contentView` 的通知折叠进「更多通知」且 Android 17 SystemUI
  校验自定义视图需含 `notification_main_column`（否则丢弃），不要回头改自定义布局；紧凑按钮图标由系统统一着色，
  矢量填充色与 `Notification.Builder.setColor` 均不生效（实测白 / 红 `<path>` 与红色 `color` 渲染同为系统浅蓝紫），
  保留红色矢量只为不强制着色的 ROM。
  spike 的裸表单（`SpikeActivity` / `WebSpikeActivity`）只是验证工具，不得当作产品界面依据。
  桌面侧并行先解决"安全软件白名单"（否则面板无法连外部 SSH），其余按「待办」逐条验证。
- **可观测性 / 日志（2026-11-24 五项全部落地）**：① 核心日志落盘——自写
  `foundation::logging`（本地日期 `core-<YYYY-MM-DD>.log`，保留 7 天，stdout 双写，写失败静默降级）；
  ② 关键操作打点（隧道启停/退避/重连/主机密钥、分享与取包、配置包 open/preview/apply、接口层 ≥400
  ——路径不含 query）；③ `agent.log` 行首本地时间、1 MB 轮转保留 3 份、`rendering` 降为 debug
  （`THREADLINE_AGENT_DEBUG=1` 才写）；④ 日志页拆「核心 / 助手」来源 + 文件选择（核心按日期、助手按轮转位次）
  + 一键导出（全部保留日志合并为 `threadline-logs-<时间戳>.txt`，系统保存框）。读取与导出由助手直接读
  `<data-dir>/logs`（**核心起不来也能导**），核心 `/logs` 改为只认 `core-*.log`，不再误把 `agent.log` 当核心日志。
  冒烟：`scripts/smoke-logging.ps1`（6 项，含 `/logs` 只读核心日志）。
  **⑤ 安卓（同日落地）**：核心在 `tl_mobile::init` 装只写文件的 tracing（`logging::init_file`，固定 info，
  目录 `<data-dir>/logs`）；`clock::now_local()` 的安卓分支走 `localtime_r`（系统时区，日志按本地日期切）；
  App 侧 `mobile-YYYY-MM-DD.log` 与核心同目录（`LogFiles` 纯件 + `TlLog`，7 天保留、写失败吞掉）；
  设置 → 诊断 → 日志页：核心 / App 双来源、文件 / 行数、3 秒刷新、导出一份 txt
  （核心旧→新 + App 旧→新，每段 `===== 文件名 =====`，单文件 4 MB 截断），落 `cacheDir/log-export/`
  经 FileProvider 走系统分享。真机点检见 `docs/TESTPLAN.md` 第十三节 A-41…A-47。
- **门禁范围提醒**：`scripts/verify.ps1` 自 2026-12-18 起已含安卓四关（debug-only 静态隔离、`cargo ndk`、
  `gradlew :app:testDebugUnitTest`、msocheck R7）；`assembleDebug` / `assembleRelease` 仍需手动跑（release 未签名）。
- **门禁偶发（待观察）**：2026-11-24 一次 `cargo test --workspace` 报 core「317 通过 / 1 失败」，
  随后连跑 9 次（含 6 次单跑 `tl-core`）全绿，未复现；怀疑并行端口 / 时序。再现时把失败测试名与
  日志（`tmp/logs/`）补进本条，别当没事发生。
- **拍板记录**：
  - 2026-11-24：**安卓日志与核心同目录、核心日志只写文件**——安卓端核心没有 stdout 接管者
    （`fmt().init()` 只在桌面 `main.rs` 里），所以 `tl_mobile::init` 调 `logging::init_file` 只装文件层；
    目录用 `<data-dir>/logs`（`filesDir/core/logs`），App 侧写 `mobile-YYYY-MM-DD.log`，与原 A4.3 计划里的
    `filesDir/logs/mobile-YYYYMMDD.log` 不同——导出要合成一份，同目录只需扫一处。核心日志级别固定 `INFO`、
    **不引 `EnvFilter`**（手机没有 `RUST_LOG`，正则会把 .so 撑大约 0.9 MiB）。安卓本地时间走
    `libc::localtime_r`（等价桌面 `GetLocalTime`），不走「Kotlin 传时区偏移」——少一处会漂移的跨语言口径。
    设计 `docs/plans/2026-11-24-observability-logging-design.md` §11。
  - 2026-11-24：**安卓日志导出走系统分享，不做 zip / 上传**——合并规则与桌面一致（核心旧→新、App 旧→新、
    每段 `===== 文件名 =====`、单文件 4 MB 截断），产物落 `cacheDir/log-export/`，经 `FileProvider`
    走 `ACTION_SEND`（微信 / 邮件 / 文件），不发网络、不申请存储权限。日志页读取与导出都不经过核心：
    核心起不来时正是最需要日志的时候。
  - 2026-11-24：**日志落盘自写、不引 `tracing-appender`**——官方 crate 的日切按 **UTC 午夜**，
    本机 UTC+8 要到早上 8 点才换文件，与「按本地时间排查」的目标直接冲突。改为
    `foundation::logging`：本地日期文件名、按天切、保留 7 天、写失败静默降级为仅 stdout；时间戳统一用
    `GetLocalTime`（核心与 agent 同一口径）。打点红线：**口令、密文、分享 path token、Bearer token 永不入日志**；
    接口层日志只记 path 不记 query（WS 令牌在 query 里）。完整设计见
    `docs/plans/2026-11-24-observability-logging-design.md`。
  - 2026-11-24：**日志界面与导出走助手，不改核心契约**——日志文件是共享的诊断产物、不是核心业务状态；
    核心起不来时 `/logs` 是死的，而那时恰恰最需要把日志发出去。于是助手直接读 `<data-dir>/logs`
    （纯文件名 + 形状白名单，只在 logs 目录下拼路径），核心 `/logs` 留给浏览器调试并顺手改为只认
    `core-*.log`（此前按修改时间挑最新，会把更活跃的 `agent.log` 当成核心日志）。导出 = 全部保留日志
    合并成一个 txt（旧→新、每段 `===== 文件名 =====`、系统保存框），不做 zip / 关键字过滤 / 级别热切换。
    详见设计 §10。
  - 2026-11-24：**配置包错误必须是 4xx，不是 500**——桌面端真核心端到端抓到的：`/mobile/preview` 与
    `/mobile/apply` 在口令打错时返回 `500 internal_error`（`open` 把 `BundleError` 擦成字符串，落进
    `ApiFailure::from` 的兜底）。改为**保留类型**（`BundleOpenError` + `open_error_code`）并在接口层映射
    **400**，`code` 与手机 `MobileError::ImportRejected` 同词；「没有可导出的服务器」「没有找到局域网地址」
    这两类**当前状态不满足**的失败映射 **409**。不做「继续靠消息关键词猜」，因为口令打错本来就该有类型。
  - 2026-11-24：**A1.5 扫码通道的四处决定**——① **取包走核心**：新增
    `share_lan::fetch_bytes`（`fetch` 改成它的 base64 包装）＋门面 `fetchShareBundle`，
    不在 Kotlin 里再写一套 HTTP，也不重复「只认私网 / 5 秒 / 4 MB / octet-stream / TLMB」判据；
    附带好处是明文请求不经过 WebView，`usesCleartextTraffic="false"` 不会挡它。
    ② **ML Kit 用 bundled 变体**（`com.google.mlkit:barcode-scanning`，模型进 APK）：
    unbundled 要走 Google Play Services 下载，国内 ROM 多数没有 GMS；代价是 debug APK
    15.47 → 27.11 MB，真机点检时确认安装与首次识别没有额外门槛。③ **扫码只做形状识别**
    （`http://` 开头 = 地址；归一化后 32 位 = 口令），私网合规与口令对错分别由核心与 GCM 认证判。
    ④ **包与口令任一到齐即自动解密**，同一组「包 + 口令」只试一次，换包或改口令才重试。
  - 2026-11-23：**A1.5 实作时的三处修正**——① 解密/合并放 `tl-core`（`foundation/bundle.rs` +
    `business/mobile_import.rs`），不按计划初稿放 `tl-mobile/src/import.rs`：门面禁止藏规则（A5 的 R7 会拦）；
    ② 「口令错」与「内容被改动」合并成 `AuthFailed`——GCM 认证只有一个结论，分开报是假信息，
    界面文案写成「口令不对，或文件已损坏」；③ 首版包**不带图标**（手机磁贴用首字），`BundleForward` 不加 `icon`。
  - 2026-11-19：**安卓端立项**——定位 B 档（App 内 `-L` + 内置 WebView，并让第三方 App 共用本地端口），
    不做 hosts / 域名 / 装根 / 自启；C 档（VpnService 只承载 DNS 的劫持）留作后续独立阶段。
    技术栈 = Kotlin + Compose + **复用 Rust 核心经 UniFFI**（理由：`windows-sys` 已收在 `cfg(windows)`、
    Win32 只在 4 个 foundation 文件、`russh` 用 `ring` 后端）；**不新增仓库**，同仓加 `android/` 与 `crates/tl-mobile`。
    安卓端不跑 HTTP 控制面（CAW 偏离，状态仍由核心独占）。先做 A0 三天 spike，失败退 sshj。
    设计见 `docs/plans/2026-11-19-android-client-design.md`，计划见 `docs/plans/2026-11-19-android-client-plan.md`
    （含环境准备 E1–E2：本机当前缺 JDK / SDK / NDK / android target / cargo-ndk）。
  - 2026-10-19：产品名 **Threadline / 引线**；工作区 `C:\my\threadline`，项目 `threadline`；二进制 `tl` / `tl-core` / `tl-agent`。
  - 2026-10-19：开机自启 = 一个开关（运行期可切，切开关不停正在跑的服务）；停止服务 = 现在退出且不影响自启；Wake 在核心缺失时拉起用户身份 Core（自启已开却起不来 → `stand_in_core`）。
  - 2026-10-19：v1 仅 `-L`；凭据 = 使用者填写的私钥内容/密码，machine-scope DPAPI，不读 `~\.ssh`。
  - 2026-10-19：方法论版本戳 CAW `41f698a` / 工作区 `f78fd6e` / MSO `5c432f9`。
  - 2026-11-12：**域名访问**（用户提出、参考 joyshare）——定为「hosts + 域名回环 IP 池」，
    不做 HTTP 正向代理、不做 SNI 分流、不做 MITM；hosts 写入需 UAC 提权，保存成功即视为成功、
    提权失败留横幅。设计见 `docs/plans/2026-11-12-domain-access-design.md`。
  - 2026-11-17：**域名共享**——同一个域名允许多条转发共用（`git.zly.m` 的 443 网页 + 22 SSH），
    唯一性只看 `(domain_host, local_port)`；hosts 一条域名一条映射，不再因域名重复而拒绝。
    设计文档新增 §4.5，原「一域名一个回环 IP」的独占语义作废。
  - 2026-11-17：**自启状态可读性**——「开机自启无效」的真因是**读不到**而不是没设置：用户身份的核心查询
    SYSTEM 任务被拒，代码把拒绝当成「不存在」。定为「查询失败要分找不到/读不到 + 读不到时用上次设置方向兜底」，
    不做「给任务加 SDDL 让普通用户可读」（要动 Win32 安全描述符，收益不如缓存方案）。
  - 2026-11-16：**服务器管理**（用户提出）——隧道卡片给一个「管理」入口，点进去是独立管理页；
    先做只读概览（系统/CPU/内存/负载/磁盘/流量/磁盘 IO/进程/容器），终端 / 文件 / 防火墙 / 网络 /
    服务等模块只留位置（核心给清单标 `planned`），写操作类模块逐个另立契约。
    不新建 SSH 连接（复用隧道会话），不落盘，不做 Windows 采集。
    设计见 `docs/plans/2026-11-16-server-admin-design.md`。
  - 2026-11-16：**应用页编辑模式**（用户提出）——四项全做：拖动磁贴改顺序/归属、磁贴改分组（含输新名建组）、
    组改名、组排序与空组。布局存核心（`TunnelDto.app_order` + `app_groups.json`），成员归属仍用转发自己的
    `group`；**转发逻辑一律不读布局**，改布局不动任何一条隧道。设计见
    `docs/plans/2026-11-16-app-page-edit-mode-design.md`。
  - 2026-11-13：**私有远端停止推送**——`git@git.zly.m:zlyuancn/threadline.git` 不再作为推送目标；
    用户改为从公共仓库同步代码。此后本仓只做本地 commit，AI 会话不得对该远端执行 push；
    何时与公共仓库对齐、是否重建历史由用户决定。
  - 2026-11-18：**本机访问**（用户提出）——把本机在跑的程序也接进域名访问，**不经过 SSH**。
    定为「本机 = 内置的、恒已连接的服务器条目」（`kind = local`，不落盘），它的转发走
    `Upstream::Direct`（直接连本机端口），入口的域名 / hosts / TLS 三格与远端完全共用；
    **入口侧不加任何特殊校验**（不限回环、不禁止同址），本机条目本身不可改、不可删、不可断开。
    「本机管理」里那套服务器管理（概览 / 容器）需要 SSH 会话，本机暂不提供。
    设计见 `docs/plans/2026-11-18-local-machine-access-design.md`。
  - 2026-11-18：**移除 `git.zly.m` 远程**——「不推送」还不够，它留在 remote 列表里会让
    `git status` 长期显示 `ahead N`，看起来像「有东西没推上去」，而真去推又会被拒
    （`Mirror Repository ... is read-only`）。现在 `git remote remove origin`，
    唯一远程是 `github`、`main` 跟踪 `github/main`，`status` 直接反映与真源的差异。
    镜像侧如何同步（Gitea 拉取周期等）由用户自行配置。

## 待确认（2026-10-21 收尾）

- [ ] **真实用户路径走一遍**：以普通权限（不提权）双击 `out\tl-agent.exe`，
      新建/编辑隧道、切换转发开关。此前所有验证都是在提权 shell 里做的，
      权限相关的问题（数据目录 ACL）正是因为这一点被掩盖了很久。
- [ ] **旧数据目录清理**：`C:\ProgramData\threadline` 已在首次启动时迁移到
      `C:\Users\Public\Threadline`（只补缺失、不覆盖），旧目录原样保留。
      确认新位置一切正常后可手工删除旧目录（含凭据，注意别误留）。
- [ ] **多人共用机器时收紧数据目录**：`%PUBLIC%` 给的是 `INTERACTIVE: Modify`，
      同机其他账户也能改配置、读 `credentials.dat`（DPAPI machine scope）。
      若要多用户环境，需 `/inheritance:r` 后只授 SYSTEM + 当前用户（会重新引入一次 UAC）。
- [x] **状态口径核对**（已定位并修，见 `DONE.md` 2026-10-21「会话掉线后的僵尸转发」）：
      不是 Backoff 的预期表现，是**监听循环只在"有人连进来"时才发现会话没了**，
      空闲时永远停在 `accept` 上，状态一直是 `Running`。
- [ ] **真机复现会话意外掉线**：拔网线 / 切飞行模式 30 秒再恢复，确认转发先变
      「已停止（SSH 会话已断开：转发已暂停）」、恢复后自动回到「运行中」，
      且恢复的是掉线前真在跑的那批（不看 auto_start）。当前只验证了显式断开路径。
