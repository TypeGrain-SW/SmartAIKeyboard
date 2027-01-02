<#
.SYNOPSIS
Voice typing over the air (#1221): one device plays recorded sentences, the other one listens with the keyboard.

.DESCRIPTION
On the listening device it opens the keyboard's voice panel in the try field of the app's settings, taps the
microphone, waits until the panel says it listens, has the speaking device play a sentence, stops, reads the field and
counts the wrong words. Each time it looks in "dumpsys audio" who records and whether the sound is silenced: our app
for Typegrain's own recognition, another one for the recognizer of the device. The same files go through the same
models without air (AirTexts.kt), so that the air's share of the errors is seen.

It needs a debug build on the listening device, the keyboard chosen as its keyboard, the microphone allowed (the
panel's own page and Android's question), and the models (push_models.ps1). "Only on this phone" stays as it is.
Recordings are 16 kHz 16-bit mono WAV files listed in <folder>\<language>.json as {"f": file, "raw": text, "dur": s};
they are brought to one level (-18 dBFS, peaks under -1), and removed from the devices at the end. It makes sound.
A further language needs only its recordings.

-Keyboard gboard or samsung does the same with another keyboard of the listening device (English, Russian, Hebrew):
the playing, the room's noise and the counting (air_count.ps1) are the same code. Gboard must be installed, both must
have the three languages, and their microphone questions must have been answered by hand. Samsung's keyboard is
expected with Google voice typing as its voice input, as it comes; that has its own list of languages. "g" (FEMALE or MALE) in the list, where given, is counted.
Each run says how far the speech is above the room's noise at the listener's microphone: under about 15 dB it says
nothing about the recognizer. A line of each run is added to <Out>\results.tsv.

.EXAMPLE
tools\own_speech\air_check.ps1 -Listener <serial> -Speaker <serial> -Language ru -Recognizer gigaam -Count 5 -Sentences D:\sets
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidatePattern('^[\w.:\-]+$')][string]$Listener,
    [Parameter(Mandatory)][ValidatePattern('^[\w.:\-]+$')][string]$Speaker,
    # "ru", "en", "he" or any other: its recordings are listed in <folder>\<language>*.json.
    [Parameter(Mandatory)][ValidatePattern('^[a-z]{2,3}$')][string]$Language,
    # For our keyboard: gigaam and tiny are Typegrain's own; phone is the recognizer of the listening device.
    [ValidateSet('gigaam', 'tiny', 'phone')][string]$Recognizer = 'gigaam',
    [ValidateSet('ours', 'gboard', 'samsung')][string]$Keyboard = 'ours',
    # Takes the recordings as the list has them, from this one on (0 is the first), instead of spreading over it.
    [int]$From = -1,
    # dB above the room, when it was measured a moment ago: it is not measured again.
    [double]$Room = [double]::NaN,
    # Where the two small programs are built, once for several runs.
    [string]$BuildDir = '',
    [int]$Count = 5,
    [Parameter(Mandatory)][string]$Sentences,
    # room: nothing is played, and nothing may be written. plain; pause: 3 s of silence in the middle; again: a second listening at once after the first;
    # fresh: the keyboard's process is new before each one; quiet and loud: the speaker's volume.
    [ValidateSet('plain', 'long', 'room', 'pause', 'again', 'fresh', 'quiet', 'loud')][string]$Case = 'plain',
    # The speaker's media volume, of 15, for all but quiet (7) and loud (15). It is put back at the end.
    [int]$Volume = 13,
    # The longest recording taken from the list, in seconds.
    [int]$MaxSeconds = 10,
    # The volume to leave on the speaker; the one it had, when not given.
    [int]$RestoreVolume = -1,
    [string]$Out = (Join-Path ([IO.Path]::GetTempPath()) 'typegrain-air'),
    # The app's res folder with the texts of the build on the listener, when that is not the one of this checkout.
    [string]$Res = '',
    # Stop is tapped this many seconds into each recording, and the speaker stops: what was said until then must be there.
    [int]$StopAfter = 0,
    # Leaves the run without air out.
    [switch]$NoFile,
    [string]$Package = 'com.typegrain.keyboard',
    [string]$Adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe",
    [string]$Sdk = $(if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$env:LOCALAPPDATA\Android\Sdk" })
)
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $false
[Console]::OutputEncoding = [Text.Encoding]::UTF8
$OutputEncoding = [Text.UTF8Encoding]::new($false)
$ime = "$Package/com.github.dm17ryk.smartaikeyboard.ime.LlmKeyboardService"
$there = '/data/local/tmp/typegrain_air'
$repo = Join-Path $PSScriptRoot '../..'
# GigaAM is Russian and English only: for another language the keyboard would take another model than the file run.
if ($Keyboard -eq 'ours' -and $Recognizer -eq 'gigaam' -and $Language -notin 'ru', 'en') { throw "GigaAM does not do '$Language': use -Recognizer tiny or phone" }
# The other keyboards are measured as they are: none of the cases that restart, stop or repeat a listening.
if ($Keyboard -ne 'ours' -and ($Case -notin 'plain', 'room', 'quiet', 'loud' -or $StopAfter)) { throw "-Keyboard $Keyboard does not do -Case $Case or -StopAfter" }
New-Item -ItemType Directory -Force $Out | Out-Null
$built = if ($BuildDir) { $BuildDir } else { "$Out/build" }
. (Join-Path $PSScriptRoot 'air_count.ps1')

function Invoke-On([string]$serial, [string]$command) { & $Adb -s $serial shell $command 2>&1 }
function Send-To([string]$serial, [string[]]$files, [string]$to) {
    $said = & $Adb -s $serial push @files $to 2>&1
    if ($LASTEXITCODE -ne 0) { throw "push failed: $said" }
}

# ---- building the two small programs

function Get-Newest([string]$pattern) {
    $found = Get-ChildItem -Path $pattern -ErrorAction SilentlyContinue | Where-Object Name -NotMatch 'sources|javadoc' |
        Sort-Object LastWriteTime | Select-Object -Last 1
    if (-not $found) { throw "Not there: $pattern" }
    $found.FullName
}

