//! 手机配置包的落地：差异预览 + **作用域替换**。
//!
//! 归属：**业务层**。拥有：同步语义（按 `server_id` 整体替换、包里没出现的保留、
//! 凭据只随包走一次、应用页顺序按包内顺序重排）。
//! 提供：`preview`（只读）/ `apply`（落盘）。
//! 允许调用：`models`（server / tunnel / credential）的公开操作。
//!
//! 不在这里判的事：id 是否唯一、端口是否冲突、入口要不要规范化、凭据引用存不存在——
//! 那些归模型，`upsert_imported` / `create` 各自会拦。
//!
//! 两条通道（局域网扫码 / 文件导入）解出来的文档完全相同，所以落地只有这一份实现。

use std::collections::HashSet;
use std::fmt;
use std::sync::Arc;

use anyhow::Result;
use base64::Engine;
use tl_protocol::bundle::{
    BundleApplyResult, BundleCredential, BundleDocument, BundleForward, BundlePreview,
    BundleRename, BundleServer, MobileBundleRequest,
};
use tl_protocol::{CreateCredentialRequest, CreateTunnelRequest, ServerDto, ServerKind};

use crate::business::{inline_credential_name, Services};
use crate::foundation::bundle as bundle_crypto;
use crate::models::RemoveDecision;

/// 打开配置包失败的原因。**保留类型**：接口层据此把「用户输入不对」报成 4xx，
/// 而不是把口令打错说成核心内部故障（500）。
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum BundleOpenError {
    /// base64 都解不出来：请求体不是包（前端预检之外的第二道）。
    NotBase64,
    /// 包本身被拒：magic / 版本 / 认证 / 结构。
    Bundle(bundle_crypto::BundleError),
}

impl fmt::Display for BundleOpenError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            BundleOpenError::NotBase64 => write!(f, "文件内容无法识别（不是有效的配置包）"),
            BundleOpenError::Bundle(err) => err.fmt(f),
        }
    }
}

impl std::error::Error for BundleOpenError {}

/// `code` 给界面与日志用，与手机门面的 `MobileError::ImportRejected` 同一套词。
pub fn open_error_code(err: &BundleOpenError) -> &'static str {
    match err {
        BundleOpenError::NotBase64
        | BundleOpenError::Bundle(bundle_crypto::BundleError::NotMobileBundle) => "not_a_bundle",
        BundleOpenError::Bundle(bundle_crypto::BundleError::UnsupportedVersion(_)) => {
            "newer_version"
        }
        BundleOpenError::Bundle(bundle_crypto::BundleError::AuthFailed) => "auth_failed",
        BundleOpenError::Bundle(bundle_crypto::BundleError::Corrupted) => "corrupted",
    }
}

/// 解密一份 `.tlmobile`。
///
/// **不缓存明文**：预览解一次、确认落盘再解一次。口令错在第一步就挡住，
/// 落盘时重解一遍的代价（Argon2id 约 0.2 s）远小于"内存里留一份明文配置"的风险。
pub fn open(req: &MobileBundleRequest) -> Result<BundleDocument, BundleOpenError> {
    let bytes = base64::engine::general_purpose::STANDARD
        .decode(req.data_base64.as_bytes())
        .map_err(|_| BundleOpenError::NotBase64)?;
    match bundle_crypto::open(&bytes, &req.passphrase) {
        Ok(doc) => {
            // 口令与包体都不进日志，只记规模与结论。
            tracing::info!(
                servers = doc.servers.len(),
                credentials = doc.credentials.len(),
                "配置包已解密"
            );
            Ok(doc)
        }
        Err(err) => {
            let err = BundleOpenError::Bundle(err);
            tracing::warn!(code = open_error_code(&err), "配置包打开失败");
            Err(err)
        }
    }
}

