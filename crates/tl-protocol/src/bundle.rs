//! 手机配置包（`.tlmobile`）的**包内明文契约**。
//!
//! 归属：共享契约。拥有：包解出来的文档结构（服务器 / 服务 / 凭据载荷）、包体常量，
//! 以及「解密后给界面看什么」的预览结构。
//! 提供：`tl-core` 的加解密与合并、`tl-mobile` 的 UniFFI 映射共用同一份定义。
//! **不含任何判定规则**——能不能覆盖、覆盖后怎么落盘由 `tl-core` 的业务层回答。
//!
//! 字节级格式（magic / 版本 / salt / nonce / 密文）由 `tl-core::foundation::bundle` 拥有；
//! 这里只放**两端口径必须一致**的常量：
//!
//! ```text
//! 载荷 = magic "TLMB" ‖ 版本(1B) ‖ salt(16B) ‖ nonce(12B) ‖ AES-256-GCM 密文+tag
//! 明文 = gzip(JSON: BundleDocument)
//! key  = Argon2id(规范化口令, salt, m=64MiB, t=3, p=1, 32B)
//! ```
//!
//! 与桌面 `.threadline` 包的关系：那是前端 zip + 无凭据；这是给手机的加密单文件。
//! 两者字段语义对齐，但**各有各的版本号**，互不替代。

use serde::{Deserialize, Serialize};

use crate::{CredentialKind, HeaderRewrite, ServerEndpoint};

/// 包体魔数。选 4 字节是为了让「这不是手机配置包」能在一开始就回答。
pub const BUNDLE_MAGIC: [u8; 4] = *b"TLMB";

/// 包体版本。**只增不改**：加字段走 `serde(default)`，改语义才升这个数。
pub const BUNDLE_VERSION: u8 = 1;

/// 明文里的 `kind`。口令对但内容不是我们的（或被人换了别的东西）时靠它兜底。
pub const BUNDLE_KIND: &str = "threadline.mobile";

/// 解出来的完整配置：一次导入所需的全部内容。
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct BundleDocument {
    pub kind: String,
    /// 明文结构版本；与包体版本分开，便于「只加字段」时不动格式。
    pub schema_version: u32,
    /// 生成时间（ISO 8601）。手机显示「配置来自 11-23 10:12」。
    pub generated_at: String,
    pub app_version: String,
    pub servers: Vec<BundleServer>,
    /// 凭据载荷。**默认空**：日常同步不带凭据，新增服务器那一次才带。
    #[serde(default)]
    pub credentials: Vec<BundleCredential>,
}

/// 一台服务器及其全部服务（转发）。`id` 是**同步语义的锚点**：
/// 再次扫码时靠它认出「同一台」，整体替换。
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct BundleServer {
    pub id: String,
    pub name: String,
    pub host: String,
    pub port: u16,
    /// 双入口；空 = 只用 `host:port`。
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    pub endpoints: Vec<ServerEndpoint>,
    #[serde(default)]
    pub username: String,
    #[serde(default = "default_credential_kind")]
    pub credential_kind: CredentialKind,
    #[serde(default = "default_keepalive")]
    pub keepalive_secs: u32,
    /// 主机密钥指纹随包走：手机不提供「信任一台新主机」的界面，首次导入就要能连。
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub host_key_fingerprint: Option<String>,
    /// 指向 `credentials[]` 的包内 id；`None` = 这次不带凭据，手机上沿用已有的。
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub credential_id: Option<String>,
    #[serde(default)]
    pub forwards: Vec<BundleForward>,
}

/// 一条服务（端口转发）。字段与 `TunnelDto` 对齐，但**不含** `domain_host`
/// （由各机器自己分配）与 `icon`（首版手机磁贴用首字，不带图标以压包体）。
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct BundleForward {
    pub id: String,
    pub name: String,
    #[serde(default = "default_local_host")]
    pub local_host: String,
    pub local_port: u16,
    pub remote_host: String,
    pub remote_port: u16,
    #[serde(default = "default_scheme")]
    pub scheme: String,
    #[serde(default)]
    pub domain: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub remote_scheme: Option<String>,
    #[serde(default)]
    pub rewrite_http_headers: bool,
    #[serde(default)]
    pub header_rewrite: HeaderRewrite,
    #[serde(default)]
    pub open_path: String,
    #[serde(default)]
    pub note: String,
    #[serde(default)]
    pub group: String,
    #[serde(default = "default_true")]
    pub in_app: bool,
    #[serde(default)]
    pub auto_start: bool,
    /// 应用页里的排列序号；`None` = 包没带布局，按包内数组顺序。
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub app_order: Option<i32>,
}

