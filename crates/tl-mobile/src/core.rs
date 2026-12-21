//! 门面的运行核心：持有一个 `Services`（核心业务集合）与一条 tokio 运行时。
//!
//! **零业务规则**：能不能连、指纹要不要认、缺入口怎么办，全部由 `tl-core` 的 models 判定；
//! 这里只做三件事——装配、调用、把 `ServerDto` / `TunnelView` 映射成 UniFFI 值类型。
//!
//! 与桌面的差别只有「不跑 HTTP 控制面」：手机上没有第二个进程要用它，
//! 多一层 axum + token 只是开销与攻击面（见设计「对 CAW 的偏离」）。

use std::path::PathBuf;
use std::sync::{Arc, OnceLock};

use tl_core::business::Services;
use tl_core::models::credential::CredentialStore;
use tl_core::models::runtime::{new_instance_id, ProcessIdentity, RuntimeStore};
use tl_core::models::server::ServerStore;
use tl_core::models::tunnel::TunnelStore;
use tl_protocol::{EndpointKind, RunMode, ServerDto, TunnelState, TunnelView};

#[cfg(any(target_os = "android", test))]
use crate::api::KeystoreCipher;
use crate::api::{
    AppGroupInfo, BundleAppliedInfo, BundlePreviewInfo, EndpointSwitch, ForwardDraft, MobileError,
    ServerInfo, TunnelInfo,
};

/// 整个进程一个核心实例（安卓是单进程，没有第二个消费者）。
static CORE: OnceLock<Arc<CoreHandle>> = OnceLock::new();

/// 装配好的核心：运行时 + `Services` + 数据目录。
pub struct CoreHandle {
    runtime: tokio::runtime::Runtime,
    services: Arc<Services>,
    data_dir: PathBuf,
}

impl CoreHandle {
    fn new(data_dir: PathBuf) -> Result<Self, MobileError> {
        let runtime = tokio::runtime::Builder::new_multi_thread()
            .worker_threads(2)
            .enable_all()
            .thread_name("tl-core")
            .build()
            .map_err(|e| MobileError::Failed {
                reason: format!("tokio 运行时起不来：{e}"),
            })?;

        let credentials = Arc::new(CredentialStore::new(data_dir.join("credentials.dat")));
        let servers = Arc::new(ServerStore::new(
            data_dir.join("servers.json"),
            Arc::clone(&credentials),
        ));
        let tunnels = Arc::new(TunnelStore::new(
            data_dir.join("tunnels.json"),
            Arc::clone(&servers),
        ));
        let runtime_store = Arc::new(RuntimeStore::new(
            &data_dir,
            ProcessIdentity {
                instance_id: new_instance_id(),
                version: env!("CARGO_PKG_VERSION").to_string(),
                // 手机没有"开机自启的核心"这回事：永远算手动拉起。
                run_mode: RunMode::Manual,
                identity: "user:android".to_string(),
            },
        ));

        let services = Services::new(credentials, servers, tunnels, runtime_store, &data_dir);
        Ok(Self {
            runtime,
            services,
            data_dir,
        })
    }
}

fn core() -> Result<&'static Arc<CoreHandle>, MobileError> {
    CORE.get().ok_or_else(|| MobileError::Failed {
        reason: "核心还没初始化：先调 init(dataDir)".to_string(),
    })
}

/// 状态词与桌面同一份：直接在 `TunnelState` 上取 serde 名字，不手写字面量。
pub(crate) fn state_word(state: TunnelState) -> String {
    serde_json::to_value(state)
        .ok()
        .and_then(|v| v.as_str().map(str::to_string))
        .unwrap_or_else(|| "error".to_string())
}

fn mode_word(mode: EndpointKind) -> String {
    match mode {
        EndpointKind::Lan => "lan".to_string(),
        EndpointKind::Wan => "wan".to_string(),
    }
}

fn parse_mode(mode: &str) -> Result<EndpointKind, MobileError> {
    match mode {
        "lan" => Ok(EndpointKind::Lan),
        "wan" => Ok(EndpointKind::Wan),
        other => Err(MobileError::Failed {
            reason: format!("未知的网络位置：{other}（只能是 lan / wan）"),
        }),
    }
}

/// 某条服务器在某个位置上的入口，格式化成 `host:port` 给界面直接显示。
///
/// 和核心 `endpoint_for()` 同口径：`endpoints` 为空（旧配置 / 没带入口的包）时两种位置
/// 都用 `host:port`；配过入口但缺当前这条才算「没有这个位置的入口」，不静默回退。
fn endpoint_text(server: &ServerDto, kind: EndpointKind) -> Option<String> {
    if server.endpoints.is_empty() {
        return Some(format!("{}:{}", server.host, server.port));
    }
    server
        .endpoints
        .iter()
        .find(|endpoint| endpoint.kind == kind)
        .map(|endpoint| format!("{}:{}", endpoint.host, endpoint.port))
}

