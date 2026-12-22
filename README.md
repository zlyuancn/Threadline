# Threadline · 引线

**把远端的服务，变成你本机的一个端口或一个域名。**

[![License](https://img.shields.io/badge/license-MIT-blue)](LICENSE)
[![Platform](https://img.shields.io/badge/platform-Windows%2010%2F11%20%7C%20Android%208%2B-lightgrey)](#从源码构建)
[![Release](https://img.shields.io/github/v/release/zlyuancn/Threadline?include_prereleases&sort=semver)](https://github.com/zlyuancn/Threadline/releases)

> 首次运行会被 SmartScreen 拦成「未知发布者」——安装包没有代码签名，点「更多信息 → 仍要运行」即可。请先用 `SHA256SUMS.txt` 核对文件。
> 安卓端随同一个 Release 发布：`Threadline_x.y.z_arm64.apk`（仅 arm64-v8a，Android 8.0+）。

![Threadline 应用页](docs/images/apps.png)

*应用页：转发按分组摆成磁贴，图标自动取自站点 favicon。每条隧道一条独立 SSH 会话，转发共用它。*

> 想一步一步学会每个功能，看 [使用指南](docs/guide/README.md)——从新建连接到域名 HTTPS、服务器管理、安卓端，逐个功能带截图教学。

---

## 它解决什么问题

**连内网面板**：家里的 Home Assistant、路由器、NAS 都在内网，没有公网入口。用 Threadline 后，本机 `https://ha.example.com` 直接打开，证书是本地签的，浏览器不报警。

**连数据库**：生产库只允许从跳板机访问。开一条转发，本机 `127.0.0.1:5432` 就是那个库，Navicat / DBeaver 照常填 `localhost`。

**连开发机**：`ssh -L` 每次要手敲七八个参数、断了要重连、开三个服务就是三行命令。Threadline 把这些存下来，点一下就开，断了自动重连。

---

## 功能

| | |
|---|---|
| **多隧道并行** | 每条隧道一条独立 SSH 会话，各自启停，互不影响；同一隧道下的转发共用这条会话，会话断开时一起挂起、一起恢复 |
| **内网 / 外网双入口** | 每台服务器分别填内网入口与外网入口（在家直连局域网、外出走公网映射）；侧栏「所有转发」行尾一键切换网络位置，切换后按新入口重建会话并自动恢复启用的转发 |
| **本机访问** | 本机在跑的程序也能有域名入口（`app.example.com` → `127.0.0.1:3000`）：侧栏内置一条「本机」，相当于一条已连上的隧道，不用为它建 SSH |
| **断线重连** | 退避重连，恢复后自动回到掉线前正在跑的那批转发 |
| **域名访问** | 一条转发额外获得 `127.0.0.2–254` 的回环域名入口，由 hosts 托管区块解析；同域名可多条转发共用回环地址、靠端口区分（网页 + SSH 同开） |
| **本地网关 CA** | HTTPS 按「本地协议 × 远端协议」三格处理：明文直通、本地终止解密、端到端透传；Web 转发可选「HTTP 头改写」细调 Host / X-Forwarded-* / Location / 自定义头 |
| **应用页** | 转发按分组摆放成磁贴，图标自动取站点 favicon，支持搜索；编辑模式可拖拽编排、新建 / 改名 / 删除分组，「打开后隐藏」让浏览器接手时面板自动收进托盘 |
| **开机自启** | 一个开关；开启后登录前就能连上（SYSTEM 计划任务） |
| **全局热键** | `Ctrl+Alt+T` 随时唤起面板，可改绑 |
| **纯 TCP** | RDP / SSH / MySQL / Redis 都是纯端口转发，只是默认端口不同 |
| **服务器管理** | 连上之后点「管理」看这台机器本身：概览（CPU / 内存 / GPU / 磁盘 / 网络实时读数）、**终端**（登录 shell，借隧道已有连接）、**容器管理**（列表 / 日志 / 启停 / 控制台）、**虚拟机**（libvirt 列表与生命周期操作）；文件、进程、防火墙等模块已留好位置 |
| **配置迁移** | 「隧道 + 转发」打包成 `.tlmobile` 加密包（Argon2id + AES-256-GCM）：导出到文件 / 从文件导入 / 从局域网地址导入 / 分享到局域网（地址 + 口令二维码，手机扫码即导）；不含密码与私钥，导入先预览再确认 |
| **日志** | 设置页双来源（核心 / 助手）切换、选文件与行数、一键导出合并 txt；核心日志按天落盘保留 7 天，密码与口令不写入日志 |
| **版本更新** | 设置页手动检查 + 启动后静默查一次，发现新版本才提示；下载带进度条、静默安装、自动重启，支持跳过此版本 |
| **安卓端** | 手机上的同一套 Rust 核心（`tl-core` 共享）：导入电脑导出的加密配置包（文件或扫二维码）、应用磁贴 / 隧道开关 / 设置三页、内置浏览器打开 `127.0.0.x` 回环地址并支持本地 HTTPS 终止、添加 / 编辑 / 删除应用转发、前台服务常驻与通知栏「停止全部」、后台保活引导、日志查看与导出。**限制**：只出 arm64-v8a 包、需 Android 8.0+；服务器与 SSH 隧道只能在电脑上建好后导入；手机端不做域名访问，只用 `127.0.0.x:<端口>`；同样只做 `-L` |

只有本地转发（`-L`）。**不做**远程转发（`-R`）、**不做** SOCKS5（`-D`）。

![所有转发](docs/images/forwards.png)

*每张卡片读作「本机这个入口 → 远端那个服务」，域名入口一键打开；行尾「内网 ⇄ 外网」开关切换当前网络位置。*

![服务器管理](docs/images/admin-overview.png)

*服务器管理 · 概览：CPU / 内存 / GPU 环卡与磁盘、网络实时读数；「终端」「容器管理」「虚拟机」模块同页可达。*

界面外观可换：12 套深浅主题，只改配色不动布局，关掉再开还是同一套。

![设置](docs/images/settings.png)

*设置页：外观、隧道管理、配置迁移、日志、版本更新等面板。*

---

## 30 秒上手

1. 从 [Releases](https://github.com/zlyuancn/Threadline/releases) 下载 `Threadline_x.y.z_x64-setup.exe`，双击安装。
2. 打开 **Threadline**，点「新建连接」填名称、内网 / 外网入口（至少一条）、用户名与凭据（密码或私钥）。
3. 首次连接会让你核对主机密钥指纹——**和终端里 `ssh` 显示的一致才点信任**。
4. 点「新建转发」，远端填 `127.0.0.1:8123`（以 Home Assistant 为例），本机填 `127.0.0.1:8123`。
5. 打开 <http://127.0.0.1:8123>。想用域名就再填一个「访问域名」——保存后若核心已有权限会自动写入 hosts，否则点横幅上的「写入 hosts」。

> 每个功能的详细教学（应用页编排、网络位置切换、服务器管理、域名 HTTPS、配置迁移、安卓端）见 [使用指南](docs/guide/README.md)。

**安卓端**：从 [Releases](https://github.com/zlyuancn/Threadline/releases) 下载 `Threadline_x.y.z_arm64.apk` 安装（需允许「安装未知来源应用」）。在电脑「设置 → 配置迁移」里「导出到文件」或「分享到局域网」，手机上打开 Threadline →「导入配置」选文件或扫二维码 → 自动/手动输入 32 位口令 → 预览差异并确认，回到「应用」页点磁贴即可用内置浏览器打开。旧版本机 debug 签名测试包需先卸载再装正式包。

---

## 它会改动你系统的什么

这是了解 Threadline 边界的唯一一处，建议读完再用。

| 动作 | 改了什么 | 何时发生 | 需要管理员 |
|---|---|---|---|
| 建立 SSH 连接 | 只出网，不写系统 | 点开隧道时 | 否 |
| 服务器管理概览 | 只在远端执行一条**只读**采集脚本（读 `/proc`、`df`、`ps`、`docker ps`），不写任何文件 | 点开管理页或点「刷新」时 | 否 |
| 域名访问 | `C:\Windows\System32\drivers\etc\hosts` 里的一个托管区块（`# >>> threadline domain access (managed) >>>`） | 点界面横幅上的「写入 hosts」时 | **是**（一次 UAC） |
| 域名访问的 HTTPS | 当前用户受信任根证书库里装一张 `Threadline Local Gateway CA` | 设置里点「装入信任库」 | 否（写 `HKCU`） |
| 域名访问 | `HKCU\...\Internet Settings\ProxyOverride` 追加域名（保留你已有条目） | 点界面横幅上的「同步」时 | 否 |
| 开机自启 | 计划任务 `ThreadlineCore`（SYSTEM）+ `HKCU\...\Run\Threadline` | 设置里打开开关 | **是**（一次 UAC） |

数据都在 `%PUBLIC%\Threadline`：

| 文件 | 内容 |
|---|---|
| `servers.json` / `tunnels.json` | 连接与转发配置（不含密码） |
| `credentials.dat` | 凭据（DPAPI machine scope 加密） |
| `control.json` | 控制面端口与令牌（每次启动轮换） |
| `gateway-ca\` | 本地 CA 根证书与私钥 |
| `logs\agent.log` | Agent 侧日志 |

> **这个目录同机其他账户可读写。** 产品定位是**单人使用的机器**，多人共用请勿使用——详见 [SECURITY.md](SECURITY.md)。

---

## 彻底卸载

安装器只删程序文件。要清干净，另做这 5 步：

```powershell
# 1. 计划任务
schtasks /delete /tn ThreadlineCore /f
# 2. 登录启动项
reg delete "HKCU\Software\Microsoft\Windows\CurrentVersion\Run" /v Threadline /f
# 3. 用户根证书：certmgr.msc → 受信任的根证书颁发机构 → 删除 "Threadline Local Gateway CA"
# 4. hosts：删掉 # >>> threadline domain access (managed) >>> 到 # <<< 之间的区块
# 5. 数据目录（含凭据与 CA 私钥，删前确认不再需要）
Remove-Item -Recurse -Force "$env:PUBLIC\Threadline"
```

---

## 与 `ssh -L` 比

| | `ssh -L` | Threadline |
|---|---|---|
| 配置 | 手敲参数或写 `~/.ssh/config` | 界面里存，点一下 |
| 多条并行 | 多个终端 / 多个 `-L` | 一个面板，各自开关 |
| 断线 | 会话结束，端口消失 | 自动重连，恢复原转发 |
| 域名 + HTTPS | 自己做 hosts 与证书 | 内置 hosts 托管 + 本地 CA |
| 开机自启 | 自己写服务 / 任务计划 | 一个开关 |
| 依赖 | OpenSSH | 自带 SSH 实现，不依赖系统 ssh |

---

## 架构

两个进程，加上一个编在 Agent 里的编排库：

```
┌──────────────────┐   HTTP + Bearer token    ┌──────────────┐
│     tl-agent     │ ───────────────────────► │   tl-core    │
│   托盘 / 面板    │   127.0.0.1:18921-19020  │ 隧道与转发   │
│ （含 tl-wake 库）│                          └──────┬───────┘
└──────────────────┘                                 │ SSH
                                                     ▼
                                              ┌──────────────┐
                                              │  远端 sshd   │
                                              └──────────────┘
```

- **`tl-core`**：无头常驻进程，持有 SSH 会话、转发监听、hosts 同步与本地 CA。可被 SYSTEM 拉起以支持「登录前自启」。
- **`tl-agent`**：Tauri 2 外壳，只做托盘与界面，是控制 API 的客户端，不碰业务状态。
- **`tl-wake`**：**不是独立进程**，是编进 `tl-agent` 的小库——核心缺失时按注册层拉起用户身份的 Core，避免「自启开了但核心没起来」。

分层约束由 `tools/msocheck` 强制：`foundation`（系统能力）/ `models`（状态与规则）/ `business`（编排）/ `interface`（HTTP 适配），`models` 不许碰 Win32、不许读盘、不许发网络请求。

---

## 从源码构建

**环境要求**：Windows 10 1809+ / 11、Rust stable（`Cargo.toml` 下限写 1.80，但未逐版实测，建议直接用最新 stable）、Node ≥ 22.12、pnpm 9（`packageManager` 已锁）、WebView2 Runtime。

```powershell
git clone https://github.com/zlyuancn/Threadline.git
cd Threadline

rustup component add rustfmt clippy
pnpm install

# 前端产物（Agent 编译期内嵌 dist，必须先构建）
pnpm build

# 核心：打包时会由 prebuild 自动重建，这里先手动跑一遍确认能编过
cargo build --release -p tl-core

# 安装包 → src-tauri/target/release/bundle/nsis/（src-tauri 自成 workspace）
# prebuild 会依次：重建 release 核心 → stage sidecar → pnpm build
pnpm tauri build
```

开发时：

```powershell
cargo test --workspace                # 核心测试
.\scripts\verify.ps1                  # 全量门禁（提交前必须绿，会自己补 sidecar 与 dist）
```

> **`pnpm dev` 不能单独用**：它只起 vite，所有请求仍然需要核心在跑并带上 token（开发态从 `localStorage` 的 `tl.token` 取，界面上没有输入入口）。想直接看桌面窗口，走 `pnpm build` → `cd src-tauri; cargo build` → 重启 `Threadline.exe`。`tauri dev` 未配置 `devUrl`，没有热更。
>
> **单独跑 Agent 测试**要先准备两个编译期产物：`pnpm build`（生成 `dist/`）与 `scripts/bundle-sidecars.ps1`（生成 `binaries/tl-core-*.exe`），否则 `tauri-build` 会直接失败。`verify.ps1` 已经替你做了这两步。

安卓端从源码构建（`android/` + `crates/tl-mobile`）：需要 JDK 17、Android SDK platform 35 / build-tools 35 / NDK `27.2.12479018`、`cargo-ndk 4.1.2`、Rust 目标 `aarch64-linux-android`；先 `cargo ndk -t arm64-v8a -o tmp/data/jniLibs build -p tl-mobile --release --lib`，再在 `android/` 下 `gradlew.bat :app:assembleRelease`（`verify.ps1` 会自动跑交叉编译与 Gradle 单测）。

---

## 常见问题

**杀软/EDR 拦截出网？** 部分企业安全软件会掐断未签名二进制的连接（表现为返回 403 网关页）。把安装目录加入白名单。

**装完提示「未知发布者」？** 未做代码签名，属预期。核对 `SHA256SUMS.txt` 后「更多信息 → 仍要运行」。

**写 hosts 失败？** 需要一次 UAC。取消后界面会出现「待提权」横幅，再点同步即可。

**端口被占用？** 本机端口冲突时换一个，或点右侧骰子随机取一个空闲端口。

**日志在哪？** 核心日志 `%PUBLIC%\Threadline\logs\core-YYYY-MM-DD.log`（按本地日期，保留 7 天），助手日志 `agent.log`（按 1 MB 轮转保留 3 份）；「设置 → 日志」里可切换两个来源并一键导出。

**Android 包怎么签名的？** 用仓库里公开的密钥（`android/signing/threadline-release.keystore`，口令见 `android/app/build.gradle.kts`）签名。它不是秘密，**只保证同包名版本能覆盖升级**，不能当作来源真伪凭据——请认准本仓库 Releases 下载并核对 `SHA256SUMS.txt`。密钥不会更换。

**卸载后还剩什么？** 见上面「彻底卸载」的 5 步。

---

## 安全与隐私

- 无遥测、无账号、无云端：所有配置只在本机。
- 控制面只监听 `127.0.0.1`，每次启动轮换 32 字节随机令牌，请求必须带 `Authorization: Bearer`。
- 凭据与 CA 私钥经 DPAPI 加密后落盘，不写明文。
- 提权入口（hosts 写入、ACL 修复、自启切换）的数据目录白名单是固定常量，不接受调用方指定。
- 本地 CA 只签「受管域名」的叶子证书，根带 `pathlen:0`。

已知限制与漏洞上报通道见 [SECURITY.md](SECURITY.md)。**多人共用一台机器不在支持范围。**

---

## 许可证

源码以 [**MIT**](LICENSE) 授权：可以自由使用、修改、分发、商用，也可以闭源集成，只需保留版权与许可声明。

第三方组件许可见 [THIRD_PARTY-NOTICES.md](THIRD_PARTY-NOTICES.md)。

> 0.3.0 及更早的版本是按 PolyForm Noncommercial 1.0.0 发布的，那几个版本不追溯；从 0.3.1 起改为 MIT。

---

## 致谢

- [Tauri](https://tauri.app/)、[Vue](https://vuejs.org/)、[Element Plus](https://element-plus.org/) —— 界面与外壳
- [russh](https://github.com/Eugeny/russh)、[rustls](https://github.com/rustls/rustls)、[rcgen](https://github.com/rustls/rcgen) —— SSH 与 TLS
- 灵感来自 `ssh -L` 与 joyshare 的入口/回源解耦思路
