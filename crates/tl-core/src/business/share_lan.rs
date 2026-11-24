//! 局域网临时分享：一个只活到关窗为止的 HTTP 服务 + 从别人的地址取包。
//!
//! 归属：**业务层**。拥有：分享的两段式状态机（地址态 → 口令态）、一次性 token、
//! 「重新生成」的语义、取包时的格式与体积判据。
//! 提供：`ShareLan::start` / `regenerate` / `stop` / `status`，以及 `fetch`。
//! 允许调用：`mobile_export`（出包）、`foundation`（随机数 / 网络 / 加密包）。
//!
//! 四条安全约束（设计文档「分享配置到局域网」）：
//!
//! 1. **只绑局域网地址**，不监听 `0.0.0.0`——分享窗口开着的那几分钟不该在公网网卡上开口；
//! 2. **token 一次有效**：被取走后再访问返回 404，且界面立刻切口令态；
//! 3. **两段式**：地址二维码在时口令不在屏幕上，口令出现时地址已失效；
//! 4. **关窗即停**：`stop` 把代数 +1，旧服务上的任何请求立刻 404，不等 TCP 自然关闭。

use std::net::Ipv4Addr;
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::sync::{Arc, Mutex};

use anyhow::{anyhow, bail, Result};
use axum::extract::{Path as AxumPath, State as AxumState};
use axum::http::{header, StatusCode};
use axum::response::{IntoResponse, Response};
use axum::routing::get;
use axum::Router;
use base64::Engine;
use tl_protocol::bundle::{
    MobileExportRequest, MobileFetchResult, SharePhase, ShareStatus, BUNDLE_MAGIC,
};
use tokio::sync::oneshot;

use crate::business::mobile_export::{self, BundleStats};
use crate::business::Services;
use crate::foundation::bundle as bundle_crypto;
use crate::foundation::http_get;
use crate::foundation::net_local;
use crate::foundation::token;

/// 取包体积上限。正常配置包几十 KB；比这更大说明对方给的不是配置包。
pub const MAX_BUNDLE_BYTES: usize = 4 * 1024 * 1024;

/// 局域网分享服务。挂在 `Services` 上，全程只有一份。
pub struct ShareLan {
    inner: Mutex<Option<Session>>,
    /// 代数：重新生成 / 关闭时 +1。旧服务上的请求靠它立刻失效，不必等监听器真正关闭。
    generation: Arc<AtomicU64>,
}

struct Session {
    phase_token: String,
    passphrase: String,
    address: String,
    stats: BundleStats,
    /// 与 HTTP 服务共享：地址被取走一次后置位。
    taken: Arc<AtomicBool>,
    stop: Option<oneshot::Sender<()>>,
}

/// HTTP 服务看到的只读快照。
struct Served {
    path_token: String,
    generation: u64,
    current: Arc<AtomicU64>,
    bytes: Vec<u8>,
    taken: Arc<AtomicBool>,
}

impl Default for ShareLan {
    fn default() -> Self {
        Self {
            inner: Mutex::new(None),
            generation: Arc::new(AtomicU64::new(0)),
        }
    }
}

impl ShareLan {
    /// 开始（或重新开始）一次分享。已有会话会先被停掉——「重新生成」就是这条路径。
    pub async fn start(
        &self,
        services: &Services,
        include_credentials: bool,
    ) -> Result<ShareStatus> {
        let Some(ip) = net_local::private_ipv4() else {
            tracing::warn!("没有找到局域网地址，无法开始分享");
            return Err(anyhow!(
                "没有找到局域网地址：请确认这台电脑已连上 WiFi 或网线（同一局域网）"
            ));
        };
        self.start_with_ip(services, include_credentials, ip).await
    }

