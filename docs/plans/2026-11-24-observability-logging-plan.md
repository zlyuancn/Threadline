# 可观测性 / 日志（1+2+3）实施计划

> 设计：`docs/plans/2026-11-24-observability-logging-design.md`（已拍板）。
> 执行方式：本会话直接实施，每个任务完成后跑对应测试，全部完成跑 `scripts/verify.ps1`。

**目标**：核心日志按本地日期落盘保留 7 天；隧道 / 分享 / 配置包 / 4xx 有打点；
`agent.log` 本地时间 + 1 MB 轮转 + `rendering` 降噪。

**技术栈**：Rust（`tracing` / `tracing-subscriber` 已有，不新增依赖）、`windows-sys::GetLocalTime`、
Tauri 2（agent 侧手写文件日志）。

---

### Task 1：`foundation/logging.rs` 落盘写入器

**Files**
- Create: `crates/tl-core/src/foundation/logging.rs`
- Modify: `crates/tl-core/src/foundation/mod.rs`
- Modify: `crates/tl-core/src/foundation/clock.rs`（只加 `days_from_civil`）

**Step 1：先写测试（在 `logging.rs` 的 `#[cfg(test)]`）**

```rust
#[test]
fn file_name_is_local_date() {
    assert_eq!(file_name(2026, 11, 24), "core-2026-11-24.log");
}

#[test]
fn expired_keeps_the_last_seven_days() {
    let today = clock::days_from_civil(2026, 11, 24);
    let names: Vec<String> = (17..=25)
        .map(|d| file_name(2026, 11, d))
        .chain([file_name(2026, 10, 1), "agent.log".to_string()])
        .collect();
    let old = expired_files(&names, today, 7);
    assert_eq!(old, vec![file_name(2026, 11, 17), file_name(2026, 10, 1)]);
}

#[test]
fn writes_into_a_dated_file_and_never_breaks_the_caller() {
    let dir = std::env::temp_dir().join(format!("tl-log-{}", std::process::id()));
    let _ = std::fs::remove_dir_all(&dir);
    let mut w = DailyWriter::new(&dir);
    w.write_all(b"hello\n").expect("日志写入不报错");
    w.flush().expect("flush");
    let name = file_name(clock::now_local().year, clock::now_local().month, clock::now_local().day);
    let text = std::fs::read_to_string(dir.join(name)).expect("文件已生成");
    assert!(text.contains("hello"));
    let _ = std::fs::remove_dir_all(&dir);
}
```

**Step 2：跑测试确认失败**

`cargo test -p tl-core logging:: -- --nocapture`（模块尚不存在 → 编译失败）

**Step 3：实现**

- `pub const KEEP_DAYS: i64 = 7;`、`file_name(y,m,d)`、`parse_date(name)`。
- `expired_files(names, today_days, keep_days)`：差 ≥ `keep_days` 才删；未来日期不删；非本前缀忽略。
- `DailyWriter { dir, keep_days, state: Arc<Mutex<State>> }`：
  - `impl MakeWriter for DailyWriter { type Writer = DailyWriter; fn make_writer(&self) -> Self { self.clone() } }`
  - `impl Write`：取锁 → 本地日变化或句柄为空时 `rotate`（`create_dir_all` + `OpenOptions append` + 清理过期）→ `write_all`。
  - 任何 IO 失败都返回 `Ok(buf.len())`，句柄置空下次重开；**日志失败不能影响核心**。
- `clock::days_from_civil(y: i64, m: u32, d: u32) -> i64`（Hinnant，与既有 `civil_from_days` 互逆，加 roundtrip 单测）。

**Step 4：跑测试**

`cargo test -p tl-core logging:: clock::`

**Step 5：提交**

`git add crates/tl-core/src/foundation/logging.rs crates/tl-core/src/foundation/mod.rs crates/tl-core/src/foundation/clock.rs && git commit -m "feat(logging): daily core log files with local date and retention"`

---

### Task 2：本地时间与 tracing 时间格式

**Files**
- Modify: `crates/tl-core/src/foundation/clock.rs`
- Modify: `crates/tl-core/src/foundation/logging.rs`（`LogTime` + `init`）
- Modify: `crates/tl-core/src/main.rs`
- Modify: `Cargo.toml`（`windows-sys` features 加 `Win32_System_Time`）

**Step 1：测试**

```rust
#[test]
fn local_text_is_readable_and_fixed_width() {
    let text = now_local_text();
    assert_eq!(text.len(), 19, "{text}");
    assert_eq!(&text[4..5], "-");
    assert_eq!(&text[10..11], " ");
}
```

**Step 2：实现 `clock::now_local()`**（Windows `GetLocalTime`，其它平台由 UTC 秒数折算）
+ `now_local_text()`；`logging::init(log_dir)` 组合 EnvFilter + stdout 层 + 文件层，
两层都用 `LogTime`（`FormatTime` → `clock::now_local_text()`）。

**Step 3：`main.rs` 调整调用顺序**

```
hosts_sync_entry() → Args::parse → create_dir_all(data_dir)
→ fix_acl / autostart 一次性分支（仍只用 eprintln）
→ retire_legacy_data → log_dir 建好 → init_tracing(&log_dir) → 其余
```

**Step 4：测试 + 构建**

`cargo test -p tl-core clock::`、`cargo build -p tl-core`

**Step 5：提交**

`git commit -m "feat(logging): local timestamps and file sink wired into tl-core"`

---

### Task 3：隧道关键打点

**Files**
- Modify: `crates/tl-core/src/business/tunnel_runner.rs`

