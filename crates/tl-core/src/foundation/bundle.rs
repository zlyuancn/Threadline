//! 配置包（`.tlmobile`）的字节级格式与对称加密。
//!
//! 归属：**底座**。拥有：包体布局（magic / 版本 / salt / nonce / 密文）、口令派生
//! （Argon2id，固定参数）、AES-256-GCM 认证加密、gzip 压缩与解压上限、口令规范化。
//! 提供：`seal` / `open` / `normalize_passphrase`。
//! **不含业务语义**：包里有几台服务器、同 id 要不要覆盖，由业务层回答。
//! 允许调用：`argon2` / `aes-gcm` / `flate2` / `getrandom` / `tl-protocol` 的包契约。
//!
//! 参数固定、不接受调用方传入：两条通道（局域网分享 / 文件导出）与两台设备
//! （桌面导出 / 手机或另一台电脑导入）必须用同一套，否则「A 能解、B 解不开」。改参数等于换格式，升版本号。
//!
//! 错误分类只有四种，其中**口令错与内容被改动合并为 [`BundleError::AuthFailed`]**：
//! GCM 的认证标签只能回答「这组密钥+密文不成立」，密码学上分不开是口令错还是有人改了
//! 一个字节；分开报只会给用户假信息。界面文案按「口令不对，或文件已损坏」写。

use std::fmt;
use std::io::{Read, Write};

use aes_gcm::aead::Aead;
use aes_gcm::{Aes256Gcm, KeyInit, Nonce};
use argon2::{Algorithm, Argon2, Params, Version};
use flate2::read::GzDecoder;
use flate2::write::GzEncoder;
use flate2::Compression;
use tl_protocol::bundle::{BundleDocument, BUNDLE_KIND, BUNDLE_MAGIC, BUNDLE_VERSION};

/// salt 长度。每包随机，同一个口令两次导出得到的密钥不同。
pub const SALT_LEN: usize = 16;
/// GCM nonce 长度。**每包随机**：同口令重导出若复用 nonce，等于把密钥流重放。
pub const NONCE_LEN: usize = 12;
/// 派生密钥长度（AES-256）。
pub const KEY_LEN: usize = 32;
/// 头部长度：magic + 版本 + salt + nonce。
pub const HEADER_LEN: usize = 4 + 1 + SALT_LEN + NONCE_LEN;
/// GCM 认证标签长度（`aes-gcm` 追加在密文尾部）。
const TAG_LEN: usize = 16;

/// Argon2id 参数：内存 64 MiB、迭代 3 次、单线程、输出 32 字节。
///
/// 手机上一次约 0.3–1 s，桌面约 0.2 s。这是「32 字符口令 + 可接受延迟」的折中。
const ARGON_M_COST_KIB: u32 = 64 * 1024;
const ARGON_T_COST: u32 = 3;
const ARGON_P_COST: u32 = 1;

/// 解压后明文上限。防压缩炸弹：一份正常配置远小于这个数。
const MAX_PLAINTEXT_BYTES: usize = 8 * 1024 * 1024;

/// 包体错误。**没有**「口令错」与「被改动」两个分支——见模块注释。
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum BundleError {
    /// magic 不符：不是配置包。
    NotMobileBundle,
    /// 包体版本比本机支持的更新。界面文案要说「请先升级」，不要说「文件损坏」。
    UnsupportedVersion(u8),
    /// 口令不对，**或**内容被改动过（GCM 认证失败，两者不可区分）。
    AuthFailed,
    /// 结构不成立：太短、解压失败、JSON 或字段不合法。
    Corrupted,
}

impl fmt::Display for BundleError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            BundleError::NotMobileBundle => write!(f, "这不是 Threadline 配置文件"),
            BundleError::UnsupportedVersion(v) => {
                write!(f, "这个文件来自更新的版本（v{v}），请先升级客户端")
            }
            BundleError::AuthFailed => write!(f, "口令不对，或文件已损坏"),
            BundleError::Corrupted => write!(f, "文件已损坏或被改动过"),
        }
    }
}

impl std::error::Error for BundleError {}

/// 口令长度（字符）。32 个 base32 字符 = 160 bit：在这个长度上穷举不可行。
pub const PASSPHRASE_LEN: usize = 32;