    /// 绑定指定地址。抽出来只为一件事：测试能绑回环地址。
    async fn start_with_ip(
        &self,
        services: &Services,
        include_credentials: bool,
        ip: Ipv4Addr,
    ) -> Result<ShareStatus> {
        // 先收掉旧的：旧地址在这之后就 404 了。
        self.stop();

        let (document, stats) = mobile_export::document(
            services,
            &MobileExportRequest {
                server_ids: Vec::new(),
                include_credentials,
            },
        )?;
        let passphrase =
            bundle_crypto::generate_passphrase().map_err(|e| anyhow!(e.to_string()))?;
        let bytes =
            bundle_crypto::seal(&document, &passphrase).map_err(|e| anyhow!(e.to_string()))?;

        let path_token = token::random_hex(16)?;
        let listener = tokio::net::TcpListener::bind((ip, 0))
            .await
            .map_err(|e| anyhow!("局域网端口监听失败（{ip}）：{e}"))?;
        let port = listener
            .local_addr()
            .map_err(|e| anyhow!("读取监听端口失败：{e}"))?
            .port();

        let generation = self.generation.fetch_add(1, Ordering::SeqCst) + 1;
        let taken = Arc::new(AtomicBool::new(false));
        let served = Arc::new(Served {
            path_token: path_token.clone(),
            generation,
            current: Arc::clone(&self.generation),
            bytes,
            taken: Arc::clone(&taken),
        });

        let (stop_tx, stop_rx) = oneshot::channel::<()>();
        let router = Router::new()
            .route("/s/{token}", get(serve_bundle))
            .with_state(Arc::clone(&served));
        tokio::spawn(async move {
            let shutdown = async {
                let _ = stop_rx.await;
            };
            if let Err(e) = axum::serve(listener, router)
                .with_graceful_shutdown(shutdown)
                .await
            {
                tracing::warn!("局域网分享服务退出：{e}");
            }
        });

        let address = format!("http://{ip}:{port}/s/{path_token}");
        // 只记规模与地址主体：path token 拿到就能取包，不能进日志。
        tracing::info!(
            ip = %ip,
            port,
            bytes = served.bytes.len(),
            servers = stats.servers,
            forwards = stats.forwards,
            credentials = stats.credentials,
            "局域网分享已开始"
        );
        let status = ShareStatus {
            active: true,
            phase: SharePhase::Address,
            address: address.clone(),
            passphrase: None,
            servers: stats.servers,
            forwards: stats.forwards,
            credentials: stats.credentials,
        };

        let mut guard = self.inner.lock().unwrap_or_else(|e| e.into_inner());
        *guard = Some(Session {
            phase_token: path_token,
            passphrase,
            address,
            stats,
            taken,
            stop: Some(stop_tx),
        });
        Ok(status)
    }

    /// 当前状态。地址态不回传口令——屏幕上不该有它。
    pub fn status(&self) -> ShareStatus {
        let guard = self.inner.lock().unwrap_or_else(|e| e.into_inner());
        let Some(session) = guard.as_ref() else {
            return ShareStatus::default();
        };
        let taken = session.taken.load(Ordering::SeqCst);
        ShareStatus {
            active: true,
            phase: if taken {
                SharePhase::Passphrase
            } else {
                SharePhase::Address
            },
            address: if taken {
                String::new()
            } else {
                session.address.clone()
            },
            passphrase: taken.then(|| session.passphrase.clone()),
            servers: session.stats.servers,
            forwards: session.stats.forwards,
            credentials: session.stats.credentials,
        }
    }

    /// 关窗即停：旧地址立刻失效，端口随监听器关闭释放。
    pub fn stop(&self) {
        // 代数先 +1：新请求进不来，不必等 graceful shutdown 真的走完。
        self.generation.fetch_add(1, Ordering::SeqCst);
        let mut guard = self.inner.lock().unwrap_or_else(|e| e.into_inner());
        if let Some(mut session) = guard.take() {
            // 不记 path token：它是取包的凭据，日志里只需要知道"关过一次"。
            tracing::info!(
                servers = session.stats.servers,
                forwards = session.stats.forwards,
                "局域网分享已关闭"
            );
            if let Some(stop) = session.stop.take() {
                let _ = stop.send(());
            }
        }
    }
}

/// `GET /s/<token>`：一次性返回密文。
async fn serve_bundle(
    AxumState(served): AxumState<Arc<Served>>,
    AxumPath(token): AxumPath<String>,
) -> Response {
    // 代数不符 = 这个会话已经被「重新生成」或关闭顶掉。
    if token != served.path_token || served.generation != served.current.load(Ordering::SeqCst) {
        tracing::debug!(
            generation = served.generation,
            "分享地址已失效（重新生成或已关闭）"
        );
        return (StatusCode::NOT_FOUND, "这个地址已失效").into_response();
    }
    if served.taken.swap(true, Ordering::SeqCst) {
        tracing::info!("分享地址已被取用过一次，拒绝重复取包");
        return (StatusCode::NOT_FOUND, "这个地址已经被使用过").into_response();
    }
    tracing::info!(bytes = served.bytes.len(), "配置包已被取走");

    (
        [
            (header::CONTENT_TYPE, "application/octet-stream"),
            (header::CACHE_CONTROL, "no-store"),
            (
                header::CONTENT_DISPOSITION,
                "attachment; filename=\"threadline.tlmobile\"",
            ),
        ],
        served.bytes.clone(),
    )
        .into_response()
}

