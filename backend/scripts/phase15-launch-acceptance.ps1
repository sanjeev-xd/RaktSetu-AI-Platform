$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
Set-Location -LiteralPath $root
$frontend = Join-Path (Split-Path -Parent $root) 'raktsetu-ai'
$dist = Join-Path $root 'target\phase-f-acceptance-frontend'
$jar = Join-Path $root 'target\phase-f-acceptance-package\target\raktsetu-ai-backend-0.0.1-SNAPSHOT.jar'
$vite = Join-Path $frontend 'node_modules\vite\bin\vite.js'
$inputs = @('DB_PASSWORD','JWT_SECRET_BASE64','APP_ASSISTANCE_CONTACT_KEY','APP_ASSISTANCE_TRACKING_KEYS')
foreach ($name in ($inputs + 'PGPASSWORD')) {
    if (Test-Path "Env:$name") { throw "Clear $name in this console before starting acceptance." }
}
foreach ($file in @($jar,$vite,(Join-Path $dist 'index.html'))) {
    if (-not (Test-Path -LiteralPath $file -PathType Leaf)) { throw "Isolated artifact missing: $file" }
}

function Assert-Free([int]$Port) {
    $socket = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback,$Port)
    try { $socket.Server.ExclusiveAddressUse = $true; $socket.Start() } finally { $socket.Stop() }
}
function Await-Health([string]$Url,[Diagnostics.Process]$Process) {
    for ($i=0; $i -lt 60; $i++) {
        if ($Process.HasExited) { throw "Isolated process exited with code $($Process.ExitCode)." }
        try {
            if ((Invoke-WebRequest -UseBasicParsing -Uri $Url -TimeoutSec 2).StatusCode -eq 200) { return }
        } catch {}
        Start-Sleep -Seconds 1
    }
    throw "Isolated service health check timed out: $Url"
}
function New-Secret {
    $random = [Security.Cryptography.RandomNumberGenerator]::Create()
    $bytes = New-Object byte[] 32
    try { $random.GetBytes($bytes); [Convert]::ToBase64String($bytes) }
    finally { [Array]::Clear($bytes,0,$bytes.Length); $random.Dispose() }
}
function Start-Backend {
    Assert-Free 1482
    $run = [guid]::NewGuid().ToString('N')
    try {
        $env:DB_PASSWORD = [Net.NetworkCredential]::new('', $runtime).Password
        $env:JWT_SECRET_BASE64 = $jwt
        $env:APP_ASSISTANCE_CONTACT_KEY = $contact
        $env:APP_ASSISTANCE_TRACKING_KEYS = '1:' + $tracking
        $arguments = @('-jar',('"' + $jar + '"'),'--spring.profiles.active=dev',
            '--server.address=127.0.0.1','--server.port=1482',
            '--spring.datasource.url=jdbc:postgresql://127.0.0.1:5435/raktsetu_phasef_manual?ApplicationName=raktsetu-phasef-1482',
            '--spring.datasource.username=raktsetu','--spring.datasource.driver-class-name=org.postgresql.Driver',
            '--spring.jpa.hibernate.ddl-auto=validate','--spring.sql.init.mode=never','--spring.jpa.show-sql=false',
            '--app.admin-bootstrap.enabled=false','--app.new-admin.enabled=false','--app.hospital-password-reset.enabled=false',
            '--app.rewards.reminders-enabled=false','--app.assistance.enabled=true','--app.assistance.tracking-days=30',
            '--app.assistance.tracking-version=1','--app.cors.allowed-origins=http://127.0.0.1:5179')
        Start-Process -FilePath (Get-Command java.exe).Source -ArgumentList $arguments -WindowStyle Hidden -PassThru `
            -RedirectStandardOutput (Join-Path $root "target\phase-f-backend-$run.log") `
            -RedirectStandardError (Join-Path $root "target\phase-f-backend-$run.err")
    } finally {
        foreach ($name in $inputs) { Remove-Item "Env:$name" -ErrorAction SilentlyContinue }
    }
}

$admin = $runtime = $backend = $web = $null
try {
    Assert-Free 1482
    Assert-Free 5179
    $admin = Read-Host 'Rehearsal postgres password for read-only manual preflight' -AsSecureString
    if ($admin.Length -eq 0) { throw 'The rehearsal postgres password is required.' }
    try {
        $env:PGPASSWORD = [Net.NetworkCredential]::new('', $admin).Password
        $rows = @(& 'C:\Program Files\PostgreSQL\18\bin\psql.exe' -X -w -A -t -F '|' -h 127.0.0.1 -p 5435 `
            -U postgres -d raktsetu_phasef_manual -v ON_ERROR_STOP=1 -v phase_stage=manual `
            -f 'scripts/phase15-public-blood-assistance-inspect.sql')
        $code = $LASTEXITCODE
        Write-Host "Manual preflight psql exit code $code"
        if ($code -ne 0) { throw 'Manual preflight failed.' }
        foreach ($row in @('199|74|8|5|84|32|73|74|6|10|9|8|15|67|76|4|10|8|12','28|4','0|0','0|0|0|0',
                           'public.users|t','public.hospital_profiles|t','public.blood_requests|t','t|t|t|t','COMMIT')) {
            if ($rows -cnotcontains $row) { throw "Manual inspection did not return expected row: $row" }
        }
    } finally { Remove-Item Env:PGPASSWORD -ErrorAction SilentlyContinue }
    $runtime = Read-Host 'Rehearsal raktsetu application password for the isolated backend' -AsSecureString
    if ($runtime.Length -eq 0) { throw 'The rehearsal application password is required.' }
    $jwt = New-Secret
    $contact = New-Secret
    $tracking = New-Secret
    $backend = Start-Backend
    Await-Health 'http://127.0.0.1:1482/api/health' $backend
    Assert-Free 5179
    $run = [guid]::NewGuid().ToString('N')
    $restart = Join-Path $root "target\phase-f-restart-$run.signal"
    $preview = @(('"' + $vite + '"'),'preview','--host','127.0.0.1','--port','5179','--strictPort','--outDir',('"' + $dist + '"'))
    $web = Start-Process -FilePath (Get-Command node.exe).Source -ArgumentList $preview -WorkingDirectory $frontend `
        -WindowStyle Hidden -PassThru
    Await-Health 'http://127.0.0.1:5179/' $web
    Write-Host "READY: backend PID $($backend.Id), frontend PID $($web.Id), restart signal $restart"
    while (-not (Test-Path -LiteralPath $restart)) {
        if ($backend.HasExited -or $web.HasExited) { throw 'An isolated service stopped before restart verification.' }
        Start-Sleep -Seconds 1
    }
    $old = $backend.Id
    $backend.Kill()
    if (-not $backend.WaitForExit(15000)) { throw 'The isolated backend did not stop.' }
    $backend = Start-Backend
    Await-Health 'http://127.0.0.1:1482/api/health' $backend
    Write-Host "RESTARTED: prior backend PID $old, current backend PID $($backend.Id), frontend PID $($web.Id). Same cryptographic configuration."
} catch {
    foreach ($process in @($backend,$web)) { if ($null -ne $process -and -not $process.HasExited) { $process.Kill() } }
    throw
} finally {
    foreach ($secret in @($admin,$runtime)) { if ($null -ne $secret) { $secret.Dispose() } }
}