/// base32 字母表（RFC 4648，无填充）：只含大写字母与 2–7，避开 `0/O`、`1/I` 这类肉眼陷阱。
const BASE32_ALPHABET: &[u8; 32] = b"ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";

/// 生成一个 32 字符 base32 口令（160 bit 随机）。
///
/// **由核心生成而不是前端**：口令与密文必须出自同一次调用（前端再随机一个，
/// 就会出现"口令对不上刚封好的包"）。两条通道（文件 / 局域网）用同一个函数。
pub fn generate_passphrase() -> Result<String, BundleError> {
    // 160 bit = 20 字节，正好整除成 32 个 base32 字符（无填充位）。
    let mut raw = [0u8; 20];
    random_bytes(&mut raw)?;
    Ok(base32_encode(&raw))
}

fn base32_encode(bytes: &[u8]) -> String {
    let mut out = String::with_capacity(bytes.len() * 8 / 5);
    let mut buffer: u32 = 0;
    let mut bits: u32 = 0;
    for &byte in bytes {
        buffer = (buffer << 8) | u32::from(byte);
        bits += 8;
        while bits >= 5 {
            bits -= 5;
            let index = ((buffer >> bits) & 0x1f) as usize;
            out.push(BASE32_ALPHABET[index] as char);
        }
    }
    if bits > 0 {
        let index = ((buffer << (5 - bits)) & 0x1f) as usize;
        out.push(BASE32_ALPHABET[index] as char);
    }
    out
}

/// 口令规范化：**两端口径必须一致**。
///
/// 去空白与连字符、转大写：用户从二维码 / 微信 / 密码管理器搬过来时常带
/// `A7K3-QM2X-…` 的分隔符或小写。只保留 ASCII 字母数字，其余一律忽略。
pub fn normalize_passphrase(input: &str) -> String {
    input
        .chars()
        .filter(char::is_ascii_alphanumeric)
        .map(|c| c.to_ascii_uppercase())
        .collect()
}

fn derive_key(passphrase: &str, salt: &[u8]) -> Result<[u8; KEY_LEN], BundleError> {
    let params =
        Params::new(ARGON_M_COST_KIB, ARGON_T_COST, ARGON_P_COST, Some(KEY_LEN)).map_err(|_| {
            // 参数是编译期常量，构造不出来说明代码写错了；对用户仍是"文件不可用"。
            BundleError::Corrupted
        })?;
    let argon = Argon2::new(Algorithm::Argon2id, Version::V0x13, params);
    let mut key = [0u8; KEY_LEN];
    argon
        .hash_password_into(normalize_passphrase(passphrase).as_bytes(), salt, &mut key)
        .map_err(|_| BundleError::Corrupted)?;
    Ok(key)
}

fn random_bytes(buf: &mut [u8]) -> Result<(), BundleError> {
    getrandom::getrandom(buf).map_err(|_| BundleError::Corrupted)
}

/// 加密成 `.tlmobile` 字节。同一份内容每次调用都不同（salt + nonce 随机）。
pub fn seal(document: &BundleDocument, passphrase: &str) -> Result<Vec<u8>, BundleError> {
    if normalize_passphrase(passphrase).is_empty() {
        return Err(BundleError::AuthFailed);
    }

    let json = serde_json::to_vec(document).map_err(|_| BundleError::Corrupted)?;
    let mut encoder = GzEncoder::new(Vec::new(), Compression::default());
    encoder
        .write_all(&json)
        .map_err(|_| BundleError::Corrupted)?;
    let compressed = encoder.finish().map_err(|_| BundleError::Corrupted)?;

    let mut salt = [0u8; SALT_LEN];
    random_bytes(&mut salt)?;
    let mut nonce = [0u8; NONCE_LEN];
    random_bytes(&mut nonce)?;

    let key = derive_key(passphrase, &salt)?;
    let cipher = Aes256Gcm::new_from_slice(&key).map_err(|_| BundleError::Corrupted)?;
    let ciphertext = cipher
        .encrypt(&Nonce::from(nonce), compressed.as_ref())
        .map_err(|_| BundleError::Corrupted)?;

    let mut out = Vec::with_capacity(HEADER_LEN + ciphertext.len());
    out.extend_from_slice(&BUNDLE_MAGIC);
    out.push(BUNDLE_VERSION);
    out.extend_from_slice(&salt);
    out.extend_from_slice(&nonce);
    out.extend_from_slice(&ciphertext);
    Ok(out)
}

