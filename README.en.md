# Threadline

**Turn a service on a remote machine into a local port or a local domain.**

[![License](https://img.shields.io/badge/license-MIT-blue)](LICENSE)
[![Platform](https://img.shields.io/badge/platform-Windows%2010%2F11%20%7C%20Android%208%2B-lightgrey)](#requirements)
[![Release](https://img.shields.io/github/v/release/zlyuancn/Threadline?include_prereleases&sort=semver)](https://github.com/zlyuancn/Threadline/releases)

> The installer is **not code-signed**, so SmartScreen shows "Unknown publisher" on first run — click "More info → Run anyway". Verify against `SHA256SUMS.txt` first.
> The Android app ships in the same release as `Threadline_x.y.z_arm64.apk` (arm64-v8a only, Android 8.0+).

![Threadline apps page](docs/images/apps.png)

*Apps page: forwards laid out as grouped tiles, icons pulled from site favicons. One SSH session per tunnel, shared by its forwards.*

> Want a step-by-step walkthrough of every feature? See the [user guide](docs/guide/README.md) — from the first connection to domain HTTPS, server management and the Android app, each feature taught with screenshots.

[中文文档](README.md)

---

## What it is for

**Reach an internal panel.** Your Home Assistant, router and NAS have no public entry point. With Threadline, `https://ha.example.com` opens locally, served by a locally signed certificate, so the browser stays quiet.

**Reach a database.** Production only accepts connections from a bastion host. Open one forward and `127.0.0.1:5432` is that database — point Navicat or DBeaver at `localhost` as usual.

**Reach a dev box.** `ssh -L` means retyping seven parameters, reconnecting after every drop, and three terminals for three services. Threadline stores them, opens on one click, reconnects by itself.

---

## Features

| | |
|---|---|
| **Parallel tunnels** | One SSH session per tunnel, started and stopped independently |
| **LAN / WAN dual entry** | Each server takes a LAN entry and a WAN entry (direct on the local network, mapped address away from home); the switch at the end of the **All forwards** row flips the current network location — the core rebuilds sessions on the new entry and restores the enabled forwards by itself |
| **Local machine access** | Programs running on this PC can get a domain entry too (`app.example.com` → `127.0.0.1:3000`): a built-in **Local** row in the sidebar acts as an already-connected tunnel, no SSH needed |
| **Auto-reconnect** | Backoff reconnect; the set of forwards that were running comes back by itself |
| **Domain access** | Each forward can get a `127.0.0.2–254` loopback entry, resolved through a managed hosts block; forwards on the same domain share one loopback address and are told apart by port (web page + SSH on one host) |
| **Local gateway CA** | HTTPS handled per the "local scheme × remote scheme" grid: plaintext pass-through, local termination, or end-to-end passthrough; web forwards can opt into **HTTP header rewrite** (Host / X-Forwarded-* / Location / custom headers) |
| **Apps page** | Forwards grouped into tiles, icons pulled from site favicons, full-text search; edit mode lets you drag to reorder and regroup, create / rename / delete groups, and **Hide after open** tucks the panel away when the browser takes over |
| **Autostart** | One switch; with it on, tunnels work before anyone logs in (SYSTEM scheduled task) |
| **Global hotkey** | `Ctrl+Alt+T` summons the panel; rebindable |
| **Plain TCP** | RDP, SSH, MySQL, Redis — just port forwarding with different default ports |
| **Server manage** | Open **Manage** on a tunnel to see the machine itself: overview (live CPU / memory / GPU / disk / network readings), **terminal** (login shell, borrowing the tunnel's session), **container management** (list / logs / start-stop / console), **virtual machines** (libvirt list and lifecycle actions); files / processes / firewall modules have reserved slots |
| **Config migration** | Package "tunnels + forwards" into an encrypted `.tlmobile` bundle (Argon2id + AES-256-GCM): export to file / import from file / import from LAN address / share on LAN (address + passphrase QR codes, the phone just scans); credentials are not included, import previews the diff before confirming |
| **Logs** | Settings page switches between core / agent sources, picks file and line count, exports a merged txt in one click; core logs land per day with a 7-day retention, passwords and passphrases never reach the log |
| **Update check** | Manual check in settings plus a silent check after launch — only a new version prompts; download with progress bar, silent install, auto-restart, and "skip this version" |
| **Android app** | Same Rust core (`tl-core` shared) on the phone: import the encrypted transfer bundle exported by the desktop (file or QR scan), three tabs for apps / tunnels / settings, an in-app browser for `127.0.0.x` loopback entries with local HTTPS termination, add / edit / delete app forwards, foreground service with a "stop all" notification, keep-alive guide, view and export logs. **Limits**: arm64-v8a only, Android 8.0+; servers and SSH tunnels must be created on the desktop and imported; no domain access on the phone — only `127.0.0.x:<port>`; `-L` only |

Local forwarding only (`-L`). **No** remote forwarding (`-R`), **no** SOCKS5 (`-D`).

![All forwards](docs/images/forwards.png)

*Each card reads "this local entry → that remote service", with a one-click domain entry; the "LAN ⇄ WAN" switch at the end of the row flips the current network location.*

![Server manage](docs/images/admin-overview.png)

*Server manage · overview: live CPU / memory / GPU gauges with disk and network readings; terminal, container and VM modules are one click away on the same page.*

The look is swappable: 12 light/dark themes that only change colours, never layout — and your pick survives a restart.

![Settings](docs/images/settings.png)

*Settings: appearance, tunnel management, config migration, logs, update check and more panels.*

---

## Quick start

1. Download `Threadline_x.y.z_x64-setup.exe` from [Releases](https://github.com/zlyuancn/Threadline/releases) and install.
2. Open **Threadline**, click *New connection*, fill in a name, LAN / WAN entries (at least one), user and credential (password or key).
3. On first connect you are asked to verify the host key fingerprint — **trust it only if it matches what `ssh` shows in your terminal**.
4. Click *New forward*: remote `127.0.0.1:8123` (Home Assistant, say), local `127.0.0.1:8123`.
5. Open <http://127.0.0.1:8123>. Want a domain instead? Fill in *Access domain* — hosts is written on save when the core already has rights, otherwise click **Write hosts** on the banner.

> For a detailed walkthrough of every feature (apps page layout, network location switching, server management, domain HTTPS, config migration, Android), see the [user guide](docs/guide/README.md).

**Android app**: download `Threadline_x.y.z_arm64.apk` from [Releases](https://github.com/zlyuancn/Threadline/releases) and install it (allow installing unknown apps). On the desktop open **Settings → Config migration** and pick *Export to file* or *Share on LAN*; on the phone open Threadline → *Import*, pick the file or scan the QR code → enter (or auto-fill) the 32-character passphrase → review the diff and confirm, then tap a tile on the **Apps** tab to open it in the in-app browser. Uninstall any earlier locally debug-signed build first.

---

## What it changes on your system

This is the only place you need to read before trusting it.

| Action | What changes | When | Admin required |
|---|---|---|---|
| SSH connection | Outbound only, nothing written | When a tunnel starts | No |
| Server overview | One **read-only** probe on the remote (reads `/proc`, `df -kP`, `ps`, `docker ps`); writes nothing | Opening the manage page or clicking refresh | No |
| Domain access | One managed block in `C:\Windows\System32\drivers\etc\hosts` (`# >>> threadline domain access (managed) >>>`) | Clicking **Write hosts** on the in-app banner | **Yes** (one UAC) |
| HTTPS for domains | A `Threadline Local Gateway CA` root installed into the **current user's** trusted root store | *Install CA* in settings | No (`HKCU`) |
| Domain access | Domain appended to `HKCU\...\Internet Settings\ProxyOverride` (existing entries preserved) | Clicking **Sync** on the in-app banner | No (`HKCU` only) |
| Autostart | Scheduled task `ThreadlineCore` (SYSTEM) + `HKCU\...\Run\Threadline` | Toggling the switch | **Yes** (one UAC) |

Everything lives in `%PUBLIC%\Threadline`:

| File | Contents |
|---|---|
| `servers.json` / `tunnels.json` | Connection and forward config (no passwords) |
| `credentials.dat` | Credentials (DPAPI machine scope) |
| `control.json` | Control-plane port and token (rotated each start) |
| `gateway-ca\` | Local CA root and private key |
| `logs\agent.log` | Agent-side log |

> **Other accounts on the same machine can read and write this directory.** Threadline targets **single-user machines**; do not use it on a shared PC — see [SECURITY.md](SECURITY.md).

---

## Clean uninstall

The installer removes program files only. To remove the rest:

```powershell
# 1. Scheduled task
schtasks /delete /tn ThreadlineCore /f
# 2. Logon entry
reg delete "HKCU\Software\Microsoft\Windows\CurrentVersion\Run" /v Threadline /f
# 3. Root certificate: certmgr.msc → Trusted Root CAs → delete "Threadline Local Gateway CA"
# 4. hosts: delete the block between # >>> threadline domain access (managed) >>> and its end marker
# 5. Data directory (credentials and CA key live here)
Remove-Item -Recurse -Force "$env:PUBLIC\Threadline"
```

---

## Versus `ssh -L`

| | `ssh -L` | Threadline |
|---|---|---|
| Setup | Type flags or edit `~/.ssh/config` | Store in UI, one click |
| Many at once | Several terminals / several `-L` | One panel, independent switches |
| Connection drop | Session ends, port disappears | Reconnects and restores forwards |
| Domain + HTTPS | Hand-rolled hosts and certificates | Managed hosts block + local CA |
| Autostart | Write a service / scheduled task | One switch |
| Dependency | System OpenSSH | Bundled SSH implementation |

---

## Architecture

Two processes, plus one orchestration library compiled into the agent:

```
┌──────────────────┐   HTTP + Bearer token    ┌──────────────┐
│     tl-agent     │ ───────────────────────► │   tl-core    │
│    tray / UI     │   127.0.0.1:18921-19020  │ tunnels      │
│ (bundles tl-wake)│                          └──────┬───────┘
└──────────────────┘                                 │ SSH
                                                     ▼
                                              ┌──────────────┐
                                              │  remote sshd │
                                              └──────────────┘
```

- **`tl-core`** — headless daemon owning SSH sessions, forwarding listeners, hosts sync and the local CA. Can be started as SYSTEM so tunnels work before login.
- **`tl-agent`** — Tauri 2 shell: tray and UI only, a pure client of the control API.
- **`tl-wake`** — **not a process**: a small library compiled into `tl-agent` that starts a user-scoped core when the registered one is missing.

Layering is enforced by `tools/msocheck`: `foundation` (system calls) / `models` (state and rules) / `business` (orchestration) / `interface` (HTTP adapters). `models` may not touch Win32, read files, or make network calls.

---

## Build from source

**Requirements**: Windows 10 1809+ / 11, Rust stable (`Cargo.toml` declares 1.80 as the floor, but it is not version-by-version verified — just use the latest stable), Node ≥ 22.12, pnpm 9 (pinned via `packageManager`), WebView2 Runtime.

```powershell
git clone https://github.com/zlyuancn/Threadline.git
cd Threadline

rustup component add rustfmt clippy
pnpm install

pnpm build                      # frontend assets (embedded at compile time)
cargo build --release -p tl-core # prebuild rebuilds this anyway; run once to confirm it compiles
pnpm tauri build                # installer → src-tauri/target/release/bundle/nsis/
                                # prebuild: rebuild release core → stage sidecar → pnpm build
```

During development:

```powershell
cargo test --workspace          # core tests
.\scripts\verify.ps1            # full local gate (must be green before commit; stages sidecar + dist itself)
```

> **`pnpm dev` does not work on its own**: it only serves vite. Every request still needs a running core plus a token, which in dev mode is read from `localStorage` (`tl.token`) — there is no UI to paste one. To see the desktop window, run `pnpm build` → `cd src-tauri; cargo build` → restart `Threadline.exe`. `tauri dev` has no `devUrl`, so there is no hot reload.
>
> **Running agent tests alone** needs two compile-time artifacts first: `pnpm build` (creates `dist/`) and `scripts/bundle-sidecars.ps1` (creates `binaries/tl-core-*.exe`); otherwise `tauri-build` fails outright. `verify.ps1` does both for you.

Building the Android app from source (`android/` + `crates/tl-mobile`): JDK 17, Android SDK platform 35 / build-tools 35 / NDK `27.2.12479018`, `cargo-ndk 4.1.2`, Rust target `aarch64-linux-android`. Run `cargo ndk -t arm64-v8a -o tmp/data/jniLibs build -p tl-mobile --release --lib`, then `gradlew.bat :app:assembleRelease` inside `android/` (`verify.ps1` runs the cross-compile and Gradle tests automatically).

---

## FAQ

**Corporate AV/EDR blocks outbound?** Some suites cut off unsigned binaries (symptom: an HTTP 403 gateway page). Whitelist the install directory.

**"Unknown publisher" on launch?** Expected — no code signature. Check `SHA256SUMS.txt`, then *More info → Run anyway*.

**hosts write failed?** It needs one UAC prompt. If you cancel, a "pending elevation" banner appears; sync again.

**Port already in use?** Pick another local port, or click the dice for a free one.

**Where are the logs?** Core logs live in `%PUBLIC%\Threadline\logs\core-YYYY-MM-DD.log` (local date, kept 7 days); the agent log `agent.log` rotates at 1 MB keeping 3 files. **Settings → Logs** switches between the two sources and exports them in one click.

**How is the Android APK signed?** With the public key committed in the repo (`android/signing/threadline-release.keystore`, password in `android/app/build.gradle.kts`). It is not a secret and **only guarantees in-place upgrades within the same package name** — it is not an authenticity proof. Download only from this repo's Releases and check `SHA256SUMS.txt`. The key will not be rotated.

**What is left after uninstall?** See the five steps above.

---

## Security and privacy

- No telemetry, no accounts, no cloud: everything stays on this machine.
- The control plane binds `127.0.0.1` only, rotates a 32-byte random token every start, and requires `Authorization: Bearer`.
- Credentials and the CA private key are DPAPI-encrypted at rest.
- Privileged entry points (hosts sync, ACL repair, autostart) accept only a fixed data-directory constant, never a caller-supplied path.
- The local CA issues leaves for managed domains only; the root carries `pathlen:0`.

Known limitations and the vulnerability channel are in [SECURITY.md](SECURITY.md). **Shared machines are out of scope.**

---

## License

Source is released under [**MIT**](LICENSE): use, modify, redistribute, and ship it commercially — including inside closed-source products — as long as the copyright and permission notice are kept.

Third-party notices: [THIRD_PARTY-NOTICES.md](THIRD_PARTY-NOTICES.md).

> 0.3.0 and earlier were published under PolyForm Noncommercial 1.0.0 and are not relicensed retroactively; MIT applies from 0.3.1 onward.

---

## Credits

- [Tauri](https://tauri.app/), [Vue](https://vuejs.org/), [Element Plus](https://element-plus.org/) — shell and UI
- [russh](https://github.com/Eugeny/russh), [rustls](https://github.com/rustls/rustls), [rcgen](https://github.com/rustls/rcgen) — SSH and TLS
- Inspired by `ssh -L` and by joyshare's separation of entry and origin
