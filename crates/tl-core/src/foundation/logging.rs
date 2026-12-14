//! 日志落盘：按本地日期切文件、保留最近 7 天。
//!
//! 归属：**底座**。拥有：日志文件命名、按天切换、过期清理、写句柄。
//! 提供：`init`（装配 tracing）、`DailyWriter`、`file_name`、`expired_files`。
//! 允许调用：标准库与 `tracing-subscriber`（装配在壳层调用）。
//!
//! 两条纪律：
//! - **时间一律本地时间**：核心是给人排障的，"早上 8 点换文件"只会让人以为日志丢了；
//! - **写失败不能反过来弄坏业务**：目录不可写、磁盘满、句柄失效都静默丢弃，
//!   下次写入再重开。日志是旁路，不是关键路径。

use std::fs::{File, OpenOptions};
use std::io::{self, Write};
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex};

use tracing_subscriber::fmt::format::Writer;
use tracing_subscriber::fmt::time::FormatTime;
use tracing_subscriber::fmt::writer::MakeWriter;
use tracing_subscriber::layer::SubscriberExt;
use tracing_subscriber::util::SubscriberInitExt;
#[cfg(not(target_os = "android"))]
use tracing_subscriber::EnvFilter;

use crate::foundation::clock;

/// 保留最近多少个自然日（含今天）。
pub const KEEP_DAYS: i64 = 7;

const PREFIX: &str = "core-";
const SUFFIX: &str = ".log";

/// 某一天的日志文件名（本地日期）。
pub fn file_name(year: i32, month: u32, day: u32) -> String {
    format!("{PREFIX}{year:04}-{month:02}-{day:02}{SUFFIX}")
}

/// 从文件名解析日期；不是本模块的文件返回 `None`。
fn parse_date(name: &str) -> Option<(i32, u32, u32)> {
    let body = name.strip_prefix(PREFIX)?.strip_suffix(SUFFIX)?;
    let mut parts = body.split('-');
    let year = parts.next()?.parse().ok()?;
    let month = parts.next()?.parse().ok()?;
    let day = parts.next()?.parse().ok()?;
    if parts.next().is_some() {
        return None;
    }
    Some((year, month, day))
}

/// 是不是核心自己的日志文件（定宽的 `core-YYYY-MM-DD.log`）。
///
/// 同一个 `logs/` 目录里还躺着 `agent.log`：按"最新修改"挑文件会把它当成核心日志。
/// 名字必须与 [`file_name`] 逐字一致——`core-2026-1-5.log` 不是本进程写出来的形状。
pub fn is_core_log(name: &str) -> bool {
    let Some((year, month, day)) = parse_date(name) else {
        return false;
    };
    file_name(year, month, day) == name
}

/// 给定目录里的文件名与「今天」，列出应当删除的过期日志。
///
/// 判据是 `today - 文件日期 >= keep_days`：保留含今天的最近 `keep_days` 个自然日。
/// 未来日期（时钟回拨）不删；不是 `core-*.log` 的文件一律不碰。
pub fn expired_files(names: &[String], today_days: i64, keep_days: i64) -> Vec<String> {
    names
        .iter()
        .filter_map(|name| {
            let (year, month, day) = parse_date(name)?;
            let days = clock::days_from_civil(year as i64, month, day);
            (today_days - days >= keep_days).then(|| name.clone())
        })
        .collect()
}

/// 按天滚动的日志写入器。
///
/// 同时充当 `MakeWriter` 工厂与 `Writer`：内部状态是 `Arc<Mutex<..>>`，
/// 每条日志事件克隆一个句柄，写的时候才取锁。
///
/// **取锁必须有界**：这些 `tracing` 调用大量发生在异步 worker 上（每条请求、每次
/// 重连都记一行）。原来用 `lock()` 死等——只要有一个线程卡在写文件上（杀毒扫日志、
/// 磁盘忙），其余所有打日志的 worker 都会跟着挂住，控制面随之不应答。
/// 现在等不到就丢弃这一行：日志是旁路，丢一行远好过把运行时拖死。
#[derive(Clone)]
pub struct DailyWriter {
    dir: PathBuf,
    keep_days: i64,
    state: Arc<Mutex<State>>,
}

/// 等日志锁最多多久（超过就丢弃这一行）。
const LOG_LOCK_BUDGET: std::time::Duration = std::time::Duration::from_millis(200);

