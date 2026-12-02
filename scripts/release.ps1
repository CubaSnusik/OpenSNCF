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
# ВАЖНО: APK подписывается ключом %USERPROFILE%\.android\debug.keystore.
# Обновление встанет поверх только если ключ тот же. Сохраните копию этого файла:
# без него выпустить обновление для уже установленных приложений не получится.

param(
    [Parameter(Mandatory = $true)][string]$Notes,
    [string]$Gradle = "$env:USERPROFILE\.gradle\manual\gradle-8.10.2\bin\gradle.bat"
)
$ErrorActionPreference = "Stop"

if (-not (Get-Command gh -ErrorAction SilentlyContinue)) {
    throw "Нет GitHub CLI. Установите: winget install GitHub.cli, затем gh auth login"
}
if (git status --porcelain) { throw "Есть незакоммиченные изменения. Сначала закоммитьте и запушьте." }

$gradleFile = Get-Content "app\build.gradle.kts" -Raw
$version = [regex]::Match($gradleFile, 'versionName\s*=\s*"([^"]+)"').Groups[1].Value
if (-not $version) { throw "Не нашёл versionName в app/build.gradle.kts" }
$tag = "v$version"

if (gh release view $tag 2>$null) { throw "Релиз $tag уже есть. Поднимите versionName." }

Write-Host "Собираю версию $version..."
if (-not $env:JAVA_HOME) { $env:JAVA_HOME = Split-Path (Split-Path (Get-Command java).Source) }
& $Gradle assembleRelease --console=plain -q
if ($LASTEXITCODE -ne 0) { throw "Сборка не удалась" }

$apk = "app\build\outputs\apk\release\OpenSNCF-$version.apk"
Copy-Item "app\build\outputs\apk\release\app-release.apk" $apk -Force

git push
Write-Host "Создаю релиз $tag..."
gh release create $tag $apk --title "OpenSNCF $version" --notes $Notes --target main
Write-Host "Готово: приложения с более старой версией увидят плашку обновления (проверка раз в 6 часов или вручную в «Ещё»)."