/// 解密 `.tlmobile` 字节。任何一步不成立都返回错误，**不返回半成品**。
pub fn open(bytes: &[u8], passphrase: &str) -> Result<BundleDocument, BundleError> {
    // 先回答「是不是我们的包」，再说「这个包完整不完整」：
    // 用户选错文件时要听到「这不是 Threadline 配置文件」，而不是「文件已损坏」。
    if bytes.len() < 4 {
        return Err(BundleError::Corrupted);
    }
    if bytes[..4] != BUNDLE_MAGIC {
        return Err(BundleError::NotMobileBundle);
    }
    if bytes.len() < HEADER_LEN + TAG_LEN {
        return Err(BundleError::Corrupted);
    }
    let version = bytes[4];
    // 版本判断放在解密之前：新版本包的 salt/nonce 布局可能变，先解只会得到「不可用」。
    if version != BUNDLE_VERSION {
        return Err(BundleError::UnsupportedVersion(version));
    }

    let salt = &bytes[5..5 + SALT_LEN];
    let nonce: [u8; NONCE_LEN] = bytes[5 + SALT_LEN..HEADER_LEN]
        .try_into()
        .map_err(|_| BundleError::Corrupted)?;
    let ciphertext = &bytes[HEADER_LEN..];

    let key = derive_key(passphrase, salt)?;
    let cipher = Aes256Gcm::new_from_slice(&key).map_err(|_| BundleError::Corrupted)?;
    let compressed = cipher
        .decrypt(&Nonce::from(nonce), ciphertext)
        .map_err(|_| BundleError::AuthFailed)?;

    let mut json = Vec::new();
    GzDecoder::new(compressed.as_slice())
        .take(MAX_PLAINTEXT_BYTES as u64 + 1)
        .read_to_end(&mut json)
        .map_err(|_| BundleError::Corrupted)?;
    if json.len() > MAX_PLAINTEXT_BYTES {
        return Err(BundleError::Corrupted);
    }

    let document: BundleDocument =
        serde_json::from_slice(&json).map_err(|_| BundleError::Corrupted)?;
    if document.kind != BUNDLE_KIND {
        return Err(BundleError::NotMobileBundle);
    }
    Ok(document)
}

#[cfg(test)]
mod tests {
    use super::*;
    use tl_protocol::bundle::{BundleForward, BundleServer};

    const PASS: &str = "A7K3QM2X9PBD4H6R8T2VW5YZ3C7N4M6Q";

    fn sample() -> BundleDocument {
        BundleDocument {
            kind: BUNDLE_KIND.to_string(),
            schema_version: 1,
            generated_at: "2026-11-23T10:12:00+08:00".to_string(),
            app_version: "0.4.2".to_string(),
            servers: vec![BundleServer {
                id: "srv_home".to_string(),
                name: "家里".to_string(),
                host: "192.168.1.10".to_string(),
                port: 22,
                endpoints: Vec::new(),
                username: "root".to_string(),
                credential_kind: tl_protocol::CredentialKind::Password,
                keepalive_secs: 30,
                host_key_fingerprint: Some("SHA256:known".to_string()),
                credential_id: Some("cred_a".to_string()),
                forwards: vec![BundleForward {
                    id: "fwd_1".to_string(),
                    name: "面板".to_string(),
                    local_host: "127.0.0.1".to_string(),
                    local_port: 8123,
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
                }],
            }],
            credentials: vec![tl_protocol::bundle::BundleCredential {
                id: "cred_a".to_string(),
                kind: tl_protocol::CredentialKind::Password,
                username: "root".to_string(),
                secret: "hunter2".to_string(),
                passphrase: None,
            }],
            app_groups: Vec::new(),
        }
    }

    #[test]
    fn roundtrip_recovers_the_document() {
        let document = sample();
        let bytes = seal(&document, PASS).expect("seal");
        assert_eq!(&bytes[..4], b"TLMB");
        assert_eq!(bytes[4], BUNDLE_VERSION);
        // 密文里不得出现明文片段（gzip 后更不可能，但这条是兜底）。
        assert!(!bytes.windows(7).any(|w| w == b"hunter2"));

        let opened = open(&bytes, PASS).expect("open");
        assert_eq!(opened, document);
    }

