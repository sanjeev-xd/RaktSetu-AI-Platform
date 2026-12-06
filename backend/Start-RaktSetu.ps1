[CmdletBinding()]
param([switch] $Check, [switch] $NoBrowser)
$ErrorActionPreference = 'Stop'
Push-Location -LiteralPath $PSScriptRoot
try {
    $python = (Get-Command python.exe -CommandType Application -ErrorAction Stop | Select-Object -First 1).Source
    $options = @()
    if ($Check) { $options += '--check' }
    if ($NoBrowser) { $options += '--no-browser' }
    & $python -B (Join-Path $PSScriptRoot 'scripts/raktsetu-demo.py') @options
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
} finally {
    Pop-Location
}
