$ErrorActionPreference = 'Continue'
$root = Split-Path $PSScriptRoot -Parent
Set-Location $root

Write-Host '1) 容器状态' -ForegroundColor Cyan
docker compose ps

Write-Host ''
Write-Host '2) 应用健康' -ForegroundColor Cyan
try {
    Invoke-RestMethod 'http://127.0.0.1:8090/api/health' -TimeoutSec 3 | ConvertTo-Json -Depth 5
} catch { Write-Host "健康检查失败: $($_.Exception.Message)" -ForegroundColor Red }

Write-Host ''
Write-Host '3) 知识库统计' -ForegroundColor Cyan
try {
    Invoke-RestMethod 'http://127.0.0.1:8090/api/admin/stats' -TimeoutSec 5 | ConvertTo-Json -Depth 6
} catch { Write-Host "统计接口失败: $($_.Exception.Message)" -ForegroundColor Red }

Write-Host ''
Write-Host '4) 一次问答' -ForegroundColor Cyan
try {
    $body = @{ question = '首套房首付比例是多少？'; sessionId = 'check' } | ConvertTo-Json
    $r = Invoke-RestMethod 'http://127.0.0.1:8090/api/chat' -Method Post -ContentType 'application/json; charset=utf-8' -Body $body -TimeoutSec 20
    Write-Host "mode=$($r.mode) latency=$($r.latencyMs)ms citations=$($r.citations.Count)"
    Write-Host $r.answer
} catch { Write-Host "问答失败: $($_.Exception.Message)" -ForegroundColor Red }
