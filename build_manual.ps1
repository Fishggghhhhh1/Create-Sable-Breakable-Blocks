# Offline manual build for Fragile Glue.
# Uses the already-cached NeoForm dev jar and this machine's Minecraft libraries,
# so it does not need Maven access or a Gradle daemon.
#
# Usage:
#   powershell -ExecutionPolicy Bypass -File .\build_manual.ps1
#   powershell -ExecutionPolicy Bypass -File .\build_manual.ps1 -Install
param(
    [switch]$Install,
    [switch]$SkipTests,
    [string]$VersionDir = ''
)

$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot
Set-Location $root
$mcRoot = if ($env:MC_HOME) { $env:MC_HOME } else { Join-Path $env:APPDATA '.minecraft' }
if (-not $VersionDir) {
    $candidate = Join-Path $mcRoot 'versions\1.21.1-NeoForge_21.1.264'
    if (Test-Path $candidate) {
        $VersionDir = $candidate
    } else {
        $found = Get-ChildItem (Join-Path $mcRoot 'versions') -Directory -Filter '1.21.1-NeoForge*' -ErrorAction SilentlyContinue | Select-Object -First 1
        if ($found) { $VersionDir = $found.FullName }
    }
}
if (-not $VersionDir -or -not (Test-Path $VersionDir)) {
    throw 'VersionDir not found; pass -VersionDir or set MC_HOME'
}

# ------------------------------------------------------------------ toolchain
$jdk = $env:JAVA_HOME_21
if (-not $jdk -or -not (Test-Path "$jdk\bin\javac.exe")) {
    $jdk = 'C:\Program Files\Eclipse Adoptium\jdk-21.0.12.8-hotspot'
}
if (-not (Test-Path "$jdk\bin\javac.exe")) {
    throw 'JDK 21 not found; set JAVA_HOME_21'
}
$javac = "$jdk\bin\javac.exe"
$jarTool = "$jdk\bin\jar.exe"
$javaTool = "$jdk\bin\java.exe"

# ------------------------------------------------------------------ metadata
$props = @{}
Get-Content (Join-Path $root 'gradle.properties') | ForEach-Object {
    if ($_ -match '^\s*([A-Za-z0-9_.]+)\s*=\s*(.*)$') { $props[$matches[1]] = $matches[2].Trim() }
}
$version = $props['mod_version']
if (-not $version) { throw 'mod_version missing from gradle.properties' }

# ------------------------------------------------------------------ classpath
$nfr = "$env:USERPROFILE\.gradle\caches\neoformruntime\intermediate_results"
$cp = New-Object System.Collections.Generic.List[string]

$devJar = Get-ChildItem $nfr -Filter 'compiledWithNeoForge*_output.jar' -ErrorAction SilentlyContinue |
    Sort-Object LastWriteTime -Descending | Select-Object -First 1
if (-not $devJar) { throw 'NeoFormRuntime compiledWithNeoForge dev jar not found' }
$cp.Add($devJar.FullName)

$verName = Split-Path -Leaf $VersionDir
$verJson = Join-Path $VersionDir "$verName.json"
if (-not (Test-Path $verJson)) { throw "version json not found: $verJson" }
$ver = Get-Content $verJson -Raw | ConvertFrom-Json
$missing = 0
foreach ($lib in $ver.libraries) {
    $rel = $null
    if ($lib.downloads -and $lib.downloads.artifact -and $lib.downloads.artifact.path) {
        $rel = $lib.downloads.artifact.path
    } elseif ($lib.name) {
        $parts = $lib.name -split ':'
        if ($parts.Count -ge 3) {
            $group = $parts[0] -replace '\.', '/'
            $rel = "$group/$($parts[1])/$($parts[2])/$($parts[1])-$($parts[2]).jar"
        }
    }
    if (-not $rel) { continue }
    $p = Join-Path "$mcRoot\libraries" $rel
    if (Test-Path $p) { $cp.Add($p) } else { $missing++ }
}

foreach ($f in (Get-ChildItem (Join-Path $root 'libs') -Filter '*.jar' -ErrorAction SilentlyContinue)) {
    $cp.Add($f.FullName)
}

