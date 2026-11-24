//! 助手侧的诊断日志：`%PUBLIC%\Threadline\logs\agent.log`。
//!
//! 归属：**Agent 壳**。托盘动作没有界面回执，出问题时只能靠它回答
//! "点了没反应到底卡在哪一步"。
//!
//! 两条约束：
//! - **行首是本地时间**：unix 秒对人没有意义，排障时第一眼要能对上用户说的"刚才"；
//! - **按大小轮转**：助手可能连开几周，不轮转会无限涨。保留 `agent.log` + `.1` + `.2`。
//!
//! 日志页还要**读**这些文件（核心 7 天 + 助手 3 份）：核心日志与助手日志在同一个
//! `logs/` 目录里，由助手统一列清单、按文件读尾部、整目录合并导出。放在这里而不是
//! 走核心 `/logs` 的理由很实际：**核心起不来的时候最需要日志**，那时它自己的 HTTP
//! 接口是死的。读取只碰 `<data-dir>/logs` 下的白名单文件，名字必须过 [`is_plain_name`]。

use std::fs::OpenOptions;
use std::io::Write;
use std::path::Path;

/// 当前日志文件名。
const FILE: &str = "agent.log";
/// 单文件上限：1 MB。正常使用一天几十 KB，够回溯最近几天。
pub const MAX_BYTES: u64 = 1024 * 1024;
/// 保留份数（含当前这一份）。
pub const KEEP: usize = 3;

/// 日志目录（由调用方给，通常是 `<data-dir>/logs`）。
pub fn log_line(dir: &Path, message: &str) {
    if std::fs::create_dir_all(dir).is_err() {
        return;
    }
    rotate(dir, MAX_BYTES, KEEP);

    let Ok(mut file) = OpenOptions::new()
        .create(true)
        .append(true)
        .open(dir.join(FILE))
    else {
        return;
    };
    let _ = writeln!(file, "{}", line(&now_text(), message));
}

/// 低价值事件（例如 WebView 渲染开关的每次翻转）只在显式打开调试时才写。
///
/// 判据是环境变量 `THREADLINE_AGENT_DEBUG=1`/`true`：默认关闭，
/// 否则这些高频行会把真正有用的托盘动作淹掉。
pub fn debug_enabled() -> bool {
    matches!(
        std::env::var("THREADLINE_AGENT_DEBUG").as_deref(),
        Ok("1") | Ok("true") | Ok("TRUE")
    )
}

/// 按 `[2026-11-24 13:05:12] message` 拼一行。
pub fn line(stamp: &str, message: &str) -> String {
    format!("[{stamp}] {message}")
}

/// `agent.log` 达到上限时滚动：删最老的一份，其余依次后移，当前文件变成 `.1`。
pub fn rotate(dir: &Path, max_bytes: u64, keep: usize) {
    if keep < 2 {
        return;
    }
    let path = dir.join(FILE);
    let Ok(meta) = std::fs::metadata(&path) else {
        return;
    };
    if meta.len() < max_bytes {
        return;
    }

    let _ = std::fs::remove_file(dir.join(format!("{FILE}.{}", keep - 1)));
    for index in (1..keep - 1).rev() {
        let from = dir.join(format!("{FILE}.{index}"));
        let to = dir.join(format!("{FILE}.{}", index + 1));
        let _ = std::fs::rename(from, to);
    }
    let _ = std::fs::rename(&path, dir.join(format!("{FILE}.1")));
}

/* ───────────── 日志页：列清单、读尾部、合并导出 ───────────── */

/// 核心日志的固定前缀与后缀（与 `tl-core` 的 `foundation::logging` 同一形状）。
const CORE_PREFIX: &str = "core-";
const CORE_SUFFIX: &str = ".log";

/// 单次读取的最大行数。与核心 `/logs` 的 `MAX_TAIL` 同口径，
/// 再大也不会有第二个人在界面上翻。
pub const MAX_TAIL: usize = 2_000;

/// 单次读取只碰文件尾部这么多个字节（约 256 KB，够 2000 行中文日志）。
///
/// 核心日志按天切、**没有体积上限**：日志风暴时整读会让 3 秒一次的轮询
/// 变成 O(文件大小) 的重复劳动。
const TAIL_BYTES: u64 = 256 * 1024;

