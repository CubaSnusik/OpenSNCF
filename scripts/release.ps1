# Выпуск обновления OpenSNCF на GitHub (приложение само предложит его установить).
#
# Перед запуском:
#   1. Поднять versionCode и versionName в app/build.gradle.kts.
#   2. Закоммитить и запушить изменения.
#   3. Один раз установить GitHub CLI и войти:  winget install GitHub.cli ; gh auth login
#
# Запуск из корня проекта:
#   .\scripts\release.ps1 -Notes "Что нового в этой версии"
#
# ВАЖНО: APK подписывается ключом из keystore.properties
# (%USERPROFILE%\.android\opensncf-release.jks). Обновление встанет поверх, только если
# ключ тот же. Сохраните копию .jks и keystore.properties: без них выпустить обновление
# для уже установленных приложений не получится.
#
# Файл сохранён в UTF-8 с BOM: иначе Windows PowerShell 5.1 ломает русский текст.

param(
    [Parameter(Mandatory = $true)][string]$Notes,
    [string]$Gradle = "$env:USERPROFILE\.gradle\manual\gradle-8.10.2\bin\gradle.bat"
)
# Ошибки внешних программ проверяем по $LASTEXITCODE: в PowerShell 5.1 режим Stop
# превращает любой вывод в stderr (например «release not found») в аварийную остановку.
$ErrorActionPreference = "Continue"

function Stop-Release([string]$message) {
    Write-Host "ОШИБКА: $message" -ForegroundColor Red
    exit 1
}

if (-not (Get-Command gh -ErrorAction SilentlyContinue)) {
    $ghDefault = "C:\Program Files\GitHub CLI"
    if (Test-Path "$ghDefault\gh.exe") { $env:Path += ";$ghDefault" }
    else { Stop-Release "Нет GitHub CLI. Установите: winget install GitHub.cli, затем gh auth login" }
}
if (-not (Test-Path "keystore.properties")) { Stop-Release "Нет keystore.properties с ключом подписи" }
if (git status --porcelain) { Stop-Release "Есть незакоммиченные изменения. Сначала закоммитьте и запушьте." }

$gradleFile = Get-Content "app\build.gradle.kts" -Raw -Encoding UTF8
$version = [regex]::Match($gradleFile, 'versionName\s*=\s*"([^"]+)"').Groups[1].Value
if (-not $version) { Stop-Release "Не нашёл versionName в app/build.gradle.kts" }
$tag = "v$version"

gh release view $tag *> $null
if ($LASTEXITCODE -eq 0) { Stop-Release "Релиз $tag уже есть. Поднимите versionName." }

Write-Host "Собираю версию $version..."
if (-not $env:JAVA_HOME) { $env:JAVA_HOME = Split-Path (Split-Path (Get-Command java).Source) }
& $Gradle assembleRelease --console=plain -q
if ($LASTEXITCODE -ne 0) { Stop-Release "Сборка не удалась" }

$apk = "app\build\outputs\apk\release\OpenSNCF-$version.apk"
Copy-Item "app\build\outputs\apk\release\app-release.apk" $apk -Force

git push -q
if ($LASTEXITCODE -ne 0) { Stop-Release "git push не удался" }

Write-Host "Создаю релиз $tag..."
gh release create $tag $apk --title "OpenSNCF $version" --notes $Notes --target main
if ($LASTEXITCODE -ne 0) { Stop-Release "Не удалось создать релиз" }

Write-Host "Готово. Приложения со старой версией увидят плашку обновления (проверка раз в 6 часов или вручную в «Ещё»)."
