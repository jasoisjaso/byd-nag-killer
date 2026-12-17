# Nag Killer installer for Windows. Run it by double-clicking install-windows.bat.
# It downloads Google's adb and the latest Nag Killer, finds the car on your Wi-Fi, installs
# the app and sets it up. Everything it downloads goes in a "nag-killer-install" folder next to
# this file, which you can delete afterwards.
#
#   $env:NAGKILLER_APK = "C:\path\naglab.apk"   install this file instead of the latest release
#   $env:NAGKILLER_IP  = "192.168.1.50"         skip the search and use this address
$ErrorActionPreference = "Stop"
$ProgressPreference = "SilentlyContinue"
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
$Repo = "jasoisjaso/byd-nag-killer"
$Pkg = "au.jaso.naglab"
# Where its files go: next to this file, or, when it's run with the one line from the install
# page (no file: irm | iex), a "nag-killer" folder in Downloads. Installer and remover use the
# same place, so the remover's saved copy is found again.
if ($MyInvocation.MyCommand.Path) { $Here = Split-Path -Parent $MyInvocation.MyCommand.Path }
else {
    $Here = Join-Path $env:USERPROFILE "Downloads\nag-killer"
    if (-not (Test-Path (Join-Path $env:USERPROFILE "Downloads"))) { $Here = Join-Path $env:USERPROFILE "nag-killer" }
    New-Item -ItemType Directory -Force -Path $Here | Out-Null
}
$Work = Join-Path $Here "nag-killer-install"
New-Item -ItemType Directory -Force -Path $Work | Out-Null

# Everything this window shows also goes to a log. If it stops, the owner can send that log to
# the developer and gets a code to post (the same collector as the app's car report).
$Log = Join-Path $Work "install-log.txt"
try { Start-Transcript -Path $Log -Force | Out-Null } catch { $Log = $null }
Write-Host "($(Get-Date -Format 'yyyy-MM-dd HH:mm zzz'), Windows $([Environment]::OSVersion.Version), PowerShell $($PSVersionTable.PSVersion), install windows)"

