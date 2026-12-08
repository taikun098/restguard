# 休息提醒 APK 构建脚本（不依赖 Gradle，直接 aapt2 + javac + d8 + apksigner）
$ErrorActionPreference = 'Stop'

$root   = 'D:\android-dev'
$proj   = Join-Path $root 'projects\restguard'
$sdk    = Join-Path $root 'sdk'
$bt     = Join-Path $sdk 'build-tools\30.0.3'
$androidJar = Join-Path $sdk 'platforms\android-19\android.jar'
$javaHome = Join-Path $root 'jdk\jdk-17.0.2'

$env:JAVA_HOME = $javaHome
$env:PATH = "$javaHome\bin;$env:PATH"

$src  = Join-Path $proj 'src'
$build = Join-Path $proj 'build'
$outDir = Join-Path $proj 'out'
foreach ($d in @($build, $outDir)) { New-Item -ItemType Directory -Force -Path $d | Out-Null }
foreach ($d in @('classes', 'dex')) {
    $p = Join-Path $build $d
    if (Test-Path -LiteralPath $p) { Remove-Item -LiteralPath $p -Recurse -Force }
    New-Item -ItemType Directory -Force -Path $p | Out-Null
}

Write-Host '[1/6] aapt2 link'
$unsigned = Join-Path $build 'base.apk'
if (Test-Path -LiteralPath $unsigned) { Remove-Item -LiteralPath $unsigned -Force }
& "$bt\aapt2.exe" link -o $unsigned -I $androidJar --manifest (Join-Path $proj 'AndroidManifest.xml') --min-sdk-version 19 --target-sdk-version 19 --version-code 2 --version-name '1.5'
if ($LASTEXITCODE -ne 0) { throw "aapt2 link 失败" }

Write-Host '[2/6] javac'
$javaFiles = Get-ChildItem -LiteralPath $src -Recurse -Filter *.java | ForEach-Object { $_.FullName }
& "$javaHome\bin\javac.exe" -encoding UTF-8 -source 8 -target 8 -bootclasspath $androidJar -classpath $androidJar -d (Join-Path $build 'classes') $javaFiles
if ($LASTEXITCODE -ne 0) { throw "javac 失败" }
& "$javaHome\bin\jar.exe" cf (Join-Path $build 'classes.jar') -C (Join-Path $build 'classes') .

Write-Host '[3/6] d8'
& "$javaHome\bin\java.exe" -cp "$bt\lib\d8.jar" com.android.tools.r8.D8 --min-api 19 --lib $androidJar --output (Join-Path $build 'dex') (Join-Path $build 'classes.jar')
if ($LASTEXITCODE -ne 0) { throw "d8 失败" }
if (-not (Test-Path -LiteralPath (Join-Path $build 'dex\classes.dex'))) { throw "d8 没有产出 classes.dex" }

Write-Host '[4/6] 打包 dex'
$packDir = Join-Path $build 'pack'
if (Test-Path -LiteralPath $packDir) { Remove-Item -LiteralPath $packDir -Recurse -Force }
New-Item -ItemType Directory -Force -Path $packDir | Out-Null
Copy-Item -LiteralPath $unsigned -Destination (Join-Path $packDir 'app.apk')
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::Open((Join-Path $packDir 'app.apk'), [System.IO.Compression.ZipArchiveMode]::Update)
$dexBytes = [IO.File]::ReadAllBytes((Join-Path $build 'dex\classes.dex'))
$entry = $zip.CreateEntry('classes.dex', [System.IO.Compression.CompressionLevel]::Optimal)
$es = $entry.Open()
$es.Write($dexBytes, 0, $dexBytes.Length)
$es.Close()
$zip.Dispose()

Write-Host '[5/6] zipalign'
$aligned = Join-Path $build 'aligned.apk'
if (Test-Path -LiteralPath $aligned) { Remove-Item -LiteralPath $aligned -Force }
& "$bt\zipalign.exe" -f 4 (Join-Path $packDir 'app.apk') $aligned
if ($LASTEXITCODE -ne 0) { throw "zipalign 失败" }

Write-Host '[6/6] 签名'
$ks = Join-Path $proj 'restguard.jks'
if (-not (Test-Path -LiteralPath $ks)) {
    & "$javaHome\bin\keytool.exe" -genkeypair -keystore $ks -alias rg -keyalg RSA -keysize 2048 -validity 10000 -storepass 123456 -keypass 123456 -dname 'CN=RestGuard, O=Family, C=CN'
    if ($LASTEXITCODE -ne 0) { throw "生成签名失败" }
    Write-Host '   已生成新签名 restguard.jks（密码 123456）'
}
$final = Join-Path $outDir 'restguard.apk'
if (Test-Path -LiteralPath $final) { Remove-Item -LiteralPath $final -Force }
& "$javaHome\bin\java.exe" -jar "$bt\lib\apksigner.jar" sign --ks $ks --ks-pass 'pass:****** --key-pass 'pass:****** --out $final $aligned
if ($LASTEXITCODE -ne 0) { throw "签名失败" }

& "$javaHome\bin\java.exe" -jar "$bt\lib\apksigner.jar" verify --verbose $final | Select-Object -First 5
Write-Host ("完成：" + $final + "  " + [math]::Round((Get-Item $final).Length / 1KB, 1) + " KB")
