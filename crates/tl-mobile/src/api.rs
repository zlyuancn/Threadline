//! 门面暴露给 Kotlin 的数据形状。
//!
//! 纪律：这里只有**值类型与映射**，没有判定规则（规则在 `tl-core` 的 models 里）。

/// 一台服务器（桌面术语里叫「隧道」）在手机上的样子。
///
/// 只带界面要用的字段：凭据、keepalive 这些不出现——手机只消费，不配置。
#[derive(Debug, Clone, uniffi::Record)]
pub struct ServerInfo {
    pub id: String,
    pub name: String,
    /// `ssh` / `local`（手机上没有 `local`，保留字段是为了映射不丢信息）。
    pub kind: String,
    /// 默认入口（旧配置的唯一入口）。
    pub host: String,
    pub port: u16,
    pub username: String,
    pub enabled: bool,
    /// 还没有登录材料：界面据此提示「这台还没有登录材料」。
    pub needs_credential: bool,
    pub session_error: Option<String>,
    pub host_key_fingerprint: Option<String>,
    /// 内网 / 外网入口，已经格式化成 `host:port`；`None` = 没配这条。
    pub endpoint_lan: Option<String>,
    pub endpoint_wan: Option<String>,
}

/// 一条服务（桌面术语里叫「端口转发」）在手机上的样子。
#[derive(Debug, Clone, uniffi::Record)]
pub struct TunnelInfo {
    pub id: String,
    pub name: String,
    pub server_id: String,
    /// 本地监听地址（`127.0.0.x:port`）——内置浏览器直接拿它当 URL。
    pub local_host: String,
    pub local_port: u16,
    pub remote_host: String,
    pub remote_port: u16,
    pub scheme: String,
    /// `stopped` / `connecting` / `needs_trust` / `running` / `backoff` / `error`（与桌面同词）。
    pub state: String,
    pub last_error: Option<String>,
    pub in_app: bool,
    pub auto_start: bool,
    pub app_order: i32,
    pub open_path: String,
    pub note: String,
    /// 自定义图标（`data:image/...`）；空串表示没有，界面用名称首字兜底。
    pub icon: String,
    /// 应用分组名；空串 = 未分组。
    pub group: String,
    /// 访问域名（手机端只作本地 TLS 证书 SAN）。
    pub domain: String,
    /// 实际远端协议：`http` / `https`（由配置与 `scheme` 推导，编辑表单回填用）。
    pub remote_scheme: String,
}

/// 手机端新建 / 编辑应用转发的表单草稿（挂到已有服务器）。
#[derive(Debug, Clone, uniffi::Record)]
pub struct ForwardDraft {
    pub server_id: String,
    pub name: String,
    /// `http` / `https` / `tcp` / `rdp` / `ssh`（校验在核心模型）。
    pub scheme: String,
    pub local_port: u16,
    pub remote_host: String,
    pub remote_port: u16,
    /// 访问域名；空串 = 不用域名。
    pub domain: String,
    /// `http` / `https` / `auto`（空串等价 `auto`）。
    pub remote_scheme: String,
    pub open_path: String,
    pub note: String,
}

/// 应用分组清单（按桌面端排好的顺序）；空串组名不在其中。
#[derive(Debug, Clone, uniffi::Record)]
pub struct AppGroupInfo {
    pub name: String,
    pub order: i32,
}

/// 切「内网 / 外网」的结果：换了几条、哪几条没换过来。
#[derive(Debug, Clone, uniffi::Record)]
pub struct EndpointSwitch {
    pub mode: String,
    pub reconnected: u32,
    pub failures: Vec<String>,
}

/// 配置包解开后的差异预览（**还没落盘**）。
///
/// 覆盖不可撤销，所以确认页必须能说清「新增几台 / 覆盖哪几台 / 保留哪几台 /
/// 哪几台正在用会被断开」。这些清单都由核心算，界面只负责显示。
#[derive(Debug, Clone, uniffi::Record)]
pub struct BundlePreviewInfo {
    /// 包生成时间与版本：显示「配置来自 11-23 10:12」。
    pub generated_at: String,
    pub app_version: String,
    pub added: Vec<String>,
    pub replaced: Vec<String>,
    pub kept: Vec<String>,
    pub disconnects: Vec<String>,
    pub credentials: u32,
}