/// 解密后先算差异：**不改任何配置**。界面拿它做「新增 N / 覆盖 M / 保留 K」的确认页。
pub fn preview(services: &Services, doc: &BundleDocument) -> Result<BundlePreview> {
    let local = services.servers.list()?.items;
    let local_ids: HashSet<&str> = local
        .iter()
        .filter(|s| s.kind == ServerKind::Ssh)
        .map(|s| s.id.as_str())
        .collect();
    let bundle_ids: HashSet<&str> = doc.servers.iter().map(|s| s.id.as_str()).collect();

    let mut preview = BundlePreview {
        generated_at: doc.generated_at.clone(),
        app_version: doc.app_version.clone(),
        credentials: doc.credentials.len(),
        ..BundlePreview::default()
    };

    for server in &doc.servers {
        if local_ids.contains(server.id.as_str()) {
            preview.replaced.push(server.name.clone());
            if needs_reconnect(services, &server.id)? {
                preview.disconnects.push(server.name.clone());
            }
        } else {
            preview.added.push(server.name.clone());
        }
    }
    for server in &local {
        if server.kind == ServerKind::Ssh && !bundle_ids.contains(server.id.as_str()) {
            preview.kept.push(server.name.clone());
        }
    }
    tracing::info!(
        added = preview.added.len(),
        replaced = preview.replaced.len(),
        kept = preview.kept.len(),
        disconnects = preview.disconnects.len(),
        credentials = preview.credentials,
        "配置包差异已算出"
    );
    Ok(preview)
}

/// 覆盖会不会打断正在用的东西：会话连着，或它下面有转发在跑。
fn needs_reconnect(services: &Services, server_id: &str) -> Result<bool> {
    if services.runner.session_connected(server_id) {
        return Ok(true);
    }
    Ok(services.tunnels.list()?.items.iter().any(|view| {
        view.definition.server_id == server_id && services.runner.is_running(&view.definition.id)
    }))
}

/// 按作用域替换落盘。
///
/// - 包里出现的 `server_id` → 该服务器及其服务列表**整体以包为准**（桌面删掉的服务，
///   重新导入后在手机上也消失）；
/// - 包里没出现的 → 本地**原样保留**（避免一次扫码误删另一台机器的配置）；
/// - 凭据**只在包带的时候**替换，不带 = 沿用手机上已有的（日常同步不搬密码）；
/// - 覆盖前先把在跑的转发停掉：不停就删，监听端口还占着，重建必然撞端口。
pub async fn apply(services: &Arc<Services>, doc: BundleDocument) -> Result<BundleApplyResult> {
    apply_with(services, doc, cfg!(target_os = "android")).await
}

