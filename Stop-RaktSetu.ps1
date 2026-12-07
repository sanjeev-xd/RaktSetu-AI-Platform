[CmdletBinding()]
param([switch] $Persistent, [string] $DataDirectory)
$ErrorActionPreference = 'Stop'
if ($Persistent) {
    $persistentArgs = @('--stop')
    if ($DataDirectory) { $persistentArgs += @('--home', $DataDirectory) }
    python -B (Join-Path $PSScriptRoot 'backend/scripts/raktsetu-persistent.py') @persistentArgs
    exit $LASTEXITCODE
}
if ($DataDirectory) { throw 'DataDirectory requires Persistent Mode.' }
& (Join-Path $PSScriptRoot 'backend/Stop-RaktSetu.ps1')
