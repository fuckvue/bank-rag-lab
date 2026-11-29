$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
Set-Location $root

function Resolve-JavaHome {
    if ($env:JAVA_HOME -and (Test-Path (Join-Path $env:JAVA_HOME 'bin\javac.exe'))) {
        return $env:JAVA_HOME
    }
    $candidates = @(
        (Join-Path $root '..\.middleware\jdk-21'),
        (Join-Path $root '.middleware\jdk-21'),
        'C:\Program Files\Eclipse Adoptium\jdk-21*'
    )
    foreach ($c in $candidates) {
        $resolved = Get-Item $c -ErrorAction SilentlyContinue | Select-Object -First 1
        if ($resolved -and (Test-Path (Join-Path $resolved.FullName 'bin\javac.exe'))) {
            return $resolved.FullName
        }
    }
    throw '未找到 JDK 21。请设置 JAVA_HOME，或把 JDK 放到 rtf-lake\.middleware\jdk-21。'
}

function Resolve-Maven {
    $candidates = @(
        (Join-Path $root '..\.middleware\apache-maven-3.9.16\bin\mvn.cmd'),
        (Join-Path $root '.middleware\apache-maven-3.9.16\bin\mvn.cmd')
    )
    foreach ($c in $candidates) {
        if (Test-Path $c) { return $c }
    }
    $cmd = Get-Command mvn.cmd -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }
    throw '未找到 Maven。请把 apache-maven-3.9.16 放到 rtf-lake\.middleware，或把 mvn 加入 PATH。'
}

$env:JAVA_HOME = Resolve-JavaHome
$mvn = Resolve-Maven
Write-Host "JAVA_HOME = $env:JAVA_HOME"
Write-Host "Maven     = $mvn"
& $mvn -B -DskipTests package
if ($LASTEXITCODE -ne 0) { throw "Maven 构建失败，退出码 $LASTEXITCODE" }
Write-Host "构建完成：target\bank-rag-lab.jar" -ForegroundColor Green
