param(
    [string]$AndroidSdk = 'D:\Android',
    [string]$JavaHome = 'D:\Program Files\Microsoft\jdk-17.0.19.10-hotspot'
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem
Add-Type -AssemblyName System.IO.Compression
$projectRoot = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '..')).Path
$buildTools = Join-Path $AndroidSdk 'build-tools\35.0.0'
$androidJar = Join-Path $AndroidSdk 'platforms\android-35\android.jar'
$java = Join-Path $JavaHome 'bin\java.exe'
$scratchRoot = Join-Path $projectRoot 'scratch'
$work = Join-Path $scratchRoot ('build-' + (Get-Date -Format 'yyyyMMdd-HHmmss-fff'))
$cache = Join-Path $projectRoot 'tools\cache'
$out = Join-Path $projectRoot 'out'
$signing = Join-Path $projectRoot 'tools\signing'
Write-Output ('PROJECT=' + $projectRoot)
Write-Output ('BUILD=' + $work)
New-Item -ItemType Directory -Path $work,$cache,$out,$signing -Force | Out-Null
$env:TEMP = Join-Path $work 'temp'
$env:TMP = $env:TEMP
New-Item -ItemType Directory -Path $env:TEMP -Force | Out-Null

function Invoke-Checked([string]$Executable, [string[]]$ToolArguments) {
    $previousPreference = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    & $Executable @ToolArguments
    $commandExit = $LASTEXITCODE
    $ErrorActionPreference = $previousPreference
    if ($commandExit -ne 0) { throw ('Command failed, exit=' + $commandExit + ': ' + $Executable) }
}

foreach ($required in @($java,$androidJar,(Join-Path $buildTools 'aapt2.exe'),
        (Join-Path $buildTools 'lib\d8.jar'),(Join-Path $buildTools 'lib\apksigner.jar'))) {
    if (!(Test-Path -LiteralPath $required)) { throw ('Missing build tool: ' + $required) }
}

$aar = Join-Path $cache 'wechat-sdk-android-6.8.34.aar'
if (!(Test-Path -LiteralPath $aar)) {
    Invoke-WebRequest -UseBasicParsing -TimeoutSec 60 -OutFile $aar -Uri (
        'https://repo.maven.apache.org/maven2/com/tencent/mm/opensdk/wechat-sdk-android/6.8.34/wechat-sdk-android-6.8.34.aar')
}
$sdk = Join-Path $work 'sdk'
[System.IO.Compression.ZipFile]::ExtractToDirectory($aar,$sdk)
$sdkJar = Join-Path $sdk 'classes.jar'
if (!(Test-Path -LiteralPath $sdkJar)) { throw 'The SDK archive has no classes.jar' }
$sdkJars = @($sdkJar)
$resourceDirs = @()
$nativeDirs = @()
$mobVersion = '2026.1126.1658'
$dependencies = @(
    @{ Group='cn/sharesdk'; Name='ShareSDK'; Version='3.10.37'; Type='aar' },
    @{ Group='cn/sharesdk'; Name='ShareSDK-Wechat'; Version='3.10.37'; Type='jar' },
    @{ Group='cn/sharesdk'; Name='ShareSDK-Wechat-Core'; Version='3.10.37'; Type='jar' },
    @{ Group='com/mob'; Name='MobCore'; Version=$mobVersion; Type='aar' },
    @{ Group='com/mob'; Name='MobGUI'; Version=$mobVersion; Type='jar' },
    @{ Group='com/mob'; Name='MobSupport'; Version=$mobVersion; Type='jar' },
    @{ Group='cn/fly'; Name='FlyCore'; Version=$mobVersion; Type='aar' },
    @{ Group='cn/fly'; Name='FlyIDS'; Version=$mobVersion; Type='aar' }
)
$shareCache = Join-Path $cache 'sharesdk'
New-Item -ItemType Directory -Path $shareCache -Force | Out-Null
foreach ($dependency in $dependencies) {
    $filename = $dependency.Name + '-' + $dependency.Version + '.' + $dependency.Type
    $artifact = Join-Path $shareCache $filename
    if (!(Test-Path -LiteralPath $artifact)) {
        $url = 'https://mvn.mob.com/android/' + $dependency.Group + '/' + $dependency.Name + '/' + $dependency.Version + '/' + $filename
        Invoke-WebRequest -UseBasicParsing -Uri $url -OutFile $artifact -TimeoutSec 60
    }
    if ($dependency.Type -eq 'jar') { $sdkJars += $artifact; continue }
    $expanded = Join-Path $work $dependency.Name
    [System.IO.Compression.ZipFile]::ExtractToDirectory($artifact,$expanded)
    $sdkJars += @(Get-ChildItem -LiteralPath $expanded -Filter '*.jar' -File -Recurse | ForEach-Object { $_.FullName })
    $resDir = Join-Path $expanded 'res'
    if (Test-Path -LiteralPath $resDir) { $resourceDirs += $resDir }
    $jniDir = Join-Path $expanded 'jni'
    if (Test-Path -LiteralPath $jniDir) { $nativeDirs += $jniDir }
}

