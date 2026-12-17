# Nag Killer remover for Windows. Run it by double-clicking uninstall-windows.bat.
# Takes Nag Killer off the car, for example before a service or warranty visit. It can leave
# your settings, trips and battery test in the car's storage, so they are back when you install
# Nag Killer again with install-windows.bat. Before it removes anything it saves a copy of the
# app, your settings and your trip log in a "nag-killer-backup" folder next to this file, so even
# if the car is wiped at the service, install-windows.bat can put it all back afterwards.
#
#   $env:NAGKILLER_IP = "192.168.1.50"     skip the search and use this address
#   $env:NAGKILLER_REMOVE = "keep"         don't ask: take it off, keep the settings and trips
#   $env:NAGKILLER_REMOVE = "all"          don't ask: remove everything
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
$Save = Join-Path $Here "nag-killer-backup"
New-Item -ItemType Directory -Force -Path $Work | Out-Null

# Everything this window shows also goes to a log. If it stops, the owner can send that log to
# the developer and gets a code to post (the same collector as the app's car report).
$Log = Join-Path $Work "uninstall-log.txt"
try { Start-Transcript -Path $Log -Force | Out-Null } catch { $Log = $null }
Write-Host "($(Get-Date -Format 'yyyy-MM-dd HH:mm zzz'), Windows $([Environment]::OSVersion.Version), PowerShell $($PSVersionTable.PSVersion), uninstall windows)"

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
    $body = @{ report = "Nag Killer car report (installer log: uninstall windows)`n" + $text; app = "installer-windows"; build = ""; car = "" } | ConvertTo-Json -Compress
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

function Stop-Remove($msg) {
    Write-Host ""
    Write-Host "STOPPED: $msg" -ForegroundColor Yellow
    Write-Host ""
    Send-Log
    Read-Host "Press Enter to close" | Out-Null
    exit 1
}

Write-Host "Nag Killer remover"
Write-Host "=================="
Write-Host "Takes Nag Killer off the car, for example before a service visit."
Write-Host "Before you start, in the car (parked, on the same Wi-Fi as this computer), turn"
Write-Host "debugging on the same way as for the install:"
Write-Host "  Settings > System > Version. Tap the white words `"Factory reset`" 7 times"
Write-Host "  (NOT the blue Reset button), turn the screen upright, and tap"
Write-Host "  `"CONNECT USB TO ENABLE DEBUGGING MODE`"."

# ---- 1. adb (Google's platform-tools), shared with the installer
$Adb = Join-Path $Work "platform-tools\adb.exe"
$onPath = Get-Command adb.exe -ErrorAction SilentlyContinue
if ($onPath) { $Adb = $onPath.Source }
elseif (-not (Test-Path $Adb)) {
    Write-Host ""
    Write-Host "Downloading Google's adb tool..."
    $zip = Join-Path $Work "platform-tools.zip"
    try { Invoke-WebRequest -UseBasicParsing -Uri "https://dl.google.com/android/repository/platform-tools-latest-windows.zip" -OutFile $zip }
    catch { Stop-Remove "Couldn't download adb. Check this computer's internet connection." }
    Expand-Archive -Force -Path $zip -DestinationPath $Work
}
if (-not (Test-Path $Adb)) { Stop-Remove "adb is missing." }

# ---- 2. find the car: anything on this Wi-Fi answering on the debugging port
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
        $seen = @()
        if (Get-Command arp -ErrorAction SilentlyContinue) { $seen = arp -a | ForEach-Object { if ($_ -match '^\s+(\d+\.\d+\.\d+\.\d+)\s+[0-9a-f-]{17}\s+dynamic') { $Matches[1] } } }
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
        Write-Host "Where to find it: on the car, Settings > Wi-Fi, tap the network it's connected to. Its IP address shows there (looks like 192.168.1.50)."
        $Ip = Read-Host "Type the car's address"
    } else {
        Write-Host "Didn't find the car. Check debugging is on and the car is on the same Wi-Fi as this computer."
        Write-Host "Where to find it: on the car, Settings > Wi-Fi, tap the network it's connected to. Its IP address shows there (looks like 192.168.1.50)."
        $Ip = Read-Host "Press Enter to look again, or type the car's address (e.g. 192.168.1.50)"
    }
}
$Ser = "${Ip}:5555"
if (-not (Test-Port $Ip)) { Stop-Remove "Nothing is answering at $Ip. Is debugging on in the car, and is it on this Wi-Fi?" }

# adb writes ordinary messages to stderr; don't let that stop the script
$ErrorActionPreference = "Continue"
function Adb { & $Adb -s $Ser @args 2>&1 | ForEach-Object { "$_" } }

