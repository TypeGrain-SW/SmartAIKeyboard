<#
.SYNOPSIS
Runs recorded sentences through the light models of a debug build that is installed on a device (#1198).

.DESCRIPTION
No microphone and no sound: PhoneCheck.kt uses the installed app's own classes, library and models (push_models.ps1
copies the models). It is compiled here against the sources of this folder's repository, so the app must be built from
the same ones. The check and the sentences go to /data/local/tmp and are removed at the end, also after an error.
Nothing else on the device is changed.

It needs Java, the Android SDK, and the Kotlin compiler that Gradle has already downloaded for the app.

.EXAMPLE
tools\own_speech\phone_check.ps1 -Device R58N12345AB -Sentences D:\sentences
tools\own_speech\phone_check.ps1 -BuildOnly
#>
[CmdletBinding(DefaultParameterSetName = 'Run')]
param(
    # The device's serial number, as "adb devices" shows it. Always asked for: another one may be connected.
    [Parameter(Mandatory, ParameterSetName = 'Run')][ValidatePattern('^[\w.:\-]+$')][string]$Device,
    # A folder with 16 kHz 16-bit mono WAV files whose names begin with ru, en, uk or he. Never recordings of users.
    [Parameter(Mandatory, ParameterSetName = 'Run')][string]$Sentences,
    # Only compiles the check; needs no device.
    [Parameter(Mandatory, ParameterSetName = 'Build')][switch]$BuildOnly,
    [ValidatePattern('^[\w.]+$')][string]$Package = 'com.typegrain.keyboard',
    [string]$Adb = 'adb',
    [string]$Sdk = $(if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$env:LOCALAPPDATA\Android\Sdk" }),
    [string]$Out = (Join-Path ([IO.Path]::GetTempPath()) 'typegrain-phone-check')
)
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $false

function Get-Newest([string]$pattern) {
    $found = Get-ChildItem -Path $pattern -ErrorAction SilentlyContinue | Where-Object Name -NotMatch 'sources|javadoc' |
        Sort-Object { $v = [regex]::Match($_.FullName, '[\\/\-](\d+\.\d+(\.\d+)?)(?=[\\/])').Groups[1].Value; if ($v) { [version]$v } else { [version]'0.0' } } | Select-Object -Last 1
    if (-not $found) { throw "Not there: $pattern" }
    $found.FullName
}

function Build-Check {
    $cache = Join-Path ($env:GRADLE_USER_HOME ?? (Join-Path $HOME '.gradle')) 'caches/modules-2/files-2.1'
    $kotlin = 'kotlin-compiler-embeddable', 'kotlin-stdlib', 'kotlin-script-runtime', 'kotlin-reflect', 'kotlin-daemon-embeddable' |
        ForEach-Object { Get-Newest "$cache/org.jetbrains.kotlin/$_/*/*/*.jar" }
    $compiler = @($kotlin) + (Get-Newest "$cache/org.jetbrains.kotlinx/kotlinx-coroutines-core-jvm/*/*/*.jar") + (Get-Newest "$cache/org.jetbrains/annotations/*/*/*.jar")
    $android = Get-Newest "$Sdk/platforms/*/android.jar"
    $d8 = Get-Newest "$Sdk/build-tools/*/lib/d8.jar"
    $own = Join-Path $PSScriptRoot '../../app/src/main/java/com/github/dm17ryk/smartaikeyboard/voice/own'
    # What needs the rest of the app, or sherpa-onnx, stays out: the check has no use for it.
    $not = 'Microphone', 'OwnRecognition', 'OwnVoice', 'AndroidOwnSpeech', 'SherpaLoader', 'SpeechModels'
    $sources = @(Get-ChildItem "$own/*.kt" | Where-Object BaseName -NotIn $not | ForEach-Object FullName) + (Join-Path $PSScriptRoot 'PhoneCheck.kt')
    $java = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin/java' } else { 'java' }

    if (Test-Path $Out) { Get-ChildItem $Out -Filter 'PhoneCheck*.class' -Recurse | Remove-Item }
    New-Item -ItemType Directory -Force "$Out/classes" | Out-Null
    # The module's name is part of the names of internal functions: the app's own, or they are not found there.
    $said = & $java -cp ($compiler -join [IO.Path]::PathSeparator) org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -nowarn `
        -jvm-target 17 -module-name app_debug -classpath ($kotlin[1], $android -join [IO.Path]::PathSeparator) -d "$Out/classes" $sources 2>&1
    if ($LASTEXITCODE -ne 0) { throw "The check does not compile:`n$($said | Select-String 'error:' | Out-String)" }
    # Its own classes only: all others are in the app.
    $classes = Get-ChildItem "$Out/classes" -Filter 'PhoneCheck*.class' -Recurse | ForEach-Object FullName
    $said = & $java -cp $d8 com.android.tools.r8.D8 --min-api 30 --lib $android --classpath "$Out/classes" --output "$Out/phone_check.zip" $classes 2>&1
    if ($LASTEXITCODE -ne 0) { throw "d8 failed:`n$($said | Out-String)" }
    "$Out/phone_check.zip"
}

function Invoke-Adb([string[]]$arguments) {
    $said = & $Adb -s $Device @arguments 2>&1
    if ($LASTEXITCODE -ne 0) { throw "adb $($arguments -join ' ') failed: $said" }
    $said
}

$zip = Build-Check
"Built: $zip"
if ($BuildOnly) { return }

$wavs = @(Get-ChildItem -LiteralPath $Sentences -Filter '*.wav' | Where-Object Name -Match '^(ru|en|uk|he)[\w\-]*\.wav$')
if ($wavs.Count -eq 0) { throw "No ru*.wav, en*.wav, uk*.wav or he*.wav in $Sentences" }
$there = '/data/local/tmp/typegrain_phone_check'
$apk = Invoke-Adb @('shell', "pm path $Package") | ForEach-Object { "$_".Trim() -replace '^package:', '' } | Where-Object { $_ -like '*/base.apk' } | Select-Object -First 1
if (-not $apk) { throw "$Package is not on $Device" }
# Unpacked beside the app, or still inside it.
$library = "$($apk.Substring(0, $apk.LastIndexOf('/')))/lib/arm64/libtypegrain_tinyasr.so"
if (-not ((& $Adb -s $Device shell "ls $library 2>/dev/null") -match 'tinyasr')) { $library = "$apk!/lib/arm64-v8a/libtypegrain_tinyasr.so" }
$ended = 1
try {
    Invoke-Adb @('shell', "mkdir -p $there/wav") | Out-Null
    Invoke-Adb @('push', $zip, "$there/phone_check.zip") | Out-Null
    Invoke-Adb (@('push') + $wavs.FullName + "$there/wav/") | Out-Null
    Invoke-Adb @('shell', "chmod 755 $there $there/wav; chmod 644 $there/phone_check.zip $there/wav/*") | Out-Null
    $main = 'com.github.dm17ryk.smartaikeyboard.voice.own.PhoneCheckKt'
    & $Adb -s $Device shell "run-as $Package sh -c 'CLASSPATH=$there/phone_check.zip:$apk app_process / $main `"$library`" /data/data/$Package/no_backup/own_speech $there/wav 2>&1'" |
        Tee-Object -Variable said
    if ($said -contains 'ALL WELL') { $ended = 0 }
} finally {
    & $Adb -s $Device shell "rm -r $there"
}
exit $ended