function Build-Programs {
    $java = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin/java' } else { 'java' }
    $javac = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin/javac' } else { 'javac' }
    $cache = Join-Path ($env:GRADLE_USER_HOME ?? (Join-Path $HOME '.gradle')) 'caches'
    $android = Get-Newest "$Sdk/platforms/*/android.jar"
    $d8 = Get-Newest "$Sdk/build-tools/*/lib/d8.jar"
    $build = $built
    if ($BuildDir -and (Test-Path "$build/player.zip") -and ($NoFile -or $Keyboard -ne 'ours' -or (Test-Path "$build/texts.zip"))) { return }
    if (Test-Path $build) { Remove-Item $build -Recurse -Force }
    New-Item -ItemType Directory -Force "$build/player", "$build/texts" | Out-Null
    $said = & $javac --release 11 -cp $android -d "$build/player" (Join-Path $PSScriptRoot 'AirPlayer.java') (Join-Path $PSScriptRoot 'AirMeter.java') 2>&1
    if ($LASTEXITCODE -ne 0) { throw "AirPlayer does not compile: $said" }
    $said = & $java -cp $d8 com.android.tools.r8.D8 --min-api 30 --lib $android --output "$build/player.zip" (Get-ChildItem "$build/player/*.class").FullName 2>&1
    if ($LASTEXITCODE -ne 0) { throw "d8 failed: $said" }
    if ($NoFile -or $Keyboard -ne 'ours' -or $Recognizer -eq 'phone') { return }

    $jars = "$cache/modules-2/files-2.1/org.jetbrains.kotlin"
    $kotlin = 'kotlin-compiler-embeddable', 'kotlin-stdlib', 'kotlin-script-runtime', 'kotlin-reflect', 'kotlin-daemon-embeddable' |
        ForEach-Object { Get-Newest "$jars/$_/2.*/*/*.jar" }
    $compiler = @($kotlin) + (Get-Newest "$cache/modules-2/files-2.1/org.jetbrains.kotlinx/kotlinx-coroutines-core-jvm/*/*/*.jar") +
        (Get-Newest "$cache/modules-2/files-2.1/org.jetbrains/annotations/*/*/*.jar")
    $aar = Get-Newest "$cache/modules-2/files-2.1/com.k2fsa.sherpa.onnx/*/2.*/*/*.aar"
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $sherpa = "$build/sherpa.jar"
    $zip = [IO.Compression.ZipFile]::OpenRead($aar)
    try { [IO.Compression.ZipFileExtensions]::ExtractToFile($zip.GetEntry('classes.jar'), $sherpa) } finally { $zip.Dispose() }
    $main = Join-Path $repo 'app/src/main/java/com/github/dm17ryk/smartaikeyboard/voice'
    $not = 'Microphone', 'OwnRecognition', 'OwnVoice', 'AndroidOwnSpeech', 'SpeechModels'
    $sources = @(Get-ChildItem "$main/own/*.kt" | Where-Object BaseName -NotIn $not | ForEach-Object FullName) +
        (Join-Path $main 'SpeechLibrary.kt') + (Join-Path $PSScriptRoot 'AirTexts.kt')
    # The module's name is part of the names of internal functions: the app's own, or they are not found there.
    $said = & $java -cp ($compiler -join ';') org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -nowarn -Xskip-metadata-version-check `
        -jvm-target 17 -module-name app_debug -classpath (($kotlin[1], $android, $sherpa) -join ';') -d "$build/texts" $sources 2>&1
    if ($LASTEXITCODE -ne 0) { throw "AirTexts does not compile: $($said | Select-String 'error:' | Out-String)" }
    $classes = Get-ChildItem "$build/texts" -Filter 'AirTexts*.class' -Recurse | ForEach-Object FullName
    $said = & $java -cp $d8 com.android.tools.r8.D8 --min-api 30 --lib $android --classpath "$build/texts" --output "$build/texts.zip" $classes 2>&1
    if ($LASTEXITCODE -ne 0) { throw "d8 failed: $said" }
}

# ---- sound

function Read-Wav([string]$file) {
    $bytes = [IO.File]::ReadAllBytes($file)
    $at = 12
    while ([Text.Encoding]::ASCII.GetString($bytes, $at, 4) -ne 'data') { $at += 8 + [BitConverter]::ToInt32($bytes, $at + 4) }
    $count = [Math]::Min([BitConverter]::ToInt32($bytes, $at + 4), $bytes.Length - $at - 8) -shr 1
    $samples = [short[]]::new($count)
    [Buffer]::BlockCopy($bytes, $at + 8, $samples, 0, $count * 2)
    , $samples
}

function Write-Wav([string]$file, [short[]]$samples) {
    $data = [byte[]]::new($samples.Length * 2)
    [Buffer]::BlockCopy($samples, 0, $data, 0, $data.Length)
    $w = [IO.BinaryWriter]::new([IO.File]::Create($file))
    try {
        $w.Write([Text.Encoding]::ASCII.GetBytes('RIFF')); $w.Write([int](36 + $data.Length))
        $w.Write([Text.Encoding]::ASCII.GetBytes('WAVEfmt ')); $w.Write([int]16); $w.Write([int16]1); $w.Write([int16]1)
        $w.Write([int]16000); $w.Write([int]32000); $w.Write([int16]2); $w.Write([int16]16)
        $w.Write([Text.Encoding]::ASCII.GetBytes('data')); $w.Write([int]$data.Length); $w.Write($data)
    } finally { $w.Dispose() }
}

# One level for all: -18 dBFS on average; above -3 dBFS the peaks are bent under -1 dBFS, not cut.
function Set-Level([short[]]$samples) {
    $sum = 0.0
    foreach ($s in $samples) { $sum += [double]$s * $s }
    $gain = [Math]::Pow(10, -18 / 20) * 32768 / [Math]::Sqrt($sum / $samples.Length + 1)
    $knee = [Math]::Pow(10, -3 / 20) * 32768
    $room = [Math]::Pow(10, -1 / 20) * 32768 - $knee
    $out = [short[]]::new($samples.Length)
    for ($i = 0; $i -lt $samples.Length; $i++) {
        $v = $samples[$i] * $gain
        $a = [Math]::Abs($v)
        if ($a -gt $knee) { $v = [Math]::Sign($v) * ($knee + $room * [Math]::Tanh(($a - $knee) / $room)) }
        $out[$i] = [short]$v
    }
    , $out
}

# The power of each 0.1 s, as dBFS.
function Get-Frames([short[]]$samples) {
    for ($i = 0; $i + 1600 -le $samples.Length; $i += 1600) {
        $sum = 0.0
        for ($j = $i; $j -lt $i + 1600; $j++) { $sum += [double]$samples[$j] * $samples[$j] }
        10 * [Math]::Log10($sum / 1600 / (32768.0 * 32768) + 1e-12)
    }
}

function Get-Middle($values) { $v = @($values | Sort-Object); if ($v) { $v[[int][Math]::Floor($v.Count / 2)] } }

# Room and speech at the listener's microphone: the meter records while two recordings are played after 3 s.
# No sound from 21:00 to 09:00: asked before every play.
function Assert-Daytime {
    $hour = (Get-Date).Hour
    if ($hour -ge 21 -or $hour -lt 9) { throw "quiet hours (21:00-09:00): nothing is played; run it in the day" }
}

function Measure-Room([string[]]$names) {
    Open-Field
    $seconds = 14
    $meter = Start-Process $Adb -ArgumentList "-s $Listener exec-out `"run-as $Package sh -c 'CLASSPATH=$there/player.zip app_process / AirMeter $seconds'`"" `
        -PassThru -WindowStyle Hidden -RedirectStandardOutput "$Out/meter.wav"
    Start-Sleep -Seconds 3
    Assert-Daytime
    foreach ($f in $names) { Invoke-On $Speaker "CLASSPATH=$there/player.zip app_process / AirPlayer $there/$f" | Out-Null }
    if (-not $meter.WaitForExit(120000)) { throw 'the meter did not end' }
    $frames = @(Get-Frames (Read-Wav "$Out/meter.wav"))
    if ($frames.Count -lt 60) { throw 'the meter recorded nothing' }
    # The first half second is the recorder's start. The speech is the louder half of what follows the first 3 s.
    $quiet = Get-Middle ($frames[5..24])
    $played = @($frames[35..($frames.Count - 1)] | Sort-Object -Descending)
    $loud = Get-Middle ($played[0..([int]($played.Count / 3))])
    [pscustomobject]@{ Room = [Math]::Round($quiet, 1); Speech = [Math]::Round($loud, 1); Above = [Math]::Round($loud - $quiet, 1) }
}

