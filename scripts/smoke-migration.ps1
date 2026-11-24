# Desktop end-to-end for "config migration" (A1.6) + LAN import (A1.5).
# Starts a REAL tl-core with a throw-away data dir (never touches the user's config),
# then drives the REAL HTTP API: export -> preview -> share -> take over LAN
# -> passphrase phase -> fetch channel -> one-time address dead -> stop -> shutdown.
# Needs: cargo build -p tl-core, and this machine must have a private IPv4 (192.168/10/172.16-31).
# Safe to run while the desktop app is open: separate data dir and random ports.
# ASCII-only on purpose (Windows PowerShell 5.1 reads .ps1 as ANSI).
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$exe = Join-Path $root 'target\debug\tl-core.exe'
if (-not (Test-Path $exe)) { throw "binary not found: $exe (run cargo build -p tl-core first)" }

$data = Join-Path $env:TEMP ("threadline-migration-" + (Get-Random))
New-Item -ItemType Directory -Force -Path $data | Out-Null
$tmpFile = Join-Path $data 'shared.tlmobile'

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

# PowerShell wraps .NET exceptions in MethodInvocationException; the HTTP status lives
# on the inner WebException. Walk the chain instead of assuming one level.
function Get-HttpStatus([object]$exception) {
    $e = $exception
    while ($e) {
        if ($e -is [System.Net.WebException] -and $e.Response) {
            return [int]$e.Response.StatusCode
        }
        $e = $e.InnerException
    }
    return $null
}

# Raw GET so binary content and status codes stay intact (IWR would decode to text).
function Get-Raw([string]$url) {
    $req = [System.Net.HttpWebRequest]::Create($url)
    $req.Timeout = 5000
    $req.ReadWriteTimeout = 5000
    $resp = $req.GetResponse()
    try {
        $ms = New-Object System.IO.MemoryStream
        $resp.GetResponseStream().CopyTo($ms)
        return @{
            code = [int]$resp.StatusCode
            contentType = $resp.ContentType
            bytes = $ms.ToArray()
        }
    } finally {
        $resp.Close()
    }
}