/// 导入落地的共用实现；`mobile` 决定是否按手机端规则落入口：
/// `in_app` 服务从回环池分配独立 `127.0.0.x`（cookie 按 host 隔离），非 `in_app` 仍 `127.0.0.1`，
/// 同时丢掉域名（安卓不做域名访问，留着会让实际监听地址与界面入口不一致）。
pub(crate) async fn apply_with(
    services: &Arc<Services>,
    doc: BundleDocument,
    mobile: bool,
) -> Result<BundleApplyResult> {
    let local_before = services.servers.list()?.items;
    let bundle_ids: HashSet<&str> = doc.servers.iter().map(|s| s.id.as_str()).collect();

    let mut result = BundleApplyResult {
        kept: local_before
            .iter()
            .filter(|s| s.kind == ServerKind::Ssh && !bundle_ids.contains(s.id.as_str()))
            .count(),
        ..BundleApplyResult::default()
    };

    // 应用页顺序：新建的转发 id 按包内顺序收起来，最后统一重排一次。
    let mut ordered: Vec<String> = Vec::new();
    // 覆盖前处于「启用」的服务器：落盘后恢复连接（预览里提示的「将断开重连」）。
    let mut resume: Vec<String> = Vec::new();

    for server in &doc.servers {
        let existing = local_before.iter().find(|s| s.id == server.id).cloned();

        if existing.is_some() {
            result.replaced += 1;
            for view in services.tunnels.list()?.items {
                if view.definition.server_id == server.id
                    && services.runner.is_running(&view.definition.id)
                {
                    let _ = services.runner.stop(&view.definition.id).await;
                }
            }
            services.tunnels.remove_for_server(&server.id)?;
        } else {
            result.added += 1;
        }

        // 凭据：先建新的，再换引用，最后清旧的——顺序反了会在中途丢掉登录材料。
        let new_credential = match credential_for(&doc, server) {
            Some(credential) => {
                let summary = services.credentials.add(CreateCredentialRequest {
                    name: inline_credential_name(&server.name),
                    kind: credential.kind,
                    username: if credential.username.trim().is_empty() {
                        server.username.clone()
                    } else {
                        credential.username.clone()
                    },
                    secret: credential.secret.clone(),
                    passphrase: credential.passphrase.clone(),
                })?;
                result.credentials += 1;
                Some(summary.id)
            }
            None => None,
        };
        let credential_id = new_credential
            .clone()
            .or_else(|| existing.as_ref().map(|s| s.credential_id.clone()))
            .unwrap_or_default();

        let stored = services.servers.upsert_imported(ServerDto {
            id: server.id.clone(),
            name: server.name.clone(),
            kind: ServerKind::Ssh,
            host: server.host.clone(),
            port: server.port,
            endpoints: server.endpoints.clone(),
            credential_id,
            username: server.username.clone(),
            credential_kind: server.credential_kind,
            host_key_fingerprint: server.host_key_fingerprint.clone(),
            keepalive_secs: server.keepalive_secs,
            // 导入不自动拨号；覆盖时模型会保留本地的 `enabled`。
            enabled: false,
            session_error: None,
            needs_credential: false,
        })?;
        if stored.name != server.name {
            result.renamed.push(BundleRename {
                from: server.name.clone(),
                to: stored.name.clone(),
            });
        }

        if let (Some(new_id), Some(old)) = (new_credential.as_deref(), existing.as_ref()) {
            drop_old_credential(services, &old.credential_id, new_id)?;
        }

        for forward in &server.forwards {
            ordered.push(create_forward(services, &stored.id, forward, mobile)?);
        }

        let should_resume = existing.as_ref().map(|s| s.enabled).unwrap_or(false);
        if should_resume {
            resume.push(stored.id.clone());
        }
    }

    if !ordered.is_empty() {
        services.tunnels.reorder_app(ordered)?;
    }
    // 分组顺序随包走：先按包里的清单排，再补上本地仍被引用的组（不属于本次导入的服务器）。
    if !doc.app_groups.is_empty() {
        let referenced: HashSet<String> = services
            .tunnels
            .list()?
            .items
            .into_iter()
            .map(|view| view.definition.group)
            .filter(|group| !group.is_empty())
            .collect();
        let mut names: Vec<String> = Vec::new();
        for group in &doc.app_groups {
            let name = group.name.trim();
            if !name.is_empty() && !names.iter().any(|n| n == name) {
                names.push(name.to_string());
            }
        }
        for existing in services.tunnels.app_groups()?.items {
            if !names.contains(&existing.name) && referenced.contains(&existing.name) {
                names.push(existing.name);
            }
        }
        services.tunnels.set_app_groups(
            names
                .into_iter()
                .map(|name| tl_protocol::AppGroup { name, order: 0 })
                .collect(),
        )?;
    }
    services.notify_changed();

    // 恢复放在最后：全部落盘完成后再拨号，中途失败不会留下半套配置。
    let resumed = resume.len();
    for id in resume {
        let _ = services.resume_server(&id).await;
    }

    tracing::info!(
        added = result.added,
        replaced = result.replaced,
        kept = result.kept,
        credentials = result.credentials,
        renamed = result.renamed.len(),
        resumed,
        "配置包已应用"
    );
    Ok(result)
}

/// 解除导入：删掉一台从配置包导入的服务器。
///
/// 连带收干净三样东西：它名下的全部服务（停监听 → 删配置）、运行时（停守护 → 断开会话）、
/// 只被它引用的本地凭据。凭据仍被别的服务器引用时保留——删别的条目不该顺走它还在用的登录材料。
pub async fn remove_imported(services: &Services, server_id: &str) -> Result<()> {
    let server = services
        .servers
        .list()?
        .items
        .into_iter()
        .find(|s| s.id == server_id)
        .ok_or_else(|| anyhow::anyhow!("服务器不存在：{server_id}"))?;

    services.remove_forwards_of_server(server_id).await?;
    // 先收运行时再删配置：否则 SSH 会话会留在内存里，界面继续显示「已连接」。
    // 尽力而为：断会话失败也不该让用户删不掉配置。
    let _ = services.forget_server(server_id).await;
    services.servers.remove(server_id)?;

    if !server.credential_id.trim().is_empty() {
        let users: Vec<String> = services
            .servers
            .list()?
            .items
            .iter()
            .filter(|s| s.credential_id == server.credential_id)
            .map(|s| s.id.clone())
            .collect();
        if services
            .credentials
            .can_remove(&server.credential_id, &users)?
            == RemoveDecision::Allowed
        {
            let _ = services.credentials.remove(&server.credential_id);
        }
    }

    services.notify_changed();
    tracing::info!(server = %server_id, "已解除导入的服务器");
    Ok(())
}