/// 从对方给的局域网地址取包，交出**校验过的原始字节**。
///
/// **校验在核心**：WebView 直接 fetch 会被 CORS 拦，而且「只认私网 / 5 秒超时 / 4 MB 上限 /
/// 只收 octet-stream / 开头必须是 TLMB」这几条判据只该有一份。桌面 API 与手机门面
/// （扫码导入）都走这里，区别只是后者不做 base64。
pub async fn fetch_bytes(address: &str) -> Result<Vec<u8>> {
    let masked = mask_address(address);
    match fetch_bytes_inner(address).await {
        Ok(bytes) => {
            tracing::info!(address = %masked, bytes = bytes.len(), "取包成功");
            Ok(bytes)
        }
        Err(e) => {
            tracing::warn!(address = %masked, reason = %e, "取包失败");
            Err(e)
        }
    }
}

/// 地址里的 path token 拿到就能取包，日志与错误里只留 `http://ip:port/***`。
fn mask_address(address: &str) -> String {
    match address.split_once("://") {
        Some((scheme, rest)) => {
            let authority = rest.split('/').next().unwrap_or_default();
            format!("{scheme}://{authority}/***")
        }
        None => "<无法解析的地址>".to_string(),
    }
}

async fn fetch_bytes_inner(address: &str) -> Result<Vec<u8>> {
    let endpoint = net_local::parse_http_endpoint(address).map_err(|e| anyhow!(e))?;
    if !endpoint.path.starts_with("/s/") {
        bail!("这不是分享地址（路径应为 /s/…）");
    }

    let response = http_get::get(&endpoint, MAX_BUNDLE_BYTES)
        .await
        .map_err(|e| anyhow!(e))?;
    let content_type = response.content_type.to_ascii_lowercase();
    if !content_type.starts_with("application/octet-stream") {
        bail!("对方返回的不是配置包（Content-Type: {content_type}）");
    }
    if response.body.len() < BUNDLE_MAGIC.len()
        || response.body[..BUNDLE_MAGIC.len()] != BUNDLE_MAGIC[..]
    {
        bail!("这不是 Threadline 配置文件");
    }

    Ok(response.body)
}