# ---- the listening device's screen

# The panel's texts in the languages of the app, as patterns: the device may show any of them.
$strings = @{}
foreach ($file in 'values', 'values-ru', 'values-iw' | ForEach-Object { "$_/strings_voice.xml", "$_/strings_keyboard.xml", "$_/strings_settings_d.xml" }) {
    $xml = [xml](Get-Content (Join-Path ($Res ? $Res : (Join-Path $repo 'app/src/main/res')) $file) -Raw -Encoding utf8)
    foreach ($s in $xml.resources.string) {
        $pattern = [regex]::Escape(($s.InnerText -replace "\\'", "'" -replace '\\"', '"' -replace '%1\$[sd]', "`u{1}")).Replace("`u{1}", '.*')
        $strings[$s.name] = @($strings[$s.name]) + "^$pattern`$" | Where-Object { $_ }
    }
}
function Test-Says([string]$text, [string]$name) { foreach ($p in $strings[$name]) { if ($text -match $p) { return $true } }; $false }

function Get-Screen {
    $xml = $null
    for ($try = 0; $try -lt 5 -and -not $xml; $try++) {
        $raw = (Invoke-On $Listener "uiautomator dump --windows $there/u.xml >/dev/null 2>&1 && cat $there/u.xml && rm $there/u.xml") -join "`n"
        if ($raw -match '<displays') { try { $xml = [xml]$raw.Substring($raw.IndexOf('<?xml')) } catch { } }
    }
    if (-not $xml) { throw 'the screen cannot be read' }
    @($xml.SelectNodes('//window') | ForEach-Object {
        $kind = $_.type
        foreach ($n in $_.SelectNodes('.//node')) {
            if ($n.text -or $n.'content-desc' -or $n.class -like '*EditText') {
                $b = [regex]::Matches($n.bounds, '\d+').Value
                [pscustomobject]@{
                    Text = $n.text; Desc = $n.'content-desc'; Hint = $n.hint; Class = $n.class; Window = $kind; Package = $n.package
                    Empty = $n.text -eq $n.hint; X = ([int]$b[0] + [int]$b[2]) / 2; Y = ([int]$b[1] + [int]$b[3]) / 2
                }
            }
        }
    })
}

function Tap($node) { Invoke-On $Listener "input tap $([int]$node.X) $([int]$node.Y)" | Out-Null }

# The panel's state from a screen: closed, listening, finishing, starting, off, or failed with its text.
function Get-Panel($screen) {
    $ours = @($screen | Where-Object { $_.Package -eq $Package -and $_.Window -eq 'TYPE_INPUT_METHOD' })
    $mic = $ours | Where-Object { (Test-Says $_.Desc 'voice_start') -or (Test-Says $_.Desc 'voice_stop') } | Select-Object -First 1
    $state = 'closed'; $status = ''; $words = ''
    foreach ($n in $ours | Where-Object Text) {
        $found = switch ($true) {
            (Test-Says $n.Text 'voice_listening') { 'listening'; break }
            (Test-Says $n.Text 'voice_finishing') { 'finishing'; break }
            (Test-Says $n.Text 'voice_starting') { 'starting'; break }
            (Test-Says $n.Text 'voice_tap_to_speak') { 'off'; break }
        }
        if ($found) { $state = $found; $status = $n.Text }
    }
    # Failed is what one of the panel's messages says, and nothing else: the keyboard has texts of its own (a clip's chip).
    if ($state -eq 'closed') {
        $why = $ours | Where-Object { $n = $_; $n.Text -and ($strings.Keys | Where-Object { $_ -like 'voice_*' -and $_ -notin 'voice_on_phone_note', 'voice_online_note' -and (Test-Says $n.Text $_) }) } | Select-Object -First 1
        if ($why) { $state = 'failed'; $status = $why.Text }
    }
    if ($state -in 'listening', 'finishing') {
        # the words are the panel's text under its status
        $words = ($ours | Where-Object { $_.Class -like '*TextView' -and $_.Text -and $_.Text -ne $status -and -not (Test-Says $_.Text 'voice_on_phone_note') -and -not (Test-Says $_.Text 'voice_online_note') -and $_.Text.Length -gt 3 } | ForEach-Object Text) -join ' '
    }
    # Who listens, as the panel says it while it does.
    $note = $ours | Where-Object { $_.Text -and (Test-Says $_.Text 'voice_on_phone_note') } | Select-Object -First 1
    if ($note) { $script:named = $note.Text }
    if ($ours | Where-Object { $_.Text -and (Test-Says $_.Text 'voice_cut_short') }) { $script:named += ' CUT-SHORT-SAID' }
    [pscustomobject]@{ State = $state; Status = $status; Words = $words; Mic = $mic }
}

