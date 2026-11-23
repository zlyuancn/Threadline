//! 一个只够用的 HTTP/1.1 `GET` 客户端。
//!
//! 归属：**底座**。拥有：明文 HTTP 的一问一答（发请求、读响应、拆头与体、超时、体积上限）。
//! 提供：`get`。
//! **不含业务语义**：取回来的是什么（配置包）由业务层回答。
//!
//! 为什么不用 `reqwest`：全工程只需要「从局域网地址取一个小文件」这一件事，
//! 为它引入一整套 HTTP 客户端（含 TLS、连接池、DNS）不划算；这里只支持
//! `http://` 明文、`Connection: close`、`Content-Length` 定长响应——**恰好是
//! 我们自己的分享服务给出的形状**。遇到 chunked / 重定向直接报错，不猜。

use std::time::Duration;

use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::TcpStream;

use crate::foundation::net_local::HttpEndpoint;

/// 头部上限：正常响应几百字节，超过这个数说明对端不是我们的分享服务。
const MAX_HEADER_BYTES: usize = 16 * 1024;

/// 一次取包的总时限。局域网里 5 秒还拿不到，就是对方没响应。
pub const DEFAULT_TIMEOUT: Duration = Duration::from_secs(5);

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct HttpResponse {
    pub status: u16,
    pub content_type: String,
    pub body: Vec<u8>,
}

/// 取一次。`max_body` 是响应体上限（超过即失败，不截断）。
pub async fn get(endpoint: &HttpEndpoint, max_body: usize) -> Result<HttpResponse, String> {
    let request = format!(
        "GET {} HTTP/1.1\r\nHost: {}:{}\r\nAccept: application/octet-stream\r\nConnection: close\r\n\r\n",
        endpoint.path, endpoint.ip, endpoint.port
    );

    let exchange = async {
        let mut stream = TcpStream::connect((endpoint.ip, endpoint.port))
            .await
            .map_err(|e| format!("连不上 {}:{}（{e}）", endpoint.ip, endpoint.port))?;
        stream
            .write_all(request.as_bytes())
            .await
            .map_err(|e| format!("发送请求失败（{e}）"))?;

        let mut raw: Vec<u8> = Vec::new();
        let mut buf = [0u8; 8192];
        loop {
            let read = stream
                .read(&mut buf)
                .await
                .map_err(|e| format!("读取响应失败（{e}）"))?;
            if read == 0 {
                break;
            }
            raw.extend_from_slice(&buf[..read]);
            // 上限按「头 + 体」整体卡：定长体还没读完就超了，不必再等。
            if raw.len() > max_body + MAX_HEADER_BYTES {
                return Err("对方发来的内容太大，不是配置包".to_string());
            }
        }
        parse(&raw, max_body)
    };

    tokio::time::timeout(DEFAULT_TIMEOUT, exchange)
        .await
        .map_err(|_| "对方电脑没有响应：确认两台在同一局域网，且分享窗口还开着".to_string())?
}

fn parse(raw: &[u8], max_body: usize) -> Result<HttpResponse, String> {
    let split = find(raw, b"\r\n\r\n").ok_or_else(|| "响应不完整（没有头部结束）".to_string())?;
    let head = String::from_utf8_lossy(&raw[..split]);
    let body = &raw[split + 4..];

    let mut lines = head.split("\r\n");
    let status_line = lines.next().unwrap_or_default();
    let status = status_line
        .split_whitespace()
        .nth(1)
        .and_then(|code| code.parse::<u16>().ok())
        .ok_or_else(|| "响应状态行无法识别".to_string())?;

    let mut content_type = String::new();
    let mut content_length: Option<usize> = None;
    for line in lines {
        let Some((name, value)) = line.split_once(':') else {
            continue;
        };
        let name = name.trim().to_ascii_lowercase();
        let value = value.trim();
        match name.as_str() {
            "content-type" => content_type = value.to_string(),
            "content-length" => content_length = value.parse::<usize>().ok(),
            "transfer-encoding" => {
                // 我们自己的服务端不用 chunked；见到就明说，而不是把分块标记当成内容。
                return Err("对方用了不支持的传输编码（chunked）".to_string());
            }
            _ => {}
        }
    }

    if status != 200 {
        return Err(match status {
            404 => "地址已失效：请对方点「重新生成」后再扫".to_string(),
            _ => format!("对方返回了 HTTP {status}"),
        });
    }
    let body = match content_length {
        Some(length) => {
            if length > max_body {
                return Err("对方发来的内容太大，不是配置包".to_string());
            }
            if body.len() < length {
                return Err("响应不完整（内容被截断）".to_string());
            }
            body[..length].to_vec()
        }
        None => {
            if body.len() > max_body {
                return Err("对方发来的内容太大，不是配置包".to_string());
            }
            body.to_vec()
        }
    };

    Ok(HttpResponse {
        status,
        content_type,
        body,
    })
}

fn find(haystack: &[u8], needle: &[u8]) -> Option<usize> {
    if needle.is_empty() || haystack.len() < needle.len() {
        return None;
    }
    haystack
        .windows(needle.len())
        .position(|window| window == needle)
}

#[cfg(test)]
mod tests {
    use super::*;

    const BODY: &[u8] = b"TLMBdemo-bytes";

    fn raw_response(headers: &str) -> Vec<u8> {
        let mut raw = Vec::new();
        raw.extend_from_slice(headers.as_bytes());
        raw.extend_from_slice(BODY);
        raw
    }

    #[test]
    fn content_length_response_is_split_correctly() {
        let raw = raw_response(&format!(
            "HTTP/1.1 200 OK\r\nContent-Type: application/octet-stream\r\nContent-Length: {}\r\n\r\n",
            BODY.len()
        ));
        let response = parse(&raw, 1024).expect("解析");
        assert_eq!(response.status, 200);
        assert_eq!(response.content_type, "application/octet-stream");
        assert_eq!(response.body, BODY);
    }

    /// 404 要翻译成用户能行动的一句话，而不是「HTTP 404」。
    #[test]
    fn expired_address_says_regenerate() {
        let raw = b"HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n\r\n".to_vec();
        let error = parse(&raw, 1024).expect_err("必须失败");
        assert!(error.contains("重新生成"), "{error}");
    }

    #[test]
    fn oversized_and_chunked_are_refused() {
        let raw = raw_response(&format!(
            "HTTP/1.1 200 OK\r\nContent-Length: {}\r\n\r\n",
            BODY.len()
        ));
        assert!(parse(&raw, 4).is_err(), "超过上限必须失败");

        let raw = b"HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n".to_vec();
        let error = parse(&raw, 1024).expect_err("chunked 必须失败");
        assert!(error.contains("chunked"), "{error}");
    }

    #[test]
    fn truncated_body_is_refused() {
        let raw = b"HTTP/1.1 200 OK\r\nContent-Length: 99\r\n\r\nshort".to_vec();
        let error = parse(&raw, 1024).expect_err("必须失败");
        assert!(error.contains("截断"), "{error}");
    }

    #[test]
    fn missing_header_terminator_is_refused() {
        let raw = b"HTTP/1.1 200 OK\r\nContent-Length: 1".to_vec();
        assert!(parse(&raw, 1024).is_err());
    }
}
