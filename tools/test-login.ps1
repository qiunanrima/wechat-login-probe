param([string]$Device = 'emulator-5584')

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem
Add-Type -AssemblyName System.IO.Compression
$root = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '..')).Path
$work = Join-Path $root ('scratch\test-' + (Get-Date -Format 'yyyyMMdd-HHmmss-fff'))
New-Item -ItemType Directory -Path $work -Force | Out-Null
$env:TEMP = Join-Path $work 'temp'
$env:TMP = $env:TEMP
New-Item -ItemType Directory -Path $env:TEMP -Force | Out-Null
$javaHome = 'D:\Program Files\Microsoft\jdk-17.0.19.10-hotspot'
$java = Join-Path $javaHome 'bin\java.exe'
$tools = 'D:\Android\build-tools\35.0.0'
$androidJar = 'D:\Android\platforms\android-35\android.jar'
$adb = 'D:\Android\platform-tools\adb.exe'
$apk = Join-Path $root 'out\WechatLoginProbe-debug.apk'
$build = Get-ChildItem -LiteralPath (Join-Path $root 'scratch') -Directory -Filter 'build-*' |
    Sort-Object Name -Descending | Select-Object -First 1
if (!$build) { throw 'Run tools/build-apk.ps1 first.' }

function Invoke-Checked([string]$Executable, [string[]]$ToolArguments) {
    $previousPreference = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    & $Executable @ToolArguments
    $commandExit = $LASTEXITCODE
    $ErrorActionPreference = $previousPreference
    if ($commandExit -ne 0) { throw ('Command failed: ' + $Executable) }
}

$manifest = @'
<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.example.wechatloginprobe.tests">
    <application android:label="ShareSDK login offline tests" />
    <instrumentation android:name="com.example.wechatloginprobe.LoginSmoke" android:targetPackage="com.example.wechatloginprobe" />
</manifest>
'@
$utf8 = New-Object System.Text.UTF8Encoding($false)
$manifestPath = Join-Path $work 'AndroidManifest.xml'
[System.IO.File]::WriteAllText($manifestPath,$manifest,$utf8)
$classes = Join-Path $work 'classes'
$dex = Join-Path $work 'dex'
New-Item -ItemType Directory -Path $classes,$dex -Force | Out-Null
$testSource = Join-Path $PSScriptRoot 'tests\LoginSmoke.java'
$appJar = Join-Path $build.FullName 'app.jar'
$wechatJar = Join-Path $build.FullName 'sdk\classes.jar'
$classpath = $androidJar + ';' + $appJar + ';' + $wechatJar
Invoke-Checked (Join-Path $javaHome 'bin\javac.exe') @('-encoding','UTF-8','-source','17','-target','17',
    '-classpath',$classpath,'-d',$classes,$testSource)
$jar = Join-Path $work 'test.jar'
Invoke-Checked (Join-Path $javaHome 'bin\jar.exe') @('cf',$jar,'-C',$classes,'.')
Invoke-Checked $java @('-cp',(Join-Path $tools 'lib\d8.jar'),'com.android.tools.r8.D8',
    '--min-api','24','--lib',$androidJar,'--classpath',$appJar,'--classpath',$wechatJar,'--output',$dex,$jar)
$unsigned = Join-Path $work 'unsigned.apk'
Invoke-Checked (Join-Path $tools 'aapt2.exe') @('link','-o',$unsigned,'-I',$androidJar,
    '--manifest',$manifestPath,'--min-sdk-version','24','--target-sdk-version','35')
$archive = [System.IO.Compression.ZipFile]::Open($unsigned,[System.IO.Compression.ZipArchiveMode]::Update)
try {
    [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($archive,(Join-Path $dex 'classes.dex'),'classes.dex') | Out-Null
} finally { $archive.Dispose() }
$aligned = Join-Path $work 'aligned.apk'
Invoke-Checked (Join-Path $tools 'zipalign.exe') @('-f','4',$unsigned,$aligned)
$testApk = Join-Path $work 'test.apk'
$env:WECHAT_PROBE_DEBUG_PASSWORD = 'android'
Invoke-Checked $java @('-jar',(Join-Path $tools 'lib\apksigner.jar'),'sign',
    '--ks',(Join-Path $root 'tools\signing\debug.keystore'),'--ks-key-alias','androiddebugkey',
    '--ks-pass','env:WECHAT_PROBE_DEBUG_PASSWORD','--out',$testApk,$aligned)
Remove-Item Env:WECHAT_PROBE_DEBUG_PASSWORD
Write-Output ('INSTALL_APK=' + (Resolve-Path -LiteralPath $apk).Path)
Write-Output ('INSTALL_TEST_APK=' + $testApk)
Write-Output ('DEVICE=' + $Device)
Invoke-Checked $adb @('-s',$Device,'install','-r',$apk)
Invoke-Checked $adb @('-s',$Device,'install','-r',$testApk)
$result = & $adb -s $Device shell am instrument -w com.example.wechatloginprobe.tests/com.example.wechatloginprobe.LoginSmoke
$exitCode = $LASTEXITCODE
$result | ForEach-Object { Write-Output $_ }
if ($exitCode -ne 0 -or !($result -match 'status=PASS')) { throw 'Login instrumentation failed.' }