function Get-Field($screen) {
    # The search field stands above the try field, and each word in it builds the page anew, which ends another keyboard's listening.
    $fields = @($screen | Where-Object { $_.Class -like '*EditText' -and $_.Window -eq 'TYPE_APPLICATION' })
    $f = @($fields | Where-Object { Test-Says $_.Hint 'home_try_hint' }) + $fields | Select-Object -First 1
    # Google voice typing on a wide screen covers the app with a field of its own.
    if (-not $f) { $f = $screen | Where-Object Class -like '*EditText' | Select-Object -First 1 }
    if (-not $f) { throw 'the try field is not on the screen' }
    $f
}

# Who has recorded since the listening began: our own recognition records as our package, the device's recognizer
# as another one. From the log of recording events in "dumpsys audio".
function Get-RecordEvents {
    @((Invoke-On $Listener 'dumpsys audio') | Where-Object { $_ -match 'rec (start|update|stop).*src:(VOICE_RECOGNITION|MIC|DEFAULT|VOICE_COMMUNICATION|UNPROCESSED) ' } | ForEach-Object { "$_".Trim() })
}

function Open-Field {
    Invoke-On $Listener "am start -n $Package/com.github.dm17ryk.smartaikeyboard.settings.SettingsActivity" | Out-Null
    Start-Sleep -Seconds 2
    for ($try = 0; $try -lt 4; $try++) {
        $screen = Get-Screen
        if ($screen | Where-Object { $_.Window -eq 'TYPE_INPUT_METHOD' -and $_.Package -eq $imePackage }) { return }
        Tap (Get-Field $screen)
        Start-Sleep -Seconds 2
    }
    throw 'the keyboard did not come up in the try field'
}

# The keyboard's language: its name is on the space bar; a swipe along it goes to the next one.
function Set-Language {
    $wanted = [Globalization.CultureInfo]::GetCultureInfo($Language).NativeName -replace ' \(.*$', ''
    for ($try = 0; $try -lt 8; $try++) {
        $screen = Get-Screen
        if ((Get-Panel $screen).State -ne 'closed') {
            $abc = $screen | Where-Object { $_.Package -eq $Package -and $_.Text -eq 'ABC' } | Select-Object -First 1
            if ($abc) { Tap $abc; Start-Sleep -Seconds 1; continue }
        }
        $keys = @($screen | Where-Object { $_.Window -eq 'TYPE_INPUT_METHOD' -and $_.Text })
        if ($keys | Where-Object { $_.Text -ieq $wanted }) { return }
        $space = $screen | Where-Object { $_.Window -eq 'TYPE_INPUT_METHOD' -and $_.Desc -match ', ' -and $_.Class -like '*FrameLayout' -and $_.Y -gt 600 } | Select-Object -Last 1
        if (-not $space) { Open-Field; continue }
        Invoke-On $Listener "input swipe $([int]$space.X + 100) $([int]$space.Y) $([int]$space.X - 100) $([int]$space.Y) 150" | Out-Null
        Start-Sleep -Seconds 1
    }
    throw "the keyboard has no $wanted"
}

# own (gigaam, or tiny with the GigaAM folder put aside) or the device's recognizer. The process is new after it.
function Set-Recognizer([string]$which) {
    $own = if ($which -eq 'phone') { 'false' } else { 'true' }
    $script = @'
f=shared_prefs/voice_typing.xml
sed -i '/own_engine/d' $f
sed -i "s#</map>#    <boolean name=\"own_engine\" value=\"$1\" />\n</map>#" $f
m=no_backup/own_speech
if [ "$2" = tiny ]; then
    if [ -d $m/gigaam-v4 ]; then mv $m/gigaam-v4 $m/gigaam-v4.aside; fi
elif [ -d $m/gigaam-v4.aside ]; then mv $m/gigaam-v4.aside $m/gigaam-v4
fi
'@
    [IO.File]::WriteAllText("$Out/set.sh", $script.Replace("`r`n", "`n") + "`n")
    Send-To $Listener @("$Out/set.sh") "$there/set.sh"
    Invoke-On $Listener "chmod 755 $there; chmod 644 $there/set.sh; am force-stop $Package; run-as $Package sh $there/set.sh $own $which; ime set $ime" | Out-Null
    Start-Sleep -Seconds 2
    $prefs = (Invoke-On $Listener "run-as $Package cat shared_prefs/voice_typing.xml") -join "`n"
    if ($prefs -notmatch "own_engine`" value=`"$own`"") { throw "the recognizer could not be chosen: $prefs" }
}

# Returns the screen as it is when the field is empty.
function Clear-Field($screen) {
    if (-not $screen) { $screen = Get-Screen }
    $f = Get-Field $screen
    if (-not $f.Empty -and $f.Text) {
        Tap $f
        Invoke-On $Listener 'input keycombination 113 29; input keyevent 67' | Out-Null
        $screen = Get-Screen
    }
    $screen
}

# The microphone of the voice panel, opening the panel first.
function Start-Listening {
    $screen = Get-Screen
    $panel = Get-Panel $screen
    if ($panel.State -eq 'closed') {
        # On the bar when it is pinned there; else among all tools.
        foreach ($name in 'tool_voice', 'toolbar_show_desc', 'toolbar_all_desc', 'tool_voice') {
            $open = $screen | Where-Object { $_.Window -eq 'TYPE_INPUT_METHOD' -and (Test-Says $_.Desc $name) } | Select-Object -First 1
            if (-not $open) { continue }
            Tap $open
            if ($name -eq 'tool_voice') { return }
            Start-Sleep -Milliseconds 700
            $screen = Get-Screen
        }
        throw 'Voice typing is not among the tools'
    } elseif ($panel.State -ne 'listening') {
        Tap $panel.Mic
    }
}

# How far a device's clock is ahead of this PC's, in seconds.
function Get-Ahead([string]$serial) {
    $a = [DateTimeOffset]::Now.ToUnixTimeMilliseconds()
    $there = [long](Invoke-On $serial 'date +%s%3N' | Select-Object -Last 1)
    $b = [DateTimeOffset]::Now.ToUnixTimeMilliseconds()
    ($there - ($a + $b) / 2) / 1000.0
}

# When a recording event of "dumpsys audio" was, in seconds of this PC's clock.
function Get-EventTime([string]$line, [double]$ahead) {
    $m = [regex]::Match($line, '^(\d\d-\d\d \d\d:\d\d:\d\d):(\d{3})')
    $at = [datetime]::ParseExact("$((Get-Date).Year)-$($m.Groups[1].Value).$($m.Groups[2].Value)", 'yyyy-MM-dd HH:mm:ss.fff', $null)
    [DateTimeOffset]::new($at).ToUnixTimeMilliseconds() / 1000.0 - $ahead
}

