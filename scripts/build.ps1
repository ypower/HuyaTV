param([string]$JavaHome=$env:JAVA_HOME,[string]$SdkPath=$env:ANDROID_HOME,[switch]$UseSystemProxy)
$ErrorActionPreference='Stop'
$taskProject=Split-Path -Parent $PSScriptRoot
if(-not $JavaHome) { throw 'Set JAVA_HOME to JDK 17 or pass -JavaHome.' }
if(-not $SdkPath) { $SdkPath=Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
if(-not (Test-Path -LiteralPath (Join-Path $SdkPath 'platforms\android-36\android.jar'))) { throw 'Android SDK platform 36 and build-tools 36.0.0 are required.' }
$env:JAVA_HOME=$JavaHome
$env:ANDROID_HOME=$SdkPath
$env:ANDROID_SDK_ROOT=$SdkPath
$env:GRADLE_USER_HOME=Join-Path $taskProject '.gradle-home'
$env:ANDROID_USER_HOME=Join-Path $taskProject '.android-home'
Remove-Item Env:ANDROID_SDK_HOME -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Path $env:ANDROID_USER_HOME -Force | Out-Null
$taskArgs=@(':app:testDebugUnitTest',':app:lintDebug',':app:assembleDebug','--console=plain')
if($UseSystemProxy) {
    $taskProxy=Get-ItemProperty -LiteralPath 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Internet Settings' -Name ProxyEnable,ProxyServer
    if($taskProxy.ProxyEnable -eq 1 -and $taskProxy.ProxyServer -match '^([A-Za-z0-9.-]+):(\d+)$') { $taskArgs+=@("-Dhttps.proxyHost=$($Matches[1])","-Dhttps.proxyPort=$($Matches[2])","-Dhttp.proxyHost=$($Matches[1])","-Dhttp.proxyPort=$($Matches[2])") }
}
Push-Location -LiteralPath $taskProject
try { & '.\gradlew.bat' @taskArgs; if($LASTEXITCODE -ne 0) { throw "Build failed ($LASTEXITCODE)." } } finally { Pop-Location }
