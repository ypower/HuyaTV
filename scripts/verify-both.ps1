param(
    [string]$JavaHome=$env:JAVA_HOME,
    [string]$SdkPath=$env:ANDROID_HOME,
    [string]$Gradle='',
    [string]$GradleUserHome='',
    [string]$AndroidUserHome='',
    [switch]$UseSystemProxy
)
$ErrorActionPreference='Stop'
$taskProject=Split-Path -Parent $PSScriptRoot
if(-not $JavaHome){throw 'Pass JDK17 with -JavaHome.'}
if(-not $SdkPath){$SdkPath=Join-Path $env:LOCALAPPDATA 'Android/Sdk'}
if(-not $Gradle){$Gradle=Join-Path $taskProject 'gradlew.bat'}
if(-not $GradleUserHome){$GradleUserHome=Join-Path $taskProject '.gradle-home'}
if(-not $AndroidUserHome){$AndroidUserHome=Join-Path $taskProject '.android-home'}
$env:JAVA_HOME=(Resolve-Path -LiteralPath $JavaHome).Path
$env:ANDROID_HOME=$SdkPath;$env:ANDROID_SDK_ROOT=$SdkPath
$env:GRADLE_USER_HOME=$GradleUserHome;$env:ANDROID_USER_HOME=$AndroidUserHome
Remove-Item Env:ANDROID_SDK_HOME -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force -Path $AndroidUserHome | Out-Null
$taskNetwork=@()
if($UseSystemProxy){
    $taskProxy=Get-ItemProperty -LiteralPath 'HKCU:/Software/Microsoft/Windows/CurrentVersion/Internet Settings' -Name ProxyEnable,ProxyServer
    if($taskProxy.ProxyEnable -eq 1 -and $taskProxy.ProxyServer -match '^([A-Za-z0-9.-]+):(\d+)$'){$taskNetwork=@("-Dhttps.proxyHost=$($Matches[1])","-Dhttps.proxyPort=$($Matches[2])","-Dhttp.proxyHost=$($Matches[1])","-Dhttp.proxyPort=$($Matches[2])")}
}
& $Gradle -p $taskProject :app:testDebugUnitTest :app:lintDebug :app:assembleDebug @taskNetwork --console=plain
if($LASTEXITCODE -ne 0){throw 'Android verification failed; do not release either target.'}
& $Gradle -p (Join-Path $taskProject 'desktop') test installDist @taskNetwork --console=plain
if($LASTEXITCODE -ne 0){throw 'Windows verification failed; do not release either target.'}
function Read-TestEvidence([string]$Directory){
    $taskSuites=@(Get-ChildItem -LiteralPath $Directory -Filter 'TEST-*.xml' | ForEach-Object {
        [xml]$taskXml=Get-Content -Raw -LiteralPath $_.FullName
        [pscustomobject]@{suite=$taskXml.testsuite.name;tests=[int]$taskXml.testsuite.tests;failures=[int]$taskXml.testsuite.failures;errors=[int]$taskXml.testsuite.errors}
    })
    if($taskSuites.Count -eq 0 -or ($taskSuites|Measure-Object failures -Sum).Sum -ne 0 -or ($taskSuites|Measure-Object errors -Sum).Sum -ne 0){throw 'Missing or failed test reports.'}
    [pscustomobject]@{tests=($taskSuites|Measure-Object tests -Sum).Sum;suites=$taskSuites}
}
$taskAndroid=Read-TestEvidence (Join-Path $taskProject 'app/build/test-results/testDebugUnitTest')
$taskWindows=Read-TestEvidence (Join-Path $taskProject 'desktop/build/test-results/test')
[xml]$taskLint=Get-Content -Raw -LiteralPath (Join-Path $taskProject 'app/build/reports/lint-results-debug.xml')
if(@($taskLint.issues.issue|Where-Object severity -in @('Error','Fatal')).Count -ne 0){throw 'Android lint errors.'}
$taskVersion=Get-Content -Raw -LiteralPath (Join-Path $taskProject 'version.properties')|ConvertFrom-StringData
$taskReport=[ordered]@{version=$taskVersion.versionName;version_code=[int]$taskVersion.versionCode;windows_app_version=$taskVersion.windowsAppVersion;android=$taskAndroid;windows=$taskWindows;lint_errors=0;native_and_real_account_acceptance_separate=$true}
$taskReportPath=Join-Path $taskProject 'build/parity-verification.json'
New-Item -ItemType Directory -Force -Path (Split-Path -Parent $taskReportPath)|Out-Null
$taskReport|ConvertTo-Json -Depth 8|Set-Content -LiteralPath $taskReportPath -Encoding utf8
Write-Output "Both targets verified: $taskReportPath"
