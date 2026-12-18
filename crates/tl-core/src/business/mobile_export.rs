//! 配置包（`.tlmobile`）的**出包**：把本机配置组装成 `BundleDocument` 并加密。
//!
//! 包不区分收件人：手机首次接入与电脑之间搬家走的是同一个格式、同一条口令。
//!
//! 归属：**业务层**。拥有：包里放哪些服务器 / 服务、凭据怎么随包走、建议文件名。
//! 提供：`document`（只组装）/ `export`（组装 + 加密 + 口令）。
//! 允许调用：`models` 的只读查询、`foundation::bundle` 的对称加密。
//!
//! **凭据明文不出这个模块**：它进 `BundleDocument` 后立刻被 `seal` 加密，
//! 返回给接口层的只有密文字节与口令。核心从不把 `secret` 回显给界面。
//!
//! 两条通道（导出到文件 / 分享到局域网）都调 `export`：同一份包格式、同一套口令口径，
//! 「A 能解、B 解不开」这类问题只可能出现在格式升级时，不会出现在通道差异上。

use std::collections::HashSet;

use anyhow::{anyhow, bail, Result};
use base64::Engine;
use tl_protocol::bundle::{
    BundleCredential, BundleDocument, BundleForward, BundleServer, MobileExportRequest,
    MobileExportResult, BUNDLE_KIND,
};
use tl_protocol::ServerKind;

use crate::business::Services;
use crate::foundation::bundle as bundle_crypto;
use crate::foundation::clock;

/// 出包规模。界面用它说明「这次带了几台 / 几条服务 / 几条凭据」。
#[derive(Debug, Clone, Default, PartialEq, Eq)]
pub struct BundleStats {
    pub servers: usize,
    pub forwards: usize,
    pub credentials: usize,
}

/// 只组装文档，不加密（分享服务需要复用同一份明文去封不同口令）。
pub fn document(
    services: &Services,
    req: &MobileExportRequest,
) -> Result<(BundleDocument, BundleStats)> {
    // 内置「本机」永远不进包：它是每台机器自己的条目，导出去只会被导入端当成一条连不上的 SSH。
    // `list()` 保持文件顺序（侧栏顺序就存在这个顺序里），不再二次排序。
    let wanted: HashSet<&str> = req.server_ids.iter().map(String::as_str).collect();
    let servers: Vec<_> = services
        .servers
        .list()?
        .items
        .into_iter()
        .filter(|server| server.kind == ServerKind::Ssh)
        .filter(|server| wanted.is_empty() || wanted.contains(server.id.as_str()))
        .collect();
    if servers.is_empty() {
        bail!("没有可导出的服务器");
    }

    let available: HashSet<String> = servers.iter().map(|s| s.id.clone()).collect();
    let mut forwards: Vec<_> = services
        .tunnels
        .list()?
        .items
        .into_iter()
        .map(|view| view.definition)
        .filter(|forward| available.contains(&forward.server_id))
        .collect();
    // `sort_by_key` 是稳定排序：全为 0（旧配置没排过）时保持文件原顺序。
    forwards.sort_by_key(|forward| forward.app_order);

    let mut stats = BundleStats::default();
    let mut credentials: Vec<BundleCredential> = Vec::new();
    let mut out_servers: Vec<BundleServer> = Vec::with_capacity(servers.len());

    for server in servers {
        let mut credential_id = None;
        if req.include_credentials && !server.credential_id.trim().is_empty() {
            match services.credentials.material(&server.credential_id) {
                Ok(material) => {
                    // 包内 id 只用于与本条服务器关联；落地后会被核心重新生成。
                    let packaged_id = format!("cred_{}", server.id);
                    credentials.push(BundleCredential {
                        id: packaged_id.clone(),
                        kind: material.kind,
                        username: if material.username.trim().is_empty() {
                            server.username.clone()
                        } else {
                            material.username
                        },
                        secret: material.secret,
                        passphrase: material.passphrase,
                    });
                    credential_id = Some(packaged_id);
                    stats.credentials += 1;
                }
                Err(e) => {
                    // 登录材料读不出来不该让整包失败：其余服务器照常导出，
                    // 这一台在导入端会标成「待填」——比"导不出"更有用。
                    tracing::warn!(server = %server.id, "导出时读取登录材料失败：{e}");
                }
            }
        }

        let server_forwards: Vec<BundleForward> = forwards
            .iter()
            .filter(|forward| forward.server_id == server.id)
            .map(|forward| BundleForward {
                id: forward.id.clone(),
                name: forward.name.clone(),
                local_host: forward.local_host.clone(),
                local_port: forward.local_port,
                remote_host: forward.remote_host.clone(),
                remote_port: forward.remote_port,
                scheme: forward.scheme.clone(),
                domain: forward.domain.clone(),
                remote_scheme: forward.remote_scheme.clone(),
                rewrite_http_headers: forward.rewrite_http_headers,
                header_rewrite: forward.header_rewrite.clone(),
                open_path: forward.open_path.clone(),
                note: forward.note.clone(),
                group: forward.group.clone(),
                in_app: forward.in_app,
                auto_start: forward.auto_start,
                // 0 = 没排过：留空让导入端按数组顺序排，不要凭空造一个序号。
                app_order: (forward.app_order != 0).then_some(forward.app_order),
                icon: forward.icon.clone(),
            })
            .collect();
        stats.forwards += server_forwards.len();
        stats.servers += 1;

        out_servers.push(BundleServer {
            id: server.id,
            name: server.name,
            host: server.host,
            port: server.port,
            endpoints: server.endpoints,
            username: server.username,
            credential_kind: server.credential_kind,
            keepalive_secs: server.keepalive_secs,
            host_key_fingerprint: server.host_key_fingerprint,
            credential_id,
            forwards: server_forwards,
        });
    }

    let document = BundleDocument {
        kind: BUNDLE_KIND.to_string(),
        schema_version: 1,
        generated_at: clock::now_iso8601(),
        app_version: env!("CARGO_PKG_VERSION").to_string(),
        servers: out_servers,
        credentials,
        app_groups: services.tunnels.app_groups()?.items,
    };
    tracing::info!(
        servers = stats.servers,
        forwards = stats.forwards,
        credentials = stats.credentials,
        "配置包已组装"
    );
    Ok((document, stats))
}

