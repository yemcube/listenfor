[CmdletBinding()]
param([string] $Serial, [string] $Adb = 'adb', [string] $OutputRoot)
$ErrorActionPreference = 'Stop'
$selector = if ($Serial) {
    if ($Serial -notmatch '^[\w.:\-]+$') { throw 'Invalid device serial.' }
    @('-s', $Serial)
} else { @('-d') }
$package = 'com.littyl.listenfor'
& $Adb @selector shell run-as $package id | Out-Null
if ($LASTEXITCODE) { throw 'Connect and authorize one USB phone with the debug APK installed.' }
$root = if ($OutputRoot) { $OutputRoot } else { Join-Path (Split-Path $PSScriptRoot) 'model\data\real' }
$stamp = Get-Date -Format 'yyyyMMdd-HHmmss-fff'
$destination = Join-Path $root "phone-$stamp"
New-Item -ItemType Directory -Path $destination -Force | Out-Null

# Windows PowerShell redirects native output through text encoding. Stream bytes directly.
function Copy-AdbOutput([string[]] $Arguments, [string] $Name) {
    $info = New-Object System.Diagnostics.ProcessStartInfo
    $info.FileName = (Get-Command $Adb -CommandType Application | Select-Object -First 1).Source
    $info.Arguments = (@($selector) + $Arguments) -join ' '
    $info.UseShellExecute = $false
    $info.CreateNoWindow = $true
    $info.RedirectStandardOutput = $true
    $process = [Diagnostics.Process]::Start($info)
    $part = Join-Path $destination "$Name.part"
    try {
        $stream = [IO.File]::Create($part)
        try { $process.StandardOutput.BaseStream.CopyTo($stream) } finally { $stream.Dispose() }
        $process.WaitForExit()
        if ($process.ExitCode) { throw "adb failed while copying $Name. Partial output is in $part." }
        Move-Item -LiteralPath $part -Destination (Join-Path $destination $Name)
    } finally { $process.Dispose() }
}
Copy-AdbOutput @('exec-out','run-as',$package,'tar','-cf','-','.') 'app-private.tar'
# Offer Room checks as a separate read-only archive as well as the full backup.
& $Adb @selector shell run-as $package test -d files/room-checks
if ($LASTEXITCODE -eq 0) {
    Copy-AdbOutput @('exec-out','run-as',$package,'tar','-cf','-','-C','files/room-checks','.') 'room-checks.tar'
}
Copy-AdbOutput @('logcat','-b','all','-d','-v','threadtime') 'logcat.txt'
Write-Output $destination
