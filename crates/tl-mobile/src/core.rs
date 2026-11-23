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
use crate::api::{EndpointSwitch, MobileError, ServerInfo, TunnelInfo};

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
fn endpoint_text(server: &ServerDto, kind: EndpointKind) -> Option<String> {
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
    let handle = CoreHandle::new(dir)?;
    // 并发调 init 时后到的那个会被丢弃：它没有副作用（只是装配），不值得报错。
    let _ = CORE.set(Arc::new(handle));
    Ok(())
}

/// 核心现在用哪个数据目录（界面「导出日志」之类要显示）。
#[uniffi::export]
pub fn data_dir() -> Result<String, MobileError> {
    Ok(core()?.data_dir.to_string_lossy().to_string())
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

        // 切位置：没有连着任何会话，所以只是记下位置。
        let switched = set_endpoint_mode("wan".into()).expect("switch");
        assert_eq!(switched.mode, "wan");
        assert_eq!(switched.reconnected, 0);
        assert!(switched.failures.is_empty());
        assert!(set_endpoint_mode("auto".into()).is_err(), "位置只有两态");

        let _ = fs::remove_dir_all(&dir);
    }
}
