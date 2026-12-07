param([switch]$ResumeFromBackup)

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'phase-backup-acl.ps1')
Set-Location -LiteralPath (Split-Path -Parent $PSScriptRoot)
if (Test-Path Env:PGPASSWORD) { throw 'Clear PGPASSWORD before running this script.' }
$bin = 'C:\Program Files\PostgreSQL\18\bin'
$endpoint = @('-h','127.0.0.1','-p','5435','-U','postgres','-w')
$source = 'raktsetu_phasee_test'
$clone = 'raktsetu_phasef_test'
$restore = 'raktsetu_phasef_restore_verify'
$baseline = '199|74|8|5|84|32|73|74|6|10|9|8|15|67|76|4|10|8|12'
$stage = 'tool validation'

function Invoke-Native([string]$Tool, [string[]]$Arguments) {
    $output = & (Join-Path $bin "$Tool.exe") @Arguments
    $code = $LASTEXITCODE
    Write-Host "$stage / $Tool exit code $code"
    if ($code -ne 0) { throw "$Tool failed during $stage." }
    $output
}

function Invoke-Db([string]$Database, [string[]]$Arguments) {
    Invoke-Native 'psql' (@('-X','-A','-t','-F','|','-v','ON_ERROR_STOP=1','-d',$Database) + $endpoint + $Arguments)
}

function Assert-Inspection([string]$Database, [string]$Mode, [bool]$HospitalReference) {
    $rows = @(Invoke-Db $Database @('-v',"phase_stage=$Mode",'-f','scripts/phase15-public-blood-assistance-inspect.sql'))
    $rows | Out-Host
    $hospital = if ($HospitalReference) { 't' } else { 'f' }
    foreach ($expected in @($baseline,'28|4','0|0','public.users|t',"public.hospital_profiles|$hospital",
                           'public.blood_requests|t','t|t|t|t')) {
        if (@($rows | Where-Object { $_ -ceq $expected }).Count -ne 1) {
            throw "Unexpected baseline, activity, fixtures or privileges on $Database. Missing exact row $expected."
        }
    }
}

$identity = @'
DO $guard$
BEGIN
    IF inet_server_addr() IS DISTINCT FROM '127.0.0.1'::inet OR inet_server_port() IS DISTINCT FROM 5435
       OR current_setting('server_version_num') <> '180006' OR session_user <> 'postgres'
       OR lower(translate(current_setting('data_directory'),chr(92),'/')) <>
          lower('C:/Users/hp world/AppData/Local/RaktSetu/PostgreSQL18Rehearsal5435/data') THEN
        RAISE EXCEPTION 'Unexpected rehearsal server';
    END IF;
END;
$guard$;
'@

