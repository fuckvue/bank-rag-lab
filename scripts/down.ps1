param(
    [switch]$RemoveVolumes
)
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
Set-Location $root
if ($RemoveVolumes) {
    docker compose down -v
    Write-Host '容器与数据卷已删除（MySQL/ES 数据会清空）' -ForegroundColor Yellow
} else {
    docker compose down
    Write-Host '容器已停止，数据卷保留。' -ForegroundColor Green
}
