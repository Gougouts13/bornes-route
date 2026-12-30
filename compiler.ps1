# Recompile Bornes Route sur ce PC et copie l'APK à côté du dossier source.
$r = "$env:USERPROFILE\Android-Dev"
$env:JAVA_HOME = "$r\jdk17"
$env:ANDROID_HOME = "$r\sdk"
$env:GRADLE_USER_HOME = "$r\gradle-home"
Set-Location $PSScriptRoot
& .\gradlew.bat assembleRelease --console=plain
if ($LASTEXITCODE -eq 0) {
    Copy-Item "app\build\outputs\apk\release\app-release.apk" "..\BornesRoute.apk" -Force
    Write-Host "APK prêt : $((Resolve-Path ..\BornesRoute.apk).Path)"
}
