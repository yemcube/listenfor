param(
    [Parameter(Mandatory = $true)][string]$Fixture,
    [Parameter(Mandatory = $true)][string]$Scratch
)
$ErrorActionPreference = 'Stop'
$fixturePath = (Resolve-Path -LiteralPath $Fixture).Path
$work = (Resolve-Path -LiteralPath $Scratch).Path
if ([IO.Path]::GetPathRoot($work) -ne 'E:\') { throw 'Use scratch on E:' }
$env:TEMP=$work
$env:TMP=$work
$jar=Join-Path $work 'm51-parity.jar'
$sourceFiles=@((Resolve-Path "$PSScriptRoot/../v5/kotlin/TrainingFeatures.kt").Path)
$sourceFiles+=(Get-ChildItem "$PSScriptRoot/kotlin/*.kt").FullName
if (Get-Command kotlinc -ErrorAction SilentlyContinue) {
    & kotlinc @sourceFiles -include-runtime -d $jar
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    & java "-Djava.io.tmpdir=$work" -cp $jar listenfor.v51.ParityKt $fixturePath
    exit $LASTEXITCODE
}
$cache=Join-Path $env:USERPROFILE '.gradle/caches/modules-2/files-2.1'
function CachedJar([string]$coordinate,[string]$artifact,[string]$version) {
    $dir=Join-Path $cache "$coordinate/$artifact/$version"
    (Get-ChildItem -LiteralPath $dir -Recurse -Filter "$artifact-$version.jar" | Select-Object -First 1).FullName
}
$stdlib=CachedJar 'org.jetbrains.kotlin' 'kotlin-stdlib' '2.2.10'
$compiler=CachedJar 'org.jetbrains.kotlin' 'kotlin-compiler-embeddable' '2.2.10'
$runtime=CachedJar 'org.jetbrains.kotlin' 'kotlin-script-runtime' '2.2.10'
$annotation=(Get-ChildItem (Join-Path $cache 'org.jetbrains/annotations') -Filter 'annotations-*.jar' -Recurse | Select-Object -First 1).FullName
$coroutine=(Get-ChildItem (Join-Path $cache 'org.jetbrains.kotlinx/kotlinx-coroutines-core-jvm') -Filter 'kotlinx-coroutines-core-jvm-*.jar' -Recurse | Where-Object Name -NotMatch 'sources|javadoc' | Select-Object -Last 1).FullName
$compilerPath=($compiler,$stdlib,$runtime,$annotation,$coroutine) -join ';'
& java "-Djava.io.tmpdir=$work" -cp $compilerPath org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -classpath "$stdlib;$annotation" @sourceFiles -d $jar
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& java "-Djava.io.tmpdir=$work" -cp "$jar;$stdlib" listenfor.v51.ParityKt $fixturePath
exit $LASTEXITCODE

