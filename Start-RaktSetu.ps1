[CmdletBinding()]
param([switch] $Check, [switch] $NoBrowser)
$ErrorActionPreference = 'Stop'
& (Join-Path $PSScriptRoot 'backend/Start-RaktSetu.ps1') @PSBoundParameters
