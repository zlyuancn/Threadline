//! 拥有：随机 Bearer token 的生成（CSPRNG）。
//! 提供：`random_token`。
//! 允许调用：`getrandom`、`base64`。
//!
//! 每次 Core 启动轮换一次，写进 `control.json`；Agent 与 Wake 读同一个值。

use anyhow::{anyhow, Result};
use base64::Engine;

/// 生成 `bytes` 字节随机数的 Base64URL（无填充）表示。
pub fn random_token(bytes: usize) -> Result<String> {
    let mut buf = vec![0u8; bytes];
    getrandom::getrandom(&mut buf).map_err(|e| anyhow!("获取系统随机数失败：{e}"))?;
    Ok(base64::engine::general_purpose::URL_SAFE_NO_PAD.encode(buf))
}

/// 生成 `bytes` 字节随机数的小写十六进制表示（16 字节 → 32 字符）。
///
/// 用在需要「肉眼可核对、URL 里不用转义」的短标识上（局域网分享地址的 token）。
pub fn random_hex(bytes: usize) -> Result<String> {
    let mut buf = vec![0u8; bytes];
    getrandom::getrandom(&mut buf).map_err(|e| anyhow!("获取系统随机数失败：{e}"))?;
    let mut out = String::with_capacity(bytes * 2);
    for byte in buf {
        out.push(char::from_digit(u32::from(byte >> 4), 16).unwrap_or('0'));
        out.push(char::from_digit(u32::from(byte & 0x0f), 16).unwrap_or('0'));
    }
    Ok(out)
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::collections::HashSet;

    #[test]
    fn token_has_expected_entropy_and_is_url_safe() {
        let token = random_token(32).expect("token");
        // 32 字节 → Base64URL 43 个字符（无填充）
        assert_eq!(token.len(), 43);
        assert!(token
            .chars()
            .all(|c| c.is_ascii_alphanumeric() || c == '-' || c == '_'));
    }

    #[test]
    fn tokens_do_not_repeat() {
        let mut seen = HashSet::new();
        for _ in 0..64 {
            assert!(seen.insert(random_token(32).expect("token")));
        }
    }

    #[test]
    fn length_tracks_requested_bytes() {
        assert_eq!(random_token(16).expect("16").len(), 22);
        assert_eq!(random_token(48).expect("48").len(), 64);
    }

    /// 分享地址里的 token 是 32 位小写 hex（16 字节）：短、可核、URL 里不用转义。
    #[test]
    fn random_hex_is_lowercase_and_fixed_width() {
        let hex = random_hex(16).expect("hex");
        assert_eq!(hex.len(), 32);
        assert!(hex
            .chars()
            .all(|c| c.is_ascii_hexdigit() && !c.is_ascii_uppercase()));
        assert_ne!(hex, random_hex(16).expect("hex"));
    }
}