# The microphone opened: a recording that was not there before. Null after so many seconds.
function Wait-Recording($known, [int]$seconds) {
    $until = (Get-Date).AddSeconds($seconds)
    do {
        $new = @(Get-RecordEvents | Where-Object { $known -notcontains $_ -and $_ -match 'rec (start|update)' -and $_ -notmatch 'HOTWORD' })
        if ($new) { return $new }
    } while ((Get-Date) -lt $until)
}

function Wait-Panel([string[]]$states, [int]$seconds) {
    $until = (Get-Date).AddSeconds($seconds)
    do {
        $screen = Get-Screen
        $panel = Get-Panel $screen
        if ($panel.State -in $states) { break }
    } while ((Get-Date) -lt $until)
    $panel | Add-Member -NotePropertyName Screen -NotePropertyValue $screen -PassThru
}

# The lines about voice of the app's debug log: times and error codes, never a text. Empty without Debug mode.
function Get-VoiceLines { @(Invoke-On $Listener "run-as $Package sh -c 'cat files/debug/pending/* 2>/dev/null' | grep -a voice") }

# ---- the other keyboards

$others = @{
    gboard  = @{ Ime = 'com.google.android.inputmethod.latin/com.android.inputmethod.latin.LatinIME'; Records = 'com.google.android.inputmethod.latin' }
    samsung = @{ Ime = 'com.samsung.android.honeyboard/.service.HoneyBoardService'; Records = 'com.google.android.tts' }
}
if ($Keyboard -ne 'ours') { $ime = $others[$Keyboard].Ime }
$imePackage = $ime -replace '/.*$', ''
$model = if ($Keyboard -eq 'ours') { $Recognizer } else { $Keyboard }
# The language's name on the space bar, and in Gboard's list of languages.
$spaceNames = @{
    gboard  = @{ en = 'English'; ru = 'Русский'; he = 'עברית' }
    samsung = @{ en = 'English (US)'; ru = 'Русский'; he = 'עברית' }
}
$gboardEntries = @{ en = 'English (US)'; ru = 'Русский (Россия)'; he = 'עברית' }
# Gboard's own window speaks the language of the keyboard.
$gboardStart = 'Use voice typing', 'Включить голосовой ввод', 'שימוש בהכתבה בקול'
$gboardStop = 'Stop voice typing', 'Завершить голосовой ввод', 'הפסקת ההכתבה בקול'

function Get-DefaultIme { (Invoke-On $Listener 'settings get secure default_input_method') -join '' }

# The language the keyboard says it is in: the text of its space bar.
function Get-Shown($screen) {
    if ($Keyboard -eq 'ours') {
        $wanted = [Globalization.CultureInfo]::GetCultureInfo($Language).NativeName -replace ' \(.*$', ''
        return $screen | Where-Object { $_.Window -eq 'TYPE_INPUT_METHOD' -and $_.Text -ieq $wanted } | Select-Object -First 1 -ExpandProperty Text
    }
    # Samsung's is the key's text, Gboard's its description.
    foreach ($n in $screen | Where-Object Package -eq $imePackage) {
        foreach ($said in $n.Text, $n.Desc) { if ($said -cin @($spaceNames[$Keyboard].Values)) { return $said } }
    }
}

function Set-OtherLanguage {
    $wanted = $spaceNames[$Keyboard][$Language]
    for ($try = 0; $try -lt 6; $try++) {
        $screen = Get-Screen
        $shown = Get-Shown $screen
        if ($shown -ceq $wanted) { return $screen }
        if (-not $shown) { Open-Field; Start-Sleep -Seconds 1; continue }
        if ($Keyboard -eq 'samsung') {
            $next = $screen | Where-Object { $_.Package -eq $imePackage -and $_.Desc -match '^Change to ' } | Select-Object -First 1
            if ($next) { Tap $next; Start-Sleep -Seconds 2 }
        } else {
            $space = $screen | Where-Object { $_.Package -eq $imePackage -and ($_.Text -ceq $shown -or $_.Desc -ceq $shown) } | Select-Object -First 1
            Invoke-On $Listener "input swipe $([int]$space.X) $([int]$space.Y) $([int]$space.X) $([int]$space.Y) 900" | Out-Null
            Start-Sleep -Seconds 2
            $entry = Get-Screen | Where-Object { $_.Text -ceq $gboardEntries[$Language] } | Select-Object -First 1
            if ($entry) { Tap $entry; Start-Sleep -Seconds 2 }
        }
    }
    throw "$Keyboard does not show $wanted on its space bar"
}

# The microphone key, and the key that stops a listening that still runs.
function Get-Mic($screen) {
    if ($Keyboard -eq 'gboard') { return $screen | Where-Object { $_.Package -eq $imePackage -and $_.Desc -cin $gboardStart } | Select-Object -First 1 }
    # Samsung's key for voice input sits on the navigation bar.
    $screen | Where-Object { $_.Desc -match 'Google Voice Typing' } | Select-Object -First 1
}
function Get-Stop($screen) {
    if ($Keyboard -eq 'gboard') { return $screen | Where-Object { $_.Package -eq $imePackage -and $_.Desc -cin $gboardStop } | Select-Object -First 1 }
    $screen | Where-Object { $_.Desc -ceq 'Tap to pause' } | Select-Object -First 1
}

# What the field shows, '' for its hint.
function Get-Text($screen) {
    $f = Get-Field $screen
    if ($f.Empty -or $f.Text -ceq 'Try typing here') { '' } else { "$($f.Text)".Trim() }
}

# Google voice typing is a keyboard of its own: back to Samsung's.
function Close-Voice {
    if ($Keyboard -ne 'samsung') { return }
    for ($try = 0; $try -lt 3 -and (Get-DefaultIme) -ne $ime; $try++) {
        $back = Get-Screen | Where-Object { $_.Desc -ceq 'Keyboard input' } | Select-Object -First 1
        if ($back) { Tap $back } else { Invoke-On $Listener 'input keyevent 4' | Out-Null }
        Start-Sleep -Seconds 2
    }
}

# ---- the run

$list = Get-ChildItem $Sentences -Filter "$Language*.json" | Select-Object -First 1
if (-not $list) { throw "no $Language*.json in $Sentences" }
$all = @(Get-Content $list.FullName -Raw -Encoding utf8 | ConvertFrom-Json |
    Where-Object { (-not $_.set -or $_.set -eq 'main') -and $_.dur -gt 3 -and $_.dur -lt $MaxSeconds })
