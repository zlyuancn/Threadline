# Threadline local gate: fmt + clippy + test + architecture check (msocheck).
# Any failing step fails the whole gate. Called by ./verify.sh, or run directly.
# NOTE: keep this file ASCII-only -- Windows PowerShell 5.1 reads .ps1 as ANSI and would
# mangle non-ASCII text, breaking quoting.
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$cmd = Get-Command cargo -ErrorAction SilentlyContinue
$cargo = if ($cmd) { $cmd.Source } else { Join-Path $env:USERPROFILE '.cargo\bin\cargo.exe' }
if (-not (Test-Path $cargo)) { throw "cargo not found: $cargo (install Rustup first)" }

function Step([string]$name, [scriptblock]$action) {
    Write-Host "== $name" -ForegroundColor Cyan
    & $action
    if ($LASTEXITCODE -ne 0) { throw "$name failed (exit $LASTEXITCODE)" }
}

Push-Location $root
try {
    Step 'cargo fmt --check' { & $cargo fmt --all -- --check }
    Step 'cargo clippy -D warnings' { & $cargo clippy --workspace --all-targets -- -D warnings }
    Step 'cargo test' { & $cargo test --workspace }

    # Guard: a stale tl-agent.exe copy next to the core is how one ends up running an old UI.
    # Wake resolves the real build under src-tauri\target\debug, so this copy must not exist.
    Step 'no stale agent copy' {
        # The agent's binary name depends on how it was built (tl-agent.exe from cargo,
        # Threadline.exe after Tauri's mainBinaryName), so check both.
        foreach ($name in @('tl-agent.exe', 'Threadline.exe')) {
            $stale = Join-Path $root "target\debug\$name"
            if (Test-Path $stale) {
                throw "stale copy found: $stale -- delete it (wake finds the real build itself)"
            }
        }
    }

    # Frontend must be built BEFORE the agent: tauri-build embeds ..\dist at compile time.
    if (Test-Path (Join-Path $root 'node_modules')) {
        Step 'frontend test (vitest)' { cmd /c 'pnpm test' }
        Step 'frontend build (vue-tsc + vite)' { cmd /c 'pnpm build' }
    } else {
        # A gate that skips half its steps and still prints GREEN is worse than no gate.
        throw "node_modules missing -- run 'pnpm install' first (frontend test/build cannot be skipped)"
    }

    # src-tauri is its own workspace (Tauri's dependency graph must not leak into crates/*),
    # so the root fmt/clippy above never see it.
    #
    # fmt never touches the target directory, so it always runs -- even with the app open.
    Push-Location (Join-Path $root 'src-tauri')
    try { Step 'cargo fmt --check (agent)' { & $cargo fmt -- --check } } finally { Pop-Location }

    # clippy/test cannot build while the app is running: tauri-build deletes and recopies the
    # sidecar next to the exe, and a running tl-core.exe holds it. Skipping these silently
    # used to print "Local gate GREEN" with zero agent coverage, so fail loudly instead.
    $appRunning = @(Get-Process -Name tl-core, tl-agent, Threadline -ErrorAction SilentlyContinue)
    if ($appRunning.Count -gt 0) {
        $names = ($appRunning | ForEach-Object { "$($_.ProcessName)($($_.Id))" }) -join ', '
        throw "app is running: $names -- close it first, otherwise the agent side cannot be built or tested"
    } else {
        # tauri-build refuses to compile when externalBin is missing, and src-tauri\binaries
        # is gitignored -- stage it first, otherwise a clean clone cannot run the agent tests.
        #
        # "exists" is not enough: tauri-build copies this sidecar next to tl-agent.exe, so a stale
        # one means the app you launch afterwards runs an OLD core (missing routes → HTTP 404)
        # even though the source is new. Restage whenever the core sources are newer than it.
        Step 'stage sidecar' {
            $binaryDir = Join-Path $root 'src-tauri\binaries'
            $sidecar = Get-ChildItem $binaryDir -Filter 'tl-core-*.exe' -ErrorAction SilentlyContinue |
                Select-Object -First 1
            $coreSources = @(
                Get-ChildItem (Join-Path $root 'crates\tl-core\src') -Recurse -File -Filter '*.rs'
                Get-ChildItem (Join-Path $root 'crates\tl-protocol\src') -Recurse -File -Filter '*.rs'
                Get-Item (Join-Path $root 'Cargo.toml'), (Join-Path $root 'Cargo.lock') -ErrorAction SilentlyContinue
            )
            $newest = ($coreSources | Measure-Object -Property LastWriteTime -Maximum).Maximum
            $stale = -not $sidecar -or ($newest -and $newest -gt $sidecar.LastWriteTime)
            if ($stale) {
                & $cargo build --release -p tl-core
                if ($LASTEXITCODE -ne 0) { throw 'release core build failed' }
                & powershell -NoProfile -ExecutionPolicy Bypass -File (Join-Path $root 'scripts\bundle-sidecars.ps1')
            }
        }
        Push-Location (Join-Path $root 'src-tauri')
        try {
            Step 'cargo clippy -D warnings (agent)' { & $cargo clippy --all-targets -- -D warnings }
            Step 'cargo test (agent)' { & $cargo test }
        } finally { Pop-Location }
    }

    Step 'msocheck --selftest' { & node tools/msocheck/msocheck.mjs --selftest }
    Step 'msocheck (architecture)' { & node tools/msocheck/msocheck.mjs }

    # Android: cross-compile the facade (needs NDK + cargo-ndk) and run the Kotlin JVM unit tests.
    # Keep this section ASCII-only like the rest of this file.
    Step 'android debug-only isolation' {
        $mainDir = Join-Path $root 'android\app\src\main'
        $banned = @('TlAccessibilityService', 'ControlServer', 'SpikeActivity', 'WebSpikeActivity', 'DebugAutomationReceiver')
        foreach ($name in $banned) {
            $hits = @(Get-ChildItem $mainDir -Recurse -File | Where-Object { $_.Name -like "*$name*" })
            if ($hits.Count -gt 0) {
                throw "debug-only file under src/main: $($hits.FullName -join ', ')"
            }
        }
        $manifest = Join-Path $mainDir 'AndroidManifest.xml'
        $text = Get-Content $manifest -Raw
        foreach ($name in $banned) {
            if ($text -match [regex]::Escape($name)) {
                throw "debug-only component in main manifest: $name"
            }
        }
    }
    Step 'cargo ndk (arm64)' {
        Push-Location $root
        try {
            & $cargo ndk -t arm64-v8a -o 'tmp\data\jniLibs' build -p tl-mobile --release --lib
        } finally { Pop-Location }
    }
    Step 'gradle unit tests' {
        Push-Location (Join-Path $root 'android')
        try {
            cmd /c 'gradlew.bat :app:testDebugUnitTest'
        } finally { Pop-Location }
    }

    # M-06: the mobile facade may only expose the allowed top-level functions.
    # Servers/credentials stay read-only; the only writes are forward CRUD plus
    # enable/disable/endpoint/start/stop on existing items.
    Step 'facade export surface (M-06)' {
        $binding = Join-Path $root 'android\app\src\main\java\uniffi\tl_mobile\tl_mobile.kt'
        $text = Get-Content $binding -Raw
        $found = @([regex]::Matches($text, 'uniffi_tl_mobile_fn_func_([a-z0-9_]+)') |
            ForEach-Object { $_.Groups[1].Value } | Sort-Object -Unique)
        $allowed = @(
            'apply_bundle', 'build_info', 'create_forward', 'data_dir', 'fetch_share_bundle',
            'gateway_root_pem', 'init', 'install_keystore', 'list_app_groups', 'list_servers',
            'list_tunnels', 'preview_bundle', 'remove_forward', 'remove_server', 'set_endpoint_mode',
            'set_server_enabled', 'start_forward', 'start_tunnel', 'startup_restore', 'stop_tunnel',
            'subscribe', 'update_forward'
        ) | Sort-Object -Unique
        $extra = @($found | Where-Object { $allowed -notcontains $_ })
        $missing = @($allowed | Where-Object { $found -notcontains $_ })
        if ($extra.Count -gt 0) { throw "unexpected facade exports (M-06): $($extra -join ', ')" }
        if ($missing.Count -gt 0) { throw "missing facade exports (M-06): $($missing -join ', ')" }
    }

    Write-Host ''
    Write-Host 'Local gate GREEN.' -ForegroundColor Green
}
finally {
    Pop-Location
}
