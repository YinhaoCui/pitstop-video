# Builds from a drive letter because the Android tools break on non-ASCII project paths.
# Usage: powershell -File build.ps1 [gradle tasks...]   (default: testParkedDebugUnitTest assembleDebug,
# which builds both flavors: app/build/outputs/apk/{parked,nav}/debug)
# Works from any checkout or git worktree: reuses a drive already mapped to this folder, else maps a free one
# (never a letter that points at another checkout), and writes local.properties when it's missing.
param([Parameter(ValueFromRemainingArguments = $true)][string[]]$Tasks)
$ErrorActionPreference = 'Stop'
if (-not $Tasks) { $Tasks = @('testParkedDebugUnitTest', 'assembleDebug') }
$root = (Resolve-Path $PSScriptRoot).Path.TrimEnd('\')

$props = Join-Path $root 'local.properties'
if (-not (Test-Path $props)) {
    $sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
    if (-not (Test-Path $sdk)) { throw "Android SDK not found; set ANDROID_HOME or create $props" }
    "sdk.dir=$($sdk -replace '\\', '\\' -replace ':', '\:')" | Set-Content -Encoding ascii $props
}

if ($root -cmatch '^[\x00-\x7F]*$') {
    Push-Location $root
    try { & .\gradlew.bat @Tasks; exit $LASTEXITCODE } finally { Pop-Location }
}

# subst prints targets in the console code page (mangling the path), so ask Windows for them in Unicode.
Add-Type -Namespace Pitstop -Name Dos -MemberDefinition @'
[System.Runtime.InteropServices.DllImport("kernel32.dll", CharSet = System.Runtime.InteropServices.CharSet.Unicode)]
public static extern uint QueryDosDevice(string name, System.Text.StringBuilder target, int max);
'@
function Get-SubstTarget([string]$letter) {
    $sb = New-Object System.Text.StringBuilder 1024
    if ([Pitstop.Dos]::QueryDosDevice("${letter}:", $sb, 1024) -eq 0) { return $null }
    $t = $sb.ToString()
    if ($t.StartsWith('\??\')) { $t.Substring(4).TrimEnd('\') } else { $null }
}
$drive = $null
foreach ($l in [char[]](65..90)) { if ((Get-SubstTarget $l) -eq $root) { $drive = "${l}:"; break } }
if (-not $drive) {
    $used = (Get-PSDrive -PSProvider FileSystem).Name + ([char[]](65..90) | Where-Object { Get-SubstTarget $_ })
    $free = 'PONMLKJIHGTSRQ'.ToCharArray() | Where-Object { "$_" -notin $used } | Select-Object -First 1
    if (-not $free) { throw 'No free drive letter to map the project to' }
    $drive = "${free}:"
    subst $drive $root
}
Write-Host "Building from $drive (mapped to this checkout)"
Push-Location "$drive\"
try { & .\gradlew.bat @Tasks; exit $LASTEXITCODE } finally { Pop-Location }
