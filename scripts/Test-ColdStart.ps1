#Requires -Version 7.4
# Проверяем кадры Android вне процесса приложения и без тестовых часов Compose.
param([Parameter(Mandatory)][ValidatePattern('^emulator-\d+$')][string]$Serial)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing
$build = Join-Path $PSScriptRoot '../app/build'
$frames = Join-Path $build 'reports/cold-start'
New-Item -ItemType Directory -Force $frames | Out-Null
$port = $Serial.Split('-')[1]
$avd = @(adb -s $Serial emu avd name)[0]
if ($avd -ne 'PotrachenoTest27' -or
    (adb -s $Serial shell wm size) -ne 'Physical size: 320x720' -or
    (adb -s $Serial shell wm density) -ne 'Physical density: 160') {
    throw 'Нужен PotrachenoTest27 с экраном 320 × 720, 160 dpi.'
}

function Get-TestMemory {
    $qemu = @(Get-CimInstance Win32_Process -Filter "Name like 'qemu%'" |
        Where-Object { $_.CommandLine -match '-avd PotrachenoTest27\b' -and $_.CommandLine -match "-port $port\b" })
    if ($qemu.Count -ne 1) { throw 'Не удалось определить процесс тестового AVD.' }
    $bytes = (Get-Process -Id $qemu[0].ProcessId).WorkingSet64
    Write-Host "QEMU WorkingSet64 = $bytes"
    return $bytes
}

function Assert-JournalFrame([string]$Name, [bool]$Expected) {
    $path = Join-Path $frames "$Name.png"
    adb -s $Serial exec-out screencap -p > $path
    if ($LASTEXITCODE) { throw "Не удалось получить кадр $Name" }
    $image = [Drawing.Bitmap]::new($path)
    try {
        # В обеих темах зелёный фон кнопки и карточка итога отличаются от серой сцены.
        $green = 0
        foreach ($y in 580..620) {
            foreach ($x in 140..180) {
                $pixel = $image.GetPixel($x, $y)
                if ($pixel.G - $pixel.R -gt 50) { $green++ }
            }
        }
        $card = $image.GetPixel(220, 130)
        $visible = $green -gt 1300 -and $card.G - $card.R -gt 20
        if ($visible -ne $Expected) {
            throw "$Name. Ожидалась видимость журнала $Expected. Получено $visible. Кадр $path"
        }
    } finally { $image.Dispose() }
}

function Assert-SceneDuration {
    # У нового процесса собственная поверхность. Второй столбец --latency
    # содержит время предъявления кадра в наносекундах.
    $surface = 'ru.potracheno/ru.potracheno.app.MainActivity#0'
    $latency = @(adb -s $Serial shell dumpsys SurfaceFlinger --latency $surface)
    $latency | Set-Content (Join-Path $frames 'surface.txt')
    $period = [long]$latency[0]
    $presented = @(
        foreach ($line in $latency) {
            if ($line -match '^\s*\d+\s+(\d+)\s+\d+\s*$') {
                $time = [long]$Matches[1]
                if ($time -gt 0 -and $time -lt [long]::MaxValue) { $time }
            }
        }
    )
    if ($period -le 0 -or $presented.Count -lt 2) {
        throw 'Нет временных меток SurfaceFlinger для проверки показа сцены.'
    }
    $duration = $presented[-1] - $presented[0]
    Write-Host "Сцена на экране $($duration / 1e6) мс. Период экрана $($period / 1e6) мс."
    # Погрешность интеграционного замера учитывает границы кадров,
    # планирование перерисовки Compose и предъявление буфера композитором.
    if ([Math]::Abs($duration - 1500000000L) -gt 3 * $period) {
        throw "Ожидалось 1500 мс с допуском в три кадра. Получено $($duration / 1e6) мс."
    }
}

function Start-ColdJournal {
    adb -s $Serial shell am force-stop ru.potracheno
    if ($LASTEXITCODE) { throw 'Не удалось остановить приложение.' }
    adb -s $Serial shell am start -W -n ru.potracheno/.app.MainActivity
    if ($LASTEXITCODE) { throw 'Не удалось запустить приложение.' }
}

if ((Get-TestMemory) -gt 4GB) { throw 'Перед прогоном перезапустите тестовый AVD.' }
try {
    adb -s $Serial install -r (Join-Path $build 'outputs/apk/debug/app-debug.apk')
    if ($LASTEXITCODE) { throw 'Не удалось установить APK.' }

    # Автоматическое открытие журнала. Между стартом и финальным кадром нет ввода.
    Start-ColdJournal
    Assert-JournalFrame 'scene' $false
    Start-Sleep -Seconds 3
    Assert-JournalFrame 'automatic' $true
    Assert-SceneDuration

    # Пропуск без сквозного нажатия. Касание в центре будущей кнопки «+».
    Start-ColdJournal
    Start-Sleep -Milliseconds 300
    adb -s $Serial shell input tap 160 600
    if ($LASTEXITCODE) { throw 'Не удалось отправить касание.' }
    Start-Sleep -Milliseconds 450
    Assert-JournalFrame 'skipped' $true
    Start-Sleep -Seconds 2
    Assert-JournalFrame 'after-timeout' $true
} finally { Get-TestMemory | Out-Null }
