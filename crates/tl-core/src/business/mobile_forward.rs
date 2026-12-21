//! 手机端应用转发的增删改（A2.1）：只挂到已有服务器，不碰服务器 / 凭据。
//!
//! 归属：**业务层**。只做用例编排：选入口地址 → 调隧道模型的新建 / 编辑 / 删除。
//! 校验（名称、端口、协议、域名、端口冲突）全部由 `models::tunnel` 判定。

use anyhow::{anyhow, Result};
use tl_protocol::{CreateTunnelRequest, PatchTunnelRequest};

use crate::business::Services;

/// 手机端应用转发表单提交的草稿（业务层值类型，门面做记录映射）。
#[derive(Debug, Clone, Default, PartialEq, Eq)]
pub struct ForwardDraft {
    pub server_id: String,
    pub name: String,
    pub scheme: String,
    pub local_port: u16,
    pub remote_host: String,
    pub remote_port: u16,
    pub domain: String,
    /// `http` / `https` / `auto`（空串等价 `auto`，由模型按 `scheme` 推导）。
    pub remote_scheme: String,
    pub open_path: String,
    pub note: String,
}

/// 新建一条应用转发：固定 `in_app=true`、自动分配独立回环别名、不自动拨号。
pub fn create(services: &Services, draft: ForwardDraft) -> Result<String> {
    let local_host = services.tunnels.allocate_loopback_host()?;
    let status = services.tunnels.create_mobile(CreateTunnelRequest {
        name: draft.name,
        server_id: draft.server_id,
        local_host,
        local_port: draft.local_port,
        remote_host: draft.remote_host,
        remote_port: draft.remote_port,
        auto_start: false,
        note: draft.note,
        open_path: draft.open_path,
        scheme: draft.scheme,
        domain: draft.domain,
        remote_scheme: Some(draft.remote_scheme),
        rewrite_http_headers: false,
        header_rewrite: None,
        icon: String::new(),
        group: String::new(),
        in_app: true,
    })?;
    Ok(status.id)
}

/// 编辑一条应用转发：所属服务器不可更换；域名只作 SAN，不分配 `domain_host`。
///
/// 运行中的转发必须先经 runner 停掉监听再改配置：只改模型（`patch_mobile`）会把状态
/// 置回 `stopped` 却留下 runner 的监听任务，之后点磁贴 `start()` 命中「已在运行」短路，
/// 新端口永远不会被绑定。与桌面 `patch_tunnel` 同一状态机；改失败按旧配置恢复。
pub async fn update(services: &Services, id: &str, draft: ForwardDraft) -> Result<()> {
    let existing = services.tunnels.view(id)?.definition;
    if existing.server_id != draft.server_id {
        return Err(anyhow!("不能在手机上更换转发所属的服务器"));
    }
    let was_running = services.runner.is_running(id);
    if was_running {
        let _ = services.runner.stop(id).await;
    }
    let patched = services.tunnels.patch_mobile(
        id,
        PatchTunnelRequest {
            name: Some(draft.name),
            local_port: Some(draft.local_port),
            remote_host: Some(draft.remote_host),
            remote_port: Some(draft.remote_port),
            note: Some(draft.note),
            open_path: Some(draft.open_path),
            scheme: Some(draft.scheme),
            domain: Some(draft.domain),
            remote_scheme: Some(draft.remote_scheme),
            ..Default::default()
        },
    );
    if let Err(e) = patched {
        if was_running {
            let _ = services.runner.start(id).await;
        }
        return Err(e);
    }
    services.sync_hosts_quietly();
    Ok(())
}

/// 删除一条应用转发：先停监听再删配置（复用 `Services::remove_tunnel`）。
pub async fn remove(services: &Services, id: &str) -> Result<()> {
    services.remove_tunnel(id).await
}

#[cfg(test)]
mod tests {
    use std::sync::Arc;

    use tl_protocol::RunMode;

    use super::*;
    use crate::models::credential::CredentialStore;
    use crate::models::runtime::{new_instance_id, ProcessIdentity, RuntimeStore};
    use crate::models::server::ServerStore;
    use crate::models::tunnel::{effective_addr, entry_mode, EntryMode, TunnelStore};
    use tl_protocol::{CredentialKind, ServerDto, ServerKind};