fn to_server_info(server: &ServerDto) -> ServerInfo {
    ServerInfo {
        id: server.id.clone(),
        name: server.name.clone(),
        // 枚举 → 字符串由门面负责；Kotlin 侧按字符串分支。
        kind: match server.kind {
            tl_protocol::ServerKind::Ssh => "ssh".to_string(),
            tl_protocol::ServerKind::Local => "local".to_string(),
        },
        host: server.host.clone(),
        port: server.port,
        username: server.username.clone(),
        enabled: server.enabled,
        needs_credential: server.needs_credential,
        session_error: server.session_error.clone(),
        host_key_fingerprint: server.host_key_fingerprint.clone(),
        endpoint_lan: endpoint_text(server, EndpointKind::Lan),
        endpoint_wan: endpoint_text(server, EndpointKind::Wan),
    }
}

fn to_tunnel_info(view: &TunnelView) -> TunnelInfo {
    let definition = &view.definition;
    TunnelInfo {
        id: definition.id.clone(),
        name: definition.name.clone(),
        server_id: definition.server_id.clone(),
        local_host: definition.local_host.clone(),
        local_port: definition.local_port,
        remote_host: definition.remote_host.clone(),
        remote_port: definition.remote_port,
        scheme: definition.scheme.clone(),
        state: state_word(view.status.state),
        last_error: view.status.last_error.clone(),
        in_app: definition.in_app,
        auto_start: definition.auto_start,
        app_order: definition.app_order,
        open_path: definition.open_path.clone(),
        note: definition.note.clone(),
        icon: definition.icon.clone(),
        group: definition.group.clone(),
        domain: definition.domain.clone(),
        remote_scheme: definition.remote_scheme.clone().unwrap_or_else(|| {
            if definition.scheme == "https" {
                "https".to_string()
            } else {
                "http".to_string()
            }
        }),
    }
}

fn to_core_draft(draft: ForwardDraft) -> tl_core::business::mobile_forward::ForwardDraft {
    tl_core::business::mobile_forward::ForwardDraft {
        server_id: draft.server_id,
        name: draft.name,
        scheme: draft.scheme,
        local_port: draft.local_port,
        remote_host: draft.remote_host,
        remote_port: draft.remote_port,
        domain: draft.domain,
        remote_scheme: draft.remote_scheme,
        open_path: draft.open_path,
        note: draft.note,
    }
}

// ─────────────────────── 导出给 Kotlin ───────────────────────

/// 把 UniFFI 回调适配成核心要的 [`tl_core::foundation::secret::KeystoreBridge`]。
///
/// 只在安卓构建与宿主测试里存在：桌面**不**用桥（那边是 DPAPI），
/// 但适配器本身是纯转发，宿主上能单测，改门面不必换机器。
#[cfg(any(target_os = "android", test))]
struct CipherBridge(Box<dyn KeystoreCipher>);

#[cfg(any(target_os = "android", test))]
impl tl_core::foundation::secret::KeystoreBridge for CipherBridge {
    fn seal(&self, plaintext: &[u8]) -> anyhow::Result<Vec<u8>> {
        self.0
            .seal(plaintext.to_vec())
            .map_err(|e| anyhow::anyhow!(e.to_string()))
    }

    fn open(&self, sealed: &[u8]) -> anyhow::Result<Vec<u8>> {
        self.0
            .open(sealed.to_vec())
            .map_err(|e| anyhow::anyhow!(e.to_string()))
    }
}

/// 装上安卓端加解密桥（Kotlin 的 `KeystoreCipher`）。
///
/// **必须在 `init` 之前**调：凭据文件的读写都经它，装晚了 `init` 会直接报错。
#[cfg(target_os = "android")]
#[uniffi::export]
pub fn install_keystore(cipher: Box<dyn KeystoreCipher>) -> Result<(), MobileError> {
    if tl_core::foundation::secret::keystore_installed() {
        // 重复安装等于换主密钥：旧密文再也解不开，不能悄悄接受。
        return Err(MobileError::Failed {
            reason: "Keystore 桥已经装过了，不能再换".to_string(),
        });
    }
    if !tl_core::foundation::secret::install_keystore(Box::new(CipherBridge(cipher))) {
        return Err(MobileError::Failed {
            reason: "Keystore 桥装不上（已被别的线程占了）".to_string(),
        });
    }
    Ok(())
}

/// 初始化核心：建数据目录、装配 `Services`。**幂等**，重复调用不做任何事。
#[uniffi::export]
pub fn init(data_dir: String) -> Result<(), MobileError> {
    if CORE.get().is_some() {
        return Ok(());
    }
    // 安卓：没有 Keystore 桥就没有凭据加密，早失败比等第一次存密码才炸清楚。
    #[cfg(target_os = "android")]
    if !tl_core::foundation::secret::keystore_installed() {
        return Err(MobileError::Failed {
            reason: "先调 installKeystore(cipher) 再 init(dataDir)：手机没有它就无法加密凭据"
                .to_string(),
        });
    }
    let dir = PathBuf::from(data_dir);
    std::fs::create_dir_all(&dir).map_err(|e| MobileError::Failed {
        reason: format!("数据目录不可用（{}）：{e}", dir.display()),
    })?;
    // 安卓的 stdout 不接 logcat：核心日志只写文件，目录与桌面同一布局（`<data-dir>/logs`）。
    tl_core::foundation::logging::init_file(&dir.join("logs"));
    let handle = CoreHandle::new(dir)?;
    tracing::info!(dir = %handle.data_dir.display(), "核心已启动（安卓）");
    // 并发调 init 时后到的那个会被丢弃：它没有副作用（只是装配），不值得报错。
    let _ = CORE.set(Arc::new(handle));
    Ok(())
}

