param(
    [string]$Service = 'app',
    [int]$Tail = 120
)
$root = Split-Path $PSScriptRoot -Parent
Set-Location $root
docker compose logs -f --tail $Tail $Service
