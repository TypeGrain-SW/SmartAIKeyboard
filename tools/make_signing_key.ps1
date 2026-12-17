<#
.SYNOPSIS
    Makes Typegrain's own app signing key (#454) and, if asked, stores it in the repository's secrets.

.DESCRIPTION
    One key signs both the GitHub release APK and the Play bundle, and Play App Signing gets the same
    key ("use my own key"), so an install from either place updates the other.

    The script:
      1. makes a new keystore with keytool: RSA 4096, valid for 10950 days (30 years), the alias you
         choose, in a folder OUTSIDE this repository. It asks for the password and never shows it;
      2. prints the certificate's SHA-256 fingerprint (public: anyone can read it from an APK);
      3. if you agree, sets the four secrets release.yml reads in the environment release (#456), with
         `gh secret set --env release`, each value written to its standard input without a newline:
         never on a command line or in the shell's history:
           SIGNING_KEYSTORE_FILE   the keystore file in base64, one line
                                   (release.yml decodes it with `base64 --decode` into release.jks)
           SIGNING_STORE_PASSWORD  the keystore password
           SIGNING_KEY_ALIAS       the alias
           SIGNING_KEY_PASSWORD    the key password (the same as the store's: a PKCS12 keystore has one)
         The environment must exist first (docs/play-listing/console-checklist.md, "The move to the
         new app id");
      4. if you agree, sets the repository variable MOVE_TO_CERTS to the certificate's SHA-256, which
         bridge-release.yml pins in the old app's last release (public, not a secret);
      5. prints the Play App Signing steps (PEPK export) and the backup reminder.

    PowerShell 7 (pwsh) only. The password must be printable ASCII: keytool, Gradle and gh then all
    read the same bytes.

    Run it on your own PC, in a PowerShell window you type in:
      pwsh -File tools/make_signing_key.ps1
      pwsh -File tools/make_signing_key.ps1 -KeystorePath D:\keys\typegrain-release.jks -Alias typegrain

    Nothing is written to the repository, and no password is printed or logged.

.PARAMETER KeystorePath
    Where the new keystore goes; must be outside the repository and must not exist yet.
    Default: <your home>\typegrain-keys\typegrain-release.jks

.PARAMETER Alias
    The key's alias. Asked for when not given.

.PARAMETER DName
    The certificate's subject. Default: CN=Typegrain, O=TypeGrain-SW

.PARAMETER Repo
    The repository whose secrets are set. Default: TypeGrain-SW/SmartAIKeyboard
#>
#Requires -Version 7.0
[CmdletBinding()]
param(
    [string]$KeystorePath = (Join-Path (Join-Path $HOME 'typegrain-keys') 'typegrain-release.jks'),
    [string]$Alias = '',
    [string]$DName = 'CN=Typegrain, O=TypeGrain-SW',
    [string]$Repo = 'TypeGrain-SW/SmartAIKeyboard'
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$KeySize = 4096
$ValidityDays = 10950 # 30 years; Play asks for a key valid past 2033 and recommends 25 years or more
$MinPasswordLength = 12
$RepoRoot = Split-Path -Parent $PSScriptRoot

function Find-Keytool {
    $candidates = @()
    if ($env:JAVA_HOME) { $candidates += Join-Path $env:JAVA_HOME 'bin\keytool.exe' }
    $onPath = Get-Command keytool -ErrorAction SilentlyContinue
    if ($onPath) { $candidates += $onPath.Source }
    $candidates += 'C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe'
    $candidates += 'C:\Program Files\Android\Android Studio\jre\bin\keytool.exe'
    foreach ($c in $candidates) { if ($c -and (Test-Path -LiteralPath $c)) { return $c } }
    throw 'keytool not found: set JAVA_HOME to a JDK 17+, or put keytool on PATH.'
}

function ConvertTo-PlainText([Security.SecureString]$secure) {
    $ptr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure)
    try { return [Runtime.InteropServices.Marshal]::PtrToStringBSTR($ptr) }
    finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($ptr) }
}

function Read-NewPassword {
    while ($true) {
        $first = Read-Host -AsSecureString "Keystore password (at least $MinPasswordLength characters; not shown)"
        $second = Read-Host -AsSecureString 'The same password again'
        $a = ConvertTo-PlainText $first
        $b = ConvertTo-PlainText $second
        if ($a -ne $b) { Write-Host 'The two passwords differ. Try again.' -ForegroundColor Yellow; continue }
        if ($a.Length -lt $MinPasswordLength) { Write-Host "Too short: use at least $MinPasswordLength characters." -ForegroundColor Yellow; continue }
        # Printable ASCII only: each tool on the way (keytool, gh, Gradle on the runner) reads the same bytes.
        if ($a -notmatch '^[\x21-\x7E]+$') { Write-Host 'Use printable ASCII only: letters, digits and punctuation, no spaces or other alphabets.' -ForegroundColor Yellow; continue }
        return $a
    }
}

function Test-InsideRepo([string]$path) {
    $full = [IO.Path]::GetFullPath($path).TrimEnd('\') + '\'
    $root = [IO.Path]::GetFullPath($RepoRoot).TrimEnd('\') + '\'
    return $full.StartsWith($root, [StringComparison]::OrdinalIgnoreCase)
}

# The certificate's SHA-256 as lowercase hex without colons, read with the password from the environment.
function Get-CertSha256([string]$keytool, [string]$path, [string]$alias) {
    $out = & $keytool -list -v -keystore $path -alias $alias -storepass:env TG_STORE_PASS 2>&1
    if ($LASTEXITCODE -ne 0) { throw 'keytool -list failed: the keystore could not be read.' }
    $line = $out | Where-Object { $_ -match '^\s*SHA256:\s*([0-9A-Fa-f:]+)\s*$' } | Select-Object -First 1
    if (-not $line) { throw 'keytool printed no SHA256 fingerprint.' }
    $null = $line -match '^\s*SHA256:\s*([0-9A-Fa-f:]+)'
    return ($Matches[1] -replace ':', '').ToLowerInvariant()
}

$Environment = 'release'

function Set-EnvSecret([string]$name, [string]$value) {
    # The value goes on standard input, exactly as is: never on a command line, where other programs
    # could read it, and without the newline a PowerShell pipe would add (gh would store it too).
    $start = [Diagnostics.ProcessStartInfo]::new((Get-Command gh).Source)
    foreach ($arg in @('secret', 'set', $name, '--env', $Environment, '--repo', $Repo)) { $start.ArgumentList.Add($arg) }
    $start.UseShellExecute = $false
    $start.RedirectStandardInput = $true
    $start.StandardInputEncoding = [Text.UTF8Encoding]::new($false)
    $process = [Diagnostics.Process]::Start($start)
    try {
        $process.StandardInput.Write($value)
        $process.StandardInput.Close()
        $process.WaitForExit()
        if ($process.ExitCode -ne 0) { throw "gh secret set $name failed." }
    } finally { $process.Dispose() }
    Write-Host "  set $name (environment $Environment)"
}

# ---------------------------------------------------------------- the key

$keytool = Find-Keytool
$KeystorePath = [IO.Path]::GetFullPath($KeystorePath)
if (Test-InsideRepo $KeystorePath) { throw "The keystore must be outside the repository ($RepoRoot)." }
if (Test-Path -LiteralPath $KeystorePath) { throw "$KeystorePath exists already: this script never overwrites a key." }
if (-not $Alias) { $Alias = Read-Host 'Key alias (for example typegrain)' }
if ($Alias -notmatch '^[A-Za-z0-9._-]{1,64}$') { throw 'The alias may use letters, digits, dot, dash and underscore only.' }

$folder = Split-Path -Parent $KeystorePath
if (-not (Test-Path -LiteralPath $folder)) { New-Item -ItemType Directory -Path $folder | Out-Null }

Write-Host "Making $KeystorePath (RSA $KeySize, $ValidityDays days, alias $Alias)"
$password = Read-NewPassword
# keytool reads the password from this environment variable (-storepass:env), so it is never on a
# command line. Removed again in finally.
$env:TG_STORE_PASS = $password
try {
    & $keytool -genkeypair -keystore $KeystorePath -storetype PKCS12 -alias $Alias `
        -keyalg RSA -keysize $KeySize -validity $ValidityDays -dname $DName `
        -storepass:env TG_STORE_PASS -keypass:env TG_STORE_PASS | Out-Null
    if ($LASTEXITCODE -ne 0 -or -not (Test-Path -LiteralPath $KeystorePath)) { throw 'keytool -genkeypair failed.' }
    $sha256 = Get-CertSha256 $keytool $KeystorePath $Alias

    Write-Host ''
    Write-Host 'Keystore made.' -ForegroundColor Green
    Write-Host "  file:                $KeystorePath"
    Write-Host "  alias:               $Alias"
    Write-Host "  certificate SHA-256: $sha256"
    Write-Host '  (public: the move from the old app checks the new app against it, #456)'

    # ------------------------------------------------------------ the secrets

    Write-Host ''
    $answer = Read-Host "Set the secrets SIGNING_KEYSTORE_FILE, SIGNING_STORE_PASSWORD, SIGNING_KEY_ALIAS and SIGNING_KEY_PASSWORD in the environment $Environment of $Repo now? [y/N]"
    if ($answer -match '^(y|yes)$') {
        if (-not (Get-Command gh -ErrorAction SilentlyContinue)) { throw 'gh (GitHub CLI) is not on PATH; set the secrets by hand (see below).' }
        $null = & gh api "repos/$Repo/environments/$Environment" 2>&1
        if ($LASTEXITCODE -ne 0) { throw "$Repo has no environment $Environment (or gh cannot see it): make it first, see docs/play-listing/console-checklist.md." }
        $base64 = [Convert]::ToBase64String([IO.File]::ReadAllBytes($KeystorePath))
        Set-EnvSecret 'SIGNING_KEYSTORE_FILE' $base64
        Set-EnvSecret 'SIGNING_STORE_PASSWORD' $password
        Set-EnvSecret 'SIGNING_KEY_ALIAS' $Alias
        # A PKCS12 keystore has one password, for the store and the key.
        Set-EnvSecret 'SIGNING_KEY_PASSWORD' $password
        $base64 = $null
    } else {
        Write-Host "Not set. To set them later: GitHub > the repository > Settings > Environments > $Environment > Add secret,"
        Write-Host "or run gh secret set NAME --env $Environment --repo $Repo, which asks for the value:"
        Write-Host '  SIGNING_KEYSTORE_FILE   = the keystore in base64, one line; this copies it to the clipboard:'
        Write-Host "                            [Convert]::ToBase64String([IO.File]::ReadAllBytes('$KeystorePath')) | Set-Clipboard"
        Write-Host '  SIGNING_STORE_PASSWORD  = the password you typed'
        Write-Host "  SIGNING_KEY_ALIAS       = $Alias"
        Write-Host '  SIGNING_KEY_PASSWORD    = the same password'
    }

    # ------------------------------------------------------------ the variable

    Write-Host ''
    $answer = Read-Host "Set the repository variable MOVE_TO_CERTS (the certificate's SHA-256, public) in $Repo now? [y/N]"
    if ($answer -match '^(y|yes)$') {
        if (-not (Get-Command gh -ErrorAction SilentlyContinue)) { throw 'gh (GitHub CLI) is not on PATH; set the variable by hand (see below).' }
        # A public value: on the command line is fine.
        & gh variable set MOVE_TO_CERTS --body $sha256 --repo $Repo
        if ($LASTEXITCODE -ne 0) { throw 'gh variable set MOVE_TO_CERTS failed.' }
        Write-Host '  set MOVE_TO_CERTS'
    } else {
        Write-Host "Not set. Later: gh variable set MOVE_TO_CERTS --body $sha256 --repo $Repo"
    }
} finally {
    Remove-Item Env:\TG_STORE_PASS -ErrorAction SilentlyContinue
    $password = $null
}

# ---------------------------------------------------------------- Play App Signing and the backup

$pepkOut = Join-Path $folder 'typegrain-pepk-output.zip'
Write-Host ''
Write-Host 'Play App Signing (when the app is made in Play Console, before the first upload):' -ForegroundColor Cyan
Write-Host '  1. Play Console > the app > Test and release > Setup > App signing (App integrity).'
Write-Host '  2. Choose "Use a different key" / "Export and upload a key from Java keystore".'
Write-Host '  3. Download pepk.jar and the encryption public key (encryption_public_key.pem) it offers.'
Write-Host '  4. Run (it asks for the password itself):'
Write-Host "       java -jar pepk.jar --keystore=`"$KeystorePath`" --alias=$Alias --output=`"$pepkOut`" --include-cert --rsa-aes-encryption --encryption-key-path=encryption_public_key.pem"
Write-Host "  5. Upload $pepkOut, then delete it."
Write-Host '  6. Upload key: optional. Without a separate one, this key is also the upload key, and'
Write-Host '     release.yml signs the bundle with it (Typegrain-<version>-play artifact).'
Write-Host ''
Write-Host 'Keep the key safe:' -ForegroundColor Cyan
Write-Host "  - Copy $KeystorePath and its password to a second place OFFLINE (a USB stick in a drawer,"
Write-Host '    a password manager entry with the file attached). Without the key, no update of the app can'
Write-Host '    ever be published again outside Play, and Play can only reset the upload key.'
Write-Host '  - Never commit it, never paste it or the password into a chat, an issue or a log.'
