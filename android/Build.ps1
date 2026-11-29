param(
    [string]$Sdk = "$env:LOCALAPPDATA\Android\Sdk",
    [string]$Jdk = "$env:USERPROFILE\.jdks\jbr-21.0.11",
    [string]$BuildDirectory = "$env:TEMP\PowerWallet-build",
    [string]$ApkPath = "$PSScriptRoot\..\PowerWallet-1.1.0.apk",
    [string]$ManifestPath = "$PSScriptRoot\AndroidManifest.xml"
)
$ErrorActionPreference = 'Stop'
$env:JAVA_HOME = $Jdk
$bt = Join-Path $Sdk 'build-tools\36.0.0'
$androidJar = Join-Path $Sdk 'platforms\android-36\android.jar'
foreach ($p in @($Jdk,$bt,$androidJar)) { if (!(Test-Path -LiteralPath $p)) { throw "Missing build dependency: $p" } }
New-Item -ItemType Directory -Force -Path $BuildDirectory,"$BuildDirectory\classes","$BuildDirectory\dex","$BuildDirectory\tests" | Out-Null
function CheckExit { if($LASTEXITCODE -ne 0) { throw "Build tool failed with exit code $LASTEXITCODE" } }
Add-Type -AssemblyName System.IO.Compression.FileSystem
$vendor=(Resolve-Path (Join-Path $PSScriptRoot 'vendor')).Path
foreach($entry in Get-Content -LiteralPath "$vendor\SHA256SUMS.txt") {
    if(!$entry.Trim()){continue}
    if($entry -notmatch '^([a-f0-9]{64})  (.+)$'){throw 'Invalid vendor hash manifest'}
    $expectedHash=$Matches[1];$dependencyFile=Join-Path $vendor $Matches[2]
    if((Get-FileHash -LiteralPath $dependencyFile -Algorithm SHA256).Hash.ToLowerInvariant() -ne $expectedHash){throw "Vendor integrity check failed: $dependencyFile"}
}
$dependencyDirectory=Join-Path $BuildDirectory 'dependencies'
New-Item -ItemType Directory -Force -Path $dependencyDirectory | Out-Null
$dependencyJars=@("$vendor\bcprov-1.81.jar","$vendor\annotation-1.3.0.jar")
$nativeDirectory=Join-Path $BuildDirectory 'native-package'
New-Item -ItemType Directory -Force -Path "$nativeDirectory\lib" | Out-Null
foreach($name in @('spake2','conscrypt')) {
    $archive=Join-Path $vendor "$name.aar"
    $digest=(Get-FileHash -LiteralPath $archive -Algorithm SHA256).Hash.Substring(0,12)
    $expanded=Join-Path $dependencyDirectory "$name-$digest"
    if(!(Test-Path -LiteralPath $expanded)){[IO.Compression.ZipFile]::ExtractToDirectory($archive,$expanded)}
    $dependencyJars+=Join-Path $expanded 'classes.jar'
    Copy-Item -Path "$expanded\jni\*" -Destination "$nativeDirectory\lib" -Recurse -Force
}
$compilePath=(@($androidJar)+$dependencyJars) -join ';'
[xml]$zhStrings=Get-Content -LiteralPath "$PSScriptRoot\res\values\strings.xml" -Raw -Encoding UTF8
[xml]$enStrings=Get-Content -LiteralPath "$PSScriptRoot\res\values-en\strings.xml" -Raw -Encoding UTF8
$zhKeys=@($zhStrings.resources.string | ForEach-Object {$_.name})
$enKeys=@($enStrings.resources.string | ForEach-Object {$_.name})
if(@(Compare-Object $zhKeys $enKeys).Count -or @($zhKeys | Select-Object -Unique).Count -ne $zhKeys.Count){throw 'Chinese and English resource keys must match and be unique'}
foreach($translation in $enStrings.resources.string){if(!$translation.InnerText -or $translation.InnerText -match '[\u4e00-\u9fff]'){throw "Missing English translation: $($translation.name)"}}
Write-Output "$($zhKeys.Count) Chinese / English resource entries verified"
$generated=Join-Path $BuildDirectory 'generated'
New-Item -ItemType Directory -Force -Path $generated | Out-Null
& "$bt\aapt2.exe" compile --dir "$PSScriptRoot\res" -o "$BuildDirectory\res.zip"
CheckExit
& "$bt\aapt2.exe" link -I $androidJar --manifest $ManifestPath -o "$BuildDirectory\unsigned.apk" "$BuildDirectory\res.zip" -A "$PSScriptRoot\assets" --java $generated
CheckExit
$sources = @(Get-ChildItem -LiteralPath "$PSScriptRoot\src" -Recurse -Filter '*.java' | ForEach-Object FullName)
$sources+=@(Get-ChildItem -LiteralPath $generated -Recurse -Filter '*.java' | ForEach-Object FullName)
$sources+=@(Get-ChildItem -LiteralPath "$vendor\libadb\src" -Recurse -Filter '*.java' | ForEach-Object FullName)
& "$Jdk\bin\javac.exe" -encoding UTF-8 -source 8 -target 8 -cp $compilePath -d "$BuildDirectory\classes" @sources
CheckExit
$testSources=@(Get-ChildItem -LiteralPath "$PSScriptRoot\test" -Filter '*.java' | ForEach-Object FullName)
& "$Jdk\bin\javac.exe" -encoding UTF-8 -cp "$BuildDirectory\classes" -d "$BuildDirectory\tests" @testSources
CheckExit
& "$Jdk\bin\java.exe" -cp "$BuildDirectory\classes;$BuildDirectory\tests" PressDetectorTest
CheckExit
& "$Jdk\bin\java.exe" -cp "$BuildDirectory\classes;$BuildDirectory\tests" EventDrivenGestureTest
CheckExit
& "$Jdk\bin\java.exe" -cp "$BuildDirectory\classes;$BuildDirectory\tests" WirelessProtocolTest
CheckExit
& "$Jdk\bin\java.exe" -cp "$BuildDirectory\classes;$BuildDirectory\tests" UpdatePolicyTest
CheckExit
$streamTests=Join-Path $BuildDirectory 'stream-tests'
New-Item -ItemType Directory -Force -Path $streamTests | Out-Null
$streamSources=@(Get-ChildItem -LiteralPath "$PSScriptRoot\teststream" -Filter '*.java' | ForEach-Object FullName)
foreach($name in @('AdbStream','AdbInputStream','AdbOutputStream','AdbProtocol','AdbPairingRequiredException','StringCompat')){$streamSources+=Join-Path "$vendor\libadb\src\io\github\muntashirakon\adb" "$name.java"}
& "$Jdk\bin\javac.exe" -encoding UTF-8 -cp $compilePath -d $streamTests @streamSources
CheckExit
& "$Jdk\bin\java.exe" -cp $streamTests io.github.muntashirakon.adb.AdbStreamTest
CheckExit
& "$Jdk\bin\jar.exe" cf "$BuildDirectory\classes.jar" -C "$BuildDirectory\classes" .
CheckExit
& "$bt\d8.bat" --lib $androidJar --min-api 28 --output "$BuildDirectory\dex" "$BuildDirectory\classes.jar" @dependencyJars
CheckExit
$dexFiles=@(Get-ChildItem -LiteralPath "$BuildDirectory\dex" -Filter '*.dex')
foreach($dex in $dexFiles){& "$Jdk\bin\jar.exe" uf "$BuildDirectory\unsigned.apk" -C "$BuildDirectory\dex" $dex.Name;CheckExit}
& "$Jdk\bin\jar.exe" uf "$BuildDirectory\unsigned.apk" -C $nativeDirectory lib
CheckExit
& "$bt\zipalign.exe" -f 4 "$BuildDirectory\unsigned.apk" "$BuildDirectory\aligned.apk"
CheckExit
$keyPath = "$BuildDirectory\powerwallet-personal.jks"
if (!(Test-Path -LiteralPath $keyPath)) {
    & "$Jdk\bin\keytool.exe" -genkeypair -keystore $keyPath -alias powerwallet -keyalg RSA -keysize 3072 -validity 10000 -storepass powerwallet-local -keypass powerwallet-local -dname 'CN=PowerWallet Personal Build'
    CheckExit
}
& "$bt\apksigner.bat" sign --ks $keyPath --ks-key-alias powerwallet --ks-pass pass:powerwallet-local --key-pass pass:powerwallet-local --out $ApkPath "$BuildDirectory\aligned.apk"
CheckExit
& "$bt\apksigner.bat" verify --verbose $ApkPath
CheckExit
Write-Output "Built: $ApkPath"