**Step 1：按设计 §6 打点表加 `tracing`**（`start` / `stop` / `listener_loop` / `keeper_loop` /
`ensure_session`）。字段一律结构化（`tunnel = %id`、`server = %id`、`entry = %host:port`）。

**Step 2：红线自检**：不得出现 `password` / `secret` / `pem` / `passphrase` 字段；
指纹可以记。

**Step 3：测试**

`cargo test -p tl-core business::tunnel_runner`

**Step 4：提交**

`git commit -m "feat(logging): trace tunnel lifecycle, backoff and session errors"`

---

### Task 4：分享 / 取包 / 配置包打点

**Files**
- Modify: `crates/tl-core/src/business/share_lan.rs`
- Modify: `crates/tl-core/src/business/mobile_import.rs`
- Modify: `crates/tl-core/src/business/mobile_export.rs`

**Step 1：`share_lan`**
- `start_with_ip` 成功：`ip`、`port`、`bytes`、`servers/forwards/credentials`。
- 失败：原因（不含地址 token）。
- `stop`：删掉现有 `tracing::debug!(token = %…)`，改记代数。
- `serve_bundle`：取走一次 / 404（失效、已使用）。
- `fetch_bytes`：成功字节数 / 失败原因；地址经 `mask_address()` 脱敏（`http://ip:port/s/***`），
  脱敏函数放 `share_lan` 并单测。

**Step 2：`mobile_import::preview/apply`、`mobile_export::document`** 记计数，不记服务器名与凭据。

**Step 3：测试**

`cargo test -p tl-core business::share_lan business::mobile_import business::mobile_export`

**Step 4：提交**

`git commit -m "feat(logging): trace share, fetch and bundle import/export"`

---

### Task 5：接口层 4xx 打点

**Files**
- Modify: `crates/tl-core/src/interface/mod.rs`
- Modify: `crates/tl-core/src/interface/auth.rs`（如需在中间件里识别 401）

**Step 1：实现响应中间件**

```rust
async fn log_response(request: axum::extract::Request, next: axum::middleware::Next) -> Response {
    let method = request.method().clone();
    let path = request.uri().path().to_string(); // 只取 path：WS 的 token 在 query 里
    let response = next.run(request).await;
    let status = response.status();
    if status == StatusCode::UNAUTHORIZED {
        tracing::debug!(%method, %path, "请求未授权");
    } else if status.is_client_error() || status.is_server_error() {
        tracing::warn!(%method, %path, status = status.as_u16(), "请求失败");
    }
    response
}
```

挂在整个 router 最外层（`protected` 与 `public` 合并后），保证 auth 拒绝也被记录。

**Step 2：测试**：用 `tower::ServiceExt::oneshot` 打一条 404 与一条 401，断言状态不变
（日志本身不进断言，避免测试依赖全局 subscriber）。

**Step 3：提交**

`git commit -m "feat(logging): log non-2xx API responses with path and status"`

---

### Task 6：`agent.log` 本地时间 + 轮转 + 降噪

**Files**
- Create: `src-tauri/src/logfile.rs`
- Modify: `src-tauri/src/main.rs`
- Modify: `src-tauri/Cargo.toml`（`windows-sys` 加 `Win32_System_Time`）

**Step 1：`logfile.rs`（可单测）**
- `pub fn line(message: &str, now: &LocalTimeParts) -> String` → `[2026-11-24 13:05:12] message`。
- `pub fn rotate(dir: &Path, max_bytes: u64, keep: usize)`：`agent.log` ≥ 上限时
  `.2` 删、`.1 → .2`、`agent.log → .1`。
- 单测：行格式；临时目录里预置 1 MB 文件后调用轮转，断言三份存在。

**Step 2：`main.rs`**
- `log_line` 改为「`logfile::line` + 写前 `rotate(1 MB, 3)`」。
- 新增 `log_debug`：`THREADLINE_AGENT_DEBUG` 为 `1`/`true` 才写。
- `set_webview_rendering` 里 `rendering=` 改走 `log_debug`。

**Step 3：测试 + 构建**

`cargo test`（在 `src-tauri` 内）、`cargo build`（agent 需关掉正在跑的 App）

**Step 4：提交**

`git commit -m "feat(agent): local-time agent log with size rotation and quieter rendering"`

---

### Task 7：冒烟、文档与门禁

**Step 1：冒烟脚本**

新增 `scripts/smoke-logging.ps1`（临时 `--data-dir`，不碰用户配置）：
1. 启动 `target\debug\tl-core.exe --manual --data-dir <tmp>`；
2. 轮询等待 `logs\core-<今天>.log` 出现，断言含「核心已启动」；
3. `POST /api/v1/mobile/apply`（错口令）→ 断言日志里出现 `400` 与 `/mobile/apply`；
4. `POST /shutdown` 收尾，断言进程退出。

**Step 2：跑冒烟**

`powershell -File scripts/smoke-logging.ps1`

**Step 3：文档**

- `docs/TODO.md`：删除「可观测性 / 日志」的 1、2、3 项，保留 4、5；续接点刷新。
- `docs/DONE.md`：新增 2026-11-24 条目（含门禁结果与冒烟结果）。
- `docs/TESTPLAN.md`：新增「日志」测试项（落盘、保留、4xx、轮转、敏感信息不入日志）。
- `docs/TODO.md`「拍板记录」：补一条 2026-11-24 决策（自写落盘、不引 tracing-appender）。

**Step 4：门禁**

`powershell -File scripts/verify.ps1` 全绿（先关闭正在运行的 Threadline）。

**Step 5：提交**

`git add -A && git commit -m "chore(logging): smoke script, docs and gate for observability batch"`
