<#
.SYNOPSIS
Copies the models of own speech recognition into a debug build of Typegrain on a phone (#998).

.DESCRIPTION
For a try on a phone with the files of this PC, without the catalogue the app downloads them from (#997). The files and their checksums are the list in
voice/own/ModelFiles.kt. Each file is checked on this PC, pushed to /data/local/tmp, copied from there into the
app's private folder with run-as (a debug build allows that), and checked again there. The copy in
/data/local/tmp is removed at the end, also after an error. Nothing else on the phone is changed.

.EXAMPLE
tools\own_speech\push_models.ps1 -Device R58N12345AB
tools\own_speech\push_models.ps1 -Device R58N12345AB -Model tiny
tools\own_speech\push_models.ps1 -Device R58N12345AB -Remove
#>
[CmdletBinding()]
param(
    # The phone's serial number, as "adb devices" shows it. Always asked for: another phone may be connected.
    [Parameter(Mandatory)][ValidatePattern('^[\w.:\-]+$')][string]$Device,
    [ValidateSet('all', 'gigaam', 'tiny', 'tinyhebrew')][string]$Model = 'all',
    # Where the models are on this PC.
    [string]$Source = 'D:\Temp\asr53',
    [ValidatePattern('^[\w.]+$')][string]$Package = 'com.typegrain.keyboard',
    [string]$Adb = 'adb',
    # Deletes the models from the app instead.
    [switch]$Remove,
    # Only checks the files on this PC; needs no phone.
    [switch]$CheckOnly
)
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $false

$list = Join-Path $PSScriptRoot '..\..\app\src\main\java\com\github\dm17ryk\smartaikeyboard\voice\own\ModelFiles.kt'
$text = Get-Content -LiteralPath $list -Raw
$names = @{}
foreach ($m in [regex]::Matches($text, 'const val (GIGAAM|TINY|TINY_HEBREW) = "([\w.\-]+)"')) { $names[$m.Groups[1].Value] = $m.Groups[2].Value }

function Get-Expected([string]$constant) {
    $block = [regex]::Match($text, "(?s)\b$constant to listOf\((.*?)\n            \)").Groups[1].Value
    $found = [regex]::Matches($block, 'Expected\("([\w.\-]+)", ([\d_]+), "([0-9a-f]{64})"\)')
    if ($found.Count -eq 0 -or -not $names[$constant]) { throw "No files for $constant in ModelFiles.kt: has the list changed its form?" }
    foreach ($f in $found) {
        [pscustomobject]@{ Name = $f.Groups[1].Value; Size = [long]($f.Groups[2].Value -replace '_', ''); Sha256 = $f.Groups[3].Value }
    }
}

function Invoke-Adb([string[]]$arguments) {
    $out = & $Adb -s $Device @arguments 2>&1
    if ($LASTEXITCODE -ne 0) { throw "adb $($arguments -join ' ') failed: $out" }
    $out
}

# One line for the phone's shell, run as the app. The names in it were checked against [\w.\-] above.
function Invoke-AsApp([string]$command) { Invoke-Adb @('shell', "run-as $Package sh -c '$command'") }

# Where a file is on this PC.
function Find-Local([string]$constant, [string]$name) {
    # Unpacked, as they stay on the phone. The speech detector is one file for all models.
    if ($constant -ne 'GIGAAM' -or $name -eq 'silero_vad.onnx') { return Join-Path $Source "tinyasr\models\$name" }
    $folder = Get-ChildItem -LiteralPath (Join-Path $Source 'ru_giga4\x') -Directory | Select-Object -First 1
    if (-not $folder) { throw "No GigaAM folder under $Source\ru_giga4\x" }
    Join-Path $folder.FullName $name
}

$wanted = switch ($Model) { 'gigaam' { 'GIGAAM' } 'tiny' { 'TINY' } 'tinyhebrew' { 'TINY_HEBREW' } default { 'GIGAAM', 'TINY', 'TINY_HEBREW' } }
$folderInApp = 'no_backup/own_speech'

if (-not $Remove) {
    $copies = foreach ($constant in $wanted) {
        foreach ($file in Get-Expected $constant) {
            $local = Find-Local $constant $file.Name
            if (-not (Test-Path -LiteralPath $local -PathType Leaf)) { throw "Missing on this PC: $local" }
            if ((Get-Item -LiteralPath $local).Length -ne $file.Size) { throw "Wrong size: $local" }
            if ((Get-FileHash -LiteralPath $local -Algorithm SHA256).Hash -ne $file.Sha256) { throw "Wrong checksum: $local" }
            [pscustomobject]@{ Folder = $names[$constant]; Name = $file.Name; Local = $local; Size = $file.Size; Sha256 = $file.Sha256 }
        }
    }
    "Checked on this PC: $(@($copies).Count) files, $([math]::Round(($copies | Measure-Object Size -Sum).Sum / 1MB)) MB"
    if ($CheckOnly) { return }
}
elseif ($CheckOnly) { throw '-Remove and -CheckOnly do not go together' }

if ("$(Invoke-Adb @('get-state'))".Trim() -ne 'device') { throw "$Device is not ready" }
# run-as only works for a debug build that is installed.
if ("$(Invoke-AsApp 'echo ok')".Trim() -ne 'ok') { throw "run-as $Package does not work: is the debug build installed?" }

if ($Remove) {
    foreach ($constant in $wanted) { [void](Invoke-AsApp "rm -rf $folderInApp/$($names[$constant])"); "Removed: $($names[$constant])" }
    # Hebrew's model of the first tries (#998), which nothing uses any more.
    if ($Model -eq 'all') { [void](Invoke-AsApp "rm -rf $folderInApp/zipformer2-he") }
    return
}

$onPhone = "/data/local/tmp/typegrain_models_$PID"
try {
    [void](Invoke-Adb @('shell', "mkdir -p $onPhone && chmod 755 $onPhone"))
    foreach ($copy in $copies) {
        "$($copy.Folder)/$($copy.Name)"
        $there = "$folderInApp/$($copy.Folder)"
        [void](Invoke-Adb @('push', $copy.Local, "$onPhone/file"))
        [void](Invoke-Adb @('shell', "chmod 644 $onPhone/file"))
        # Under another name until it was checked, so that the app never sees half a file.
        [void](Invoke-AsApp "mkdir -p $there && cp $onPhone/file $there/$($copy.Name).part")
        $size = "$(Invoke-AsApp "stat -c %s $there/$($copy.Name).part")".Trim()
        $sum = ("$(Invoke-AsApp "sha256sum $there/$($copy.Name).part")".Trim() -split '\s+')[0]
        if ($size -ne "$($copy.Size)" -or $sum -ne $copy.Sha256) {
            [void](Invoke-AsApp "rm -f $there/$($copy.Name).part")
            throw "The copy on the phone is not right: $($copy.Name)"
        }
        [void](Invoke-AsApp "mv -f $there/$($copy.Name).part $there/$($copy.Name)")
    }
    'All files are in the app and their checksums are right.'
}
finally {
    & $Adb -s $Device shell "rm -rf $onPhone" 2>&1 | Out-Null
    if ($LASTEXITCODE -ne 0) { Write-Warning "Could not remove $onPhone from the phone" }
}