/// 核心现在用哪个数据目录（界面「导出日志」之类要显示）。
#[uniffi::export]
pub fn data_dir() -> Result<String, MobileError> {
    Ok(core()?.data_dir.to_string_lossy().to_string())
}

/// 本地网关根证书（PEM）。内置浏览器用它校验本地 TLS 终止签出的叶子证书。
#[uniffi::export]
pub fn gateway_root_pem() -> Result<String, MobileError> {
    core()?
        .services
        .gateway
        .root_pem()
        .map_err(|e| MobileError::Failed {
            reason: e.to_string(),
        })
}

/// 服务器（= 隧道）列表。手机上只读，配置只能从导入通道进来。
#[uniffi::export]
pub fn list_servers() -> Result<Vec<ServerInfo>, MobileError> {
    let handle = core()?;
    let list = handle
        .services
        .servers
        .list()
        .map_err(|e| MobileError::Failed {
            reason: e.to_string(),
        })?;
    Ok(list.items.iter().map(to_server_info).collect())
}

/// 服务（= 端口转发）列表，带运行状态。
#[uniffi::export]
pub fn list_tunnels() -> Result<Vec<TunnelInfo>, MobileError> {
    let handle = core()?;
    let list = handle
        .services
        .tunnels
        .list()
        .map_err(|e| MobileError::Failed {
            reason: e.to_string(),
        })?;
    Ok(list.items.iter().map(to_tunnel_info).collect())
}

/// 应用分组清单（顺序与桌面端一致；导入配置包时随包更新）。
#[uniffi::export]
pub fn list_app_groups() -> Result<Vec<AppGroupInfo>, MobileError> {
    let handle = core()?;
    let list = handle
        .services
        .tunnels
        .app_groups()
        .map_err(|e| MobileError::Failed {
            reason: e.to_string(),
        })?;
    Ok(list
        .items
        .into_iter()
        .map(|group| AppGroupInfo {
            name: group.name,
            order: group.order,
        })
        .collect())
}

/// 启动一条服务。已在跑时幂等（规则在核心的状态机里）。
#[uniffi::export]
pub fn start_tunnel(id: String) -> Result<(), MobileError> {
    let handle = core()?;
    handle
        .runtime
        .block_on(handle.services.start_tunnel(&id))
        .map_err(|e| MobileError::Failed {
            reason: e.to_string(),
        })
}

/// 停止一条服务。
#[uniffi::export]
pub fn stop_tunnel(id: String) -> Result<(), MobileError> {
    let handle = core()?;
    handle
        .runtime
        .block_on(handle.services.stop_tunnel(&id))
        .map_err(|e| MobileError::Failed {
            reason: e.to_string(),
        })
}

/// 在已有服务器下新建一条应用转发；返回核心生成的转发 id。
#[uniffi::export]
pub fn create_forward(draft: ForwardDraft) -> Result<String, MobileError> {
    let handle = core()?;
    tl_core::business::mobile_forward::create(&handle.services, to_core_draft(draft)).map_err(|e| {
        MobileError::Failed {
            reason: e.to_string(),
        }
    })
}

/// 编辑一条应用转发（所属服务器不可更换）。
#[uniffi::export]
pub fn update_forward(id: String, draft: ForwardDraft) -> Result<(), MobileError> {
    let handle = core()?;
    handle
        .runtime
        .block_on(tl_core::business::mobile_forward::update(
            &handle.services,
            &id,
            to_core_draft(draft),
        ))
        .map_err(|e| MobileError::Failed {
            reason: e.to_string(),
        })
}

/// 删除一条应用转发（先停监听再删配置，不动服务器与其它服务）。
#[uniffi::export]
pub fn remove_forward(id: String) -> Result<(), MobileError> {
    let handle = core()?;
    handle
        .runtime
        .block_on(tl_core::business::mobile_forward::remove(
            &handle.services,
            &id,
        ))
        .map_err(|e| MobileError::Failed {
            reason: e.to_string(),
        })
}

/// 会话级开关：启用/停用一台服务器的 SSH 会话（= 桌面「隧道」的启用开关）。
///
/// 启用时核心建会话并恢复 `auto_start` 的转发，返回恢复启动的转发条数；
/// 停用时断开会话、连带停止名下转发。首次连接失败会报错，但意图已落盘、keeper 继续退避重试。
#[uniffi::export]
pub fn set_server_enabled(server_id: String, enabled: bool) -> Result<u32, MobileError> {
    let handle = core()?;
    handle
        .runtime
        .block_on(handle.services.set_server_enabled(&server_id, enabled))
        .map(|started| started as u32)
        .map_err(|e| MobileError::Failed {
            reason: e.to_string(),
        })
}