# Spread over the set, women and men in turn where the set has both.
$byVoice = @($all | Group-Object g | ForEach-Object {
    $group = @($_.Group); $step = [Math]::Max(1, [Math]::Floor($group.Count / $Count))
    , @(for ($i = 0; $i -lt $group.Count -and $i / $step -lt $Count; $i += $step) { $group[$i] })
})
$chosen = @(for ($i = 0; $i -lt $Count; $i++) { foreach ($group in $byVoice) { if ($i -lt $group.Count) { $group[$i] } } }) | Select-Object -First $Count
if ($From -ge 0) { $chosen = @($all | Select-Object -Skip $From -First $Count) }
if (-not $chosen) { throw "nothing to play in $($list.FullName)" }
$voices = @($chosen | Group-Object g | Sort-Object Name | ForEach-Object { "$(if ($_.Name) { $_.Name.ToLowerInvariant() } else { 'unknown' }) $($_.Count)" }) -join ', '
$name = "$Language-$model-$Case"
$level = @{ quiet = 7; loud = 15 }[$Case] ?? $Volume
$before = if ($RestoreVolume -ge 0) { $RestoreVolume } else {
    [regex]::Match((Invoke-On $Speaker 'dumpsys audio') -join "`n", '(?s)STREAM_MUSIC:.*?streamVolume:(\d+)').Groups[1].Value
}
if ("$before" -eq '') { throw "the volume of $Speaker cannot be read" }
# On a small device the keyboard takes another model than GigaAM, while the run without air would still use it.
if ($Keyboard -eq 'ours' -and $Recognizer -eq 'gigaam') {
    $kb = [long][regex]::Match((Invoke-On $Listener 'cat /proc/meminfo') -join "`n", 'MemTotal:\s+(\d+)').Groups[1].Value
    if ($kb / 1024 -lt 3000 -or "$(Invoke-On $Listener 'getprop ro.config.low_ram')".Trim() -eq 'true') { throw "$Listener is too small for GigaAM: use -Recognizer tiny" }
}
$listenerAhead = Get-Ahead $Listener
$speakerAhead = Get-Ahead $Speaker
$build = (Invoke-On $Listener "dumpsys package $Package" | Select-String 'versionName=(\S+)').Matches[0].Groups[1].Value
$wavs = "$Out/wav"
New-Item -ItemType Directory -Force $wavs | Out-Null
foreach ($s in $chosen) {
    $file = "$wavs/$(Split-Path $s.f -Leaf)"
    # Every run anew: another list may have a file of the same name.
    Write-Wav $file (Set-Level (Read-Wav $s.f))
}
$files = @($chosen | ForEach-Object { Split-Path $_.f -Leaf })

