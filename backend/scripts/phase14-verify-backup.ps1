param(
    [Parameter(Mandatory = $true)][string]$Archive,
    [long]$ExpectedBytes = 0,
    [switch]$VerifyOnly,
    [switch]$PhaseF
)

$ErrorActionPreference = 'Stop'
$pgRestore = 'C:\Program Files\PostgreSQL\18\bin\pg_restore.exe'
if (-not (Test-Path -LiteralPath $pgRestore -PathType Leaf)) { throw 'PostgreSQL 18 pg_restore is missing.' }

$file = Get-Item -LiteralPath $Archive
$directory = $file.Directory
$reparsePoint = [System.IO.FileAttributes]::ReparsePoint
if ($file.PSIsContainer -or ($file.Attributes -band $reparsePoint) -or ($directory.Attributes -band $reparsePoint)) {
    throw 'Expected a regular archive in a regular backup directory.'
}
if ($file.Length -le 0 -or ($ExpectedBytes -gt 0 -and $file.Length -ne $ExpectedBytes)) {
    throw "Unexpected archive size: $($file.Length) bytes."
}
. (Join-Path $PSScriptRoot 'phase-backup-acl.ps1')
Assert-PhaseBackupAcl $directory.FullName $true
Assert-PhaseBackupAcl $file.FullName $false
$toc = & $pgRestore --list $file.FullName
$tocExit = $LASTEXITCODE
if ($tocExit -ne 0 -or -not $toc) { throw "Archive TOC read failed. Exit code: $tocExit." }
$archiveDatabase = if ($PhaseF) { 'raktsetu_phasef_test' } else { 'raktsetu_phasee_test' }
if (-not ($toc -match ('^;\s+dbname:\s+' + $archiveDatabase + '\s*$')) -or
    -not ($toc -match '^;\s+Format:\s+CUSTOM\s*$')) { throw 'Unexpected archived database name or format.' }

foreach ($entry in @(
    'TABLE public users raktsetu',
    'TABLE public donor_profiles raktsetu_schema_owner',
    'INDEX public ix_donor_profiles_verification_status_created',
    'TABLE public donor_reward_events raktsetu_schema_owner',
    'INDEX public uq_donor_reward_badge',
    'INDEX public uq_donor_reward_contact_kind',
    'TRIGGER public donor_reward_events donor_reward_source_guard',
    'TRIGGER public donor_reward_events donor_reward_append_only',
    'TABLE public notification_preferences raktsetu_schema_owner',
    'TABLE public notification_delivery_receipts raktsetu_schema_owner',
    'CONSTRAINT public notification_preferences uq_notification_preference',
    'INDEX public ix_notification_receipts_recipient'
)) {
    if (-not ($toc -match ('\s' + [regex]::Escape($entry) + '(?:\s|$)'))) {
        throw "Expected archive object missing: $entry"
    }
}
$phaseETables = 'account_security_state|account_deletion_requests|account_lifecycle_events'
$excludedTables = $phaseETables
if ($PhaseF) {
    $excludedTables = 'public_blood_assistance_participation|public_blood_assistance_requests|public_blood_assistance_events'
    foreach ($table in ($phaseETables -split '\|')) {
        if (-not ($toc -match "\sTABLE\s+public\s+$table\s+raktsetu_schema_owner(?:\s|$)")) {
            throw "Expected Phase E table or owner missing: $table"
        }
    }
    if ($toc -match '\sFUNCTION\s+public\s+guard_blood_assistance_decision\(') {
        throw 'Phase F function found in TOC.'
    }
}
if ($toc -match "\sTABLE\s+public\s+($excludedTables)(?:\s|$)") { throw 'Unexpected phase table in TOC.' }

