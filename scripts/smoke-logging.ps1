# Threadline logging smoke test: start a real tl-core with a throwaway data dir, then
# assert the daily log file, local timestamps, 4xx response logging, secret redaction
# and that GET /logs only reads core-*.log (never the newer agent.log next to it).
# ASCII-only on purpose (Windows PowerShell 5.1 reads .ps1 as ANSI and mangles non-ASCII).
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$exe = Join-Path $root 'target\debug\tl-core.exe'
if (-not (Test-Path $exe)) { throw "binary not found: $exe (run cargo build first)" }

$data = Join-Path $env:TEMP ("threadline-logging-" + (Get-Random))
New-Item -ItemType Directory -Force -Path $data | Out-Null
Write-Host "data dir: $data"

$failures = 0
function Check([string]$name, [scriptblock]$body) {
    try {
        & $body
        Write-Host "ok   $name"
    } catch {
        Write-Host "FAIL $name -> $($_.Exception.Message)"
        $script:failures++
    }
}

$today = Get-Date -Format 'yyyy-MM-dd'
$logPath = Join-Path $data "logs\core-$today.log"

$proc = Start-Process -FilePath $exe -ArgumentList @('--manual', '--data-dir', $data) -PassThru -WindowStyle Hidden
try {
    $controlPath = Join-Path $data 'control.json'
    $deadline = (Get-Date).AddSeconds(15)
    while (-not (Test-Path $controlPath)) {
        if ($proc.HasExited) { throw "core exited early with code $($proc.ExitCode)" }
        if ((Get-Date) -gt $deadline) { throw 'control.json was not written within 15s' }
        Start-Sleep -Milliseconds 100
    }
    Start-Sleep -Milliseconds 300
    $ctl = Get-Content $controlPath -Raw | ConvertFrom-Json
    $base = "http://127.0.0.1:$($ctl.port)/api/v1"
    $headers = @{ Authorization = "Bearer $($ctl.token)" }
    Write-Host "core listening on port $($ctl.port)"

    Check 'daily core log file exists' {
        if (-not (Test-Path $logPath)) { throw "not found: $logPath" }
    }

    Check 'startup line carries a local timestamp' {
        $text = Get-Content $logPath -Raw -Encoding UTF8
        if ($text -notmatch 'run_mode=Manual') { throw 'startup line missing' }
        if ($text -notmatch '\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}\s+INFO') {
            throw "no localized timestamp: $text"
        }
        if ($text -notmatch 'log_dir=') { throw 'startup line should say where logs live' }
    }

    Check 'bad bundle request is answered 400 and logged' {
        $body = @{ data_base64 = 'AAAA'; passphrase = 'wrong-passphrase' } | ConvertTo-Json
        try {
            Invoke-RestMethod -Uri "$base/mobile/apply" -Method Post -Headers $headers -Body $body -ContentType 'application/json' | Out-Null
            throw 'expected 400'
        } catch {
            $code = $_.Exception.Response.StatusCode.value__
            if ($code -ne 400) { throw "expected 400, got $code" }
        }
        Start-Sleep -Milliseconds 300
        $text = Get-Content $logPath -Raw -Encoding UTF8
        if ($text -notmatch 'path=/api/v1/mobile/apply') { throw 'request path not logged' }
        if ($text -notmatch 'status=400') { throw 'status code not logged' }
    }

    Check 'secrets never reach the log' {
        $text = Get-Content $logPath -Raw -Encoding UTF8
        if ($text -match 'wrong-passphrase') { throw 'passphrase leaked into the log' }
        if ($text -match [regex]::Escape($ctl.token)) { throw 'control token leaked into the log' }
    }

    Check '/logs reads core logs only' {
        # The agent log lives in the same directory and is usually newer;
        # /logs must still pick the core file by name, not by mtime.
        $agentLog = Join-Path $data 'logs\agent.log'
        Set-Content -Path $agentLog -Value 'agent-only-line' -Encoding UTF8
        Start-Sleep -Milliseconds 50
        $resp = Invoke-RestMethod -Uri "$base/logs?tail=50" -Headers $headers
        $joined = @($resp.lines) -join "`n"
        if ($joined -match 'agent-only-line') { throw 'agent.log leaked into core logs' }
        if ($joined -notmatch 'run_mode=Manual') { throw 'core log content missing from /logs' }
    }

    Check 'shutdown returns 202 and process exits' {
        $resp = Invoke-RestMethod -Uri "$base/shutdown" -Method Post -Headers $headers
        if ($resp.accepted -ne $true) { throw 'accepted not true' }
        if (-not $proc.WaitForExit(10000)) { throw 'process did not exit within 10s' }
        if ($proc.ExitCode -ne 0) { throw "exit code $($proc.ExitCode)" }
    }
}
finally {
    if (-not $proc.HasExited) { $proc.Kill(); $proc.WaitForExit(5000) }
}

Write-Host ''
if ($failures -gt 0) {
    Write-Host "LOGGING SMOKE FAILED ($failures failed)" -ForegroundColor Red
    Write-Host "artifacts kept for inspection: $data"
    exit 1
}
Write-Host "LOGGING SMOKE GREEN" -ForegroundColor Green
Remove-Item -Recurse -Force $data -ErrorAction SilentlyContinue