$manifestSource = Join-Path $projectRoot 'app\src\main\AndroidManifest.xml'
[xml]$manifest = [System.IO.File]::ReadAllText($manifestSource)
$manifest.DocumentElement.SetAttribute('package','com.example.wechatloginprobe')
$manifestTarget = Join-Path $work 'AndroidManifest.xml'
$manifest.Save($manifestTarget)
$generated = Join-Path $work 'generated'
$classes = Join-Path $work 'classes'
$dex = Join-Path $work 'dex'
New-Item -ItemType Directory -Path $generated,$classes,$dex -Force | Out-Null
$unsigned = Join-Path $work 'unsigned.apk'
$resourceDirs += (Join-Path $projectRoot 'app\src\main\res')
$linkArguments = @('link','-o',$unsigned,'-I',$androidJar,
    '--manifest',$manifestTarget,'--java',$generated,'--min-sdk-version','24',
    '--target-sdk-version','35','--version-code','6','--version-name','1.2.3',
    '--auto-add-overlay','--extra-packages','cn.sharesdk:com.mob.commons:cn.fly.verify:cn.fly.coremcl',
    '-A',(Join-Path $projectRoot 'app\src\main\assets'))
for ($index = 0; $index -lt $resourceDirs.Count; $index++) {
    $compiled = Join-Path $work ('resources-' + $index + '.zip')
    Invoke-Checked (Join-Path $buildTools 'aapt2.exe') @('compile','--dir',$resourceDirs[$index],'-o',$compiled)
    $linkArguments += @('-R',$compiled)
}
Invoke-Checked (Join-Path $buildTools 'aapt2.exe') $linkArguments

