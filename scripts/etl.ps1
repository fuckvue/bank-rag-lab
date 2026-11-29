$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
Set-Location $root

$python = Join-Path $root '.venv\Scripts\python.exe'
if (-not (Test-Path $python)) {
    Write-Host '创建 Python 虚拟环境 .venv ...'
    $py = Get-Command py -ErrorAction SilentlyContinue
    if ($py) {
        & py -3.12 -m venv .venv
    } else {
        & python -m venv .venv
    }
    if ($LASTEXITCODE -ne 0) { throw '创建虚拟环境失败，请确认已安装 Python 3.12' }
}

Write-Host '安装/检查 pandas ...'
& $python -m pip install -q --disable-pip-version-check -i https://pypi.tuna.tsinghua.edu.cn/simple pandas
if ($LASTEXITCODE -ne 0) { throw 'pip 安装 pandas 失败' }

Write-Host '生成模拟脏数据 ...'
& $python etl\generate_dirty_data.py
if ($LASTEXITCODE -ne 0) { throw '生成脏数据失败' }

Write-Host '执行数据清洗流水线 ...'
& $python etl\clean_pipeline.py
if ($LASTEXITCODE -ne 0) { throw '数据清洗失败' }

Write-Host 'ETL 完成，报告在 etl\output\quality_report.md' -ForegroundColor Green
