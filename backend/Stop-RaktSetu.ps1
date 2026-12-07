[CmdletBinding()]
param()
$ErrorActionPreference = 'Stop'
$active = Join-Path $PSScriptRoot 'target/raktsetu-demo-active'
if (!(Test-Path -LiteralPath $active)) {
    Write-Output 'No launcher-owned demo session is registered.'
    return
}
if ((Get-Item -LiteralPath $active).Attributes -band [IO.FileAttributes]::ReparsePoint) {
    throw 'Demo marker is a link; refusing to write a stop signal.'
}
$marker = Join-Path $active 'session.json'
if (!(Test-Path -LiteralPath $marker -PathType Leaf) -or
    ((Get-Item -LiteralPath $marker).Attributes -band [IO.FileAttributes]::ReparsePoint)) {
    throw 'Demo startup marker is unavailable. Wait for startup or check the launcher terminal.'
}
$state = Get-Content -Raw -LiteralPath $marker | ConvertFrom-Json
if ($state.session -cnotmatch '^[0-9a-f]{32}$' -or [int]$state.supervisor_pid -lt 1) {
    throw 'Demo session marker did not pass validation.'
}
$signal = Join-Path $active ('stop-' + $state.session + '.request')
try {
    $stream = [IO.File]::Open($signal, [IO.FileMode]::CreateNew)
    $stream.Dispose()
} catch [IO.IOException] {
    if (!(Test-Path -LiteralPath $signal -PathType Leaf)) { throw }
}
Write-Output 'Stop requested. The launcher will close its own services and verify shutdown.'
