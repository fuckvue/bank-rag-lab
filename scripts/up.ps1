param(
    [switch]$SkipBuild,
    [switch]$SkipEtl
)
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
Set-Location $root

if (-not $SkipEtl) {
    & (Join-Path $PSScriptRoot 'etl.ps1')
}
if (-not $SkipBuild) {
    & (Join-Path $PSScriptRoot 'build.ps1')
}

if (-not (Test-Path 'target\bank-rag-lab.jar')) {
    throw '缺少 target\bank-rag-lab.jar，请先运行 scripts\build.ps1'
}

Write-Host '启动 Docker 中间件与应用（首次会拉取 ES/RabbitMQ 镜像）...'
docker compose up -d --build
if ($LASTEXITCODE -ne 0) { throw 'docker compose up 失败' }

Write-Host '等待应用就绪 ...'
$ok = $false
for ($i = 0; $i -lt 90; $i++) {
    Start-Sleep -Seconds 2
    try {
        $r = Invoke-RestMethod 'http://127.0.0.1:8090/api/health' -TimeoutSec 2
        if ($r.status -eq 'UP') { $ok = $true; break }
    } catch { }
}
if (-not $ok) {
    Write-Host '应用未就绪，最近日志：' -ForegroundColor Yellow
    docker compose logs --tail 80 app
    throw '应用启动超时，请查看 docker compose logs app'
}

Write-Host ''
Write-Host '==============================================' -ForegroundColor Green
Write-Host ' 银行 AI 知识助手已启动' -ForegroundColor Green
Write-Host ' 页面：  http://127.0.0.1:8090' -ForegroundColor Cyan
Write-Host ' 健康：  http://127.0.0.1:8090/api/health' -ForegroundColor Cyan
Write-Host ' ES：    http://127.0.0.1:9210' -ForegroundColor Cyan
Write-Host ' RabbitMQ 管理台：http://127.0.0.1:15673 (bank/bank123)' -ForegroundColor Cyan
Write-Host '==============================================' -ForegroundColor Green