/// 桌面 API 用的形状：字节转 base64 走 JSON（WebView 读不了二进制）。
pub async fn fetch(address: &str) -> Result<MobileFetchResult> {
    let body = fetch_bytes(address).await?;
    Ok(MobileFetchResult {
        bytes: body.len(),
        data_base64: base64::engine::general_purpose::STANDARD.encode(&body),
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    use std::path::PathBuf;

    use tl_protocol::{CreateServerRequest, CredentialKind, RunMode};
    use tokio::io::{AsyncReadExt, AsyncWriteExt};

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
        let dir =
            std::env::temp_dir().join(format!("threadline-share-lan-{tag}-{}", std::process::id()));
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
        services
            .servers
            .create(CreateServerRequest {
                name: "家里".to_string(),
                host: "192.168.1.10".to_string(),
                port: 22,
                endpoints: Vec::new(),
                credential_id: String::new(),
                username: "root".to_string(),
                kind: Some(CredentialKind::Password),
                secret: None,
                passphrase: None,
                host_key_fingerprint: None,
                keepalive_secs: 30,
                enabled: false,
            })
            .expect("server");
        Fixture { dir, services }
    }

    /// 手写一次 GET：测试不想依赖 `net_local` 的私网校验（这里绑的是回环）。
    ///
    /// 连不上返回 `None`——「重新生成」之后旧端口可能已经关掉，那同样算地址失效。
    async fn raw_get(address: &str) -> Option<(u16, Vec<u8>)> {
        let rest = address.strip_prefix("http://").expect("http");
        let (authority, path) = rest.split_once('/').expect("path");
        let (host, port) = authority.split_once(':').expect("port");
        let Ok(mut stream) =
            tokio::net::TcpStream::connect((host, port.parse::<u16>().expect("port"))).await
        else {
            return None;
        };
        let request =
            format!("GET /{path} HTTP/1.1\r\nHost: {authority}\r\nConnection: close\r\n\r\n");
        if stream.write_all(request.as_bytes()).await.is_err() {
            return None;
        }
        let mut raw = Vec::new();
        if stream.read_to_end(&mut raw).await.is_err() {
            return None;
        }
        let split = raw.windows(4).position(|window| window == b"\r\n\r\n")?;
        let head = String::from_utf8_lossy(&raw[..split]).to_string();
        let status = head
            .split_whitespace()
            .nth(1)
            .and_then(|code| code.parse::<u16>().ok())?;
        Some((status, raw[split + 4..].to_vec()))
    }

    /// 地址态不吐口令；取走一次后切口令态，同一地址第二次 404。
    #[tokio::test]
    async fn address_is_one_time_and_flips_to_passphrase() {
        let f = fixture("one-time");
        let share = ShareLan::default();
        let started = share
            .start_with_ip(&f.services, false, Ipv4Addr::LOCALHOST)
            .await
            .expect("start");
        assert!(started.active);
        assert_eq!(started.phase, SharePhase::Address);
        assert!(started.passphrase.is_none(), "地址态屏幕上不能有口令");
        assert!(started.address.starts_with("http://127.0.0.1:"));
        assert_eq!(started.servers, 1);

        let (status, body) = raw_get(&started.address).await.expect("第一次必须能取");
        assert_eq!(status, 200);
        assert_eq!(&body[..4], b"TLMB", "取回来的必须是加密包");
        assert!(body.len() > 32);

        let after = share.status();
        assert_eq!(after.phase, SharePhase::Passphrase);
        assert!(after.address.is_empty(), "口令态地址必须消失");
        let passphrase = after.passphrase.expect("口令态要给口令");
        assert_eq!(passphrase.chars().count(), bundle_crypto::PASSPHRASE_LEN);
        // 口令与密文要对得上：这就是手机上要做的两步。
        let opened = bundle_crypto::open(&body, &passphrase).expect("open");
        assert_eq!(opened.servers[0].name, "家里");

        let (status, _) = raw_get(&started.address).await.expect("端口还开着");
        assert_eq!(status, 404, "同一地址只能用一次");
    }

    /// 重新生成：新地址、新口令，旧地址立刻失效。
    #[tokio::test]
    async fn regenerate_revokes_the_old_address() {
        let f = fixture("regenerate");
        let share = ShareLan::default();
        let first = share
            .start_with_ip(&f.services, false, Ipv4Addr::LOCALHOST)
            .await
            .expect("start");
        let second = share
            .start_with_ip(&f.services, false, Ipv4Addr::LOCALHOST)
            .await
            .expect("regenerate");

        assert_ne!(first.address, second.address, "每次地址都必须不同");
        assert_eq!(second.phase, SharePhase::Address);

        // 旧地址要么连接已被关掉，要么还在关的过程中——两种都必须是失效。
        if let Some((status, _)) = raw_get(&first.address).await {
            assert_eq!(status, 404, "旧地址必须立刻失效");
        }
        let (status, _) = raw_get(&second.address).await.expect("新地址必须能取");
        assert_eq!(status, 200);
    }

    /// 关窗即停：状态清空，端口释放（能重新绑同一个端口）。
    #[tokio::test]
    async fn stop_releases_the_port() {
        let f = fixture("stop");
        let share = ShareLan::default();
        let started = share
            .start_with_ip(&f.services, false, Ipv4Addr::LOCALHOST)
            .await
            .expect("start");
        let port: u16 = started
            .address
            .split(':')
            .nth(2)
            .and_then(|rest| rest.split('/').next())
            .and_then(|port| port.parse().ok())
            .expect("port");

        share.stop();
        assert!(!share.status().active);
        assert_eq!(share.status().phase, SharePhase::Idle);

        // 监听器已关闭：最多等到 2 秒就该能绑回来。
        let mut bound = false;
        for _ in 0..20 {
            if tokio::net::TcpListener::bind((Ipv4Addr::LOCALHOST, port))
                .await
                .is_ok()
            {
                bound = true;
                break;
            }
            tokio::time::sleep(std::time::Duration::from_millis(100)).await;
        }
        assert!(bound, "关闭对话框后端口必须释放");
    }

    /// 取包地址的三种拒绝：非 /s/ 路径、非私网、格式不对。
    #[tokio::test]
    async fn fetch_rejects_foreign_addresses() {
        for address in [
            "http://192.168.1.5:1234/other/token",
            "http://8.8.8.8:1234/s/token",
            "https://192.168.1.5:1234/s/token",
        ] {
            let error = fetch(address).await.expect_err(address);
            let text = error.to_string();
            assert!(
                text.contains("分享地址") || text.contains("局域网") || text.contains("局域网地址"),
                "{address} → {text}"
            );
        }
    }

    /// 日志与错误里只能留地址主体：path token 拿到就能取包。
    #[test]
    fn log_address_masks_the_path_token() {
        assert_eq!(
            mask_address("http://192.168.1.5:8080/s/abc123"),
            "http://192.168.1.5:8080/***"
        );
        let masked = mask_address("https://8.8.8.8:1234/other/token");
        assert!(!masked.contains("token"), "路径里的秘密不能进日志：{masked}");
        assert_eq!(mask_address("不是地址"), "<无法解析的地址>");
    }
}