# ---- 3. connect, and wait for "Allow USB debugging?" on the car
& $Adb disconnect $Ser 2>&1 | Out-Null
& $Adb connect $Ser 2>&1 | Out-Null
$told = $false
$state = ""
foreach ($n in 1..60) {
    $state = (Adb get-state | Select-Object -First 1)
    if ($state -eq "device") { break }
    if (-not $told) {
        Write-Host ""
        Write-Host "Look at the car's screen: if it asks `"Allow USB debugging?`", tick `"Always allow`" and tap Allow."
        $told = $true
    }
    Start-Sleep -Seconds 2
    & $Adb connect $Ser 2>&1 | Out-Null
}
if ($state -ne "device") { Stop-Remove "The car didn't allow the connection. Run this again and tap Allow on the car's screen." }

# ---- 4. what is on the car: the app, only its kept settings, or nothing
function Test-Installed { return [bool](@(Adb shell pm list packages $Pkg) | Where-Object { $_.Trim() -eq "package:$Pkg" }) }
function Test-Kept { return [bool](@(Adb shell pm list packages -u $Pkg) | Where-Object { $_.Trim() -eq "package:$Pkg" }) }
if (Test-Installed) { $have = "app" } elseif (Test-Kept) { $have = "kept" } else { $have = "nothing" }