Build-Programs
$rows = [System.Collections.Generic.List[object]]::new()
try {
    Invoke-On $Speaker "mkdir -p $there" | Out-Null
    Invoke-On $Listener "mkdir -p $there/wav" | Out-Null
    Send-To $Speaker @("$built/player.zip") "$there/player.zip"
    Send-To $Speaker @($files | ForEach-Object { "$wavs/$_" }) "$there/"
    Send-To $Listener @("$built/player.zip") "$there/player.zip"
    Invoke-On $Listener "chmod 755 $there; chmod 644 $there/player.zip" | Out-Null
    Invoke-On $Speaker "cmd media_session volume --stream 3 --set $level" | Out-Null

    if (-not $NoFile -and $Keyboard -eq 'ours' -and $Recognizer -ne 'phone') {
        Send-To $Listener @("$built/texts.zip") "$there/texts.zip"
        Send-To $Listener @($files | ForEach-Object { "$wavs/$_" }) "$there/wav/"
        Invoke-On $Listener "chmod 755 $there $there/wav; chmod 644 $there/texts.zip $there/wav/*" | Out-Null
        $apk = Invoke-On $Listener "pm path $Package" | ForEach-Object { "$_".Trim() -replace '^package:', '' } | Where-Object { $_ -like '*/base.apk' } | Select-Object -First 1
        $dir = $apk.Substring(0, $apk.LastIndexOf('/'))
        $native = "$dir/lib/arm64:$apk!/lib/arm64-v8a"
        $said = Invoke-On $Listener "run-as $Package sh -c 'CLASSPATH=$there/texts.zip:$apk app_process -Djava.library.path=$native / com.github.dm17ryk.smartaikeyboard.voice.own.AirTextsKt $Recognizer $Language /data/data/$Package/no_backup/own_speech $there/wav 2>&1'"
        $said | Set-Content "$Out/$name.file.tsv" -Encoding utf8
    }
    $withoutAir = @{}
    # Only what this run made: an older file in the folder may be of another build.
    if (-not $NoFile -and $Keyboard -eq 'ours' -and $Recognizer -ne 'phone') {
        foreach ($l in Get-Content "$Out/$name.file.tsv" -Encoding utf8) { $p = $l -split "`t"; if ($p.Count -ge 2) { $withoutAir[$p[0]] = $p[1] } }
    }

    if ($Keyboard -eq 'ours') { Set-Recognizer $Recognizer }
    else {
        Invoke-On $Listener "ime enable $ime; ime set $ime" | Out-Null
        if ((Get-DefaultIme) -ne $ime) { throw "$Keyboard cannot be chosen" }
    }
    $first = Read-Wav "$wavs/$($files[0])"
    Write-Wav "$Out/level.wav" $first[0..([Math]::Min($first.Length, 16000 * 6) - 1)]
    Send-To $Speaker @("$Out/level.wav") "$there/level.wav"
    if ([double]::IsNaN($Room)) {
        $loudness = Measure-Room @('level.wav')
        "$name : room $($loudness.Room) dBFS, speech $($loudness.Speech) dBFS, $($loudness.Above) dB above, volume $level"
    } else { $loudness = [pscustomobject]@{ Above = $Room } }
    Open-Field
    $nr = 0
    foreach ($s in $chosen) {
        $nr++
        $file = Split-Path $s.f -Leaf
        if ($Case -eq 'fresh') {
            Invoke-On $Listener "am force-stop $Package; ime set $ime" | Out-Null
            Open-Field
        }
        $turns = if ($Case -eq 'again') { 2 } else { 1 }
        for ($turn = 1; $turn -le $turns; $turn++) {
            $screen = $null
            if ($Keyboard -eq 'ours') { Set-Language } else { $screen = Set-OtherLanguage }
            if ($turn -eq 1) { $screen = Clear-Field $screen } elseif (-not $screen) { $screen = Get-Screen }
            $row = [ordered]@{ Nr = $nr; Turn = $turn; File = $file; Keyboard = ''; Recorder = ''; Silenced = $false; State = ''; Message = ''; StartS = $null; SaidListening = $false; Shown = ''; Window = ''; KeyboardAfter = ''; ShownAfter = ''; Above = $loudness.Above; FirstS = $null; LastS = $null; Text = ''; Right = $s.raw }
            $script:named = ''; $stopped = $false
            $logged = @(Get-VoiceLines)
            $row.Keyboard = Get-DefaultIme
            $row.Shown = Get-Shown $screen
            $f = Get-Field $screen
            $old = if ($f.Empty) { '' } else { $f.Text }
            $recorded = Get-RecordEvents
            # The player is loaded before the microphone is tapped: listening ends after 5 s without speech.
            $play = $null
            if ($Case -ne 'room') {
                $cut = if ($Case -eq 'pause') { " $([Math]::Round($s.dur / 2, 1).ToString([Globalization.CultureInfo]::InvariantCulture)) 3000" } else { '' }
                $start = [Diagnostics.ProcessStartInfo]::new($Adb, "-s $Speaker shell `"WAIT=1 CLASSPATH=$there/player.zip app_process / AirPlayer $there/$file 1$cut`"")
                $start.RedirectStandardInput = $true; $start.RedirectStandardOutput = $true; $start.UseShellExecute = $false
                $play = [Diagnostics.Process]::Start($start)
                if ($play.StandardOutput.ReadLine() -ne 'READY') { throw 'the speaker is not ready' }
            }
            if ($Keyboard -eq 'ours') { Start-Listening }
            else {
                $mic = Get-Mic $screen
                if (-not $mic) { throw "$Keyboard shows no microphone key" }
                Tap $mic
            }
            # The panel says "Listening" when the microphone has opened, and reading the screen takes seconds: the
            # sound starts as soon as the recording is seen, and the panel is looked at while it plays.
            $rec = @(Wait-Recording $recorded 20)
            if (-not $rec) {
                $panel = Get-Panel (Get-Screen)
                $row.State = "did not listen: $($panel.State)"; $row.Message = $panel.Status
                if ($Keyboard -ne 'ours') { $row.State = 'did not listen' }
            } else {
                if ($play) {
                    Assert-Daytime
                    $play.StandardInput.WriteLine(''); $play.StandardInput.Flush()
                    $played = [Diagnostics.Stopwatch]::StartNew()
                    $began = $play.StandardOutput.ReadLine() -replace '^PLAY ', ''
                    # From the microphone's opening to the first sample, both on this PC's clock; half a second of it is silence.
                    $row.StartS = [Math]::Round(([long]$began / 1000.0 - $speakerAhead) - (Get-EventTime $rec[0] $listenerAhead) + 0.5, 1)
                }
                $row.Recorder = (@($rec | ForEach-Object { [regex]::Match($_, 'pack:([\w.]+)').Groups[1].Value }) | Sort-Object -Unique) -join ','
                $row.Silenced = [bool]($rec | Where-Object { $_ -match '(?<!not )silenced' })
                if ($Keyboard -ne 'ours') {
                    $last = ''; $lastAt = 0.0; $after = $null
                    if (-not $play) { $played = [Diagnostics.Stopwatch]::StartNew() }
                    while ($true) {
                        if (-not $after -and (-not $play -or $play.HasExited)) { $after = [Diagnostics.Stopwatch]::StartNew(); $lastAt = 0.0 }
                        $screen = Get-Screen
                        $text = Get-Text $screen
                        $listening = [bool](Get-Stop $screen)
                        if ($listening) { $row.SaidListening = $true }
                        # Gboard writes the language it listens in on its microphone.
                        $badge = $screen | Where-Object { $_.Package -eq $imePackage -and $_.Desc -cin 'EN', 'RU', 'HE' } | Select-Object -First 1
                        if ($badge) { $row.Window = $badge.Desc }
                        if ($null -eq $row.FirstS -and $text) { $row.FirstS = [Math]::Round($played.Elapsed.TotalSeconds - 0.5, 1) }
                        if ($text -cne $last) { $last = $text; $lastAt = if ($after) { $after.Elapsed.TotalSeconds } else { 0.0 } }
                        if (-not $after -and -not $listening -and -not $row.Message) { $row.Message = "stopped listening $([Math]::Round($played.Elapsed.TotalSeconds - 0.5, 1)) s into the sound" }
                        if ($after -and $after.Elapsed.TotalSeconds -ge 4 -and ($after.Elapsed.TotalSeconds - $lastAt -ge 4 -or $after.Elapsed.TotalSeconds -ge 30)) { break }
                    }
                    if ($play -and $play.StandardOutput.ReadToEnd() -notmatch 'DONE') { $row.Message = "the speaker did not play; $($row.Message)" }
                    if ($last) { $row.LastS = [Math]::Round($lastAt, 1) }
                    $stop = Get-Stop (Get-Screen)
                    $row.State = if ($stop) { Tap $stop; Start-Sleep -Seconds 2; 'stopped by a tap' } else { 'stopped by itself' }
                } elseif ($Case -eq 'room') {
                    $until = (Get-Date).AddSeconds(15)
                    do { $p = Get-Panel (Get-Screen) } while ($p.State -in 'listening', 'finishing' -and (Get-Date) -lt $until)
                    if ($p.State -eq 'listening') { Tap $p.Mic; $p = Wait-Panel @('off', 'failed', 'closed') 30 }
                    $row.State = $p.State
                    if ($p.State -eq 'failed') { $row.Message = $p.Status }
                } else {
                while (-not $play.HasExited) {
                    $p = Get-Panel (Get-Screen)
                    if ($null -eq $row.FirstS -and $p.Words) { $row.FirstS = [Math]::Round($played.Elapsed.TotalSeconds - 0.5, 1) }
                    if ($p.State -eq 'listening') { $row.SaidListening = $true }
                    if ($p.State -in 'failed', 'off', 'closed') { $row.Message = "ended during the sound: $($p.Status)"; break }
                    if ($StopAfter -and $played.Elapsed.TotalSeconds -ge $StopAfter + 0.5) {
                        Tap $p.Mic; $stopped = $true
                        $row.Message = "Stop tapped $([Math]::Round($played.Elapsed.TotalSeconds - 0.5, 1)) s into the sound"
                        Invoke-On $Speaker 'pkill -f AirPlayer || true' | Out-Null
                        break
                    }
                }
                $play.WaitForExit(30000) | Out-Null
                if ($play.StandardOutput.ReadToEnd() -notmatch 'DONE' -and -not $stopped) { $row.Message = "the speaker did not play; $($row.Message)" }
                # Listening ends by itself after 5 s without speech. The last words are there when the field stops changing.
                $after = [Diagnostics.Stopwatch]::StartNew()
                $seen = @()
                do {
                    $screen = Get-Screen
                    $p = Get-Panel $screen
                    $f = Get-Field $screen
                    $seen += , @($after.Elapsed.TotalSeconds, $(if ($f.Empty) { '' } else { $f.Text }))
                } while ($p.State -in 'listening', 'finishing', 'starting' -and $after.Elapsed.TotalSeconds -lt 30)
                $row.State = $p.State
                if ($p.State -eq 'failed') { $row.Message = $p.Status }
                if ($p.State -in 'listening', 'finishing', 'starting') {
                    $row.Message = "still $($p.State) 30 s after the sound"
                    Tap $p.Mic
                }
                $last = $seen[-1][1]
                if ($last) { $row.LastS = [Math]::Round(($seen | Where-Object { $_[1] -ceq $last } | Select-Object -First 1)[0], 1) }
                }
            }
            if ($play -and -not $play.HasExited) { $play.Kill() }
            if ($Keyboard -ne 'ours') { Close-Voice }
            $screen = Get-Screen
            $now = Get-Field $screen
            $row.Text = if ($now.Empty -or $now.Text -ceq 'Try typing here') { '' } elseif ($turn -gt 1 -and $old -and $now.Text.StartsWith($old)) { $now.Text.Substring($old.Length).Trim() } else { "$($now.Text)".Trim() }
            if (-not $row.Text -and $Case -ne 'room') { $row.Message = "NOTHING WRITTEN. $($row.Message)" }
            # What is said about the sound that was not played: any word is a wrong one.
            $lines = Get-VoiceLines
            $lines | Where-Object { $logged -notcontains $_ } | Add-Content "$Out/$name.voice.log" -Encoding utf8
            $w = if ($Case -eq 'room') { [pscustomobject]@{ Wrong = (Get-Words $row.Text).Count; Of = 0 } } else { Get-Wrong $s.raw $row.Text }
            $row.Wrong = $w.Wrong; $row.Words = $w.Of
            $row.HasNumber = Test-HasNumber $s.raw
            $row.Dots = $row.Text -match '[.?!…]'; $row.Commas = $row.Text -match ','; $row.Capitals = $row.Text -cmatch '\p{Lu}'
            # The keyboard and its language, after as before.
            if ($Keyboard -eq 'ours') {
                $screen = Get-Screen
                $abc = $screen | Where-Object { $_.Package -eq $Package -and $_.Text -eq 'ABC' } | Select-Object -First 1
                if ((Get-Panel $screen).State -ne 'closed' -and $abc) { Tap $abc; Start-Sleep -Seconds 1 }
            }
            $row.KeyboardAfter = Get-DefaultIme
            $row.ShownAfter = Get-Shown $(if ($Keyboard -eq 'ours') { Get-Screen } else { $screen })
            $expected = if ($Keyboard -eq 'ours') { if ($Recognizer -ne 'phone') { $Package } } else { $others[$Keyboard].Records }
            if ($expected -and $row.Recorder -and $row.Recorder -ne $expected) { $row.Message = "ANOTHER RECORDED. $($row.Message)" }
            if ($row.Keyboard -ne $ime -or $row.KeyboardAfter -ne $ime -or -not $row.Shown -or $row.Shown -cne $row.ShownAfter) { $row.Message = "KEYBOARD OR LANGUAGE CHANGED. $($row.Message)" }
            if ($withoutAir.ContainsKey($file)) { $row.FileWrong = (Get-Wrong $s.raw $withoutAir[$file]).Wrong }
            # Only a part was played before Stop: the whole sentence is not what to count against.
            if ($stopped) { $row.Wrong = $null; $row.Words = $null; $row.FileWrong = $null }
            $rows.Add([pscustomobject]$row)
            "$name $nr/$($chosen.Count) turn $turn : $($row.Recorder) silenced=$($row.Silenced) $($row.State) wrong $($row.Wrong)/$($row.Words) file $($row.FileWrong) sound $($row.StartS) s after the mic $($row.Message) [$script:named]"
        }
    }
} finally {
    # As it was: own recognition on, the GigaAM model in its place.
    if ($Keyboard -eq 'ours') { Set-Recognizer 'gigaam' } else { Close-Voice }
    Invoke-On $Speaker "cmd media_session volume --stream 3 --set $before; rm -r $there" | Out-Null
    Invoke-On $Listener "rm -r $there" | Out-Null
    $rows | ConvertTo-Json | Set-Content "$Out/$name.json" -Encoding utf8
}

# ---- the table's line
$words = ($rows | Measure-Object Words -Sum).Sum
$percent = { param($sum, $of) if ($of) { '{0:0.0} %' -f (100.0 * $sum / $of) } else { '-' } }
$middle = { param($values) $v = @($values | Where-Object { $null -ne $_ }); if ($v) { "$(Get-Middle $v) s" } else { '-' } }
$file = @($rows | Where-Object { $null -ne $_.FileWrong })
$air = & $percent (($rows | Measure-Object Wrong -Sum).Sum) $words
$withoutAirText = & $percent (($file | Measure-Object FileWrong -Sum).Sum) (($file | Measure-Object Words -Sum).Sum)
if ($Case -eq 'room') { $air = "$(($rows | Measure-Object Wrong -Sum).Sum) words written"; $withoutAirText = '-' }
$nothing = @($rows | Where-Object { -not $_.Text }).Count
$who = (@($rows.Recorder | Where-Object { $_ } | Sort-Object -Unique) -join ' ') + $(if ($rows | Where-Object Silenced) { ' SILENCED' })
$line = '| {0} | {1} | {2} | {3} | {4} | {5} | {6} | {7} | {8} | {9} | {10} |' -f $Language, $model, $Case, $rows.Count,
    $air, $withoutAirText, $nothing, (& $middle $rows.FirstS), (& $middle $rows.LastS), $loudness.Above, $who
$line | Add-Content "$Out/table.md" -Encoding utf8
$kept = "$Out/results.tsv"
if (-not (Test-Path $kept)) { "date`tbuild`tmodel`tlanguage`tcase`trecordings`tspeakers`twrong over the air`twrong from the file`tnothing written`tdB above the room`tvolume`trecorder" | Set-Content $kept -Encoding utf8 }
(@((Get-Date -Format 'yyyy-MM-dd HH:mm'), $build, $model, $Language, $Case, $rows.Count, $voices, $air, $withoutAirText, $nothing, $loudness.Above, $level, $who) -join "`t") | Add-Content $kept -Encoding utf8
$line
