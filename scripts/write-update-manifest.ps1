param([Parameter(Mandatory=$true)][string]$Apk,[Parameter(Mandatory=$true)][string]$Output)
$ErrorActionPreference='Stop'
$release=Get-Content -Raw -LiteralPath (Join-Path $PSScriptRoot '../version.properties')|ConvertFrom-StringData
$version=$release.versionName
if($version -notmatch '^\d+\.\d+\.\d+$'){throw 'Only stable versions are supported.'}
$file=Get-Item -LiteralPath $Apk
if($file.Name -ne "HuyaTV-$version.apk" -or $file.Length -le 0 -or $file.Length -gt 100000000){throw 'Unexpected release APK.'}
$manifest=[ordered]@{tag_name="v$version";draft=$false;prerelease=$false;assets=@([ordered]@{name=$file.Name;browser_download_url="https://github.com/ypower/HuyaTV/releases/download/v$version/$($file.Name)";size=$file.Length;digest='sha256:'+(Get-FileHash -LiteralPath $file.FullName -Algorithm SHA256).Hash.ToLowerInvariant()})}
[IO.File]::WriteAllText([IO.Path]::GetFullPath($Output),($manifest|ConvertTo-Json -Depth 5),[Text.UTF8Encoding]::new($false))