/// 包内凭据：`credential_id` 指哪条就是哪条；指不到 = 本次不带凭据。
fn credential_for<'a>(
    doc: &'a BundleDocument,
    server: &BundleServer,
) -> Option<&'a BundleCredential> {
    let id = server.credential_id.as_deref()?;
    doc.credentials.iter().find(|c| c.id == id)
}

/// 换掉旧凭据：仍被别的服务器引用时不动（那条服务器还要用它）。
fn drop_old_credential(services: &Services, old_id: &str, new_id: &str) -> Result<()> {
    if old_id.trim().is_empty() || old_id == new_id {
        return Ok(());
    }
    let users: Vec<String> = services
        .servers
        .list()?
        .items
        .iter()
        .filter(|s| s.credential_id == old_id)
        .map(|s| s.id.clone())
        .collect();
    if services.credentials.can_remove(old_id, &users)? == RemoveDecision::Allowed {
        let _ = services.credentials.remove(old_id);
    }
    Ok(())
}

/// 建一条转发。名字被占（同一台手机上导过另一份配置）时加后缀，不让整包导入失败。
fn create_forward(
    services: &Services,
    server_id: &str,
    forward: &BundleForward,
    mobile: bool,
) -> Result<String> {
    // 手机端入口规则：in_app 从回环池拿独立地址；非 in_app 优先 127.0.0.1，但桌面端
    // 多条转发可以靠域名入口共用 127.0.0.1:443，丢掉 domain_host 后端口会撞——撞了就从
    // 回环池另取一个地址，别让整包导入失败。
    //
    // 域名本身保留：手机端没有 hosts（不分配 `domain_host`），但 https 服务要靠它判定
    // 「本地 TLS 终止」并把域名写进叶子 SAN；入口地址仍是 `local_host`。
    let (local_host, domain) = if mobile {
        let loopback_taken = !forward.in_app
            && services
                .tunnels
                .config_conflict("127.0.0.1", forward.local_port, "", None)?
                .is_some();
        let host = if forward.in_app || loopback_taken {
            services.tunnels.allocate_loopback_host()?
        } else {
            "127.0.0.1".to_string()
        };
        (host, forward.domain.clone())
    } else {
        (forward.local_host.clone(), forward.domain.clone())
    };
    let req = CreateTunnelRequest {
        name: available_forward_name(services, &forward.name)?,
        server_id: server_id.to_string(),
        local_host,
        local_port: forward.local_port,
        remote_host: forward.remote_host.clone(),
        remote_port: forward.remote_port,
        auto_start: forward.auto_start,
        note: forward.note.clone(),
        open_path: forward.open_path.clone(),
        scheme: forward.scheme.clone(),
        domain,
        remote_scheme: forward.remote_scheme.clone(),
        rewrite_http_headers: forward.rewrite_http_headers,
        header_rewrite: Some(forward.header_rewrite.clone()),
        // 自定义图标随包带过来；没有时为空，手机磁贴回退名称首字。
        icon: forward.icon.clone(),
        group: forward.group.clone(),
        in_app: forward.in_app,
    };
    let status = if mobile {
        // 域名只作 TLS SAN，不分配 domain_host（手机没有 hosts 入口）。
        services.tunnels.create_mobile(req)?
    } else {
        services.tunnels.create(req)?
    };
    Ok(status.id)
}