/// 导出时单个文件的字节上限：超过就截断并标注。
///
/// 不设上限的话，一个打满的 `agent.log`（1 MB × 3）加核心日志还能接受，
/// 但日志风暴下的单文件可能到几百 MB，合并时峰值内存是总体积的两倍。
const EXPORT_FILE_LIMIT: u64 = 4 * 1024 * 1024;

/// 日志页能看到的文件清单。
#[derive(Debug, Default, serde::Serialize, PartialEq, Eq)]
pub struct LogFiles {
    /// 核心日志，**日期降序**（最新在前）。
    pub core: Vec<String>,
    /// 助手日志，**新→旧**：`agent.log`、`agent.log.1`、`agent.log.2`。
    pub agent: Vec<String>,
}

/// 文件名必须是单纯的名字：不带目录分隔符、不带盘符/通配符，也不是 `.` / `..`。
///
/// 这是读取前的第一道闸：命令参数来自 WebView，不能拿它拼任意路径。
pub fn is_plain_name(name: &str) -> bool {
    !name.is_empty()
        && name != "."
        && name != ".."
        && name
            .chars()
            .all(|c| c.is_ascii_alphanumeric() || matches!(c, '-' | '_' | '.'))
}

/// `core-YYYY-MM-DD.log` 才算核心日志（形状固定，`core-broken.log` 不算）。
pub fn is_core_log(name: &str) -> bool {
    let Some(body) = name
        .strip_prefix(CORE_PREFIX)
        .and_then(|rest| rest.strip_suffix(CORE_SUFFIX))
    else {
        return false;
    };
    let bytes = body.as_bytes();
    bytes.len() == 10
        && bytes[4] == b'-'
        && bytes[7] == b'-'
        && bytes
            .iter()
            .enumerate()
            .all(|(index, byte)| index == 4 || index == 7 || byte.is_ascii_digit())
}

/// `agent.log` 或 `agent.log.N`（N 是保留份数内的编号）才算助手日志。
pub fn is_agent_log(name: &str) -> bool {
    if name == FILE {
        return true;
    }
    let Some(body) = name
        .strip_prefix(FILE)
        .and_then(|rest| rest.strip_prefix('.'))
    else {
        return false;
    };
    body.parse::<usize>()
        .map(|index| (1..KEEP).contains(&index))
        .unwrap_or(false)
}

/// 只认**普通文件**：不跟随符号链接 / 目录联接。
///
/// `%PUBLIC%\Threadline` 是可继承 `INTERACTIVE: Modify` 的共享目录，同机别的账户
/// 能往里放东西。名字白名单挡得住路径穿越，挡不住「名字合法、指向别处」的链接。
fn is_regular_file(dir: &Path, name: &str) -> bool {
    dir.join(name)
        .symlink_metadata()
        .map(|meta| meta.file_type().is_file())
        .unwrap_or(false)
}

/// 列出 `dir` 下可读的日志文件。目录不存在时返回空清单（不是错误）。
pub fn list(dir: &Path) -> LogFiles {
    let mut core: Vec<String> = Vec::new();
    if let Ok(entries) = std::fs::read_dir(dir) {
        for entry in entries.flatten() {
            // `DirEntry::file_type` 不跟随链接：junction / symlink 会以 is_symlink 出现。
            let regular = entry
                .file_type()
                .map(|kind| kind.is_file())
                .unwrap_or(false);
            if !regular {
                continue;
            }
            let Some(name) = entry.file_name().to_str().map(str::to_string) else {
                continue;
            };
            if is_core_log(&name) {
                core.push(name);
            }
        }
    }
    // 文件名里的日期是定宽补零的，字典序降序就是日期降序。
    core.sort_by(|left, right| right.cmp(left));

    let mut agent = Vec::new();
    for index in 0..KEEP {
        let name = if index == 0 {
            FILE.to_string()
        } else {
            format!("{FILE}.{index}")
        };
        if is_regular_file(dir, &name) {
            agent.push(name);
        }
    }
    LogFiles { core, agent }
}