$schemaLines = & $pgRestore --schema-only --file=- $file.FullName
$schemaExit = $LASTEXITCODE
if ($schemaExit -ne 0 -or -not $schemaLines) { throw "Schema extraction failed. Exit code: $schemaExit." }
$schema = $schemaLines -join [Environment]::NewLine
if ($schema -match "(?m)^CREATE TABLE\s+public\.($excludedTables)\s*\(") {
    throw 'Unexpected phase table in extracted schema.'
}
$donorTable = [regex]::Match($schema, '(?ms)^CREATE TABLE public\.donor_profiles \(\s*(?<body>.*?)^\);')
if (-not $donorTable.Success) { throw 'Donor profile table definition is missing.' }

$expectedChecks = [ordered]@{
    ck_donor_profiles_review_revision = 'CHECK ((review_revision > 0))'
    ck_donor_profiles_verification_status = "CHECK (((verification_status)::text = ANY ((ARRAY['PENDING'::character varying, 'APPROVED'::character varying, 'REJECTED'::character varying])::text[])))"
    ck_donor_profiles_rejection_reason = "CHECK (((((verification_status)::text = 'REJECTED'::text) AND (rejection_reason IS NOT NULL) AND ((rejection_reason)::text ~ '[^[:space:]]'::text)) OR (((verification_status)::text <> 'REJECTED'::text) AND (rejection_reason IS NULL))))"
}
foreach ($name in $expectedChecks.Keys) {
    $pattern = '(?m)^[ \t]*CONSTRAINT ' + [regex]::Escape($name) + '\s+(?<definition>CHECK[^\r\n]+)'
    $definitions = [regex]::Matches($donorTable.Groups['body'].Value, $pattern)
    if ($definitions.Count -ne 1 -or
        (($definitions[0].Groups['definition'].Value.TrimEnd(',') -replace '\s+', ' ').Trim()) -cne $expectedChecks[$name]) {
        throw "Missing or unexpected donor CHECK definition: $name"
    }
}
foreach ($name in @('ck_notification_preference_category','ck_notification_preference_channel',
                    'ck_notification_preference_revision','ck_notification_preference_timestamps')) {
    if ($schema -notmatch ('(?m)^[ \t]*CONSTRAINT ' + [regex]::Escape($name) + '\s+CHECK\b')) {
        throw "Missing Phase D CHECK in extracted schema: $name"
    }
}

$sha256 = (Get-FileHash -LiteralPath $file.FullName -Algorithm SHA256).Hash
$stream = [System.IO.File]::OpenRead($file.FullName)
$algorithm = [System.Security.Cryptography.SHA256]::Create()
try {
    $independentHash = [BitConverter]::ToString($algorithm.ComputeHash($stream)).Replace('-', '')
} finally {
    $algorithm.Dispose()
    $stream.Dispose()
}
if ($sha256 -notmatch '^[0-9A-F]{64}$' -or $sha256 -cne $independentHash) {
    throw 'Independent SHA-256 verification failed.'
}

$checksum = $file.FullName + '.sha256'
if (-not $VerifyOnly) {
    if (-not (Test-Path -LiteralPath $checksum)) {
        $checksumStream = [System.IO.File]::Open($checksum, [System.IO.FileMode]::CreateNew)
        try {
            $bytes = [System.Text.Encoding]::ASCII.GetBytes($sha256 + [Environment]::NewLine)
            $checksumStream.Write($bytes, 0, $bytes.Length)
        } finally {
            $checksumStream.Dispose()
        }
    }
    $checksumItem = Get-Item -LiteralPath $checksum
    if ($checksumItem.PSIsContainer -or ($checksumItem.Attributes -band $reparsePoint)) {
        throw 'Expected a regular checksum file.'
    }
    Assert-PhaseBackupAcl $checksum $false
    if ((Get-Content -LiteralPath $checksum -Raw).Trim() -cne $independentHash) {
        throw 'Recorded checksum differs from the independently computed SHA-256.'
    }
}

[pscustomobject]@{
    Archive = $file.FullName
    Bytes = $file.Length
    SHA256 = $sha256
    ChecksumFile = if ($VerifyOnly) { $null } else { $checksum }
    PgRestoreTocExitCode = $tocExit
    PgRestoreSchemaExitCode = $schemaExit
    DonorCheckDefinitionsVerified = $expectedChecks.Count
}