/// 凭据载荷。`secret` / `passphrase` 是**明文**，只存在于加密包体与内存里，
/// 落盘前必须经 `CredentialStore`（Windows DPAPI / 安卓 Keystore）重新加密。
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct BundleCredential {
    /// 包内 id，只用于与 `BundleServer::credential_id` 关联；落地后换成核心生成的 `cred_*`。
    pub id: String,
    #[serde(default = "default_credential_kind")]
    pub kind: CredentialKind,
    #[serde(default)]
    pub username: String,
    pub secret: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub passphrase: Option<String>,
}

/// 解密后、落盘前的差异预览。**不改任何配置**，界面据此决定是否确认。
#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct BundlePreview {
    pub generated_at: String,
    pub app_version: String,
    /// 手机上还没有的服务器（按包内顺序）。
    #[serde(default)]
    pub added: Vec<String>,
    /// 将被整体替换的服务器（手机上已有同 id）。
    #[serde(default)]
    pub replaced: Vec<String>,
    /// 手机上保留不动的服务器（包里没出现）。
    #[serde(default)]
    pub kept: Vec<String>,
    /// 覆盖时会被断开重连的服务器（当前连着会话或有服务在跑）。
    #[serde(default)]
    pub disconnects: Vec<String>,
    /// 本次随包带来的凭据条数（不含凭据的同步包为 0）。
    #[serde(default)]
    pub credentials: usize,
}

/// 落盘结果。
#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct BundleApplyResult {
    pub added: usize,
    pub replaced: usize,
    pub kept: usize,
    pub credentials: usize,
    /// 因与手机上别的服务器重名而被自动改名的条目。
    #[serde(default)]
    pub renamed: Vec<BundleRename>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct BundleRename {
    pub from: String,
    pub to: String,
}

fn default_keepalive() -> u32 {
    30
}

fn default_credential_kind() -> CredentialKind {
    CredentialKind::Password
}

fn default_local_host() -> String {
    "127.0.0.1".to_string()
}

fn default_scheme() -> String {
    "tcp".to_string()
}

fn default_true() -> bool {
    true
}

#[cfg(test)]
mod tests {
    use super::*;

    /// 老包（没有 endpoints / credential_id / app_order）必须还能读：
    /// 新增字段一律 `default`，否则一次加字段就把所有旧包变成「损坏」。
    #[test]
    fn old_bundle_without_new_fields_still_parses() {
        let json = r#"{
            "kind": "threadline.mobile",
            "schema_version": 1,
            "generated_at": "2026-11-23T10:12:00+08:00",
            "app_version": "0.4.2",
            "servers": [{
                "id": "srv_home",
                "name": "家里",
                "host": "192.168.1.10",
                "port": 22,
                "forwards": [{
                    "id": "fwd_1",
                    "name": "面板",
                    "local_port": 8123,
                    "remote_host": "192.168.1.20",
                    "remote_port": 80
                }]
            }]
        }"#;
        let doc: BundleDocument = serde_json::from_str(json).expect("老包必须可读");
        assert_eq!(doc.kind, BUNDLE_KIND);
        assert!(doc.credentials.is_empty(), "没带凭据就是空数组");
        let server = &doc.servers[0];
        assert!(server.endpoints.is_empty());
        assert!(server.credential_id.is_none());
        assert_eq!(server.keepalive_secs, 30);
        let forward = &server.forwards[0];
        assert_eq!(forward.local_host, "127.0.0.1");
        assert_eq!(forward.scheme, "tcp");
        assert!(forward.in_app, "缺省出现在应用页");
        assert!(forward.app_order.is_none());
    }
}
