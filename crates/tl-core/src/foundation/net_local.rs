//! 本机局域网地址与「局域网 HTTP 地址」的解析。
//!
//! 归属：**底座**。拥有：本机私网 IPv4 的探测、私网段判定、`http://ip:port/path` 的拆解。
//! 提供：`private_ipv4` / `is_private_ipv4` / `parse_http_endpoint`。
//! **不含业务语义**：这个地址拿来做什么（分享配置包）由业务层回答。
//!
//! 为什么不用 Win32 枚举网卡：分享只需要**一个**对方手机能连到的本机地址，
//! 而这个地址就是「默认路由的出口地址」。UDP `connect` 不发包，只让内核选路，
//! 是拿到它最省事、且不依赖平台 API 的办法。选到 VPN 地址时结果可能是连不上的
//! 那一个私网地址——那种情况用户会看到「对方电脑没有响应」，比在界面里摆一排
//! 网卡让他猜更好。

use std::net::{IpAddr, Ipv4Addr, UdpSocket};

/// 探测目标：只用于让内核选出口地址，不会真的发包（UDP 无握手）。
///
/// 三档覆盖「有默认路由」「只有内网网关」「企业内网 10/8」三种常见拓扑。
const PROBES: [&str; 3] = ["8.8.8.8:80", "192.168.1.1:80", "10.0.0.1:80"];

/// 本机的私网 IPv4（拿不到时 `None`）。
pub fn private_ipv4() -> Option<Ipv4Addr> {
    for probe in PROBES {
        let Ok(socket) = UdpSocket::bind("0.0.0.0:0") else {
            continue;
        };
        if socket.connect(probe).is_err() {
            continue;
        }
        let Ok(local) = socket.local_addr() else {
            continue;
        };
        if let IpAddr::V4(ip) = local.ip() {
            if is_private_ipv4(ip) {
                return Some(ip);
            }
        }
    }
    None
}

/// 是否私网地址（RFC 1918）。回环不算：分享地址必须是别人能访问的那种。
pub fn is_private_ipv4(ip: Ipv4Addr) -> bool {
    let [a, b, _, _] = ip.octets();
    a == 10 || (a == 172 && (16..=31).contains(&b)) || (a == 192 && b == 168)
}

/// 拆开一个 `http://<ipv4>:<port><path>` 地址。
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct HttpEndpoint {
    pub ip: Ipv4Addr,
    pub port: u16,
    pub path: String,
}

/// 解析局域网地址。**只接受 http + 私网 IPv4 + 非空路径**：
///
/// - 不接受域名：对方给的必须是可直接访问的局域网地址，域名要 DNS，跨网络就失效；
/// - 不接受 https：本机的临时分享服务不发证书；
/// - 不接受公网 IP：那不是「同一局域网」，把配置包往公网发不该被这个入口允许。
pub fn parse_http_endpoint(input: &str) -> Result<HttpEndpoint, String> {
    let trimmed = input.trim();
    let rest = trimmed
        .strip_prefix("http://")
        .ok_or_else(|| "需要形如 http://192.168.1.5:47123/s/… 的局域网地址".to_string())?;
    let (authority, path) = match rest.find('/') {
        Some(index) => (&rest[..index], &rest[index..]),
        None => (rest, ""),
    };
    if path.is_empty() {
        return Err("地址里缺少路径（应为 /s/…）".to_string());
    }

    let (host, port_text) = authority
        .rsplit_once(':')
        .ok_or_else(|| "地址里缺少端口".to_string())?;
    if host.is_empty() {
        return Err("地址里缺少 IP".to_string());
    }
    let ip: Ipv4Addr = host
        .parse()
        .map_err(|_| "地址里必须是 IPv4（不支持域名）".to_string())?;
    if !is_private_ipv4(ip) {
        return Err("这个地址不在局域网内（仅支持同一局域网导入）".to_string());
    }
    let port: u16 = port_text
        .parse()
        .map_err(|_| "端口不是有效数字".to_string())?;
    if port == 0 {
        return Err("端口不能为 0".to_string());
    }

    Ok(HttpEndpoint {
        ip,
        port,
        path: path.to_string(),
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn private_ranges_are_recognised() {
        for address in ["10.1.2.3", "172.16.0.1", "172.31.255.254", "192.168.28.213"] {
            assert!(
                is_private_ipv4(address.parse().expect("ip")),
                "{address} 应判为私网"
            );
        }
        for address in [
            "127.0.0.1",
            "8.8.8.8",
            "172.32.0.1",
            "192.169.1.1",
            "169.254.1.1",
        ] {
            assert!(
                !is_private_ipv4(address.parse().expect("ip")),
                "{address} 不该判为私网"
            );
        }
    }

    #[test]
    fn address_is_split_into_ip_port_and_path() {
        let endpoint = parse_http_endpoint("http://192.168.28.213:47123/s/9f3c1e7a").expect("解析");
        assert_eq!(endpoint.ip.to_string(), "192.168.28.213");
        assert_eq!(endpoint.port, 47123);
        assert_eq!(endpoint.path, "/s/9f3c1e7a");
    }

    /// 每一种拒绝都要说清「为什么」，界面直接显示这句话。
    #[test]
    fn rejected_addresses_explain_themselves() {
        let cases = [
            ("https://192.168.1.5:1/s/a", "局域网地址"),
            ("http://example.com:1/s/a", "IPv4"),
            ("http://8.8.8.8:1/s/a", "不在局域网内"),
            ("http://192.168.1.5/s/a", "端口"),
            ("http://192.168.1.5:0/s/a", "端口不能为 0"),
            ("http://192.168.1.5:1234", "缺少路径"),
            ("192.168.1.5:1234/s/a", "局域网地址"),
        ];
        for (input, expected) in cases {
            let error = parse_http_endpoint(input).expect_err(input);
            assert!(
                error.contains(expected),
                "{input} 的错误应包含「{expected}」，实际是「{error}」"
            );
        }
    }
}
