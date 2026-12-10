param(
    [string]$Jdk = (Join-Path $PSScriptRoot '..\..\tools\temurin17\jdk-17.0.21.1+2'),
    [string]$Gradle = (Join-Path $PSScriptRoot '..\..\tools\gradle\gradle-8.13\bin\gradle.bat'),
    [string]$Vlc = (Join-Path $PSScriptRoot '..\..\huya-desktop-deps\vlc-3.0.23'),
    [string]$OutputZip = '',
    [string]$ImageRoot = ''
)
$ErrorActionPreference='Stop'
$release=Get-Content -Raw -LiteralPath (Join-Path $PSScriptRoot '../version.properties')|ConvertFrom-StringData
$env:JAVA_HOME=(Resolve-Path -LiteralPath $Jdk).Path
$env:GRADLE_USER_HOME=Join-Path $PSScriptRoot '..\..\gradle-home'
$networkArgs=@()
$proxy=Get-ItemProperty -LiteralPath 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Internet Settings' -Name ProxyEnable,ProxyServer -ErrorAction SilentlyContinue
if($proxy.ProxyEnable -eq 1 -and $proxy.ProxyServer -match '^([A-Za-z0-9.-]+):(\d+)$') { $networkArgs=@("-Dhttps.proxyHost=$($Matches[1])","-Dhttps.proxyPort=$($Matches[2])","-Dhttp.proxyHost=$($Matches[1])","-Dhttp.proxyPort=$($Matches[2])") }
& $Gradle -p $PSScriptRoot test installDist @networkArgs --console=plain
if($LASTEXITCODE -ne 0) { throw 'Desktop build or tests failed' }
$build=Join-Path $PSScriptRoot 'build'
$runtime=Join-Path $build 'runtime-x64'
if(!(Test-Path -LiteralPath $runtime)) {
    & (Join-Path $env:JAVA_HOME 'bin\jlink.exe') --add-modules java.base,java.desktop,java.logging,java.naming,java.management,jdk.unsupported,jdk.crypto.ec,java.net.http,java.security.jgss --strip-debug --no-header-files --no-man-pages --compress=2 --output $runtime
    if($LASTEXITCODE -ne 0) { throw 'jlink failed' }
}
$portable=if($ImageRoot){[IO.Path]::GetFullPath($ImageRoot)}else{Join-Path $build ('portable/'+$release.versionName)}
if(Test-Path -LiteralPath (Join-Path $portable 'HuyaTV')) { throw 'build/portable/HuyaTV already exists; choose a clean build directory before packaging' }
New-Item -ItemType Directory -Force -Path $portable | Out-Null
& (Join-Path $env:JAVA_HOME 'bin\jpackage.exe') --type app-image --name HuyaTV --app-version $release.windowsAppVersion --vendor 'HuyaTV Preview' --description ('Huya TV Windows x64 '+$release.versionName) --icon (Join-Path $PSScriptRoot 'huya.ico') --dest $portable --input (Join-Path $build 'install\HuyaTV\lib') --main-jar HuyaTV.jar --main-class io.github.huyatv.desktop.MainKt --runtime-image $runtime --java-options '-Dfile.encoding=UTF-8' --java-options '-Djava.net.useSystemProxies=true'
$image=Join-Path $portable 'HuyaTV'
if($LASTEXITCODE -ne 0) {
    Write-Output 'jpackage validation failed; using official JDK image builder with an actual workspace write probe.'
    & (Join-Path $env:JAVA_HOME 'bin\java.exe') --add-modules jdk.jpackage --add-opens jdk.jpackage/jdk.jpackage.internal=ALL-UNNAMED (Join-Path $PSScriptRoot 'PackageImage.java') (Join-Path $build 'install\HuyaTV\lib') $image (Join-Path $build 'jpackage-tmp') (Join-Path $PSScriptRoot 'huya.ico') $release.windowsAppVersion
    if($LASTEXITCODE -ne 0) { throw 'JDK image builder fallback failed' }
    Copy-Item -LiteralPath $runtime -Destination (Join-Path $image 'runtime') -Recurse
}
Copy-Item -LiteralPath (Resolve-Path -LiteralPath $Vlc).Path -Destination (Join-Path $image 'vlc') -Recurse
Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'README.md') -Destination (Join-Path $image 'README.md')
Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'THIRD-PARTY-NOTICES.md') -Destination (Join-Path $image 'THIRD-PARTY-NOTICES.md')
Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'licenses') -Destination (Join-Path $image 'licenses') -Recurse
if($OutputZip) { Compress-Archive -LiteralPath $image -DestinationPath $OutputZip -CompressionLevel Optimal -Force; Get-Item -LiteralPath $OutputZip | Select-Object FullName,Length }
Write-Output "Portable launcher: $image\HuyaTV.exe"