/// 安卓端的进程启动编排：接上状态广播桥，并按用户意图恢复已启用的会话与 `auto_start` 服务。
///
/// 异步执行、立刻返回：首次连接可能等上几秒超时，不能卡住界面启动。
/// 恢复过程中的状态变化会经 `CoreListener::changed()` 推回界面。
#[uniffi::export]
pub fn startup_restore() -> Result<(), MobileError> {
    let handle = core()?;
    let services = Arc::clone(&handle.services);
    handle.runtime.spawn(async move {
        let failures = services.on_mobile_startup().await;
        for (id, reason) in &failures {
            tracing::warn!(server = %id, reason = %reason, "启动恢复失败");
        }
        tracing::info!(failures = failures.len(), "启动恢复完成");
    });
    Ok(())
}

/// 解除导入：删掉一台从配置包导入的服务器（连同名下服务、会话与只被它引用的本地凭据）。
///
/// 规则全在核心 `business::mobile_import::remove_imported`；门面只做调用与错误映射。
#[uniffi::export]
pub fn remove_server(server_id: String) -> Result<(), MobileError> {
    let handle = core()?;
    handle
        .runtime
        .block_on(tl_core::business::mobile_import::remove_imported(
            &handle.services,
            &server_id,
        ))
        .map_err(|e| MobileError::Failed {
            reason: e.to_string(),
        })
}

/// 告诉核心「我现在在内网还是外网」：它会按新入口重连正在连着的会话。
///
/// 位置是**客户端偏好**（存手机本地），核心只在内存里记着。
#[uniffi::export]
pub fn set_endpoint_mode(mode: String) -> Result<EndpointSwitch, MobileError> {
    let handle = core()?;
    let kind = parse_mode(&mode)?;
    let result = handle
        .runtime
        .block_on(handle.services.set_endpoint_mode(kind))
        .map_err(|e| MobileError::Failed {
            reason: e.to_string(),
        })?;
    Ok(EndpointSwitch {
        mode: mode_word(result.mode),
        reconnected: result.reconnected as u32,
        failures: result
            .failed
            .into_iter()
            .map(|failure| format!("{}：{}", failure.name, failure.reason))
            .collect(),
    })
}

// ─────────────────────── 配置包导入（A1.5） ───────────────────────

/// 包错误 → 门面错误。`code` 给 Kotlin 分支用（不解析文案）。
fn bundle_error(err: tl_core::foundation::bundle::BundleError) -> MobileError {
    use tl_core::foundation::bundle::BundleError;
    let code = match err {
        BundleError::NotMobileBundle => "not_a_bundle",
        BundleError::UnsupportedVersion(_) => "newer_version",
        BundleError::AuthFailed => "auth_failed",
        BundleError::Corrupted => "corrupted",
    };
    MobileError::ImportRejected {
        code: code.to_string(),
        reason: err.to_string(),
    }
}

/// 解密只走核心的这一份实现：口令规范化（去连字符 / 大小写）与包格式两侧必须同口径。
fn open_document(
    bytes: &[u8],
    passphrase: &str,
) -> Result<tl_protocol::bundle::BundleDocument, MobileError> {
    tl_core::foundation::bundle::open(bytes, passphrase).map_err(bundle_error)
}

/// 解开配置包并算差异（**只读**，不落盘）。
///
/// 手机端只有这一条配置入口，所以「先预览再确认」不是可选项：覆盖不可撤销，
/// 用户必须在落盘前看到会动哪几台、哪几台正在用会被断开。
#[uniffi::export]
pub fn preview_bundle(
    bytes: Vec<u8>,
    passphrase: String,
) -> Result<BundlePreviewInfo, MobileError> {
    let handle = core()?;
    let document = open_document(&bytes, &passphrase)?;
    let preview = handle
        .services
        .mobile_preview(&document)
        .map_err(|e| MobileError::Failed {
            reason: e.to_string(),
        })?;
    Ok(BundlePreviewInfo {
        generated_at: preview.generated_at,
        app_version: preview.app_version,
        added: preview.added,
        replaced: preview.replaced,
        kept: preview.kept,
        disconnects: preview.disconnects,
        credentials: preview.credentials as u32,
    })
}

/// 确认后落盘：按 `server_id` 整体替换，包里没出现的服务器保留。
#[uniffi::export]
pub fn apply_bundle(bytes: Vec<u8>, passphrase: String) -> Result<BundleAppliedInfo, MobileError> {
    let handle = core()?;
    let document = open_document(&bytes, &passphrase)?;
    let result = handle
        .runtime
        .block_on(handle.services.mobile_apply(document))
        .map_err(|e| MobileError::Failed {
            reason: e.to_string(),
        })?;
    Ok(BundleAppliedInfo {
        added: result.added as u32,
        replaced: result.replaced as u32,
        kept: result.kept as u32,
        credentials: result.credentials as u32,
        renamed: result
            .renamed
            .into_iter()
            .map(|rename| format!("{} → {}", rename.from, rename.to))
            .collect(),
    })
}

