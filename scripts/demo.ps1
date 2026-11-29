$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
Set-Location $root

& (Join-Path $PSScriptRoot 'etl.ps1')
& (Join-Path $PSScriptRoot 'up.ps1') -SkipEtl

Start-Process 'http://127.0.0.1:8090'