# Mixin annotations are compile-time dependencies for the mixin class and self-test.
$mixinJar = Get-ChildItem "$mcRoot\libraries\net\fabricmc\sponge-mixin" -Recurse -Filter 'sponge-mixin-*.jar' -ErrorAction SilentlyContinue |
    Sort-Object Name -Descending | Select-Object -First 1
if ($mixinJar) { $cp.Add($mixinJar.FullName) }

Write-Host "[build] classpath: $($cp.Count) entries (libraries missing: $missing)"
Write-Host "[build] dev jar : $($devJar.Name)"

# ------------------------------------------------------------------ compile main
$out = Join-Path $root 'build\classes'
$libDir = Join-Path $root 'build\libs'
if (Test-Path $out) { Remove-Item $out -Recurse -Force }
New-Item -ItemType Directory -Force $out | Out-Null
New-Item -ItemType Directory -Force $libDir | Out-Null

$sources = Get-ChildItem (Join-Path $root 'src\main\java') -Recurse -Filter '*.java' | ForEach-Object { $_.FullName }
Write-Host "[build] compiling $($sources.Count) main source files"

$env:CLASSPATH = ($cp -join ';')
$argFile = Join-Path $root 'build\javac.args'
$outArg = $out -replace '\\', '/'
$lines = @('-encoding', 'UTF-8', '-proc:none', '-nowarn', '-Xlint:none', '-d', "`"$outArg`"")
foreach ($s in $sources) { $lines += "`"$($s -replace '\\', '/')`"" }
[System.IO.File]::WriteAllLines($argFile, $lines, (New-Object System.Text.UTF8Encoding($false)))

$env:JAVA_TOOL_OPTIONS = '-Duser.language=en -Duser.country=US'
& $javac "@$argFile"
if ($LASTEXITCODE -ne 0) { throw "javac failed (exit $LASTEXITCODE)" }

# ------------------------------------------------------------------ resources
$res = Join-Path $root 'src\main\resources'
if (Test-Path $res) { Copy-Item "$res\*" $out -Recurse -Force }

# ------------------------------------------------------------------ jar
$jarPath = Join-Path $libDir "fragileglue-$version.jar"
$manifest = Join-Path $root 'build\MANIFEST.MF'
$mf = @(
    'Manifest-Version: 1.0',
    'Specification-Title: Create Breakable Blocks',
    'Specification-Vendor: mc123',
    'Specification-Version: 1',
    'Implementation-Title: Create Breakable Blocks',
    "Implementation-Version: $version",
    'Implementation-Vendor: mc123'
) -join "`r`n"
[System.IO.File]::WriteAllText($manifest, $mf + "`r`n`r`n", [System.Text.Encoding]::ASCII)

if (Test-Path $jarPath) { Remove-Item $jarPath -Force }
& $jarTool --create --file $jarPath --manifest $manifest -C $out .
if ($LASTEXITCODE -ne 0) { throw 'jar failed' }
Write-Host "[build] OK -> $jarPath ($([math]::Round((Get-Item $jarPath).Length / 1KB, 1)) KB)"

# ------------------------------------------------------------------ package sanity check
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zipCheck = [System.IO.Compression.ZipFile]::OpenRead($jarPath)
try {
    $names = @($zipCheck.Entries | ForEach-Object FullName)
    foreach ($required in @(
        'META-INF/neoforge.mods.toml',
        'fragileglue.mixins.json',
        'com/mc123/fragileglue/FragileGlueMod.class',
        'com/mc123/fragileglue/FragileGlueEntity.class',
        'com/mc123/fragileglue/mixin/RapierPhysicsPipelineMixin.class',
        'data/fragileglue/recipe/fragile_glue.json'
    )) {
        if ($names -notcontains $required) { throw "jar is missing required entry: $required" }
    }
} finally {
    $zipCheck.Dispose()
}
Write-Host '[build] package sanity check OK'

# ------------------------------------------------------------------ install
if ($Install) {
    $mods = Join-Path $VersionDir 'mods'
    if (-not (Test-Path $mods)) { throw "mods folder not found: $mods" }
    New-Item -ItemType Directory -Force $mods | Out-Null
    Copy-Item $jarPath (Join-Path $mods (Split-Path -Leaf $jarPath)) -Force
    Write-Host "[install] copied to $mods"
}
