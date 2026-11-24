//! 拥有：时间戳格式化的纯实现（UTC ISO-8601 + 本地时间）。
//! 提供：`now_iso8601` / `to_iso8601` / `now_local` / `now_local_text` / `today_days`。
//! 允许调用：标准库、Win32（`GetLocalTime`）与 Android libc（`localtime_r`）；其余平台退回 UTC。
//!
//! 为什么自己写：只为了给 `control.json` / 观测指纹 / 日志写人类可读时间戳，
//! 为此引入整个日期库不划算。算法是公开的 civil-from-days，已用已知时间点锁定测试。

use std::time::{SystemTime, UNIX_EPOCH};

/// 当前时刻（UTC，`YYYY-MM-DDTHH:MM:SSZ`）。
pub fn now_iso8601() -> String {
    let secs = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_secs() as i64)
        .unwrap_or(0);
    to_iso8601(secs)
}

/// Unix 秒 → `YYYY-MM-DDTHH:MM:SSZ`（UTC）。
pub fn to_iso8601(secs_since_epoch: i64) -> String {
    let days = secs_since_epoch.div_euclid(86_400);
    let secs_of_day = secs_since_epoch.rem_euclid(86_400);
    let (year, month, day) = civil_from_days(days);
    let hour = secs_of_day / 3600;
    let minute = (secs_of_day % 3600) / 60;
    let second = secs_of_day % 60;
    format!("{year:04}-{month:02}-{day:02}T{hour:02}:{minute:02}:{second:02}Z")
}

/// `civil_from_days` 的逆函数：公历年月日 → 自 1970-01-01 起的天数。
///
/// 日志保留策略要算「今天 - N 天」，没有它就只能用字符串比较硬凑。
pub fn days_from_civil(year: i64, month: u32, day: u32) -> i64 {
    let y = if month <= 2 { year - 1 } else { year };
    let era = if y >= 0 { y } else { y - 399 } / 400;
    let yoe = (y - era * 400) as u64; // [0, 399]
    let mp = if month > 2 { month - 3 } else { month + 9 } as u64; // [0, 11]
    let doy = (153 * mp + 2) / 5 + day as u64 - 1; // [0, 365]
    let doe = yoe * 365 + yoe / 4 - yoe / 100 + doy; // [0, 146096]
    era * 146_097 + doe as i64 - 719_468
}

/// 本地时间的年月日时分秒（不带时区偏移）。
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct LocalStamp {
    pub year: i32,
    pub month: u32,
    pub day: u32,
    pub hour: u32,
    pub minute: u32,
    pub second: u32,
}

/// 当前本地时间。
///
/// Windows 用 `GetLocalTime`、Android 用 `localtime_r`（都是系统替你算好时区与夏令时）；
/// 其它平台没有可靠的本地偏移来源，退回 UTC。
#[cfg(windows)]
pub fn now_local() -> LocalStamp {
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
    LocalStamp {
        year: st.wYear as i32,
        month: st.wMonth as u32,
        day: st.wDay as u32,
        hour: st.wHour as u32,
        minute: st.wMinute as u32,
        second: st.wSecond as u32,
    }
}

#[cfg(not(windows))]
pub fn now_local() -> LocalStamp {
    // 安卓的日志要按本地日期切文件：交给 bionic 的 `localtime_r` 算时区与夏令时，
    // 与桌面 `GetLocalTime` 同一语义。失败（极罕见）再退回 UTC。
    #[cfg(target_os = "android")]
    if let Some(stamp) = android_local() {
        return stamp;
    }
    utc_fallback()
}

#[cfg(target_os = "android")]
fn android_local() -> Option<LocalStamp> {
    let secs = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_secs() as libc::time_t)
        .ok()?;
    let mut tm: libc::tm = unsafe { std::mem::zeroed() };
    // SAFETY: `localtime_r` 只写这个栈上的结构体，不保留指针。
    if unsafe { libc::localtime_r(&secs, &mut tm) }.is_null() {
        return None;
    }
    Some(LocalStamp {
        year: tm.tm_year + 1900,
        month: (tm.tm_mon + 1) as u32,
        day: tm.tm_mday as u32,
        hour: tm.tm_hour as u32,
        minute: tm.tm_min as u32,
        second: tm.tm_sec as u32,
    })
}