/// 组装 + 封包。口令由核心随机生成，与密文出自同一次调用。
pub fn export(services: &Services, req: MobileExportRequest) -> Result<MobileExportResult> {
    let (document, stats) = document(services, &req)?;
    let passphrase = bundle_crypto::generate_passphrase().map_err(|e| anyhow!(e.to_string()))?;
    let bytes = bundle_crypto::seal(&document, &passphrase).map_err(|e| anyhow!(e.to_string()))?;

    Ok(MobileExportResult {
        data_base64: base64::engine::general_purpose::STANDARD.encode(&bytes),
        passphrase,
        file_name: file_name(&document.generated_at),
        servers: stats.servers,
        forwards: stats.forwards,
        credentials: stats.credentials,
    })
}

/// `2026-11-23-配置.tlmobile`。
///
/// 日期取包里记的生成时间（UTC）：文件名与内容对得上，用户回头找包时有据可依。
fn file_name(generated_at: &str) -> String {
    let date = generated_at.get(..10).unwrap_or("threadline");
    format!("{date}-配置.tlmobile")
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::path::PathBuf;
    use std::sync::Arc;

    use tl_protocol::bundle::BUNDLE_VERSION;
    use tl_protocol::{
        CreateCredentialRequest, CreateServerRequest, CreateTunnelRequest, CredentialKind, RunMode,
    };

    use crate::models::credential::CredentialStore;
    use crate::models::runtime::{new_instance_id, ProcessIdentity, RuntimeStore};
    use crate::models::server::ServerStore;
    use crate::models::tunnel::TunnelStore;

    struct Fixture {
        dir: PathBuf,
        services: Arc<Services>,
    }

    impl Drop for Fixture {
        fn drop(&mut self) {
            let _ = std::fs::remove_dir_all(&self.dir);
        }
    }

    fn fixture(tag: &str) -> Fixture {
        let dir = std::env::temp_dir().join(format!(
            "threadline-mobile-export-{tag}-{}",
            std::process::id()
        ));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(&dir).expect("create dir");

        let credentials = Arc::new(CredentialStore::new(dir.join("credentials.dat")));
        let servers = Arc::new(ServerStore::new(
            dir.join("servers.json"),
            Arc::clone(&credentials),
        ));
        let tunnels = Arc::new(TunnelStore::new(
            dir.join("tunnels.json"),
            Arc::clone(&servers),
        ));
        let runtime = Arc::new(RuntimeStore::new(
            &dir,
            ProcessIdentity {
                instance_id: new_instance_id(),
                version: "test".to_string(),
                run_mode: RunMode::Manual,
                identity: "user:desktop".to_string(),
            },
        ));
        let services = Services::new(credentials, servers, tunnels, runtime, &dir);
        Fixture { dir, services }
    }

    /// 建一台带密码的服务器 + 一条转发，返回 (server_id, forward_id)。
    fn seed(f: &Fixture, name: &str, secret: Option<&str>, local_port: u16) -> (String, String) {
        let credential_id = secret
            .map(|secret| {
                f.services
                    .credentials
                    .add(CreateCredentialRequest {
                        name: String::new(),
                        kind: CredentialKind::Password,
                        username: "root".to_string(),
                        secret: secret.to_string(),
                        passphrase: None,
                    })
                    .expect("credential")
                    .id
            })
            .unwrap_or_default();
        let server = f
            .services
            .servers
            .create(CreateServerRequest {
                name: name.to_string(),
                host: "192.168.1.10".to_string(),
                port: 22,
                endpoints: Vec::new(),
                credential_id,
                username: "root".to_string(),
                kind: Some(CredentialKind::Password),
                secret: None,
                passphrase: None,
                host_key_fingerprint: Some("SHA256:known".to_string()),
                keepalive_secs: 30,
                enabled: false,
            })
            .expect("server");
        let forward = f
            .services
            .tunnels
            .create(CreateTunnelRequest {
                name: format!("{name} 的面板"),
                server_id: server.id.clone(),
                local_host: "127.0.0.1".to_string(),
                local_port,
                remote_host: "192.168.1.20".to_string(),
                remote_port: 80,
                auto_start: false,
                note: String::new(),
                open_path: String::new(),
                scheme: "http".to_string(),
                domain: String::new(),
                remote_scheme: None,
                rewrite_http_headers: false,
                header_rewrite: Default::default(),
                icon: String::new(),
                group: "家里".to_string(),
                in_app: true,
            })
            .expect("tunnel");
        (server.id, forward.id)
    }

    fn request(include_credentials: bool) -> MobileExportRequest {
        MobileExportRequest {
            server_ids: Vec::new(),
            include_credentials,
        }
    }

    /// 出包 → 解包闭环：服务器、服务、双入口都在；不带凭据时包里没有登录材料。
    #[test]
    fn export_roundtrips_with_and_without_credentials() {
        let f = fixture("roundtrip");
        seed(&f, "家里", Some("hunter2"), 8123);

        let plain = export(&f.services, request(false)).expect("export without credentials");
        assert_eq!(plain.servers, 1);
        assert_eq!(plain.forwards, 1);
        assert_eq!(plain.credentials, 0);
        assert!(
            plain.file_name.ends_with("-配置.tlmobile"),
            "{}",
            plain.file_name
        );
        assert_eq!(
            plain.passphrase.chars().count(),
            bundle_crypto::PASSPHRASE_LEN
        );

        let bytes = base64::engine::general_purpose::STANDARD
            .decode(&plain.data_base64)
            .expect("base64");
        assert_eq!(&bytes[..4], b"TLMB");
        assert_eq!(bytes[4], BUNDLE_VERSION);
        assert!(
            !bytes.windows(7).any(|window| window == b"hunter2"),
            "密文里不能出现明文密码"
        );
        let doc = bundle_crypto::open(&bytes, &plain.passphrase).expect("open");
        assert!(doc.credentials.is_empty());
        assert!(doc.servers[0].credential_id.is_none());

        let with = export(&f.services, request(true)).expect("export with credentials");
        assert_eq!(with.credentials, 1);
        let bytes = base64::engine::general_purpose::STANDARD
            .decode(&with.data_base64)
            .expect("base64");
        let doc = bundle_crypto::open(&bytes, &with.passphrase).expect("open");
        assert_eq!(doc.credentials[0].secret, "hunter2");
        assert_eq!(
            doc.servers[0].credential_id.as_deref(),
            Some(format!("cred_{}", doc.servers[0].id).as_str())
        );
    }

    /// 内置「本机」不进包；按 id 选择时只带指定的那台。
    #[test]
    fn local_machine_is_never_packaged_and_selection_is_honoured() {
        let f = fixture("selection");
        let (home, _) = seed(&f, "家里", None, 8123);
        seed(&f, "公司", None, 8124);

        let doc = export(&f.services, request(false)).expect("export all");
        let bytes = base64::engine::general_purpose::STANDARD
            .decode(&doc.data_base64)
            .expect("base64");
        let doc = bundle_crypto::open(&bytes, &doc.passphrase).expect("open");
        assert_eq!(doc.servers.len(), 2, "两台 SSH 都要在，本机不能混进来");
        assert!(doc.servers.iter().all(|server| server.host != "127.0.0.1"));

        let selected = export(
            &f.services,
            MobileExportRequest {
                server_ids: vec![home],
                include_credentials: false,
            },
        )
        .expect("export selected");
        assert_eq!(selected.servers, 1);
    }

    /// 没有任何服务器时明确报错，不要出一个空包（导入后什么都不发生）。
    #[test]
    fn empty_selection_is_an_error() {
        let f = fixture("empty");
        let error = export(&f.services, request(false)).expect_err("必须失败");
        assert!(error.to_string().contains("没有可导出"), "{error}");
    }

    /// 凭据引用指向一条已被删掉的材料：只丢凭据，其余照常出包。
    #[test]
    fn missing_credential_drops_the_secret_but_keeps_the_server() {
        let f = fixture("missing-credential");
        let (server_id, _) = seed(&f, "家里", Some("hunter2"), 8123);
        let credential_id = f
            .services
            .servers
            .list()
            .expect("list")
            .items
            .into_iter()
            .find(|server| server.id == server_id)
            .expect("server")
            .credential_id;
        f.services
            .credentials
            .remove(&credential_id)
            .expect("remove credential");

        let exported = export(&f.services, request(true)).expect("export");
        assert_eq!(exported.servers, 1);
        assert_eq!(exported.credentials, 0, "读不出来的材料不该虚报");
        let bytes = base64::engine::general_purpose::STANDARD
            .decode(&exported.data_base64)
            .expect("base64");
        let doc = bundle_crypto::open(&bytes, &exported.passphrase).expect("open");
        assert_eq!(doc.servers[0].id, server_id);
        assert!(doc.servers[0].credential_id.is_none());
    }
}