#[derive(Default)]
struct State {
    /// 当前句柄对应的「本地日」（自 1970-01-01 起的天数）。
    day: i64,
    file: Option<File>,
}

impl DailyWriter {
    pub fn new(dir: impl Into<PathBuf>) -> Self {
        Self::with_keep(dir, KEEP_DAYS)
    }

    pub fn with_keep(dir: impl Into<PathBuf>, keep_days: i64) -> Self {
        Self {
            dir: dir.into(),
            keep_days,
            state: Arc::new(Mutex::new(State::default())),
        }
    }

    /// 有界取锁：拿不到就返回 `None`，调用方丢弃这一行。
    fn try_lock(&self) -> Option<std::sync::MutexGuard<'_, State>> {
        let deadline = std::time::Instant::now() + LOG_LOCK_BUDGET;
        loop {
            match self.state.try_lock() {
                Ok(guard) => return Some(guard),
                Err(std::sync::TryLockError::Poisoned(poisoned)) => {
                    return Some(poisoned.into_inner())
                }
                Err(std::sync::TryLockError::WouldBlock) => {
                    if std::time::Instant::now() >= deadline {
                        return None;
                    }
                    std::thread::sleep(std::time::Duration::from_millis(1));
                }
            }
        }
    }

    /// 句柄为空或本地日期变了就换文件；顺手清一次过期日志。
    ///
    /// 返回 `Err` 只表示「这次没换成」，调用方已经不再关心——写失败一律静默。
    fn roll(&self, state: &mut State) -> io::Result<()> {
        let now = clock::now_local();
        let today = clock::days_from_civil(now.year as i64, now.month, now.day);
        if state.file.is_some() && state.day == today {
            return Ok(());
        }

        // 先断开旧句柄：文件可能已被删除/改名，继续写没有意义。
        state.file = None;
        std::fs::create_dir_all(&self.dir)?;
        let path = self.dir.join(file_name(now.year, now.month, now.day));
        let file = OpenOptions::new().create(true).append(true).open(&path)?;
        state.file = Some(file);
        state.day = today;
        self.cleanup(today);
        Ok(())
    }

    fn cleanup(&self, today: i64) {
        let Ok(entries) = std::fs::read_dir(&self.dir) else {
            return;
        };
        let names: Vec<String> = entries
            .flatten()
            .filter(|entry| entry.path().is_file())
            .filter_map(|entry| entry.file_name().into_string().ok())
            .collect();
        for name in expired_files(&names, today, self.keep_days) {
            let _ = std::fs::remove_file(self.dir.join(name));
        }
    }
}

impl<'a> MakeWriter<'a> for DailyWriter {
    type Writer = DailyWriter;

    fn make_writer(&'a self) -> Self::Writer {
        self.clone()
    }
}

impl Write for DailyWriter {
    fn write(&mut self, buf: &[u8]) -> io::Result<usize> {
        // 拿不到锁就丢弃这一行：日志是旁路，不能反过来卡住业务线程。
        let Some(mut state) = self.try_lock() else {
            return Ok(buf.len());
        };
        let _ = self.roll(&mut state);

        if let Some(file) = state.file.as_mut() {
            if file.write_all(buf).is_err() {
                // 句柄坏了就扔掉，下一次写入重新打开。
                state.file = None;
            }
        }
        // 永远报告成功：写不进日志不该让业务跟着失败。
        Ok(buf.len())
    }

    fn flush(&mut self) -> io::Result<()> {
        let Some(mut state) = self.try_lock() else {
            return Ok(());
        };
        if let Some(file) = state.file.as_mut() {
            let _ = file.flush();
        }
        Ok(())
    }
}

/// 只装配文件层：给「stdout 无人接管」的宿主用（安卓的 stdout 不接 logcat）。
///
/// 全局 subscriber 一个进程只能装一次，`try_init` 失败（已经装过）静默返回——
/// 重复调 `init`（例如核心启动失败后重试）不该把宿主带崩。
///
/// 手机上没有 `RUST_LOG` 这类环境变量，用固定级别即可：**不引 `EnvFilter`**，
/// 免得把它的正则引擎打进 APK（实测 arm64 `.so` 少约 0.9 MiB）。
pub fn init_file(log_dir: &Path) {
    let file_layer = tracing_subscriber::fmt::layer()
        .with_ansi(false)
        .with_timer(LogTime)
        .with_writer(DailyWriter::new(log_dir));

    let _ = tracing_subscriber::registry()
        .with(tracing_subscriber::filter::LevelFilter::INFO)
        .with(file_layer)
        .try_init();
}