fn available_forward_name(services: &Services, wanted: &str) -> Result<String> {
    let taken: HashSet<String> = services
        .tunnels
        .list()?
        .items
        .into_iter()
        .map(|view| view.definition.name)
        .collect();
    if !taken.contains(wanted) {
        return Ok(wanted.to_string());
    }
    for n in 2..1000 {
        let candidate = format!("{wanted} ({n})");
        if !taken.contains(&candidate) {
            return Ok(candidate);
        }
    }
    Ok(format!("{wanted} ({})", taken.len() + 2))
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::path::PathBuf;

    use tl_protocol::bundle::{BundleCredential, BUNDLE_KIND};
    use tl_protocol::{CredentialKind, RunMode, TunnelDto};

    use crate::models::credential::CredentialStore;
    use crate::models::runtime::{new_instance_id, ProcessIdentity, RuntimeStore};
    use crate::models::server::ServerStore;
    use crate::models::tunnel::{effective_addr, entry_mode, EntryMode, TunnelStore};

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
            "threadline-mobile-import-{tag}-{}",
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
                identity: "user:android".to_string(),
            },
        ));
        let services = Services::new(credentials, servers, tunnels, runtime, &dir);
        Fixture { dir, services }
    }

    /// 一台服务器 + 若干服务；`secret` 有值就带凭据（`cred_pkg`）。
    fn bundle(
        name: &str,
        id: &str,
        forwards: &[(&str, u16)],
        secret: Option<&str>,
    ) -> BundleDocument {
        BundleDocument {
            kind: BUNDLE_KIND.to_string(),
            schema_version: 1,
            generated_at: "2026-11-23T10:12:00+08:00".to_string(),
            app_version: "0.4.2".to_string(),
            servers: vec![BundleServer {
                id: id.to_string(),
                name: name.to_string(),
                host: "192.168.1.10".to_string(),
                port: 22,
                endpoints: Vec::new(),
                username: "root".to_string(),
                credential_kind: CredentialKind::Password,
                keepalive_secs: 30,
                host_key_fingerprint: Some("SHA256:known".to_string()),
                credential_id: secret.map(|_| "cred_pkg".to_string()),
                forwards: forwards
                    .iter()
                    .map(|(fname, port)| BundleForward {
                        id: format!("fwd_{fname}"),
                        name: (*fname).to_string(),
                        local_host: "127.0.0.1".to_string(),
                        local_port: *port,
                        remote_host: "192.168.1.20".to_string(),
                        remote_port: 80,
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
                    })
                    .collect(),
            }],
            credentials: secret
                .map(|s| {
                    vec![BundleCredential {
                        id: "cred_pkg".to_string(),
                        kind: CredentialKind::Password,
                        username: "root".to_string(),
                        secret: s.to_string(),
                        passphrase: None,
                    }]
                })
                .unwrap_or_default(),
            app_groups: Vec::new(),
        }
    }

    fn server_of(f: &Fixture, id: &str) -> tl_protocol::ServerDto {
        f.services
            .servers
            .list()
            .expect("list servers")
            .items
            .into_iter()
            .find(|s| s.id == id)
            .unwrap_or_else(|| panic!("服务器 {id} 不在列表里"))
    }

    fn forwards_of(f: &Fixture, server_id: &str) -> Vec<TunnelDto> {
        f.services
            .tunnels
            .list()
            .expect("list tunnels")
            .items
            .into_iter()
            .filter(|view| view.definition.server_id == server_id)
            .map(|view| view.definition)
            .collect()
    }

    /// 首次导入：按**包内 id** 落地（下次同步才认得出同一台）、带凭据、不自动拨号。
    #[tokio::test]
    async fn first_import_lands_servers_forwards_and_credentials() {
        let f = fixture("first");
        let doc = bundle("家里", "srv_home", &[("面板", 8123)], Some("pw"));

        let preview = preview(&f.services, &doc).expect("preview");
        assert_eq!(preview.added, vec!["家里".to_string()]);
        assert!(preview.replaced.is_empty());
        assert_eq!(preview.credentials, 1);

        let result = apply(&f.services, doc).await.expect("apply");
        assert_eq!(result.added, 1);
        assert_eq!(result.replaced, 0);
        assert_eq!(result.credentials, 1);

        let server = server_of(&f, "srv_home");
        assert!(!server.enabled, "导入不自动拨号");
        assert!(!server.needs_credential, "凭据随包进来了就不该标待填");
        assert!(!server.credential_id.is_empty());

        let forwards = forwards_of(&f, "srv_home");
        assert_eq!(forwards.len(), 1);
        assert_eq!(forwards[0].local_port, 8123);
        assert_eq!(forwards[0].name, "面板");
    }

    /// 再次导入 = 按 `server_id` 整体替换：桌面删掉的服务要在手机上也消失；
    /// 不带凭据时沿用手机上已有的（日常同步不搬密码）。
    #[tokio::test]
    async fn reimport_replaces_the_scope_and_keeps_the_old_credential() {
        let f = fixture("replace");
        apply(
            &f.services,
            bundle(
                "家里",
                "srv_home",
                &[("面板", 8123), ("宝塔", 8888)],
                Some("pw"),
            ),
        )
        .await
        .expect("first import");
        let credential_before = server_of(&f, "srv_home").credential_id;
        assert_eq!(forwards_of(&f, "srv_home").len(), 2);

        let doc = bundle("家里", "srv_home", &[("面板", 8124)], None);
        let preview = preview(&f.services, &doc).expect("preview");
        assert_eq!(preview.replaced, vec!["家里".to_string()]);
        assert!(preview.added.is_empty());
        assert_eq!(preview.credentials, 0);

        let result = apply(&f.services, doc).await.expect("reimport");
        assert_eq!(result.replaced, 1);
        assert_eq!(result.added, 0);
        assert_eq!(result.credentials, 0);

        let server = server_of(&f, "srv_home");
        assert_eq!(
            server.credential_id, credential_before,
            "同步包不带凭据时必须沿用旧的"
        );
        assert!(!server.needs_credential);

        let forwards = forwards_of(&f, "srv_home");
        assert_eq!(forwards.len(), 1, "桌面删掉的服务要在手机上也消失");
        assert_eq!(forwards[0].local_port, 8124);
    }

    /// 包里没出现的服务器原样保留：一次扫码不该误删另一台机器的配置。
    #[tokio::test]
    async fn servers_not_in_the_bundle_are_kept() {
        let f = fixture("kept");
        apply(&f.services, bundle("家里", "srv_home", &[], Some("pw")))
            .await
            .expect("import home");
        apply(&f.services, bundle("公司", "srv_office", &[], Some("pw2")))
            .await
            .expect("import office");

        let doc = bundle("家里", "srv_home", &[("面板", 8123)], None);
        let preview = preview(&f.services, &doc).expect("preview");
        assert_eq!(preview.kept, vec!["公司".to_string()]);
        assert!(preview.replaced.contains(&"家里".to_string()));

        let result = apply(&f.services, doc).await.expect("reimport");
        assert_eq!(result.kept, 1);
        assert!(f
            .services
            .servers
            .list()
            .expect("list")
            .items
            .iter()
            .any(|s| s.id == "srv_office"));
    }

    /// 两台不同 id 但同名（导过另一份配置）：自动改名并如实报告，不让整包失败。
    #[tokio::test]
    async fn name_clash_gets_a_suffix_instead_of_failing() {
        let f = fixture("clash");
        apply(&f.services, bundle("家里", "srv_a", &[], Some("pw")))
            .await
            .expect("import a");

        let result = apply(&f.services, bundle("家里", "srv_b", &[], Some("pw2")))
            .await
            .expect("import b");
        assert_eq!(
            result.renamed,
            vec![BundleRename {
                from: "家里".to_string(),
                to: "家里 (2)".to_string()
            }]
        );
        assert_eq!(server_of(&f, "srv_b").name, "家里 (2)");
        // 两台都在：同名撞车不该变成覆盖（桌面上另有内置「本机」，只数 SSH 条目）。
        let ssh = f
            .services
            .servers
            .list()
            .expect("list")
            .items
            .into_iter()
            .filter(|s| s.kind == ServerKind::Ssh)
            .count();
        assert_eq!(ssh, 2);
    }

    /// 覆盖保留用户的开关注图：导入改的是「连哪台」，不该把「我想连着」改掉。
    #[tokio::test]
    async fn reimport_keeps_the_local_enabled_flag() {
        let f = fixture("enabled");
        apply(&f.services, bundle("家里", "srv_home", &[], Some("pw")))
            .await
            .expect("import");

        let server = server_of(&f, "srv_home");
        f.services
            .servers
            .set_enabled(&server.id, true)
            .expect("enable");

        // 指向一个必然拒绝的本机端口：覆盖会触发一次真实的恢复连接，别让它等外部网络。
        let mut doc = bundle("家里", "srv_home", &[("面板", 8123)], None);
        doc.servers[0].host = "127.0.0.1".to_string();
        doc.servers[0].port = 1;
        apply(&f.services, doc).await.expect("reimport");
        assert!(
            server_of(&f, "srv_home").enabled,
            "覆盖不该关掉用户的启用意图"
        );
    }

    /// 解除导入：服务器、名下服务、只被它引用的本地凭据一起收干净，别的服务器不动。
    #[tokio::test]
    async fn remove_imported_drops_server_forwards_and_unshared_credential() {
        let f = fixture("remove");
        apply(
            &f.services,
            bundle(
                "家里",
                "srv_home",
                &[("面板", 8123), ("宝塔", 8888)],
                Some("pw"),
            ),
        )
        .await
        .expect("import home");
        apply(
            &f.services,
            bundle("公司", "srv_office", &[("监控", 9300)], Some("pw2")),
        )
        .await
        .expect("import office");
        let home_credential = server_of(&f, "srv_home").credential_id;
        assert!(!home_credential.is_empty());

        remove_imported(&f.services, "srv_home")
            .await
            .expect("remove home");

        assert!(
            !f.services
                .servers
                .list()
                .expect("list")
                .items
                .iter()
                .any(|s| s.id == "srv_home"),
            "服务器本身要删掉"
        );
        assert!(forwards_of(&f, "srv_home").is_empty(), "名下服务要一起删掉");
        assert!(
            !f.services
                .credentials
                .list()
                .expect("credentials")
                .items
                .iter()
                .any(|c| c.id == home_credential),
            "只被它引用的本地凭据要清掉"
        );

        // 别的服务器、它的服务与凭据原样保留。
        assert_eq!(forwards_of(&f, "srv_office").len(), 1);
        assert!(!server_of(&f, "srv_office").credential_id.is_empty());
    }

    /// 凭据仍被另一台服务器引用时保留：删一台不该顺走另一台还在用的登录材料。
    #[tokio::test]
    async fn remove_imported_keeps_a_credential_still_in_use() {
        let f = fixture("remove-shared");
        apply(&f.services, bundle("家里", "srv_home", &[], Some("pw")))
            .await
            .expect("import home");
        let shared = server_of(&f, "srv_home").credential_id;
        let other = ServerDto {
            id: "srv_shared".to_string(),
            name: "共用".to_string(),
            kind: ServerKind::Ssh,
            host: "192.168.1.11".to_string(),
            port: 22,
            endpoints: Vec::new(),
            credential_id: shared.clone(),
            username: "root".to_string(),
            credential_kind: CredentialKind::Password,
            host_key_fingerprint: None,
            keepalive_secs: 30,
            enabled: false,
            session_error: None,
            needs_credential: false,
        };
        f.services
            .servers
            .upsert_imported(other)
            .expect("add shared server");

        remove_imported(&f.services, "srv_home")
            .await
            .expect("remove home");
        assert!(
            f.services
                .credentials
                .list()
                .expect("credentials")
                .items
                .iter()
                .any(|c| c.id == shared),
            "仍被 srv_shared 引用的凭据不能删"
        );
    }

    /// 不存在的服务器按失败报出，不留半套配置。
    #[tokio::test]
    async fn remove_imported_reports_unknown_server() {
        let f = fixture("remove-missing");
        let err = remove_imported(&f.services, "srv_missing")
            .await
            .expect_err("不存在的服务器");
        assert!(err.to_string().contains("服务器不存在"), "{err}");
    }

    /// 手机端导入：`in_app` 服务各拿一个独立回环地址（cookie 按 host 隔离），
    /// 非 `in_app` 仍监听 `127.0.0.1`；域名保留作 TLS SAN、但不分配 `domain_host`；删掉后地址可回收。
    #[tokio::test]
    async fn mobile_import_assigns_a_loopback_alias_per_in_app_forward() {
        let f = fixture("mobile-alias");
        let mut doc = bundle(
            "家里",
            "srv_home",
            &[("面板", 8123), ("监控", 9300), ("调试", 2222)],
            Some("pw"),
        );
        doc.servers[0].forwards[0].domain = "home.example.com".to_string();
        doc.servers[0].forwards[0].in_app = true;
        doc.servers[0].forwards[1].in_app = true;
        doc.servers[0].forwards[2].in_app = false;

        apply_with(&f.services, doc.clone(), true)
            .await
            .expect("mobile import");
        let forwards = forwards_of(&f, "srv_home");
        let by_name = |name: &str| {
            forwards
                .iter()
                .find(|t| t.name == name)
                .unwrap_or_else(|| panic!("转发 {name} 不在列表里"))
        };
        assert_eq!(by_name("面板").local_host, "127.0.0.2");
        assert_eq!(by_name("监控").local_host, "127.0.0.3");
        assert_eq!(
            by_name("调试").local_host,
            "127.0.0.1",
            "非 in_app 仍监听 127.0.0.1"
        );
        assert_eq!(
            by_name("面板").domain,
            "home.example.com",
            "域名保留作 TLS 证书 SAN"
        );
        for tunnel in &forwards {
            assert!(
                tunnel.domain_host.is_empty(),
                "手机没有 hosts，不分配 domain_host"
            );
        }

        // 删掉服务器后地址回收：重新导入仍从 127.0.0.2 开始。
        remove_imported(&f.services, "srv_home")
            .await
            .expect("remove");
        apply_with(&f.services, doc, true).await.expect("reimport");
        let again = forwards_of(&f, "srv_home");
        assert_eq!(
            again
                .iter()
                .find(|t| t.name == "面板")
                .expect("面板")
                .local_host,
            "127.0.0.2"
        );
    }

    /// 手机端 https 入口：域名保留（规范化）、不分配 domain_host，入口仍是回环别名，
    /// 入口模式判为本地 TLS 终止（②）。
    #[tokio::test]
    async fn mobile_import_keeps_https_domain_for_local_tls_termination() {
        let f = fixture("mobile-tls");
        let mut doc = bundle("家里", "srv_home", &[("面板", 8443)], Some("pw"));
        let forward = &mut doc.servers[0].forwards[0];
        forward.scheme = "https".to_string();
        forward.remote_scheme = Some("http".to_string());
        forward.domain = "Home.Example.COM".to_string();
        forward.in_app = true;

        apply_with(&f.services, doc, true)
            .await
            .expect("mobile import");
        let forwards = forwards_of(&f, "srv_home");
        let tunnel = &forwards[0];
        assert_eq!(tunnel.local_host, "127.0.0.2");
        assert_eq!(tunnel.domain, "home.example.com");
        assert!(tunnel.domain_host.is_empty());
        assert_eq!(effective_addr(tunnel), ("127.0.0.2", 8443));
        assert_eq!(
            entry_mode(tunnel).expect("entry mode"),
            EntryMode::Terminate,
            "https 入口应走本地 TLS 终止"
        );
    }

    /// 桌面端靠域名入口让多条转发共用 `127.0.0.1:443`；手机端丢域名后不能撞端口。
    #[tokio::test]
    async fn mobile_import_avoids_loopback_port_conflict_between_non_app_forwards() {
        let f = fixture("mobile-port-conflict");
        let mut doc = bundle(
            "家里",
            "srv_home",
            &[("页面", 443), ("调试A", 443), ("调试B", 443)],
            Some("pw"),
        );
        doc.servers[0].forwards[0].in_app = true;
        doc.servers[0].forwards[0].domain = "a.example.com".to_string();
        doc.servers[0].forwards[1].in_app = false;
        doc.servers[0].forwards[1].domain = "b.example.com".to_string();
        doc.servers[0].forwards[2].in_app = false;
        doc.servers[0].forwards[2].domain = "c.example.com".to_string();

        apply_with(&f.services, doc, true)
            .await
            .expect("同端口非 in_app 转发应各得一个回环地址，不该报占用");
        let forwards = forwards_of(&f, "srv_home");
        let host_of = |name: &str| {
            forwards
                .iter()
                .find(|t| t.name == name)
                .unwrap_or_else(|| panic!("转发 {name} 不在列表里"))
                .local_host
                .clone()
        };
        assert_eq!(host_of("页面"), "127.0.0.2");
        assert_eq!(
            host_of("调试A"),
            "127.0.0.1",
            "第一条非 in_app 仍用 127.0.0.1"
        );
        assert_eq!(host_of("调试B"), "127.0.0.3", "撞端口的那条另取回环地址");
        let hosts: HashSet<String> = forwards
            .iter()
            .map(|t| format!("{}:{}", t.local_host, t.local_port))
            .collect();
        assert_eq!(hosts.len(), forwards.len(), "入口地址不能重复");
    }
}
