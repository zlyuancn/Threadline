//! 助手侧的最小诊断日志：`%PUBLIC%\Threadline\logs\agent.log`。
//!
//! 归属：**Agent 壳**。托盘动作没有界面回执，出问题时只能靠它回答
//! "点了没反应到底卡在哪一步"。
//!
//! 两条约束：
//! - **行首是本地时间**：unix 秒对人没有意义，排障时第一眼要能对上用户说的"刚才"；
//! - **按大小轮转**：助手可能连开几周，不轮转会无限涨。保留 `agent.log` + `.1` + `.2`。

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
}