foreach ($program in @('psql','pg_dump','pg_restore')) {
    if ((Invoke-Native $program @('--version')) -notmatch 'PostgreSQL\) 18\.6(?:\s|$)') {
        throw "Expected PostgreSQL 18.6 $program."
    }
}
$secret = Read-Host 'Enter the rehearsal postgres password privately' -AsSecureString
if ($secret.Length -eq 0) { throw 'No password entered.' }
try {
    $env:PGPASSWORD = [Net.NetworkCredential]::new('', $secret).Password
    if (-not $ResumeFromBackup) {
    $stage = 'read-only source revalidation'
    Assert-Inspection $source 'source' $false

    $stage = 'isolated automated clone creation'
    Invoke-Db 'postgres' @('-c',$identity,'-c',"CREATE DATABASE $clone WITH TEMPLATE $source OWNER postgres;") | Out-Host

    $stage = 'isolated clone ACL setup'
    $acl = @'
DO $guard$
BEGIN
    IF current_database() <> 'raktsetu_phasef_test'
       OR NOT EXISTS (SELECT FROM pg_database WHERE datname=current_database() AND datdba='postgres'::regrole)
       OR has_column_privilege('raktsetu_schema_owner','public.hospital_profiles','id','REFERENCES')
       OR EXISTS (SELECT FROM pg_stat_activity WHERE datname=current_database()
                  AND backend_type='client backend' AND pid<>pg_backend_pid())
       OR EXISTS (SELECT FROM pg_prepared_xacts WHERE database=current_database()) THEN
        RAISE EXCEPTION 'Unexpected Phase F clone state';
    END IF;
END;
$guard$;
REVOKE ALL ON DATABASE raktsetu_phasef_test FROM PUBLIC;
GRANT CONNECT ON DATABASE raktsetu_phasef_test TO raktsetu, raktsetu_migrator;
GRANT REFERENCES (id) ON TABLE public.hospital_profiles TO raktsetu_schema_owner;
'@
    Invoke-Db $clone @('-1','-c',$identity,'-c',$acl) | Out-Host
    }
    $stage = 'automated clone inspection'
    Assert-Inspection $clone 'preflight' $true
    $targets = @(Invoke-Db $clone @('-c',"SELECT datname FROM pg_database WHERE datname IN ('$restore','raktsetu_phasef_manual');"))
    if ($targets.Count -ne 0) { throw 'A restore or manual target already exists. Stop and inspect it.' }

    $stage = 'protected backup'
    $backupRoot = Join-Path ([Environment]::GetFolderPath('LocalApplicationData')) 'RaktSetu'
    if ($ResumeFromBackup) {
        foreach ($previous in (Get-ChildItem -LiteralPath $backupRoot -Directory -Force -Filter 'PhaseFBackups-*')) {
            if ($previous.Attributes -band [IO.FileAttributes]::ReparsePoint) {
                throw "Unexpected backup directory reparse point: $($previous.FullName)"
            }
            if (Get-ChildItem -LiteralPath $previous.FullName -Force | Select-Object -First 1) {
                throw "A prior Phase F backup artifact exists. Inspect it before continuing: $($previous.FullName)"
            }
        }
    }
    $directory = Join-Path $backupRoot ('PhaseFBackups-' + [guid]::NewGuid().ToString('N'))
    $owner = [Security.Principal.WindowsIdentity]::GetCurrent().User
    $security = New-Object Security.AccessControl.DirectorySecurity
    $security.SetOwner($owner)
    $security.SetAccessRuleProtection($true,$false)
    foreach ($sid in @($owner.Value,'S-1-5-18','S-1-5-32-544')) {
        $principal = [Security.Principal.SecurityIdentifier]::new($sid)
        $security.AddAccessRule([Security.AccessControl.FileSystemAccessRule]::new(
            $principal,'FullControl','ContainerInherit, ObjectInherit','None','Allow'))
    }
    if (Test-Path -LiteralPath $directory) { throw 'Backup directory already exists.' }
    $null = [IO.Directory]::CreateDirectory($directory,$security)
    Assert-PhaseBackupAcl $directory $true
    $archive = Join-Path $directory ('phase-f-pre-migration-' + [guid]::NewGuid().ToString('N') + '.dump')
    $archiveFile = [IO.File]::Open($archive,[IO.FileMode]::CreateNew)
    $archiveFile.Dispose()
    Assert-PhaseBackupAcl $archive $false
    Invoke-Native 'pg_dump' ($endpoint + @('-Fc','-f',$archive,'-d',$clone)) | Out-Host

    $stage = 'archive verification'
    $verified = & (Join-Path $PSScriptRoot 'phase14-verify-backup.ps1') -Archive $archive -PhaseF
    $verified | Format-List | Out-Host

    $stage = 'isolated restore database creation'
    Invoke-Db 'postgres' @('-c',$identity,'-c',"CREATE DATABASE $restore WITH TEMPLATE template0 OWNER postgres ALLOW_CONNECTIONS false;") | Out-Host
    $stage = 'restrict restore database ACL'
    Invoke-Db 'postgres' @('-1','-c',$identity,'-c',@'
REVOKE ALL ON DATABASE raktsetu_phasef_restore_verify FROM PUBLIC, raktsetu, raktsetu_migrator;
ALTER DATABASE raktsetu_phasef_restore_verify ALLOW_CONNECTIONS true;
'@) | Out-Host

    $stage = 'restore verification'
    $recheck = & (Join-Path $PSScriptRoot 'phase14-verify-backup.ps1') -Archive $archive -ExpectedBytes $verified.Bytes -PhaseF
    if ($recheck.SHA256 -cne $verified.SHA256) { throw 'Archive hash changed before restore.' }
    Invoke-Native 'pg_restore' ($endpoint + @('--exit-on-error','--single-transaction','-d',$restore,$archive)) | Out-Host
    Assert-Inspection $restore 'restore' $true
    Write-Host 'PASS: Phase F automated clone, protected backup, and isolated restore verified. Phase 15 remains unapplied.'
} finally {
    Remove-Item Env:PGPASSWORD -ErrorAction SilentlyContinue
    $secret.Dispose()
}
