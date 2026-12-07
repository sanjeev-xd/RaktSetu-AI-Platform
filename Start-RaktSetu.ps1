[CmdletBinding()]
param([switch] $Check, [switch] $NoBrowser, [switch] $Fresh, [switch] $Persistent,
      [string] $DataDirectory, [string] $AdminEmail, [string] $BackupTo, [string] $RestoreFrom)
$ErrorActionPreference = 'Stop'
if ($Fresh -and $Persistent) { throw 'Choose Fresh Mode or Persistent Mode.' }
if ($Persistent) {
    $persistentArgs = @()
    if ($Check) { $persistentArgs += '--check' }
    if ($NoBrowser) { $persistentArgs += '--no-browser' }
    if ($DataDirectory) { $persistentArgs += @('--home', $DataDirectory) }
    if ($AdminEmail) { $persistentArgs += @('--admin-email', $AdminEmail) }
    if ($BackupTo -and $RestoreFrom) { throw 'Choose backup or restore.' }
    if ($BackupTo) { $persistentArgs += @('--backup', $BackupTo) }
    if ($RestoreFrom) { $persistentArgs += @('--restore', $RestoreFrom) }
    python -B (Join-Path $PSScriptRoot 'backend/scripts/raktsetu-persistent.py') @persistentArgs
    exit $LASTEXITCODE
}
if ($DataDirectory -or $AdminEmail -or $BackupTo -or $RestoreFrom) {
    throw 'These options require Persistent Mode.'
}
if ($Fresh) {
    $freshArgs = @()
    if ($Check) { $freshArgs += '--check' }
    if ($NoBrowser) { $freshArgs += '--no-browser' }
    python -B (Join-Path $PSScriptRoot 'backend/scripts/raktsetu-fresh.py') @freshArgs
    exit $LASTEXITCODE
}
if ($PSBoundParameters.ContainsKey('Fresh')) { $null = $PSBoundParameters.Remove('Fresh') }
if ($PSBoundParameters.ContainsKey('Persistent')) { $null = $PSBoundParameters.Remove('Persistent') }
& (Join-Path $PSScriptRoot 'backend/Start-RaktSetu.ps1') @PSBoundParameters