/// 确认后落盘的结果。
#[derive(Debug, Clone, uniffi::Record)]
pub struct BundleAppliedInfo {
    pub added: u32,
    pub replaced: u32,
    pub kept: u32,
    pub credentials: u32,
    /// 与手机上别的服务器重名而被自动改名的条目，已格式化成「原名 → 新名」。
    pub renamed: Vec<String>,
}

/// Kotlin 侧的加解密实现（安卓 Keystore）。
///
/// 主密钥由 Keystore 持有、**不可导出**；这里只暴露「给明文、还密文」这一步。
/// 密文布局由实现决定（当前 Kotlin 侧是 `nonce(12) || 密文+tag`），核心不解析它。
#[uniffi::export(callback_interface)]
pub trait KeystoreCipher: Send + Sync {
    fn seal(&self, plaintext: Vec<u8>) -> Result<Vec<u8>, MobileError>;

    fn open(&self, sealed: Vec<u8>) -> Result<Vec<u8>, MobileError>;
}

/// 一条 `-L` 转发的启动参数（A0 spike 只支持密码登录）。
#[derive(Debug, Clone, uniffi::Record)]
pub struct ForwardRequest {
    /// 公网那台跳板机 / 家里 sshd 的地址。
    pub server_host: String,
    pub server_port: u16,
    pub username: String,
    /// 密码。spike 阶段只在内存里用一次，不落盘。
    pub password: String,
    /// 已信任的主机密钥指纹；`None` = 首次连接，必须先由用户核对指纹。
    pub trusted_fingerprint: Option<String>,
    /// 本地监听地址（`127.0.0.1` / `127.0.0.x`）。
    pub listen_host: String,
    pub listen_port: u16,
    /// 从服务器那一侧要连的目标（家里内网地址）。
    pub remote_host: String,
    pub remote_port: u16,
    /// keepalive 秒数；`0` 取默认 30。
    pub keepalive_secs: u32,
}

/// 累计流量快照（界面自己两次采样做差）。
#[derive(Debug, Clone, Copy, uniffi::Record)]
pub struct TrafficCount {
    pub up: u64,
    pub down: u64,
}

/// 启动失败的分类。Kotlin 侧按类型分支，**不靠解析文案**。
///
/// 字段名刻意用 `reason` 而不是 `message`：UniFFI 会让 Error 变体的字段成为 Kotlin 异常类的属性，
/// 叫 `message` 会与 `Throwable.message` 撞车，生成的代码在 `FfiConverter` 里编译不过（overload ambiguity）。
#[derive(Debug, uniffi::Error)]
pub enum MobileError {
    /// 本地端口绑不上（被占用 / 无权限）。
    BindFailed { reason: String },
    /// 首次连接：必须把指纹给用户核对，再用它调一次。
    NeedsTrust { fingerprint: String },
    /// 指纹与记录不一致：**不提供"仍然继续"**。
    FingerprintMismatch { trusted: String, observed: String },
    /// 配置包不可用。`code` 让界面按类型分支，**不解析文案**：
    /// `not_a_bundle` / `newer_version` / `auth_failed` / `corrupted`。
    ImportRejected { code: String, reason: String },
    /// 其它失败；`reason` 已是人能读的原因（与桌面同口径）。
    Failed { reason: String },
}

impl std::fmt::Display for MobileError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        match self {
            MobileError::BindFailed { reason }
            | MobileError::ImportRejected { reason, .. }
            | MobileError::Failed { reason } => f.write_str(reason),
            MobileError::NeedsTrust { fingerprint } => {
                write!(f, "主机密钥待确认：{fingerprint}")
            }
            MobileError::FingerprintMismatch { trusted, observed } => {
                write!(f, "主机密钥与记录不一致（记录 {trusted}，实测 {observed}）")
            }
        }
    }
}

impl std::error::Error for MobileError {}