/// 取文本最后 `limit` 行，返回「行」与「是否被截断」。
///
/// 不用 `lines()` 直接切分再倒序：日志可能只有几 MB，一次切分最省事也最不容易错。
pub fn tail_lines(text: &str, limit: usize) -> (Vec<String>, bool) {
    let limit = limit.max(1);
    let all: Vec<&str> = text.lines().collect();
    let truncated = all.len() > limit;
    let start = all.len().saturating_sub(limit);
    (
        all[start..].iter().map(|line| line.to_string()).collect(),
        truncated,
    )
}

/// 只读文件尾部（最多 [`TAIL_BYTES`]）再取最后 `limit` 行。
///
/// 返回的 `truncated` 在「文件比读到的字节多」时也为 `true`：只能确定前面还有内容，
/// 无法确定行数，保守地按截断显示。
pub fn read_tail(path: &Path, limit: usize) -> std::io::Result<(Vec<String>, bool)> {
    use std::io::{Read, Seek, SeekFrom};

    let mut file = std::fs::File::open(path)?;
    let size = file.metadata()?.len();
    let start = size.saturating_sub(TAIL_BYTES);
    file.seek(SeekFrom::Start(start))?;
    let mut buf = Vec::new();
    file.read_to_end(&mut buf)?;

    let mut text = String::from_utf8_lossy(&buf).into_owned();
    if start > 0 {
        // 起点多半落在某行中间：丢掉那半行，别把截断处当正文。
        if let Some(index) = text.find('\n') {
            text = text[index + 1..].to_string();
        }
    }
    let (lines, truncated) = tail_lines(&text, limit);
    Ok((lines, truncated || start > 0))
}

/// 把目录里所有保留日志拼成一份文本，每份前面加一行分隔标题。
///
/// 分段规则：**先核心（日期升序），再助手（`.2 → .1 → agent.log`）**，两组各自旧→新。
/// 不用全局时序：核心按天、助手按大小轮转，两者的时间轴本来就对不齐。
pub fn merged(dir: &Path) -> String {
    let files = list(dir);
    let mut ordered: Vec<&str> = files.core.iter().rev().map(String::as_str).collect();
    ordered.extend(files.agent.iter().rev().map(String::as_str));

    let mut out = String::new();
    for name in ordered {
        if !out.is_empty() && !out.ends_with('\n') {
            out.push('\n');
        }
        out.push_str(&format!("===== {name} =====\n"));

        match std::fs::read(dir.join(name)) {
            Ok(bytes) => {
                let cut = bytes.len() as u64 > EXPORT_FILE_LIMIT;
                let slice = if cut {
                    &bytes[..EXPORT_FILE_LIMIT as usize]
                } else {
                    &bytes[..]
                };
                let text = String::from_utf8_lossy(slice);
                out.push_str(&text);
                if !text.ends_with('\n') {
                    out.push('\n');
                }
                if cut {
                    out.push_str(&format!(
                        "（超过 {} MB，已截断）\n",
                        EXPORT_FILE_LIMIT / (1024 * 1024)
                    ));
                }
            }
            // 导出件要能解释「为什么少了一份」，静默跳过等于让人以为没写过日志。
            Err(_) => out.push_str("（读取失败，已跳过）\n"),
        }
    }
    out
}

/// 导出文件的默认名：`threadline-logs-20261124-130512.txt`。
pub fn export_name(stamp: &str) -> String {
    let digits: String = stamp.chars().filter(char::is_ascii_digit).collect();
    if digits.len() == 14 {
        format!("threadline-logs-{digits}.txt")
    } else {
        "threadline-logs.txt".to_string()
    }
}

/// 当前本地时间 `2026-11-24 13:05:12`。
///
/// 与核心共用同一套口径（`GetLocalTime`）；助手只有 Windows 形态，
/// 非 Windows 分支仅用于让测试与交叉检查能编译。
#[cfg(windows)]
pub fn now_text() -> String {
    use windows_sys::Win32::Foundation::SYSTEMTIME;
    use windows_sys::Win32::System::SystemInformation::GetLocalTime;

    let mut st = SYSTEMTIME {
        wYear: 0,
        wMonth: 0,
        wDayOfWeek: 0,
        wDay: 0,
        wHour: 0,
        wMinute: 0,
        wSecond: 0,
        wMilliseconds: 0,
    };
    // SAFETY: `GetLocalTime` 只写这个栈上的结构体，不保留指针。
    unsafe { GetLocalTime(&mut st) };
    format!(
        "{:04}-{:02}-{:02} {:02}:{:02}:{:02}",
        st.wYear, st.wMonth, st.wDay, st.wHour, st.wMinute, st.wSecond
    )
}

