$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath (Split-Path -Parent $PSScriptRoot)
foreach ($variable in @('PGPASSWORD','DB_PASSWORD','RAKTSETU_PHASE_F_PG_TESTS')) {
    if (Test-Path "Env:$variable") { throw "Clear $variable before running this script." }
}
$bin = 'C:\Program Files\PostgreSQL\18\bin'
$test = 'raktsetu_phasef_test'
$manual = 'raktsetu_phasef_manual'
$baseline = '199|74|8|5|84|32|73|74|6|10|9|8|15|67|76|4|10|8|12'
$inspector = 'scripts/phase15-public-blood-assistance-inspect.sql'
$root = Join-Path ([Environment]::GetFolderPath('LocalApplicationData')) 'RaktSetu'
$archive = @(Get-ChildItem -LiteralPath $root -Directory -Filter 'PhaseFBackups-*' | ForEach-Object {
    Get-ChildItem -LiteralPath $_.FullName -File -Filter '*.dump'
} | Where-Object Length -eq 214084)
if ($archive.Count -ne 1 -or -not (Test-Path -LiteralPath ($archive[0].FullName + '.sha256') -PathType Leaf)) {
    throw 'Expected one approved archive and existing checksum.'
}
$verified = & (Join-Path $PSScriptRoot 'phase14-verify-backup.ps1') -Archive $archive[0].FullName -ExpectedBytes 214084 -PhaseF
if ($verified.SHA256 -cne '03E86BB235FF67D9E8713221603FD23AEA5F33A6186BDE7D776379DB4220FBE4') {
    throw 'Approved archive hash differs.'
}
$verified | Format-List | Out-Host

function Invoke-Phase15Db([string]$Database, [string]$Role, [Security.SecureString]$Secret, [string[]]$Arguments) {
    try {
        $env:PGPASSWORD = [Net.NetworkCredential]::new('', $Secret).Password
        $rows = & "$bin\psql.exe" -X -w -A -t -F '|' -h 127.0.0.1 -p 5435 -U $Role -d $Database -v ON_ERROR_STOP=1 @Arguments
        $code = $LASTEXITCODE
        Write-Host "$stage / psql exit code $code"
        $rows | Out-Host
        if ($code -ne 0) { throw "psql failed during $stage (exit $code)." }
        $rows
    } finally {
        Remove-Item Env:PGPASSWORD -ErrorAction SilentlyContinue
    }
}

function Assert-Phase15State([string]$Database, [string]$Mode) {
    $rows = @(Invoke-Phase15Db $Database 'postgres' $admin @('-v',"phase_stage=$Mode",'-f',$inspector))
    foreach ($expected in @($baseline,'28|4','0|0','public.users|t','public.hospital_profiles|t','public.blood_requests|t','t|t|t|t')) {
        if (@($rows | Where-Object { $_ -ceq $expected }).Count -ne 1) {
            throw "Missing exact inspection row on ${Database}: $expected"
        }
    }
    if ($Mode -in @('postflight','manual') -and $rows -cnotcontains '0|0|0|0') {
        throw "Phase 15 tables were not empty on $Database."
    }
}

