[CmdletBinding()]
param()
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
function Invoke-Checked([scriptblock] $Command) {
    & $Command
    if ($LASTEXITCODE -ne 0) { throw "Dependency command failed with exit $LASTEXITCODE." }
}
Push-Location (Join-Path $root 'frontend')
try { Invoke-Checked { npm.cmd ci --no-audit --no-fund } } finally { Pop-Location }
Push-Location (Join-Path $root 'ai-service')
try { Invoke-Checked { uv.exe sync --locked } } finally { Pop-Location }
Push-Location (Join-Path $root 'backend')
try { Invoke-Checked { .\mvnw.cmd -B -DskipTests package } } finally { Pop-Location }