    /// 带连字符 / 小写 / 空格的口令与原始口令等价——用户粘贴的形态不可控。
    #[test]
    fn passphrase_is_normalized_on_both_sides() {
        let document = sample();
        let pretty = "a7k3-qm2x-9pbd-4h6r-8t2v-w5yz-3c7n-4m6q";
        let bytes = seal(&document, pretty).expect("seal with dashes");
        let opened = open(&bytes, PASS).expect("open with canonical form");
        assert_eq!(opened.servers[0].id, "srv_home");
    }

    /// 口令错时返回 `AuthFailed` 而不是 panic。**与「改一个字节」同一个错误**：
    /// GCM 认证失败不区分原因，分开报是假信息。
    #[test]
    fn wrong_passphrase_fails_with_auth_failed() {
        let bytes = seal(&sample(), PASS).expect("seal");
        let err = open(&bytes, "WRONGPASSPHRASE00000000000000000000").expect_err("必须失败");
        assert_eq!(err, BundleError::AuthFailed);
    }

    #[test]
    fn tampered_ciphertext_fails_with_auth_failed() {
        let mut bytes = seal(&sample(), PASS).expect("seal");
        let last = bytes.len() - 1;
        bytes[last] ^= 0x01;
        assert_eq!(
            open(&bytes, PASS).expect_err("必须失败"),
            BundleError::AuthFailed
        );
    }

    #[test]
    fn tampered_salt_fails_with_auth_failed() {
        // 改 salt 等于换密钥：同样落到认证失败，而不是"文件损坏"。
        let mut bytes = seal(&sample(), PASS).expect("seal");
        bytes[5] ^= 0xFF;
        assert_eq!(
            open(&bytes, PASS).expect_err("必须失败"),
            BundleError::AuthFailed
        );
    }

    #[test]
    fn foreign_file_is_reported_as_not_a_bundle() {
        let err = open(b"PK\x03\x04this-is-a-zip-file-not-tlmb", PASS).expect_err("必须失败");
        assert_eq!(err, BundleError::NotMobileBundle);
    }

    #[test]
    fn newer_version_says_upgrade_instead_of_corrupt() {
        let mut bytes = seal(&sample(), PASS).expect("seal");
        bytes[4] = BUNDLE_VERSION + 1;
        assert_eq!(
            open(&bytes, PASS).expect_err("必须失败"),
            BundleError::UnsupportedVersion(BUNDLE_VERSION + 1)
        );
    }

    #[test]
    fn truncated_file_fails_instead_of_panicking() {
        let bytes = seal(&sample(), PASS).expect("seal");
        for cut in [0, 1, 4, HEADER_LEN - 1, HEADER_LEN] {
            assert_eq!(
                open(&bytes[..cut], PASS).expect_err("必须失败"),
                BundleError::Corrupted,
                "截断到 {cut} 字节时应报损坏"
            );
        }
    }

    /// 口令格式是两端口径的一部分：32 个 base32 字符，且每次都不一样。
    #[test]
    fn generated_passphrase_is_32_base32_chars_and_unique() {
        let a = generate_passphrase().expect("passphrase");
        let b = generate_passphrase().expect("passphrase");
        assert_eq!(a.len(), PASSPHRASE_LEN);
        assert_eq!(a.chars().count(), PASSPHRASE_LEN, "必须全是 ASCII 字符");
        assert!(
            a.bytes().all(|c| BASE32_ALPHABET.contains(&c)),
            "只允许 RFC 4648 字母表：{a}"
        );
        assert_ne!(a, b, "两次生成撞车说明随机源有问题");
    }

    /// 界面按 4 字符一组展示（带连字符），用户粘回来必须解得开。
    #[test]
    fn grouped_passphrase_still_opens_the_bundle() {
        let passphrase = generate_passphrase().expect("passphrase");
        let grouped: Vec<String> = passphrase
            .as_bytes()
            .chunks(4)
            .map(|chunk| String::from_utf8_lossy(chunk).to_string())
            .collect();
        let grouped = grouped.join("-").to_lowercase();

        let bytes = seal(&sample(), &passphrase).expect("seal");
        let opened = open(&bytes, &grouped).expect("分组 + 小写也必须能解");
        assert_eq!(opened.servers[0].id, "srv_home");
    }
}