// ─────────────────────── 局域网取包（A1.5 扫码通道） ───────────────────────

/// 从电脑给的局域网地址取回配置包（`http://192.168.x.x:port/s/<token>`）。
///
/// 判据全在核心 `share_lan::fetch_bytes`：只认私网 IPv4、路径必须是 `/s/…`、5 秒超时、
/// 4 MB 上限、只收 `application/octet-stream`、开头必须是 `TLMB`。门面只把字节原样交给
/// Kotlin——手机上再写一遍这些判据就会出现第二份口径。
///
/// 走核心而不是 Android 的 HTTP 客户端还有一个副作用：包体不经过 WebView，
/// `usesCleartextTraffic="false"` 也不会挡这条局域网明文请求。
#[uniffi::export]
pub fn fetch_share_bundle(address: String) -> Result<Vec<u8>, MobileError> {
    let handle = core()?;
    handle
        .runtime
        .block_on(tl_core::business::share_lan::fetch_bytes(&address))
        .map_err(|e| MobileError::Failed {
            reason: e.to_string(),
        })
}

/// 状态变更回调：核心内部广播（隧道状态、配置变化）统一转成一次 `changed()`。
#[uniffi::export(callback_interface)]
pub trait CoreListener: Send + Sync {
    /// 有东西变了，**重新拉一次** `list_servers` / `list_tunnels` 即可（不做增量）。
    fn changed(&self);
}