$utf8 = New-Object System.Text.UTF8Encoding($false)
$buildConfig = Join-Path $generated 'BuildConfig.java'
$configSource = @'
package com.example.wechatloginprobe;
public final class BuildConfig {
    public static final boolean DEBUG = true;
    public static final String APPLICATION_ID = "com.example.wechatloginprobe";
    public static final String WECHAT_APP_ID = "";
}
'@
[System.IO.File]::WriteAllText($buildConfig,$configSource,$utf8)
$sources = @(
    Get-ChildItem -LiteralPath (Join-Path $projectRoot 'app\src\main\java') -Filter '*.java' -File -Recurse
    Get-ChildItem -LiteralPath $generated -Filter '*.java' -File -Recurse
)
$argsFile = Join-Path $work 'javac.args'
[System.IO.File]::WriteAllLines($argsFile,[string[]]($sources | ForEach-Object {
    '"' + $_.FullName.Replace('\','/') + '"'
}),$utf8)
Invoke-Checked (Join-Path $JavaHome 'bin\javac.exe') @(('-J-Djava.io.tmpdir=' + $env:TEMP),
    '-encoding','UTF-8','-source','17','-target','17','-classpath',(@($androidJar) + $sdkJars -join ';'),
    '-d',$classes,('@' + $argsFile))
$appJar = Join-Path $work 'app.jar'
Invoke-Checked (Join-Path $JavaHome 'bin\jar.exe') @('cf',$appJar,'-C',$classes,'.')
$d8Arguments = @(('-Djava.io.tmpdir=' + $env:TEMP),'-cp',(Join-Path $buildTools 'lib\d8.jar'),
    'com.android.tools.r8.D8','--min-api','24','--lib',$androidJar,'--output',$dex,$appJar)
$d8Arguments += $sdkJars
Invoke-Checked $java $d8Arguments
$archive = [System.IO.Compression.ZipFile]::Open($unsigned,[System.IO.Compression.ZipArchiveMode]::Update)
try {
    Get-ChildItem -LiteralPath $dex -Filter '*.dex' -File | ForEach-Object {
        [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($archive,$_.FullName,$_.Name,
            [System.IO.Compression.CompressionLevel]::Optimal) | Out-Null
    }
    foreach ($nativeDir in $nativeDirs) {
        Get-ChildItem -LiteralPath $nativeDir -Filter '*.so' -File -Recurse | ForEach-Object {
            $entryName = 'lib/' + $_.FullName.Substring($nativeDir.Length + 1).Replace('\','/')
            [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($archive,$_.FullName,$entryName,
                [System.IO.Compression.CompressionLevel]::Optimal) | Out-Null
        }
    }
} finally { $archive.Dispose() }

$aligned = Join-Path $work 'aligned.apk'
Invoke-Checked (Join-Path $buildTools 'zipalign.exe') @('-f','4',$unsigned,$aligned)
$keystore = Join-Path $signing 'debug.keystore'
$env:WECHAT_PROBE_DEBUG_PASSWORD = 'android'
if (!(Test-Path -LiteralPath $keystore)) {
    Write-Output ('NEW_DEBUG_KEY=' + $keystore)
    Invoke-Checked (Join-Path $JavaHome 'bin\keytool.exe') @('-genkeypair','-noprompt',
        '-keystore',$keystore,'-alias','androiddebugkey','-storetype','PKCS12',
        '-storepass:env','WECHAT_PROBE_DEBUG_PASSWORD','-keypass:env','WECHAT_PROBE_DEBUG_PASSWORD',
        '-keyalg','RSA','-keysize','2048','-validity','10000','-dname','CN=Android Debug,O=Android,C=US')
}
$apk = Join-Path $out 'WechatLoginProbe-debug.apk'
Write-Output ('OUTPUT=' + $apk)
if (Test-Path -LiteralPath $apk) {
    $archiveDir = Join-Path $out 'previous'
    New-Item -ItemType Directory -Path $archiveDir -Force | Out-Null
    Copy-Item -LiteralPath $apk -Destination (Join-Path $archiveDir ((Get-Date -Format 'yyyyMMdd-HHmmss') + '.apk'))
}
Invoke-Checked $java @(('-Djava.io.tmpdir=' + $env:TEMP),'-jar',(Join-Path $buildTools 'lib\apksigner.jar'),
    'sign','--ks',$keystore,'--ks-key-alias','androiddebugkey','--ks-pass','env:WECHAT_PROBE_DEBUG_PASSWORD',
    '--key-pass','env:WECHAT_PROBE_DEBUG_PASSWORD','--out',$apk,$aligned)
Invoke-Checked $java @('-jar',(Join-Path $buildTools 'lib\apksigner.jar'),'verify','--verbose',$apk)
Invoke-Checked (Join-Path $buildTools 'aapt2.exe') @('dump','badging',$apk)
Write-Output ('SHA256=' + (Get-FileHash -LiteralPath $apk -Algorithm SHA256).Hash)
Write-Output ('APK_BYTES=' + (Get-Item -LiteralPath $apk).Length)
Remove-Item Env:WECHAT_PROBE_DEBUG_PASSWORD
