[CmdletBinding()]
param([switch]$NoBrowser)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$logDir = Join-Path $root 'logs'
$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$base = 'http://127.0.0.1'
$apps = @(
    @{ Name='后端'; Key='backend'; Port=8080; Path='/actuator/health'; Match='"status"\s*:\s*"UP"' }
    @{ Name='用户端'; Key='web-user'; Port=5173; Path='/'; Match='<title>日程提醒</title>' }
    @{ Name='管理端'; Key='admin-web'; Port=5174; Path='/'; Match='<title>日程提醒管理后台</title>' }
    @{ Name='移动端预览'; Key='mobile'; Port=5175; Path='/preview.html'; Match='<title>Dayliane · 移动端预览</title>' }
)

function Test-LocalListener([int]$Port) {
    $listeners = [Net.NetworkInformation.IPGlobalProperties]::GetIPGlobalProperties().GetActiveTcpListeners()
    foreach ($endpoint in $listeners) {
        # A separate service may use ::1 on 8080. Dayliane listens on IPv4.
        if ($endpoint.Port -eq $Port -and $endpoint.Address.ToString() -in '0.0.0.0','127.0.0.1') {
            return $true
        }
    }
    return $false
}

function Test-DaylianeApp($App) {
    try {
        $body = $http.GetStringAsync($App.Url).GetAwaiter().GetResult()
        if ($body -notmatch $App.Match) { return $false }
        if ($App.Key -eq 'backend') {
            $status = $http.GetStringAsync("${base}:8080/api/v1/auth/registration-status").GetAwaiter().GetResult()
            return $status -match '"registrationEnabled"\s*:'
        }
        if ($App.Key -eq 'mobile') {
            return $http.GetStringAsync("${base}:5175/").GetAwaiter().GetResult() -match '/src/main.ts'
        }
        return $true
    } catch { return $false }
}

function Start-DaylianeDatabase {
    if (Test-LocalListener 3306) {
        Write-Host '[复用] 数据库端口 3306 已监听'
        return
    }
    $service = Get-Service -Name MySQL80 -ErrorAction SilentlyContinue
    if (!$service) { throw '没有找到 MySQL80 服务，请先启动本机 MySQL（3306）。' }
    Write-Host '[启动] MySQL80'
    if ($service.Status -eq 'Stopped') {
        try { Start-Service -Name MySQL80 }
        catch { throw "无法启动 MySQL80，请在服务管理器中启动该服务后重试。$($_.Exception.Message)" }
    }
    for ($i=0; $i -lt 30; $i++) {
        if (Test-LocalListener 3306) { return }
        Start-Sleep -Seconds 1
    }
    throw 'MySQL80 未在 3306 端口就绪，请检查数据库服务。'
}

function Set-DaylianeJava {
    foreach ($homePath in @('D:\JDK(java)', $env:JAVA_HOME)) {
        if (!$homePath) { continue }
        if ((Test-Path -LiteralPath "$homePath\bin\javac.exe") -and
            (Select-String -LiteralPath "$homePath\release" -Pattern '^JAVA_VERSION="17[."]' -Quiet)) {
            $env:JAVA_HOME = $homePath
            $env:Path = "$homePath\bin;$env:Path"
            Write-Host "[环境] JDK 17  $homePath"
            return
        }
    }
    throw '找不到 JDK 17，请检查 D:\JDK(java) 或 JAVA_HOME。'
}