/// 订阅状态变更。重复调用会挂多条回调，调用方自己保证只订阅一次。
#[uniffi::export]
pub fn subscribe(listener: Box<dyn CoreListener>) -> Result<(), MobileError> {
    let handle = core()?;
    let mut changes = handle.services.subscribe();
    let listener = Arc::new(listener);
    handle.runtime.spawn(async move {
        // Lagged 也要通知：漏事件让界面整体重拉一次即可对齐；Closed（发送端没了）自然退出。
        while let Ok(()) | Err(tokio::sync::broadcast::error::RecvError::Lagged(_)) =
            changes.recv().await
        {
            listener.changed();
        }
    });
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::fs;

    fn temp_dir(tag: &str) -> PathBuf {
        let dir =
            std::env::temp_dir().join(format!("threadline-mobile-{tag}-{}", std::process::id()));
        let _ = fs::remove_dir_all(&dir);
        fs::create_dir_all(&dir).expect("dir");
        dir
    }

    /// 加解密适配器只是转发：明文进、密文出，错误原因原样带出去（Kotlin 侧据此提示）。
    #[test]
    fn cipher_bridge_forwards_and_keeps_the_reason() {
        use tl_core::foundation::secret::KeystoreBridge;

        struct Xor;
        impl KeystoreCipher for Xor {
            fn seal(&self, plaintext: Vec<u8>) -> Result<Vec<u8>, MobileError> {
                Ok(plaintext.iter().map(|b| b ^ 0x5a).collect())
            }

            fn open(&self, sealed: Vec<u8>) -> Result<Vec<u8>, MobileError> {
                Ok(sealed.iter().map(|b| b ^ 0x5a).collect())
            }
        }

        struct Broken;
        impl KeystoreCipher for Broken {
            fn seal(&self, _plaintext: Vec<u8>) -> Result<Vec<u8>, MobileError> {
                Err(MobileError::Failed {
                    reason: "Keystore 被锁".into(),
                })
            }

            fn open(&self, _sealed: Vec<u8>) -> Result<Vec<u8>, MobileError> {
                Err(MobileError::Failed {
                    reason: "Keystore 被锁".into(),
                })
            }
        }

        let bridge = CipherBridge(Box::new(Xor));
        let sealed = bridge.seal(b"pw").expect("seal");
        assert_ne!(sealed, b"pw", "密文不能等于明文");
        assert_eq!(bridge.open(&sealed).expect("open"), b"pw");

        let broken = CipherBridge(Box::new(Broken));
        let err = broken.seal(b"pw").expect_err("必须失败");
        assert!(err.to_string().contains("Keystore 被锁"), "{err}");
    }

    /// 没有配过入口的旧服务器：两种位置都回退 `host:port`（与核心 `endpoint_for()` 同口径）；
    /// 配过入口后缺哪条就是哪条没有，不能把另一条的地址冒充进来。
    #[test]
    fn endpoint_mapping_matches_core_fallback_rules() {
        let legacy = ServerDto {
            id: "srv_legacy".into(),
            name: "旧配置".into(),
            kind: tl_protocol::ServerKind::Ssh,
            host: "192.168.1.10".into(),
            port: 22,
            endpoints: Vec::new(),
            credential_id: String::new(),
            username: "dev".into(),
            credential_kind: tl_protocol::CredentialKind::Password,
            host_key_fingerprint: None,
            keepalive_secs: 30,
            enabled: false,
            session_error: None,
            needs_credential: false,
        };
        let info = to_server_info(&legacy);
        assert_eq!(info.endpoint_lan.as_deref(), Some("192.168.1.10:22"));
        assert_eq!(info.endpoint_wan.as_deref(), Some("192.168.1.10:22"));

        let mut only_wan = legacy.clone();
        only_wan.endpoints = vec![tl_protocol::ServerEndpoint {
            kind: EndpointKind::Wan,
            host: "203.0.113.7".into(),
            port: 30222,
        }];
        let info = to_server_info(&only_wan);
        assert_eq!(info.endpoint_lan, None, "只配了外网入口时内网就是没有");
        assert_eq!(info.endpoint_wan.as_deref(), Some("203.0.113.7:30222"));
    }

    /// 门面只做映射：这里验证「磁盘上的配置 → Kotlin 拿到的形状」这条链，
    /// 不测任何规则（规则在 `tl-core` 的模型里已有单测）。
    ///
    /// 只能有一个 `#[test]`：`CORE` 是进程级 `OnceLock`，init 只生效一次。
    #[test]
    fn facade_reads_the_data_dir_and_maps_records() {
        let dir = temp_dir("facade");

        let server = ServerDto {
            id: "srv_x".into(),
            name: "家里".into(),
            kind: tl_protocol::ServerKind::Ssh,
            host: "192.168.1.10".into(),
            port: 22,
            endpoints: vec![
                tl_protocol::ServerEndpoint {
                    kind: EndpointKind::Lan,
                    host: "192.168.1.10".into(),
                    port: 22,
                },
                tl_protocol::ServerEndpoint {
                    kind: EndpointKind::Wan,
                    host: "203.0.113.7".into(),
                    port: 30222,
                },
            ],
            credential_id: String::new(),
            username: "root".into(),
            credential_kind: tl_protocol::CredentialKind::Password,
            host_key_fingerprint: Some("SHA256:known".into()),
            keepalive_secs: 30,
            enabled: true,
            session_error: None,
            needs_credential: true,
        };
        let servers = tl_protocol::ServersFile {
            schema_version: tl_protocol::SCHEMA_VERSION,
            items: vec![server],
        };
        fs::write(
            dir.join("servers.json"),
            serde_json::to_vec(&servers).expect("servers json"),
        )
        .expect("write servers");

        // 用 JSON 建：其余字段全有 serde 默认值，手写结构体只会把测试和字段增减绑死。
        let tunnel: tl_protocol::TunnelDto = serde_json::from_value(serde_json::json!({
            "id": "fwd_x",
            "name": "面板",
            "server_id": "srv_x",
            "local_host": "127.0.0.1",
            "local_port": 8123,
            "remote_host": "192.168.1.20",
            "remote_port": 80,
            "scheme": "http",
            "auto_start": false,
            "in_app": true,
            "app_order": 3
        }))
        .expect("tunnel fixture");
        let tunnels = tl_protocol::TunnelsFile {
            schema_version: tl_protocol::SCHEMA_VERSION,
            items: vec![tunnel],
        };
        fs::write(
            dir.join("tunnels.json"),
            serde_json::to_vec(&tunnels).expect("tunnels json"),
        )
        .expect("write tunnels");

        init(dir.to_string_lossy().to_string()).expect("init");

        // 本地网关根证书：内置浏览器靠它验本地 TLS 终止的叶子。
        let root_pem = gateway_root_pem().expect("gateway root pem");
        assert!(
            root_pem.contains("BEGIN CERTIFICATE"),
            "网关根应是 PEM 证书：{root_pem}"
        );

        // 安卓日志装配：核心日志落到 `<data-dir>/logs/core-<今天>.log`（本地日期）。
        // 手机上没有 stdio 接管者，文件是唯一证据链，所以这一条必须在装配时就成立。
        let now = tl_core::foundation::clock::now_local();
        let log_name = tl_core::foundation::logging::file_name(now.year, now.month, now.day);
        let log_text =
            fs::read_to_string(dir.join("logs").join(&log_name)).expect("核心日志文件应已生成");
        assert!(
            log_text.contains("核心已启动"),
            "启动行必须写进日志文件：{log_text}"
        );

        let servers = list_servers().expect("list servers");
        let home = servers
            .iter()
            .find(|s| s.id == "srv_x")
            .expect("srv_x 必须在列表里");
        assert_eq!(home.kind, "ssh");
        assert_eq!(home.endpoint_lan.as_deref(), Some("192.168.1.10:22"));
        assert_eq!(home.endpoint_wan.as_deref(), Some("203.0.113.7:30222"));
        assert!(home.needs_credential, "导入来的连接要能被标成待填");
        // 桌面多一个内置「本机」条目；手机上没有它（`LOCAL_SUPPORTED = cfg!(windows)`）。
        assert_eq!(
            servers.iter().any(|s| s.kind == "local"),
            cfg!(windows),
            "本机条目只应在桌面上出现"
        );

        let tunnels = list_tunnels().expect("list tunnels");
        assert_eq!(tunnels.len(), 1);
        assert_eq!(tunnels[0].state, "stopped", "还没启动就是 stopped");
        assert_eq!(tunnels[0].app_order, 3);

        // 会话级开关：门面透传核心的 `set_server_enabled`（导入后 enabled=false 要靠它手动开）。
        // 不存在的服务器按 Failed 传出去；这里只验「关闭」——不建会话、不碰网络。
        let missing = set_server_enabled("srv_missing".into(), true).expect_err("不存在的服务器");
        assert!(matches!(missing, MobileError::Failed { .. }), "{missing}");
        set_server_enabled("srv_x".into(), false).expect("关闭会话只落意图");
        let disabled = list_servers().expect("list after disable");
        let x = disabled.iter().find(|s| s.id == "srv_x").expect("srv_x");
        assert!(!x.enabled, "会话开关要落到核心的 enabled 标志");

        // 切位置：没有连着任何会话，所以只是记下位置。
        let switched = set_endpoint_mode("wan".into()).expect("switch");
        assert_eq!(switched.mode, "wan");
        assert_eq!(switched.reconnected, 0);
        assert!(switched.failures.is_empty());
        assert!(set_endpoint_mode("auto".into()).is_err(), "位置只有两态");

        // ── 配置包：门面 → 核心 → 落盘（两条通道共用这一条路径） ──
        // 解密与合并都在 `tl-core`；这里只验「映射没丢东西、错误分类能传出去」。
        let document = tl_protocol::bundle::BundleDocument {
            kind: tl_protocol::bundle::BUNDLE_KIND.to_string(),
            schema_version: 1,
            generated_at: "2026-11-23T10:12:00+08:00".to_string(),
            app_version: "0.4.2".to_string(),
            servers: vec![tl_protocol::bundle::BundleServer {
                id: "srv_office".to_string(),
                name: "公司".to_string(),
                host: "127.0.0.1".to_string(),
                port: 1,
                endpoints: Vec::new(),
                username: "dev".to_string(),
                credential_kind: tl_protocol::CredentialKind::Password,
                keepalive_secs: 30,
                host_key_fingerprint: Some("SHA256:office".to_string()),
                credential_id: Some("cred_pkg".to_string()),
                forwards: vec![tl_protocol::bundle::BundleForward {
                    id: "fwd_grafana".to_string(),
                    name: "监控".to_string(),
                    local_host: "127.0.0.1".to_string(),
                    local_port: 9300,
                    remote_host: "10.0.0.8".to_string(),
                    remote_port: 3000,
                    scheme: "http".to_string(),
                    domain: String::new(),
                    remote_scheme: None,
                    rewrite_http_headers: false,
                    header_rewrite: Default::default(),
                    open_path: String::new(),
                    note: String::new(),
                    group: String::new(),
                    in_app: true,
                    auto_start: false,
                    app_order: None,
                    icon: String::new(),
                }],
            }],
            credentials: vec![tl_protocol::bundle::BundleCredential {
                id: "cred_pkg".to_string(),
                kind: tl_protocol::CredentialKind::Password,
                username: "dev".to_string(),
                secret: "pw".to_string(),
                passphrase: None,
            }],
            app_groups: Vec::new(),
        };
        const PASS: &str = "A7K3QM2X9PBD4H6R8T2VW5YZ3C7N4M6Q";
        let bytes = tl_core::foundation::bundle::seal(&document, PASS).expect("seal");

        // 口令规范化也在核心：手机上粘进来的形态不可控（连字符 / 小写）。
        let preview = preview_bundle(
            bytes.clone(),
            "a7k3-qm2x-9pbd-4h6r-8t2v-w5yz-3c7n-4m6q".into(),
        )
        .expect("preview");
        assert_eq!(preview.added, vec!["公司".to_string()]);
        assert!(preview.replaced.is_empty());
        assert_eq!(preview.credentials, 1);
        assert!(
            preview.kept.iter().any(|name| name == "家里"),
            "包里没出现的本地服务器必须保留"
        );

        let rejected = preview_bundle(bytes.clone(), "WRONG".into()).expect_err("错口令必须失败");
        assert!(
            matches!(rejected, MobileError::ImportRejected { ref code, .. } if code == "auth_failed"),
            "错误分类要能传到 Kotlin：{rejected}"
        );

        let applied = apply_bundle(bytes, PASS.into()).expect("apply");
        assert_eq!(applied.added, 1);
        assert_eq!(applied.credentials, 1);
        assert!(applied.renamed.is_empty());
        let after = list_servers().expect("list after import");
        assert!(after.iter().any(|s| s.id == "srv_office"));
        let tunnels_after = list_tunnels().expect("tunnels after import");
        assert!(tunnels_after.iter().any(|t| t.name == "监控"));

        // ── 扫码通道的取包（A1.5）：判据在核心，门面只搬字节 ──
        // 三种错地址都在发出网络请求之前就被拒，所以这条测试不依赖网络。
        for address in [
            "https://192.168.1.5:1234/s/token",
            "http://8.8.8.8:1234/s/token",
            "http://192.168.1.5:1234/other/token",
        ] {
            let failed = fetch_share_bundle(address.into()).expect_err(address);
            assert!(
                matches!(failed, MobileError::Failed { .. }),
                "{address} 必须按 Failed 传出去：{failed}"
            );
        }

        // ── 扫码通道端到端（宿主替代真机）：真分享服务 → 门面取包 → 口令 → 解密预览 ──
        //
        // 手机上「扫地址码 → 取包 → 扫口令码 → 自动解密」这条链，除了相机与界面，
        // 全部是这里跑的这些调用。真机只剩相机权限、扫码识别与界面观感。
        let handle = core().expect("core");
        let started = handle
            .runtime
            .block_on(handle.services.share.start(&handle.services, false))
            .expect("分享服务起不来：本机需要一个私网地址（192.168 / 10 / 172.16-31）");
        assert!(
            started.passphrase.is_none(),
            "地址态屏幕上不能有口令（两段式）"
        );
        assert!(
            started.address.starts_with("http://"),
            "{}",
            started.address
        );

        let fetched = fetch_share_bundle(started.address.clone()).expect("门面取包");
        assert_eq!(&fetched[..4], b"TLMB", "取回来的必须是加密包");
        assert!(fetched.len() > 32);

        // 地址被取走一次 → 电脑端切口令态。手机上第二段扫的就是这个口令。
        let flipped = handle.services.share.status();
        let passphrase = flipped.passphrase.expect("口令态必须给口令");
        let shared = preview_bundle(fetched, passphrase).expect("取回来的包必须能解开");
        assert!(
            shared
                .added
                .iter()
                .chain(shared.replaced.iter())
                .any(|name| name == "家里"),
            "包里应有本机的服务器：{:?} / {:?}",
            shared.added,
            shared.replaced
        );

        // 一次性地址：再取一次要说「已失效」，不是让界面转圈。
        let reused = fetch_share_bundle(started.address).expect_err("地址只能用一次");
        let reason = reused.to_string();
        assert!(
            reason.contains("失效") || reason.contains("使用过"),
            "复用地址应说明已失效：{reason}"
        );
        handle.services.share.stop();

        // ── 解除导入（A2）：服务器、名下服务与只被它引用的凭据一起删掉 ──
        let handle = core().expect("core");
        let creds_before = handle
            .services
            .credentials
            .list()
            .expect("credentials")
            .items
            .len();
        remove_server("srv_office".into()).expect("remove imported");
        let remaining = list_servers().expect("list after remove");
        assert!(
            !remaining.iter().any(|s| s.id == "srv_office"),
            "服务器要删掉"
        );
        let tunnels_left = list_tunnels().expect("tunnels after remove");
        assert!(
            !tunnels_left.iter().any(|t| t.server_id == "srv_office"),
            "名下服务要一起删掉"
        );
        let creds_after = handle
            .services
            .credentials
            .list()
            .expect("credentials")
            .items
            .len();
        assert_eq!(
            creds_after,
            creds_before - 1,
            "只被它引用的本地凭据要一起清掉"
        );
        let missing = remove_server("srv_missing".into()).expect_err("不存在的服务器");
        assert!(matches!(missing, MobileError::Failed { .. }), "{missing}");

        // ── 应用转发增删改（A2.1）：挂到已有服务器，不碰服务器 / 凭据写接口 ──
        let new_forward = create_forward(ForwardDraft {
            server_id: "srv_x".into(),
            name: "手机新建".into(),
            scheme: "http".into(),
            local_port: 18080,
            remote_host: "192.168.1.30".into(),
            remote_port: 3000,
            domain: String::new(),
            remote_scheme: "auto".into(),
            open_path: "/admin".into(),
            note: "手机".into(),
        })
        .expect("create forward");
        let created = list_tunnels()
            .expect("tunnels")
            .into_iter()
            .find(|t| t.id == new_forward)
            .expect("new forward in list");
        assert_eq!(created.name, "手机新建");
        assert_eq!(created.local_port, 18080);
        assert_eq!(created.remote_scheme, "http");
        assert!(created.in_app, "手机新建的应用转发固定出现在应用页");

        update_forward(
            new_forward.clone(),
            ForwardDraft {
                server_id: "srv_x".into(),
                name: "手机改".into(),
                scheme: "https".into(),
                local_port: 18443,
                remote_host: "192.168.1.30".into(),
                remote_port: 443,
                domain: "Home.Example.com".into(),
                remote_scheme: "http".into(),
                open_path: "/".into(),
                note: "改过".into(),
            },
        )
        .expect("update forward");
        let edited = list_tunnels()
            .expect("tunnels")
            .into_iter()
            .find(|t| t.id == new_forward)
            .expect("edited forward in list");
        assert_eq!(edited.name, "手机改");
        assert_eq!(edited.scheme, "https");
        assert_eq!(edited.remote_scheme, "http");
        assert_eq!(edited.domain, "home.example.com");
        assert_eq!(edited.local_port, 18443);

        remove_forward(new_forward.clone()).expect("remove forward");
        assert!(
            !list_tunnels()
                .expect("tunnels")
                .iter()
                .any(|t| t.id == new_forward),
            "删除后不应再出现在列表"
        );

        // 启动恢复：没有启用的会话时不碰网络，直接返回。
        startup_restore().expect("startup restore");

        let _ = fs::remove_dir_all(&dir);
    }
}