$proc = Start-Process -FilePath $exe -ArgumentList @('--manual', '--data-dir', $data) -PassThru -WindowStyle Hidden
try {
    $controlPath = Join-Path $data 'control.json'
    $deadline = (Get-Date).AddSeconds(15)
    while (-not (Test-Path $controlPath)) {
        if ($proc.HasExited) { throw "core exited early with code $($proc.ExitCode)" }
        if ((Get-Date) -gt $deadline) { throw 'control.json was not written within 15s' }
        Start-Sleep -Milliseconds 100
    }
    Start-Sleep -Milliseconds 200
    $ctl = Get-Content $controlPath -Raw | ConvertFrom-Json
    $base = "http://127.0.0.1:$($ctl.port)/api/v1"
    $h = @{ Authorization = "Bearer $($ctl.token)" }
    Write-Host "temp core on port $($ctl.port), data dir $data"

    # One server with a credential + one forward: the export must carry both.
    Check 'create server with credential' {
        $body = @{
            name = 'e2e-home'; host = '192.168.1.10'; port = 22
            username = 'dev'; kind = 'password'; secret = 'pw-e2e'
            keepalive_secs = 30; enabled = $true
        } | ConvertTo-Json -Depth 5
        $script:srv = Invoke-RestMethod -Uri "$base/servers" -Method Post -Headers $h -Body $body -ContentType 'application/json'
        if (-not $srv.id) { throw 'no server id' }
    }

    Check 'create forward' {
        $body = @{
            name = 'e2e-web'; server_id = $srv.id
            local_host = '127.0.0.1'; local_port = 18081
            remote_host = '10.0.0.5'; remote_port = 80; scheme = 'http'
        } | ConvertTo-Json -Depth 5
        $script:tun = Invoke-RestMethod -Uri "$base/tunnels" -Method Post -Headers $h -Body $body -ContentType 'application/json'
        # POST /tunnels answers a TunnelView (definition + status).
        if (-not $tun.definition.id) { throw "no tunnel id in $($tun | ConvertTo-Json -Depth 3)" }
    }

    # 1) Export to file: base64 + 32-char passphrase + suggested name.
    Check 'export produces a TLMB bundle with 32-char passphrase' {
        $body = @{ server_ids = @(); include_credentials = $true } | ConvertTo-Json -Depth 5
        $script:exp = Invoke-RestMethod -Uri "$base/mobile/export" -Method Post -Headers $h -Body $body -ContentType 'application/json'
        $bytes = [Convert]::FromBase64String($exp.data_base64)
        if ($bytes.Length -lt 40) { throw "bundle too small: $($bytes.Length)" }
        $magic = [System.Text.Encoding]::ASCII.GetString($bytes[0..3])
        if ($magic -ne 'TLMB') { throw "magic=$magic" }
        if ($exp.passphrase.Length -ne 32) { throw "passphrase length $($exp.passphrase.Length)" }
        if (-not $exp.file_name.EndsWith('.tlmobile')) { throw "file_name=$($exp.file_name)" }
        if ($exp.servers -lt 1) { throw "servers=$($exp.servers)" }
        if ($exp.forwards -lt 1) { throw "forwards=$($exp.forwards)" }
        if ($exp.credentials -lt 1) { throw "credentials=$($exp.credentials)" }
        Write-Host "     bundle $($bytes.Length) bytes, servers $($exp.servers) / forwards $($exp.forwards) / credentials $($exp.credentials)"
    }

    # 2) Import from file (preview only, nothing written): same ids -> replaced.
    Check 'preview decrypts the exported bundle (replaced, no added)' {
        $body = @{ data_base64 = $exp.data_base64; passphrase = $exp.passphrase } | ConvertTo-Json -Depth 5
        $pv = Invoke-RestMethod -Uri "$base/mobile/preview" -Method Post -Headers $h -Body $body -ContentType 'application/json'
        if ($pv.replaced.Count -lt 1) { throw "replaced=$($pv.replaced.Count)" }
        if ($pv.added.Count -ne 0) { throw "added=$($pv.added.Count) on the same machine" }
        if ($pv.credentials -lt 1) { throw "preview credentials=$($pv.credentials)" }
    }

    # 3) Wrong passphrase is user input, not a core failure: must be 400.
    Check 'wrong passphrase is refused with 400 (not 500)' {
        $body = @{ data_base64 = $exp.data_base64; passphrase = 'WRONGWRONGWRONGWRONGWRONGWRONGWR' } | ConvertTo-Json -Depth 5
        try {
            Invoke-RestMethod -Uri "$base/mobile/preview" -Method Post -Headers $h -Body $body -ContentType 'application/json' | Out-Null
            throw 'expected 400'
        } catch {
            $code = Get-HttpStatus $_.Exception
            if ($code -ne 400) { throw "expected 400, got $code" }
        }
    }

    # 4) Share to LAN: the address phase must not leak the passphrase.
    Check 'share starts in address phase without passphrase' {
        $body = @{ include_credentials = $false } | ConvertTo-Json -Depth 5
        $script:sh = Invoke-RestMethod -Uri "$base/mobile/share" -Method Post -Headers $h -Body $body -ContentType 'application/json'
        if (-not $sh.active) { throw 'not active' }
        if ($sh.phase -ne 'address') { throw "phase=$($sh.phase)" }
        if (-not $sh.address.StartsWith('http://')) { throw "address=$($sh.address)" }
        if ($null -ne $sh.passphrase) { throw 'passphrase must be null in address phase' }
        Write-Host "     address $($sh.address)"
    }

    # 5) A phone (here: this host) takes the one-time address.
    Check 'lan address serves the bundle once (octet-stream + TLMB)' {
        $got = Get-Raw $sh.address
        if ($got.code -ne 200) { throw "status=$($got.code)" }
        if ($got.contentType -notlike 'application/octet-stream*') { throw "content-type=$($got.contentType)" }
        $magic = [System.Text.Encoding]::ASCII.GetString($got.bytes[0..3])
        if ($magic -ne 'TLMB') { throw "magic=$magic" }
        [System.IO.File]::WriteAllBytes($tmpFile, $got.bytes)
        Write-Host "     took $($got.bytes.Length) bytes"
    }

    Check 'status flips to passphrase phase and hides the address' {
        $script:after = Invoke-RestMethod -Uri "$base/mobile/share" -Method Get -Headers $h
        if ($after.phase -ne 'passphrase') { throw "phase=$($after.phase)" }
        if ($after.address) { throw "address still visible: $($after.address)" }
        if (-not $after.passphrase) { throw 'no passphrase' }
        if ($after.passphrase.Length -ne 32) { throw "passphrase length $($after.passphrase.Length)" }
    }

    Check 'bundle taken over lan decrypts with the shown passphrase' {
        $taken = [System.IO.File]::ReadAllBytes($tmpFile)
        $body = @{
            data_base64 = [Convert]::ToBase64String($taken)
            passphrase = $after.passphrase
        } | ConvertTo-Json -Depth 5
        $pv2 = Invoke-RestMethod -Uri "$base/mobile/preview" -Method Post -Headers $h -Body $body -ContentType 'application/json'
        if ($pv2.replaced.Count -lt 1) { throw "replaced=$($pv2.replaced.Count)" }
    }

    Check 'the same address is dead on the second take (404)' {
        try {
            Get-Raw $sh.address | Out-Null
            throw 'expected 404'
        } catch {
            $code = Get-HttpStatus $_.Exception
            if ($code -ne 404) { throw "expected 404, got $code ($($_.Exception.Message))" }
        }
    }

    # 6) The other desktop channel: "import from a LAN address" (core fetches it).
    Check 'desktop fetch channel takes a fresh share address' {
        $body = @{ include_credentials = $false } | ConvertTo-Json -Depth 5
        $sh2 = Invoke-RestMethod -Uri "$base/mobile/share" -Method Post -Headers $h -Body $body -ContentType 'application/json'
        if ($sh2.phase -ne 'address') { throw "phase=$($sh2.phase)" }
        $fetchBody = @{ address = $sh2.address } | ConvertTo-Json -Depth 5
        $script:fetched = Invoke-RestMethod -Uri "$base/mobile/fetch" -Method Post -Headers $h -Body $fetchBody -ContentType 'application/json'
        $bytes = [Convert]::FromBase64String($fetched.data_base64)
        if ($fetched.bytes -ne $bytes.Length) { throw "bytes=$($fetched.bytes) vs $($bytes.Length)" }
        $magic = [System.Text.Encoding]::ASCII.GetString($bytes[0..3])
        if ($magic -ne 'TLMB') { throw "magic=$magic" }
        $st = Invoke-RestMethod -Uri "$base/mobile/share" -Method Get -Headers $h
        if ($st.phase -ne 'passphrase') { throw "phase after fetch=$($st.phase)" }
        $script:fetchedPass = $st.passphrase
    }

    Check 'fetched bundle previews with its passphrase' {
        $body = @{ data_base64 = $fetched.data_base64; passphrase = $fetchedPass } | ConvertTo-Json -Depth 5
        $pv3 = Invoke-RestMethod -Uri "$base/mobile/preview" -Method Post -Headers $h -Body $body -ContentType 'application/json'
        if ($pv3.replaced.Count -lt 1) { throw "replaced=$($pv3.replaced.Count)" }
    }

    # 7) Closing the share window must stop the server and free the port.
    Check 'closing the share stops it and frees the port' {
        $body = @{ include_credentials = $false } | ConvertTo-Json -Depth 5
        $sh3 = Invoke-RestMethod -Uri "$base/mobile/share" -Method Post -Headers $h -Body $body -ContentType 'application/json'
        $port = ([uri]$sh3.address).Port
        Invoke-RestMethod -Uri "$base/mobile/share" -Method Delete -Headers $h | Out-Null
        $afterStop = Invoke-RestMethod -Uri "$base/mobile/share" -Method Get -Headers $h
        if ($afterStop.active) { throw 'still active' }
        if ($afterStop.phase -ne 'idle') { throw "phase=$($afterStop.phase)" }
        $bound = $false
        for ($i = 0; $i -lt 20; $i++) {
            try {
                $l = [System.Net.Sockets.TcpListener]::new([System.Net.IPAddress]::Any, $port)
                $l.Start(); $l.Stop(); $bound = $true; break
            } catch { Start-Sleep -Milliseconds 100 }
        }
        if (-not $bound) { throw "port $port still held" }
    }

    Check 'shutdown exits cleanly' {
        $resp = Invoke-RestMethod -Uri "$base/shutdown" -Method Post -Headers $h
        if ($resp.accepted -ne $true) { throw 'accepted not true' }
        if (-not $proc.WaitForExit(10000)) { throw 'process did not exit within 10s' }
        if ($proc.ExitCode -ne 0) { throw "exit code $($proc.ExitCode)" }
    }
}
finally {
    if (-not $proc.HasExited) { $proc.Kill(); $proc.WaitForExit(5000) }
    Remove-Item -Recurse -Force $data -ErrorAction SilentlyContinue
}

Write-Host ''
if ($failures -gt 0) {
    Write-Host "MIGRATION SMOKE FAILED ($failures failed)" -ForegroundColor Red
    exit 1
}
Write-Host 'MIGRATION SMOKE GREEN' -ForegroundColor Green