/// 没有本地时区来源时的兜底：按 UTC 折算。
#[cfg(not(windows))]
fn utc_fallback() -> LocalStamp {
    let secs = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_secs() as i64)
        .unwrap_or(0);
    let days = secs.div_euclid(86_400);
    let of_day = secs.rem_euclid(86_400);
    let (year, month, day) = civil_from_days(days);
    LocalStamp {
        year: year as i32,
        month,
        day,
        hour: (of_day / 3600) as u32,
        minute: (of_day % 3600 / 60) as u32,
        second: (of_day % 60) as u32,
    }
}

/// 当前本地时间，日志行首用：`2026-11-24 13:05:12`。
pub fn now_local_text() -> String {
    let t = now_local();
    format!(
        "{:04}-{:02}-{:02} {:02}:{:02}:{:02}",
        t.year, t.month, t.day, t.hour, t.minute, t.second
    )
}

/// 今天（本地日期）距 1970-01-01 的天数。日志保留策略按它比较。
pub fn today_days() -> i64 {
    let t = now_local();
    days_from_civil(t.year as i64, t.month, t.day)
}

/// Howard Hinnant 的 civil_from_days：自 1970-01-01 起的天数 → 公历年月日。
fn civil_from_days(days: i64) -> (i64, u32, u32) {
    let z = days + 719_468;
    let era = if z >= 0 { z } else { z - 146_096 } / 146_097;
    let doe = (z - era * 146_097) as u64; // [0, 146096]
    let yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365; // [0, 399]
    let y = yoe as i64 + era * 400;
    let doy = doe - (365 * yoe + yoe / 4 - yoe / 100); // [0, 365]
    let mp = (5 * doy + 2) / 153; // [0, 11]
    let d = (doy - (153 * mp + 2) / 5 + 1) as u32; // [1, 31]
    let m = if mp < 10 { mp + 3 } else { mp - 9 } as u32; // [1, 12]
    (if m <= 2 { y + 1 } else { y }, m, d)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn epoch_is_1970() {
        assert_eq!(to_iso8601(0), "1970-01-01T00:00:00Z");
    }

    #[test]
    fn known_timestamps_map_correctly() {
        // 2026-10-19T00:00:00Z
        assert_eq!(to_iso8601(1_792_368_000), "2026-10-19T00:00:00Z");
        // 2000-03-01T12:34:56Z（跨闰年边界）
        assert_eq!(to_iso8601(951_914_096), "2000-03-01T12:34:56Z");
        // 2024-02-29T23:59:59Z（闰日）
        assert_eq!(to_iso8601(1_709_251_199), "2024-02-29T23:59:59Z");
    }

    #[test]
    fn now_is_well_formed() {
        let now = now_iso8601();
        assert_eq!(now.len(), 20, "格式长度固定：{now}");
        assert!(now.ends_with('Z'));
        assert_eq!(&now[4..5], "-");
        assert_eq!(&now[10..11], "T");
    }

    #[test]
    fn days_from_civil_matches_known_timestamps() {
        assert_eq!(days_from_civil(1970, 1, 1), 0);
        // 2026-10-19T00:00:00Z = 1_792_368_000 s
        assert_eq!(days_from_civil(2026, 10, 19), 1_792_368_000 / 86_400);
    }

    #[test]
    fn civil_and_days_are_inverse() {
        for (y, m, d) in [
            (1970, 1, 1),
            (2000, 2, 29),
            (2024, 2, 29),
            (2026, 11, 24),
            (2100, 12, 31),
        ] {
            let days = days_from_civil(y, m, d);
            assert_eq!(civil_from_days(days), (y, m, d), "{y}-{m}-{d}");
        }
    }

    #[test]
    fn local_text_is_readable_and_fixed_width() {
        let text = now_local_text();
        assert_eq!(text.len(), 19, "日志行首长度固定：{text}");
        assert_eq!(&text[4..5], "-");
        assert_eq!(&text[7..8], "-");
        assert_eq!(&text[10..11], " ");
        assert_eq!(&text[13..14], ":");
    }
}