function Send-Log {
    if (-not $Log) { return }
    try { Stop-Transcript | Out-Null } catch { }
    if (-not (Test-Path $Log)) { return }
    Write-Host "Want help? This can send what this window shows to the Nag Killer developer."
    Write-Host "It's only the steps above: the Wi-Fi addresses it tried and what the car answered."
    Write-Host "Your name and folders aren't in it. A copy stays in: $Log"
    $a = ("" + (Read-Host "Send it? Type y and press Enter, or just press Enter to skip")).Trim()
    if ($a -notmatch '^(y|yes)$') { return }
    # The transcript's own header and footer name this computer and its user: left out. Your
    # home folder becomes ~.
    $lines = Get-Content -Path $Log -Encoding UTF8 | Where-Object {
        $_ -notmatch '^\*{10,}$' -and
        $_ -notmatch '^(Windows PowerShell transcript|PowerShell transcript|Start time|End time|Username|RunAs User|Configuration Name|Machine|Host Application|Process ID|PSVersion|PSEdition|GitCommitId|PSCompatibleVersions|BuildVersion|CLRVersion|WSManStackVersion|PSRemotingProtocolVersion|SerializationVersion|OS|Platform|Transcript started)\b'
    }
    $text = ($lines -join "`n").Replace($env:USERPROFILE, "~")
    if ($text.Length -gt 60000) { $text = $text.Substring($text.Length - 60000) }
    $body = @{ report = "Nag Killer car report (installer log: install windows)`n" + $text; app = "installer-windows"; build = ""; car = "" } | ConvertTo-Json -Compress
    try {
        $r = Invoke-RestMethod -Method Post -Uri "https://nag-killer.tbsonline.workers.dev/v1/report" `
            -ContentType "application/json; charset=utf-8" -Body ([Text.Encoding]::UTF8.GetBytes($body)) -TimeoutSec 30
        if ($r.ok -and $r.code) {
            Write-Host ""
            Write-Host "Sent. Your code is  $($r.code)" -ForegroundColor Green
            Write-Host "Post it in a new issue (https://github.com/$Repo/issues) or reply with it where you asked for help."
            Write-Host ""
        } else { Write-Host "Couldn't send it ($($r | ConvertTo-Json -Compress)). You can attach the log file above to an issue instead." }
    } catch { Write-Host "Couldn't send it ($($_.Exception.Message)). You can attach the log file above to an issue instead." }
}

function Stop-Install($msg) {
    Write-Host ""
    Write-Host "STOPPED: $msg" -ForegroundColor Yellow
    Write-Host ""
    Send-Log
    Read-Host "Press Enter to close" | Out-Null
    exit 1
}

Write-Host "Nag Killer installer"
Write-Host "===================="
Write-Host "Before you start, in the car (parked, on the same Wi-Fi as this computer):"
Write-Host "  Settings > System > Version. Tap the white words `"Factory reset`" 7 times"
Write-Host "  (NOT the blue Reset button), turn the screen upright, and tap"
Write-Host "  `"CONNECT USB TO ENABLE DEBUGGING MODE`". The README has this step in full."

# ---- 1. adb (Google's platform-tools)
$Adb = Join-Path $Work "platform-tools\adb.exe"
$onPath = Get-Command adb.exe -ErrorAction SilentlyContinue
if ($onPath) { $Adb = $onPath.Source }
elseif (-not (Test-Path $Adb)) {
    Write-Host ""
    Write-Host "Downloading Google's adb tool..."
    $zip = Join-Path $Work "platform-tools.zip"
    try { Invoke-WebRequest -UseBasicParsing -Uri "https://dl.google.com/android/repository/platform-tools-latest-windows.zip" -OutFile $zip }
    catch { Stop-Install "Couldn't download adb. Check this computer's internet connection." }
    Expand-Archive -Force -Path $zip -DestinationPath $Work
}
if (-not (Test-Path $Adb)) { Stop-Install "adb is missing." }

# ---- 2. the app
$Apk = $env:NAGKILLER_APK
if (-not $Apk -and (Test-Path (Join-Path $Here "naglab.apk"))) { $Apk = Join-Path $Here "naglab.apk" }
if (-not $Apk) {
    $Apk = Join-Path $Work "naglab.apk"
    Write-Host ""
    Write-Host "Downloading the latest Nag Killer..."
    try { Invoke-WebRequest -UseBasicParsing -Uri "https://github.com/$Repo/releases/latest/download/naglab.apk" -OutFile $Apk }
    catch { Stop-Install "Couldn't download Nag Killer from GitHub." }
}
if (-not (Test-Path $Apk) -or (Get-Item $Apk).Length -eq 0) { Stop-Install "The app file is missing or empty: $Apk" }
$Wd = Join-Path $Here "naglab_watchdog.sh"
if (-not (Test-Path $Wd)) {
    $Wd = Join-Path $Work "naglab_watchdog.sh"
    try { Invoke-WebRequest -UseBasicParsing -Uri "https://github.com/$Repo/releases/latest/download/naglab_watchdog.sh" -OutFile $Wd }
    catch { $Wd = $null }
}

# ---- 3. find the car: anything on this Wi-Fi answering on the debugging port
function Test-Port($ip) {
    $c = New-Object Net.Sockets.TcpClient
    try {
        $r = $c.BeginConnect($ip, 5555, $null, $null)
        if ($r.AsyncWaitHandle.WaitOne(2000) -and $c.Connected) { return $true }
        return $false
    } catch { return $false } finally { $c.Close() }
}
function Find-Cars {
    $found = @()
    $mine = [Net.Dns]::GetHostAddresses([Net.Dns]::GetHostName()) |
        Where-Object { $_.AddressFamily -eq "InterNetwork" -and -not $_.ToString().StartsWith("127.") -and -not $_.ToString().StartsWith("169.254.") }
    foreach ($a in $mine) {
        $parts = $a.ToString().Split(".")
        $base = "$($parts[0]).$($parts[1]).$($parts[2])"
        # start all 254 connections at once, then see which ones opened
        $tries = @()
        foreach ($i in 1..254) {
            $c = New-Object Net.Sockets.TcpClient
            try { $tries += ,@("$base.$i", $c, $c.BeginConnect("$base.$i", 5555, $null, $null)) } catch { $c.Close() }
        }
        # wait up to 4 s (1.5 s missed a car on some Wi-Fi, issue #26)
        $deadline = (Get-Date).AddMilliseconds(4000)
        while ((Get-Date) -lt $deadline) {
            if (@($tries | Where-Object { $_[2].IsCompleted -and $_[1].Connected }).Count -gt 0) { Start-Sleep -Milliseconds 500; break }
            Start-Sleep -Milliseconds 250
        }
        foreach ($t in $tries) {
            if ($t[2].IsCompleted -and $t[1].Connected) { $found += $t[0] }
            $t[1].Close()
        }
    }
    # Nothing yet: try every device this computer has talked to recently (any subnet), slower.
    if ($found.Count -eq 0) {
        $seen = arp -a | ForEach-Object { if ($_ -match '^\s+(\d+\.\d+\.\d+\.\d+)\s+[0-9a-f-]{17}\s+dynamic') { $Matches[1] } }
        foreach ($ip in $seen) { if (Test-Port $ip) { $found += $ip } }
    }
    return $found | Sort-Object -Unique
}
$Ip = $env:NAGKILLER_IP
while (-not $Ip) {
    Write-Host ""
    Write-Host "Looking for the car on your Wi-Fi (a few seconds)..."
    $found = @(Find-Cars)
    if ($found.Count -eq 1) { $Ip = $found[0]; Write-Host "Found it at $Ip." }
    elseif ($found.Count -gt 1) {
        Write-Host "More than one device answered:"
        $found | ForEach-Object { Write-Host "  $_" }
        $Ip = Read-Host "Type the car's address (Settings > Wi-Fi > your network on the car)"
    } else {
        Write-Host "Didn't find the car. Check debugging is on and the car is on the same Wi-Fi as this computer."
        $Ip = Read-Host "Press Enter to look again, or type the car's address (e.g. 192.168.1.50)"
    }
}
$Ser = "${Ip}:5555"
if (-not (Test-Port $Ip)) { Stop-Install "Nothing is answering at $Ip. Is debugging on in the car, and is it on this Wi-Fi?" }

# adb writes ordinary messages to stderr; don't let that stop the script
$ErrorActionPreference = "Continue"
function Adb { & $Adb -s $Ser @args 2>&1 | ForEach-Object { "$_" } }

# ---- 4. connect, and wait for "Allow USB debugging?" on the car
# Said BEFORE connecting: the car's question pops up straight away, and said after it an owner
# who had already tapped Allow went looking for a box that was gone (issue #37).
Write-Host ""
Write-Host "The car's screen will ask `"Allow USB debugging?`". Tick `"Always allow`" and tap Allow."
Write-Host "Already tapped Allow? Then just wait here."
& $Adb disconnect $Ser 2>&1 | Out-Null
& $Adb connect $Ser 2>&1 | Out-Null
$told = $true
$state = ""
foreach ($n in 1..60) {
    $state = (Adb get-state | Select-Object -First 1)
    if ($state -eq "device") { break }
    if (-not $told) {
        Write-Host ""
        Write-Host "Look at the car's screen: when it asks `"Allow USB debugging?`", tick `"Always allow`" and tap Allow."
        $told = $true
    }
    Start-Sleep -Seconds 2
    & $Adb connect $Ser 2>&1 | Out-Null
}
if ($state -ne "device") { Stop-Install "The car didn't allow the connection. Run this again and tap Allow on the car's screen." }

# ---- 5. make sure it's a BYD screen before installing anything
$pkgs = (Adb shell pm list packages) -join "`n"
if ($pkgs -notmatch "(?i)byd") {
    $model = (Adb shell getprop ro.product.model | Select-Object -First 1)
    Write-Host "The device at $Ip (`"$model`") doesn't look like a BYD car screen."
    if ((Read-Host "Install anyway? Type yes to go on") -ne "yes") { Stop-Install "Nothing was installed." }
}

# ---- 6. install and set up
Write-Host ""
Write-Host "Installing Nag Killer on the car..."
$out = (Adb install -r $Apk) -join "`n"
# The car has a newer version than the latest release (a test version), or the kept settings
# of one: put back the copy uninstall-windows.bat saved when it took the app off.
if ($out -match "VERSION_DOWNGRADE") {
    $savedApk = Get-ChildItem -Path (Join-Path $Here "nag-killer-backup") -Filter "naglab-*.apk" -ErrorAction SilentlyContinue |
        Sort-Object LastWriteTime -Descending | Select-Object -First 1
    if ($savedApk) {
        Write-Host "The car had a newer version than the latest release. Putting that one back ($($savedApk.Name))..."
        $out = (Adb install -r $savedApk.FullName) -join "`n"
    }
}
if ($out -notmatch "Success") {
    Write-Host $out
    if ($out -match "VERSION_DOWNGRADE") { Stop-Install "The car has a newer version than this one, or the kept settings of one. To go back to this version, remove everything first: run uninstall-windows.bat (next to this installer on GitHub) and pick 2. That clears its settings. Then run this again." }
    elseif ($out -match "UPDATE_INCOMPATIBLE|SIGNATURES") { Stop-Install "The car has a copy from a different source. Remove it first:  `"$Adb`" -s $Ser uninstall $Pkg  then run this again." }
    else { Stop-Install "The install failed (the message is above)." }
}
# lets the system bring the app back after the car shuts it down
Adb shell cmd notification allow_listener "$Pkg/$Pkg.NagListener" | Out-Null
# lets the floating button show over other apps
Adb shell appops set $Pkg SYSTEM_ALERT_WINDOW allow | Out-Null
# background helper (brings the app back within seconds of a restart)
if ($Wd -and (Test-Path $Wd)) {
    # /data/local/tmp, or shared storage where the car locks it (Shark 6, #22)
    $dir = ((Adb shell 'for d in /data/local/tmp /sdcard/Download/.naglab; do mkdir -p "$d" 2>/dev/null; if ( : > "$d/.naglab_w" ) 2>/dev/null; then rm -f "$d/.naglab_w"; echo "$d"; exit 0; fi; done; echo /data/local/tmp') | Select-Object -Last 1).Trim()
    if (-not $dir.StartsWith("/")) { $dir = "/data/local/tmp" }
    Adb push $Wd "$dir/naglab_watchdog.sh" | Out-Null
    # In shared storage the script is run from memory: any app can write the file there.
    $remote = "D=$dir; " + 'S=$D/naglab_watchdog.sh; chmod 755 $S; rm -f $D/naglab_watchdog.disabled; ' +
        'P=$(cat $D/naglab_watchdog.pid 2>/dev/null); ' +
        'if [ -n "$P" ] && kill -0 "$P" 2>/dev/null && grep -q naglab_watchdog /proc/$P/cmdline 2>/dev/null; then ' +
        'kill -- "-$P" 2>/dev/null || kill "$P" 2>/dev/null; fi; ' +
        'rm -f $D/naglab_watchdog.pid; ' +
        'case $D in /data/local/tmp) setsid nohup sh $S >/dev/null 2>&1 </dev/null & ;; ' +
        '*) setsid nohup sh -c "$(cat $S)" $S >/dev/null 2>&1 </dev/null & ;; esac'
    Adb shell $remote | Out-Null
}
Adb shell am start -n "$Pkg/.MainActivity" | Out-Null
$ver = ""
$line = (Adb shell dumpsys package $Pkg) | Where-Object { $_ -match "versionName=" } | Select-Object -First 1
if ($line) { $ver = ($line -split "=")[1].Trim() }

Write-Host ""
Write-Host "Done. Nag Killer $ver is installed and open on the car's screen." -ForegroundColor Green
Write-Host "Pick the nags you want kept off in the car. You don't need this computer again."
Write-Host "You can delete the `"nag-killer-install`" folder."
Write-Host ""
try { Stop-Transcript | Out-Null } catch { }
Read-Host "Press Enter to close" | Out-Null