$mode = $env:NAGKILLER_REMOVE
$ver = ""
if ($have -eq "app") {
    $line = @(Adb shell dumpsys package $Pkg) | Where-Object { $_ -match "versionName=" } | Select-Object -First 1
    if ($line) { $ver = ($line -split "=")[1].Trim() }
    Write-Host ""
    Write-Host "Found Nag Killer $ver on the car."
    if ($mode -ne "keep" -and $mode -ne "all") {
        Write-Host "  1  Take it off, but keep my settings, trips and battery test in the car's storage."
        Write-Host "     Nothing of it runs or shows on the home screen, and it all comes back when Nag Killer"
        Write-Host "     is installed again. An app list in the car's Settings may still show `"$Pkg`"."
        Write-Host "  2  Remove everything, so nothing of Nag Killer is left on the car."
        Write-Host "  Either way, a copy of your settings and trips is saved on this computer first."
        if (("" + (Read-Host "Type 1 or 2 and press Enter (Enter alone = 1)")).Trim() -eq "2") { $mode = "all" } else { $mode = "keep" }
    }
} elseif ($have -eq "kept") {
    Write-Host ""
    Write-Host "Nag Killer is already off this car. Only its kept settings and trips are still in the car's storage."
    if ($mode -eq "keep") { $mode = "tidy" }
    elseif ($mode -ne "all") {
        if (("" + (Read-Host "Type yes to remove those as well, or press Enter to leave them")).Trim() -eq "yes") { $mode = "all" } else { $mode = "tidy" }
    }
} else {
    Write-Host ""
    Write-Host "Nag Killer isn't installed on the device at $Ip. Checking for anything it left behind..."
    $mode = "tidy"
}

# ---- 5. copies to this computer, before anything is removed
function Get-NewestSaved {   # the newest app file an earlier run saved
    $f = Get-ChildItem -Path $Save -Filter "naglab-*.apk" -ErrorAction SilentlyContinue |
        Sort-Object LastWriteTime -Descending | Select-Object -First 1
    if ($f) { return $f.FullName }
    return $null
}
# The app's settings backup comes as base64 in the answers to broadcasts, a piece at a time
# (Android 11 keeps adb out of the app's own folders). Writes the file to $out.
function Get-SettingsBackup($out) {
    $b = New-Object Text.StringBuilder
    $part = 0; $total = 1
    while ($part -lt $total) {
        $r = @(Adb shell am broadcast -f 32 -n "$Pkg/.SettingsBackup" -a "$Pkg.SAVE_SETTINGS" --ei part $part) -join ""
        if ($r -notmatch 'data="(\d+)/(\d+) ([A-Za-z0-9+/=]*)"') { return $false }
        if ([int]$Matches[1] -ne $part) { return $false }
        $total = [int]$Matches[2]
        [void]$b.Append($Matches[3])
        $part++
    }
    try { [IO.File]::WriteAllBytes($out, [Convert]::FromBase64String($b.ToString())) } catch { return $false }
    return [bool]((Get-Content -Path $out -TotalCount 1 -Encoding UTF8) -match '^nag-killer-settings ')
}
$saved = @()
$gotTrips = $false
$gotSettings = $false
if ($have -eq "app") {
    New-Item -ItemType Directory -Force -Path $Save | Out-Null
    Write-Host ""
    Write-Host "Saving copies to this computer first..."
    # The app as it is on the car: the same version can go back even if it's a test version
    # that is newer than the latest release.
    $name = "naglab-car.apk"
    if ($ver) { $name = "naglab-$ver.apk" }
    $copy = Join-Path $Save $name
    $onCar = @(Adb shell pm path $Pkg) | Where-Object { $_ -match "^package:" } | Select-Object -First 1
    if ($onCar) {
        $remote = $onCar.Trim().Substring(8)
        Adb pull $remote $copy | Out-Null
        if ((Test-Path $copy) -and (Get-Item $copy).Length -gt 0) { $saved += "the app ($name)" }
        elseif (Test-Path $copy) { Remove-Item -Force $copy }
    }
    # What the app wrote where a computer can read it: the settings, trip log, car and battery reports.
    $pull = Join-Path $Save "pull-tmp"
    if (Test-Path $pull) { Remove-Item -Recurse -Force $pull }
    Adb pull "/sdcard/Android/data/$Pkg/files" $pull | Out-Null
    if (Test-Path $pull) {
        foreach ($f in @(Get-ChildItem -Path $pull -Recurse | Where-Object { -not $_.PSIsContainer })) {
            if ($f.Name -eq "update.apk") { continue }   # a downloaded update, not needed
            Move-Item -Force -Path $f.FullName -Destination (Join-Path $Save $f.Name)
            $saved += $f.Name
            if ($f.Name -eq "trips.csv") { $gotTrips = $true }
        }
        Remove-Item -Recurse -Force $pull
    }
    # Your settings, drivers, prices, trip history and battery test as one file, asked from the
    # app now (0.10.17-exp5 and later). Without it, a copy the app left in its folder (pulled
    # above, on cars that let a computer read it) is the next best.
    $sb = Join-Path $Save "settings-backup.txt"
    $fresh = $false
    $new = Join-Path $Save "settings-backup.new"
    if (Get-SettingsBackup $new) { Move-Item -Force -Path $new -Destination $sb; $fresh = $true }
    if (Test-Path $new) { Remove-Item -Force $new }
    $gotSettings = $false
    if ((Test-Path $sb) -and ((Get-Content -Path $sb -TotalCount 1 -Encoding UTF8) -match '^nag-killer-settings ')) {
        # (a dated copy as well: removing again later never overwrites the only good one)
        Copy-Item -Force -Path $sb -Destination (Join-Path $Save "settings-backup-$(Get-Date -Format 'yyyyMMdd-HHmm').txt")
        $gotSettings = $true; $gotTrips = $true
        if ($fresh) { Write-Host "Your settings, drivers and trips are saved (settings-backup.txt)." }
        else { Write-Host "Your settings are saved as they were the last time Nag Killer's screen was open (settings-backup.txt)." }
    }
    if ($saved.Count -gt 0) { Write-Host "Saved in `"nag-killer-backup`": $($saved -join ', ')" }
    else { Write-Host "Nothing could be copied (the car didn't let this computer read the files)." }
    if (-not $gotSettings) {
        Write-Host "Your settings themselves couldn't be saved (Nag Killer 0.10.17-exp5 or newer does that)."
        Write-Host "If the car keeps them (choice 1) they come back anyway, unless the service wipes the car."
    }
    # Removing everything without a copy of the trips: make sure that is what's wanted.
    if ($mode -eq "all" -and -not $gotTrips -and -not $env:NAGKILLER_REMOVE) {
        Write-Host "Your trip log couldn't be copied: the car hasn't written one yet, or it doesn't let a"
        Write-Host "computer read it. Removing everything deletes your trips and battery test for good."
        if (("" + (Read-Host "Type yes to remove everything anyway")).Trim() -ne "yes") { Stop-Remove "Nothing was removed." }
    }
}

# ---- 6. remove the app
# "pm uninstall -k" keeps the app's own data folder on the car; adb's own "uninstall -k"
# refuses to run, so it goes through the car's shell.
if ($mode -eq "keep" -or $mode -eq "all") {
    Write-Host ""
    Write-Host "Removing Nag Killer from the car..."
    if ($mode -eq "keep") { $out = @(Adb shell pm uninstall -k $Pkg) -join "`n" }
    else { $out = @(Adb shell pm uninstall $Pkg) -join "`n" }
    if ($mode -eq "all" -and $have -eq "kept" -and $out -notmatch "Success") {
        # Some cars can't clear kept settings by themselves: put the app back for a moment
        # (same version or newer), then remove it completely.
        $apk = Get-NewestSaved
        if (-not $apk) {
            $apk = Join-Path $Work "naglab.apk"
            try { Invoke-WebRequest -UseBasicParsing -Uri "https://github.com/$Repo/releases/latest/download/naglab.apk" -OutFile $apk }
            catch { $apk = $null }
        }
        if ($apk -and ((@(Adb install -r $apk) -join "`n") -match "Success")) {
            $out = @(Adb shell pm uninstall $Pkg) -join "`n"
        }
    }
    if ($out -notmatch "Success") {
        Write-Host $out
        Stop-Remove "The car didn't remove it (the message is above). Nothing was changed."
    }
}

# ---- 7. the background helper and the files outside the app
# Tell the helper to stop (it checks every 5 seconds), stop it, wait until it is gone, then
# remove its files and the app's folder of exports (trip log, reports; some cars don't let
# a computer touch that folder, and then it stays with the kept settings or goes with the
# app). These lines run on the car and have no double quotes on purpose: Windows PowerShell
# drops them on the way to adb. Same lines as uninstall-mac.command.
$stop = 'for d in /data/local/tmp /sdcard/Download/.naglab; do [ -d $d ] || continue; touch $d/naglab_watchdog.disabled; p=$(tr -cd 0-9 < $d/naglab_watchdog.pid); case x$p in x) ;; *) grep -q naglab_watchdog /proc/$p/cmdline && { kill -- -$p || kill $p; } ;; esac; done 2>/dev/null'
Adb shell $stop | Out-Null
function Get-Helpers { return @(@(Adb shell "pgrep -f '[n]aglab_watchdog'") | Where-Object { $_.Trim() -match '^[0-9]+$' }) }
foreach ($n in 1..6) {
    if ((Get-Helpers).Count -eq 0) { break }
    Start-Sleep -Seconds 2
}
if ((Get-Helpers).Count -gt 0) {
    Adb shell "pkill -f '[n]aglab_watchdog'" | Out-Null
    Start-Sleep -Seconds 1
}
Adb shell "rm -f /data/local/tmp/naglab*; rm -rf /sdcard/Download/.naglab /sdcard/Android/data/$Pkg" | Out-Null

# ---- 8. check what is left, and say so
$problems = @()
if (Test-Installed) { $problems += "the app is still installed" }
if ((Get-Helpers).Count -gt 0) { $problems += "the background helper is still running" }
$kept = Test-Kept
$left = @(@(Adb shell "ls -d /data/local/tmp/naglab* /sdcard/Download/.naglab 2>/dev/null") | Where-Object { $_.Trim().StartsWith("/") } | ForEach-Object { $_.Trim() })
# the exports folder may stay only together with kept settings
if (-not $kept -and (@(Adb shell "ls -d /sdcard/Android/data/$Pkg 2>/dev/null") | Where-Object { $_.Trim().StartsWith("/") })) {
    $left += "/sdcard/Android/data/$Pkg"
}
if ($left.Count -gt 0) { $problems += "files left: $($left -join ' ')" }
if ($problems.Count -gt 0) { Stop-Remove "Not everything could be removed: $($problems -join '; '). Run this again, and if it stays, post it in an issue." }

Write-Host ""
if ($mode -eq "keep") {
    Write-Host "Done. Nag Killer is off the car: the app is gone and nothing of it is running." -ForegroundColor Green
    if ($kept) {
        Write-Host "Your settings, trips and battery test are still in the car's storage. To put Nag Killer"
        Write-Host "back, turn debugging on and run install-windows.bat from this folder: everything comes"
        Write-Host "back as it was."
    } else {
        Write-Host "This car did NOT keep the settings: it cleared them with the app. Please post this in an issue."
        if ($gotSettings) { Write-Host "Your saved copy is safe: install-windows.bat offers to put it back." }
    }
} elseif ($mode -eq "all") {
    Write-Host "Done. Nag Killer and everything it saved are off the car." -ForegroundColor Green
} elseif ($kept) {
    Write-Host "Done. Nothing of Nag Killer is running on the car. Its kept settings and trips are still in" -ForegroundColor Green
    Write-Host "the car's storage; run install-windows.bat to put Nag Killer back."
} else {
    Write-Host "Done. Nothing of Nag Killer is on this car." -ForegroundColor Green
}
if ($mode -eq "keep" -or $mode -eq "all") {
    Write-Host "The car switches its own alerts back on the next time it's started. Debugging turns itself"
    Write-Host "off once the car has been parked a while."
}
if ($gotSettings) {
    Write-Host ""
    Write-Host "Coming back after the service: turn debugging on and run install-windows.bat from this folder."
    Write-Host "If the car was wiped, it asks to put your saved settings, drivers and trips back."
}
if (Test-Path $Save) { Write-Host "Keep the `"nag-killer-backup`" folder. You can delete `"nag-killer-install`"." }
Write-Host ""
try { Stop-Transcript | Out-Null } catch { }
Read-Host "Press Enter to close" | Out-Null