/// 装配 tracing：stdout + 按天文件，两级同一套时间格式与过滤条件。
///
/// 文件侧失败不在这里报错——`DailyWriter` 自己会重试，最坏情况只剩 stdout。
/// 只有桌面壳用它；安卓走 [`init_file`]（固定级别，不带 `EnvFilter`）。
#[cfg(not(target_os = "android"))]
pub fn init(log_dir: &Path) {
    let filter = EnvFilter::try_from_default_env().unwrap_or_else(|_| EnvFilter::new("info"));

    let stdout_layer = tracing_subscriber::fmt::layer()
        .with_timer(LogTime)
        .with_writer(io::stdout);
    // 文件里不要 ANSI 转义：用编辑器/记事本打开时那些字符是噪音。
    let file_layer = tracing_subscriber::fmt::layer()
        .with_ansi(false)
        .with_timer(LogTime)
        .with_writer(DailyWriter::new(log_dir));

    tracing_subscriber::registry()
        .with(filter)
        .with(stdout_layer)
        .with(file_layer)
        .init();
}

/// tracing 的时间戳：与日志行首一致的本地时间。
pub struct LogTime;

impl FormatTime for LogTime {
    fn format_time(&self, w: &mut Writer<'_>) -> std::fmt::Result {
        write!(w, "{}", clock::now_local_text())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn temp_dir(tag: &str) -> PathBuf {
        let dir = std::env::temp_dir().join(format!("tl-log-{tag}-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        let _ = std::fs::remove_file(&dir);
        dir
    }

    #[test]
    fn file_name_is_local_date() {
        assert_eq!(file_name(2026, 11, 24), "core-2026-11-24.log");
        assert_eq!(file_name(2026, 1, 5), "core-2026-01-05.log");
    }

    #[test]
    fn only_dated_core_names_are_core_logs() {
        assert!(is_core_log("core-2026-11-24.log"));
        assert!(!is_core_log("core-broken.log"));
        assert!(!is_core_log("core-2026-11-24.log.1"));
        assert!(!is_core_log("agent.log"));
        assert!(!is_core_log("agent.log.1"));
    }

    #[test]
    fn expiry_keeps_the_last_seven_days() {
        let today = clock::days_from_civil(2026, 11, 24);
        let names: Vec<String> = (17..=25)
            .map(|day| file_name(2026, 11, day))
            .chain([
                file_name(2026, 10, 1),
                "agent.log".to_string(),
                "core-broken.log".to_string(),
            ])
            .collect();

        let expired = expired_files(&names, today, KEEP_DAYS);
        assert_eq!(
            expired,
            vec![file_name(2026, 11, 17), file_name(2026, 10, 1)],
            "24 号保留 18..=24；17 号刚好满 7 天要删；非本前缀不碰"
        );
    }

    #[test]
    fn future_dated_files_are_not_deleted() {
        let today = clock::days_from_civil(2026, 11, 24);
        let names = vec![file_name(2027, 1, 1)];
        assert!(expired_files(&names, today, KEEP_DAYS).is_empty());
    }

    #[test]
    fn writes_into_todays_file() {
        let dir = temp_dir("write");
        let mut writer = DailyWriter::new(&dir);
        writer.write_all(b"hello\n").expect("日志写入不报错");
        writer.flush().expect("flush 不报错");

        let now = clock::now_local();
        let path = dir.join(file_name(now.year, now.month, now.day));
        let text = std::fs::read_to_string(&path).expect("文件已生成");
        assert!(text.contains("hello"), "写进的是当天的文件：{text}");

        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn unwritable_directory_is_swallowed() {
        // 把一个**文件**当目录：`create_dir_all` 必然失败，写入仍不能报错。
        let path = temp_dir("unwritable");
        std::fs::write(&path, b"occupied").expect("占位文件");

        let mut writer = DailyWriter::new(&path);
        writer
            .write_all(b"dropped")
            .expect("写不进日志也要返回成功");

        let _ = std::fs::remove_file(&path);
    }
}