    struct Fixture {
        dir: std::path::PathBuf,
        services: Arc<Services>,
        server_id: String,
    }

    impl Drop for Fixture {
        fn drop(&mut self) {
            let _ = std::fs::remove_dir_all(&self.dir);
        }
    }

    fn fixture(tag: &str) -> Fixture {
        let dir = std::env::temp_dir().join(format!(
            "threadline-mobile-forward-{tag}-{}",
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
        let server = services
            .servers
            .upsert_imported(ServerDto {
                id: "srv_home".to_string(),
                name: "家里".to_string(),
                kind: ServerKind::Ssh,
                host: "192.168.1.10".to_string(),
                port: 22,
                endpoints: Vec::new(),
                credential_id: String::new(),
                username: "root".to_string(),
                credential_kind: CredentialKind::Password,
                host_key_fingerprint: None,
                keepalive_secs: 30,
                enabled: false,
                session_error: None,
                needs_credential: true,
            })
            .expect("add server");
        Fixture {
            dir,
            services,
            server_id: server.id,
        }
    }

    fn draft(f: &Fixture) -> ForwardDraft {
        ForwardDraft {
            server_id: f.server_id.clone(),
            name: "面板".to_string(),
            scheme: "http".to_string(),
            local_port: 8123,
            remote_host: "192.168.1.20".to_string(),
            remote_port: 80,
            domain: String::new(),
            remote_scheme: "auto".to_string(),
            open_path: String::new(),
            note: String::new(),
        }
    }

    #[test]
    fn create_assigns_loopback_alias_and_persists_the_draft() {
        let f = fixture("create");
        let id = create(&f.services, draft(&f)).expect("create");
        let dto = f.services.tunnels.view(&id).expect("view").definition;
        assert_eq!(dto.local_host, "127.0.0.2", "in_app 自动分配独立回环别名");
        assert_eq!(dto.local_port, 8123);
        assert!(dto.in_app, "手机端应用转发固定出现在应用页");
        assert!(!dto.auto_start, "新建不自动拨号");
        assert_eq!(dto.name, "面板");
    }

    #[test]
    fn create_rejects_name_and_port_conflicts() {
        let f = fixture("conflict");
        create(&f.services, draft(&f)).expect("first");
        let err = create(&f.services, draft(&f)).expect_err("重名应被拒");
        assert!(err.to_string().contains("隧道名已存在"), "{err}");

        let mut second = draft(&f);
        second.name = "第二个".to_string();
        second.local_port = 8123;
        second.remote_port = 81;
        create(&f.services, second).expect("不同回环地址上同端口应允许");
    }

    #[tokio::test]
    async fn update_changes_fields_and_keeps_domain_as_san() {
        let f = fixture("update");
        let id = create(&f.services, draft(&f)).expect("create");
        let mut edited = draft(&f);
        edited.name = "新面板".to_string();
        edited.scheme = "https".to_string();
        edited.remote_scheme = "http".to_string();
        edited.domain = "Home.Example.com".to_string();
        edited.local_port = 8443;
        edited.open_path = "/admin".to_string();
        edited.note = "备注".to_string();
        edited.remote_port = 8080;
        update(&f.services, &id, edited).await.expect("update");

        let dto = f.services.tunnels.view(&id).expect("view").definition;
        assert_eq!(dto.name, "新面板");
        assert_eq!(dto.scheme, "https");
        assert_eq!(dto.remote_scheme.as_deref(), Some("http"));
        assert_eq!(dto.domain, "home.example.com");
        assert!(dto.domain_host.is_empty());
        assert_eq!(effective_addr(&dto), ("127.0.0.2", 8443));
        assert_eq!(entry_mode(&dto).expect("mode"), EntryMode::Terminate);
        assert_eq!(dto.open_path, "/admin");
        assert_eq!(dto.note, "备注");
    }

    #[tokio::test]
    async fn update_refuses_moving_to_another_server() {
        let f = fixture("move-server");
        let id = create(&f.services, draft(&f)).expect("create");
        let mut edited = draft(&f);
        edited.server_id = "srv_other".to_string();
        let err = update(&f.services, &id, edited)
            .await
            .expect_err("不能换服务器");
        assert!(err.to_string().contains("不能"), "{err}");
    }

    /// 编辑一条**正在运行**的转发：必须先停掉旧监听，之后点磁贴重新 `start` 才能按新端口起来。
    ///
    /// 回归：直接改模型会让 runner `tasks` 残留旧任务，`start()` 被幂等短路，新端口永远不监听。
    #[tokio::test]
    async fn update_while_running_stops_old_listener_and_can_restart_on_new_port() {
        use tl_protocol::LOCAL_SERVER_ID;

        let f = fixture("running");
        let old_port = {
            let probe = std::net::TcpListener::bind("127.0.0.2:0").expect("probe old");
            probe.local_addr().expect("addr old").port()
        };
        let new_port = {
            let probe = std::net::TcpListener::bind("127.0.0.2:0").expect("probe new");
            probe.local_addr().expect("addr new").port()
        };

        let mut first = draft(&f);
        first.server_id = LOCAL_SERVER_ID.to_string();
        first.name = "运行中".to_string();
        first.local_port = old_port;
        let id = create(&f.services, first.clone()).expect("create local forward");
        f.services.start_tunnel(&id).await.expect("start local");
        let mut state = tl_protocol::TunnelState::Stopped;
        for _ in 0..50 {
            state = f.services.tunnels.view(&id).expect("view").status.state;
            if state == tl_protocol::TunnelState::Running {
                break;
            }
            tokio::time::sleep(std::time::Duration::from_millis(20)).await;
        }
        assert_eq!(state, tl_protocol::TunnelState::Running);
        assert!(f.services.runner.is_running(&id));

        first.local_port = new_port;
        first.name = "改完".to_string();
        update(&f.services, &id, first)
            .await
            .expect("update running");

        let view = f.services.tunnels.view(&id).expect("view after update");
        assert_eq!(view.definition.name, "改完");
        assert_eq!(view.definition.local_port, new_port);
        assert_eq!(view.status.state, tl_protocol::TunnelState::Stopped);
        assert!(
            !f.services.runner.is_running(&id),
            "旧监听任务必须被 runner 摘掉"
        );

        // 再点磁贴：按新配置重新启动，新端口真的能连上。
        f.services
            .start_tunnel(&id)
            .await
            .expect("restart after edit");
        let mut restarted = tl_protocol::TunnelState::Stopped;
        for _ in 0..50 {
            restarted = f.services.tunnels.view(&id).expect("view").status.state;
            if restarted == tl_protocol::TunnelState::Running {
                break;
            }
            tokio::time::sleep(std::time::Duration::from_millis(20)).await;
        }
        assert_eq!(restarted, tl_protocol::TunnelState::Running);
        assert!(f.services.runner.is_running(&id));
        let host = f
            .services
            .tunnels
            .view(&id)
            .expect("view")
            .definition
            .local_host;
        tokio::net::TcpStream::connect((host.as_str(), new_port))
            .await
            .expect("新端口应已监听");
        f.services.stop_tunnel(&id).await.expect("stop");
    }

    #[tokio::test]
    async fn remove_deletes_only_that_forward() {
        let f = fixture("remove");
        let keep_id = create(&f.services, draft(&f)).expect("create keep");
        let mut second = draft(&f);
        second.name = "监控".to_string();
        second.local_port = 9300;
        let drop_id = create(&f.services, second).expect("create drop");

        remove(&f.services, &drop_id).await.expect("remove");
        let remaining: Vec<String> = f
            .services
            .tunnels
            .list()
            .expect("list")
            .items
            .into_iter()
            .map(|view| view.definition.id)
            .collect();
        assert_eq!(remaining, vec![keep_id]);
        assert_eq!(
            f.services.tunnels.allocate_loopback_host().expect("alloc"),
            "127.0.0.3",
            "删掉后回环别名可被重新分配"
        );
        // 服务器不被这条路径触碰。
        assert!(f
            .services
            .servers
            .list()
            .expect("servers")
            .items
            .iter()
            .any(|s| s.id == f.server_id));
    }
}