$admin = $migrator = $runtime = $null
try {
    $admin = Read-Host 'Rehearsal postgres password' -AsSecureString
    $migrator = Read-Host 'Rehearsal raktsetu_migrator password' -AsSecureString
    $runtime = Read-Host 'Rehearsal raktsetu application password' -AsSecureString
    if ($admin.Length -eq 0 -or $migrator.Length -eq 0 -or $runtime.Length -eq 0) { throw 'All three passwords are required.' }
    $stage = 'Stage E restore verification'
    Assert-Phase15State 'raktsetu_phasef_restore_verify' 'restore'
    $stage = 'Stage E automated target preflight'
    Assert-Phase15State $test 'preflight'
    $available = @(Invoke-Phase15Db $test 'postgres' $admin @('-c',"SELECT NOT EXISTS (SELECT FROM pg_database WHERE datname='$manual');"))
    if ($available.Count -ne 1 -or $available[0] -cne 't') { throw 'Manual database name is occupied.' }

    $stage = 'Stage E migration'
    try {
        $result = @(Invoke-Phase15Db $test 'raktsetu_migrator' $migrator @('-f','scripts/phase15-public-blood-assistance.sql'))
        if ($result -cnotcontains 'COMMIT') { throw 'Migration did not report COMMIT.' }
    } catch {
        $failure = $_
        $stage = 'Stage E rollback inspection'
        try {
            Assert-Phase15State $test 'preflight'
            Write-Host 'Pre-migration schema, privileges and baseline confirmed. No Phase 15 commit detected.'
        } catch {
            Write-Warning 'Rollback could not be established. Stop and inspect the target before any retry.'
        }
        throw $failure
    }

    $stage = 'Stage F postflight'
    Assert-Phase15State $test 'postflight'
    $stage = 'Stage G manual clone creation'
    $create = @'
DO $guard$
BEGIN
    IF current_database()<>'postgres' OR inet_server_addr() IS DISTINCT FROM '127.0.0.1'::inet
       OR inet_server_port() IS DISTINCT FROM 5435 OR current_setting('server_version_num')<>'180006'
       OR lower(translate(current_setting('data_directory'),chr(92),'/')) <>
          lower('C:/Users/hp world/AppData/Local/RaktSetu/PostgreSQL18Rehearsal5435/data')
       OR NOT EXISTS (SELECT FROM pg_database WHERE datname='raktsetu_phasef_test' AND datdba='postgres'::regrole)
       OR EXISTS (SELECT FROM pg_database WHERE datname='raktsetu_phasef_manual')
       OR EXISTS (SELECT FROM pg_stat_activity WHERE datname='raktsetu_phasef_test'
                    AND backend_type='client backend' AND pid<>pg_backend_pid())
       OR EXISTS (SELECT FROM pg_prepared_xacts WHERE database='raktsetu_phasef_test') THEN
        RAISE EXCEPTION 'Unexpected manual clone source';
    END IF;
END;
$guard$;
'@
    $null = Invoke-Phase15Db 'postgres' 'postgres' $admin @('-c',$create,'-c',
        "CREATE DATABASE $manual WITH TEMPLATE $test OWNER postgres ALLOW_CONNECTIONS false;")
    $stage = 'Stage G manual database ACL'
    $null = Invoke-Phase15Db 'postgres' 'postgres' $admin @('-1','-c',@'
REVOKE ALL ON DATABASE raktsetu_phasef_manual FROM PUBLIC, raktsetu, raktsetu_migrator;
GRANT CONNECT ON DATABASE raktsetu_phasef_manual TO raktsetu;
ALTER DATABASE raktsetu_phasef_manual ALLOW_CONNECTIONS true;
'@)
    $stage = 'Stage G manual inspection'
    Assert-Phase15State $manual 'manual'
    $stage = 'Stage H PostgreSQL integration tests'
    $maven = (Get-ChildItem .maven-user/wrapper -Recurse -Filter mvn.cmd | Select-Object -First 1).FullName
    if (-not $maven) { throw 'Cached Maven is unavailable.' }
    $env:DB_PASSWORD = [Net.NetworkCredential]::new('', $runtime).Password
    $env:RAKTSETU_PHASE_F_PG_TESTS = 'true'
    & $maven -o '-Dtest=PostgreSqlPublicBloodAssistanceIntegrationTest' test
    $code = $LASTEXITCODE
    Write-Host "$stage / Maven exit code $code"
    if ($code -ne 0) { throw 'PostgreSQL integration tests failed. Do not rerun the migration.' }
    $report = [xml](Get-Content -Raw -LiteralPath 'target/surefire-reports/TEST-com.raktsetu.service.PostgreSqlPublicBloodAssistanceIntegrationTest.xml')
    if ($report.testsuite.tests -ne '8' -or $report.testsuite.failures -ne '0' -or
        $report.testsuite.errors -ne '0' -or $report.testsuite.skipped -ne '0') {
        throw 'Expected eight executed PostgreSQL tests with no failures, errors or skips.'
    }
    Write-Host 'PASS: Phase 15 committed, postflight passed, manual clone verified, and eight PostgreSQL integration tests passed.'
} finally {
    Remove-Item Env:DB_PASSWORD,Env:RAKTSETU_PHASE_F_PG_TESTS -ErrorAction SilentlyContinue
    foreach ($secret in @($admin,$migrator,$runtime)) { if ($null -ne $secret) { $secret.Dispose() } }
}