#[cfg(not(windows))]
pub fn now_text() -> String {
    let secs = std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_secs() as i64)
        .unwrap_or(0);
    let days = secs.div_euclid(86_400);
    let of_day = secs.rem_euclid(86_400);
    // 只用于编译兼容：非 Windows 下按 UTC 记，与日志文件名口径一致。
    let z = days + 719_468;
    let era = if z >= 0 { z } else { z - 146_096 } / 146_097;
    let doe = (z - era * 146_097) as u64;
    let yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365;
    let y = yoe as i64 + era * 400;
    let doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    let mp = (5 * doy + 2) / 153;
    let day = (doy - (153 * mp + 2) / 5 + 1) as u32;
    let month = if mp < 10 { mp + 3 } else { mp - 9 } as u32;
    let year = if month <= 2 { y + 1 } else { y };
    format!(
        "{year:04}-{month:02}-{day:02} {:02}:{:02}:{:02}",
        of_day / 3600,
        of_day % 3600 / 60,
        of_day % 60
    )
}

#[cfg(test)]
mod tests {
    use super::*;

    fn temp_dir(tag: &str) -> std::path::PathBuf {
        let dir = std::env::temp_dir().join(format!("tl-agent-log-{tag}-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(&dir).expect("mkdir");
        dir
    }

    #[test]
    fn line_starts_with_a_readable_timestamp() {
        assert_eq!(
            line("2026-11-24 13:05:12", "menu action: open"),
            "[2026-11-24 13:05:12] menu action: open"
        );
        let now = now_text();
        assert_eq!(now.len(), 19, "本地时间长度固定：{now}");
    }

    #[test]
    fn rotation_keeps_the_newest_three_files() {
        let dir = temp_dir("rotate");
        // 三个老文件的字节内容用来判断谁被挪到了哪。
        std::fs::write(dir.join("agent.log"), "current").expect("write current");
        std::fs::write(dir.join("agent.log.1"), "older").expect("write .1");
        // 让当前文件"达到上限"：rotate 只看大小，不看内容。
        std::fs::write(dir.join("agent.log"), vec![b'x'; 2048]).expect("grow current");

        rotate(&dir, 1024, 3);

        assert_eq!(
            std::fs::read(dir.join("agent.log.1")).expect(".1"),
            vec![b'x'; 2048],
            "当前文件要变成 .1"
        );
        assert_eq!(
            std::fs::read_to_string(dir.join("agent.log.2")).expect(".2"),
            "older",
            "原来的 .1 要变成 .2"
        );
        assert!(
            !dir.join("agent.log").exists(),
            "轮转后由下一次写入重新创建"
        );

        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn rotation_does_nothing_below_the_limit() {
        let dir = temp_dir("small");
        std::fs::write(dir.join("agent.log"), "short").expect("write");

        rotate(&dir, 1024, 3);

        assert_eq!(
            std::fs::read_to_string(dir.join("agent.log")).expect("still there"),
            "short"
        );
        assert!(!dir.join("agent.log.1").exists());

        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn write_line_appends_the_prefix() {
        let dir = temp_dir("append");
        log_line(&dir, "first");
        log_line(&dir, "second");

        let text = std::fs::read_to_string(dir.join("agent.log")).expect("read");
        let lines: Vec<&str> = text.lines().collect();
        assert_eq!(lines.len(), 2);
        assert!(lines[0].ends_with("] first"), "{text}");
        assert!(lines[1].ends_with("] second"), "{text}");

        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn list_keeps_only_known_log_names() {
        let dir = temp_dir("list");
        for name in [
            "core-2026-11-23.log",
            "core-2026-11-24.log",
            "core-broken.log",
            "agent.log",
            "agent.log.1",
            "agent.log.2",
            "agent.log.3",
            "hosts.result.json",
        ] {
            std::fs::write(dir.join(name), "x").expect("write");
        }

        let files = list(&dir);
        assert_eq!(
            files.core,
            vec!["core-2026-11-24.log", "core-2026-11-23.log"],
            "核心日志按日期降序；形状不对的不算"
        );
        assert_eq!(
            files.agent,
            vec!["agent.log", "agent.log.1", "agent.log.2"],
            "助手日志新→旧，超出保留份数的 .3 不在清单里"
        );

        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn tail_lines_keeps_the_end_and_reports_truncation() {
        let (lines, truncated) = tail_lines("1\n2\n3\n4\n5\n", 2);
        assert_eq!(lines, vec!["4", "5"]);
        assert!(truncated);

        let (lines, truncated) = tail_lines("1\n2\n", 10);
        assert_eq!(lines, vec!["1", "2"]);
        assert!(!truncated);
    }

    #[test]
    fn merged_orders_old_to_new_with_headers() {
        let dir = temp_dir("merged");
        std::fs::write(dir.join("core-2026-11-23.log"), "old-core\n").expect("write");
        std::fs::write(dir.join("core-2026-11-24.log"), "new-core").expect("write");
        std::fs::write(dir.join("agent.log.1"), "old-agent\n").expect("write");
        std::fs::write(dir.join("agent.log"), "new-agent\n").expect("write");

        let text = merged(&dir);
        let expected = concat!(
            "===== core-2026-11-23.log =====\n",
            "old-core\n",
            "===== core-2026-11-24.log =====\n",
            "new-core\n",
            "===== agent.log.1 =====\n",
            "old-agent\n",
            "===== agent.log =====\n",
            "new-agent\n",
        );
        assert_eq!(text, expected);

        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn plain_names_reject_paths_and_wildcards() {
        assert!(is_plain_name("core-2026-11-24.log"));
        assert!(is_plain_name("agent.log.2"));
        for name in [
            "",
            ".",
            "..",
            "a/b",
            "a\\b",
            "C:evil",
            "../agent.log",
            "a*b",
        ] {
            assert!(!is_plain_name(name), "应当拒绝：{name}");
        }
    }

    #[test]
    fn read_tail_reads_only_the_end_of_a_big_file() {
        let dir = temp_dir("read-tail");
        let path = dir.join("core-2026-11-24.log");
        // 每行 26 字节 × 20000 行 ≈ 508 KB，超过 TAIL_BYTES。
        let mut body = String::new();
        for index in 0..20_000 {
            body.push_str(&format!("{index:0>8} 0123456789abcdef\n"));
        }
        std::fs::write(&path, body).expect("write");

        let (lines, truncated) = read_tail(&path, 3).expect("tail");
        assert_eq!(
            lines,
            vec![
                "00019997 0123456789abcdef".to_string(),
                "00019998 0123456789abcdef".to_string(),
                "00019999 0123456789abcdef".to_string(),
            ]
        );
        assert!(truncated, "只读了尾部，必须标成已截断");

        std::fs::write(&path, "a\nb\n").expect("rewrite");
        let (lines, truncated) = read_tail(&path, 10).expect("tail");
        assert_eq!(lines, vec!["a", "b"]);
        assert!(!truncated);

        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn merged_marks_oversized_files() {
        let dir = temp_dir("oversize");
        std::fs::write(
            dir.join("core-2026-11-24.log"),
            vec![b'x'; EXPORT_FILE_LIMIT as usize + 16],
        )
        .expect("write");

        let text = merged(&dir);
        assert!(text.starts_with("===== core-2026-11-24.log =====\n"));
        assert!(text.contains("已截断"), "超限文件必须有标记");
        assert!(text.len() < EXPORT_FILE_LIMIT as usize + 1024);

        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn export_name_uses_a_timestamp() {
        assert_eq!(
            export_name("2026-11-24 13:05:12"),
            "threadline-logs-20261124130512.txt"
        );
        assert_eq!(export_name("unknown"), "threadline-logs.txt");
    }
}
