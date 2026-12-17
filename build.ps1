<#
.Synopsis
    Builds gq-lite.jar, the Java agent that turns GlobalQuake into a low-cost client.

.Description
    GlobalQuake 1.1.2 paints the whole network on every frame; on an old machine that is
    all the CPU it has. The agent caps the frame rate, switches off cinema mode and
    antialiasing, hides the archived earthquakes, and drops the stations that are too far
    from home out of the list the server sends. Nothing in the GlobalQuake folder changes.

    Produces one self-contained jar: the agent classes, the runtime class the patched
    GlobalQuake code calls back into, and ASM (asm.jar + asm-tree.jar), shaded in.

    GlobalQuake's own classes are only needed to compile against: they are read out of the
    installed GlobalQuake.exe (a zip) into build\gqclasses on every build, so the agent is
    always compiled for the version that is installed.

.Parameter Gq
    GlobalQuake's installation folder.

.Parameter AsmDir
    Folder with asm.jar and asm-tree.jar. Defaults to the copies the countdown agent uses.

.Parameter Release
    Java class file version to target. 17 runs on the laptop's Zulu 17 and on this PC.

.Parameter Install
    Also copies the jar to %APPDATA%\GlobalQuake\plugins, where the launchers expect it.

.Example
    .\build.ps1 -Install
#>
param(
    [string] $Gq = (Join-Path $env:LOCALAPPDATA 'Programs\GlobalQuake'),
    [string] $AsmDir = 'D:\dev\gq-countdown-cn\tools',
    [int]    $Release = 17,
    [switch] $Install
)

$ErrorActionPreference = 'Stop'
$Root   = Split-Path -Parent $MyInvocation.MyCommand.Path
$Build  = Join-Path $Root 'build'
$Classes = Join-Path $Build 'classes'
$Stage  = Join-Path $Build 'stage'
$GqClasses = Join-Path $Build 'gqclasses'
$JarPath = Join-Path $Build 'gq-lite.jar'

function Find-Jdk {
    foreach ($candidate in @($env:JAVA_HOME, 'C:\Program Files\Eclipse Adoptium\jdk-21.0.12.101-hotspot')) {
        if ($candidate -and (Test-Path (Join-Path $candidate 'bin\javac.exe'))) { return $candidate }
    }
    $javac = Get-Command javac.exe -ErrorAction SilentlyContinue
    if ($javac) { return (Split-Path -Parent (Split-Path -Parent $javac.Source)) }
    throw 'no JDK with javac.exe found - install a JDK 17+ or set JAVA_HOME'
}

$Jdk     = Find-Jdk
$Javac   = Join-Path $Jdk 'bin\javac.exe'
$JarTool = Join-Path $Jdk 'bin\jar.exe'
$Exe     = Join-Path $Gq 'GlobalQuake.exe'
$Libs    = Join-Path $Gq 'libs'
$AsmJars = @((Join-Path $AsmDir 'asm.jar'), (Join-Path $AsmDir 'asm-tree.jar'))

foreach ($required in (@($Exe) + $AsmJars)) {
    if (-not (Test-Path $required)) { throw "missing: $required" }
}

if (Test-Path $Build) { Remove-Item -Recurse -Force $Build }
New-Item -ItemType Directory -Force -Path $Classes, $Stage, $GqClasses | Out-Null

# The launcher is a PE image with a zip appended; .NET's ZipFile reports it as empty, so the
# classes come out with Python's zipfile instead.
$Python = Get-Command python.exe -ErrorAction SilentlyContinue
if (-not $Python) { throw 'python.exe not found on PATH' }
& $Python.Source -I (Join-Path $Root 'tools\extract-classes.py') $Exe $GqClasses
if ($LASTEXITCODE -ne 0) { throw "reading GlobalQuake's classes failed with exit code $LASTEXITCODE" }

$Sources = @(Get-ChildItem -Recurse -Filter *.java -Path (Join-Path $Root 'src\java') | ForEach-Object { $_.FullName })
$ClassPath = "$GqClasses;$Libs\*;" + (($AsmJars | ForEach-Object { $_ }) -join ';')
& $Javac -nowarn -proc:none -encoding UTF-8 --release $Release -cp $ClassPath -d $Classes @Sources
if ($LASTEXITCODE -ne 0) { throw "javac failed with exit code $LASTEXITCODE" }
Copy-Item -Recurse -Force (Join-Path $Classes '*') $Stage

Add-Type -AssemblyName System.IO.Compression.FileSystem
# ASM goes into the jar: an agent must be one file, and the countdown agent shades the same
# two jars, so both agents in one JVM see identical classes whichever jar comes first.
foreach ($asmJar in $AsmJars) {
    $zip = [System.IO.Compression.ZipFile]::OpenRead($asmJar)
    try {
        foreach ($entry in $zip.Entries) {
            if (-not $entry.FullName.EndsWith('.class')) { continue }
            # asm.jar is a real JPMS module; a stray module-info would clash with the other agents.
            if ($entry.FullName.EndsWith('module-info.class')) { continue }
            $dest = Join-Path $Stage $entry.FullName
            New-Item -ItemType Directory -Force -Path (Split-Path -Parent $dest) | Out-Null
            [System.IO.Compression.ZipFileExtensions]::ExtractToFile($entry, $dest, $true)
        }
    } finally {
        $zip.Dispose()
    }
}

$Manifest = Join-Path $Build 'manifest.mf'
"Premain-Class: net.globalquake.lite.LiteAgent`nAgent-Class: net.globalquake.lite.LiteAgent`nCan-Redefine-Classes: false`nCan-Retransform-Classes: false" |
    Set-Content -Encoding ASCII $Manifest
& $JarTool --create --file $JarPath --manifest $Manifest -C $Stage .
if ($LASTEXITCODE -ne 0) { throw "jar failed with exit code $LASTEXITCODE" }

$Size = [math]::Round((Get-Item $JarPath).Length / 1KB)
Write-Host "  agent jar : $JarPath ($Size KB)"

if ($Install) {
    $Plugins = Join-Path $env:APPDATA 'GlobalQuake\plugins'
    New-Item -ItemType Directory -Force -Path $Plugins | Out-Null
    Copy-Item -Force $JarPath (Join-Path $Plugins 'gq-lite.jar')
    Write-Host "  installed : $(Join-Path $Plugins 'gq-lite.jar')"
}