function Start-DaylianeApp($App) {
    $work = Join-Path $root "src\$($App.Key)"
    $exe = $node
    if ($App.Key -eq 'backend') {
        Set-DaylianeJava
        $env:SERVER_ADDRESS = '127.0.0.1'
        $env:SERVER_PORT = '8080'
        $env:SPRING_PROFILES_ACTIVE = 'dev'
        $exe = Join-Path $work 'mvnw.cmd'
        $arguments = @('spring-boot:run')
    } elseif ($App.Key -eq 'mobile') {
        $work = $root
        $arguments = @('ops/mobile-preview.mjs')
    } else {
        $arguments = @('node_modules/vite/bin/vite.js', '--host', '127.0.0.1', '--port', $App.Port, '--strictPort')
    }
    $App.Log = Join-Path $logDir "$($App.Key)-$stamp"
    Write-Host "[启动] $($App.Name)  $($App.Url)"
    $App.Process = Start-Process -FilePath $exe -WorkingDirectory $work -ArgumentList $arguments -WindowStyle Hidden -PassThru `
        -RedirectStandardOutput "$($App.Log).out.log" -RedirectStandardError "$($App.Log).err.log"
}

$lock = [Threading.Mutex]::new($false, 'Local\Dayliane-Start-Local')
$owned = $false
$http = $null
try {
    try { $owned = $lock.WaitOne(0) } catch [Threading.AbandonedMutexException] { $owned = $true }
    if (!$owned) {
        Write-Host '已有一个启动窗口在运行，请等待启动完成。'
        exit 0
    }
    Write-Host 'Dayliane 本地开发环境' -ForegroundColor Cyan
    Add-Type -AssemblyName System.Net.Http
    $handler = [Net.Http.HttpClientHandler]::new()
    $handler.UseProxy = $false
    $http = [Net.Http.HttpClient]::new($handler)
    $http.Timeout = [TimeSpan]::FromSeconds(3)
    New-Item -ItemType Directory -Path $logDir -Force | Out-Null
    Start-DaylianeDatabase

    foreach ($app in $apps) {
        $app.Url = "${base}:$($app.Port)$($app.Path)"
        if (Test-LocalListener $app.Port) {
            if (!(Test-DaylianeApp $app)) {
                throw "$($app.Port) 端口已占用，但未检测到正常的$($app.Name)。请检查端口或等待服务就绪后重试。"
            }
            $app.Ready = $true
            Write-Host "[复用] $($app.Name)  $($app.Url)"
        }
    }
    $node = (Get-Command node.exe -ErrorAction Stop).Source
    foreach ($folder in 'web-user','admin-web','mobile') {
        $dir = Join-Path $root "src\$folder"
        if (!(Test-Path -LiteralPath "$dir\node_modules\vite\bin\vite.js")) {
            Write-Host "[依赖] 首次安装 $folder 依赖，请稍候…"
            & npm.cmd --prefix $dir install --no-save --no-audit --no-fund
            if ($LASTEXITCODE -ne 0) { throw "$folder 依赖安装失败。" }
        }
    }
    foreach ($app in $apps) {
        if (!$app.Ready) { Start-DaylianeApp $app }
    }
    $deadline = (Get-Date).AddMinutes(3)
    do {
        foreach ($app in $apps) {
            if ($app.Ready) { continue }
            if ((Test-LocalListener $app.Port) -and (Test-DaylianeApp $app)) {
                $app.Ready = $true
                Write-Host "[就绪] $($app.Name)" -ForegroundColor Green
            } elseif ($app.Process.HasExited -or (Get-Date) -ge $deadline) {
                throw "$($app.Name) 启动失败或超时，请检查 $($app.Log).out.log 和 .err.log"
            }
        }
        if (!($apps | Where-Object { !$_.Ready })) { break }
        Start-Sleep -Seconds 1
    } while ($true)

    Write-Host "`n服务已就绪，可以关闭此窗口。日志目录：$logDir" -ForegroundColor Green
    foreach ($app in $apps) {
        Write-Host "$($app.Name)  $($app.Url)"
        if (!$NoBrowser -and $app.Key -ne 'backend') {
            Start-Process -FilePath $app.Url
        }
    }
} catch {
    Write-Host "[失败] $($_.Exception.Message)" -ForegroundColor Red
    exit 1
} finally {
    if ($http) { $http.Dispose() }
    if ($owned) { $lock.ReleaseMutex() }
    $lock.Dispose()
}
