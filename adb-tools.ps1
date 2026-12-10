function Initialize-SahulatAdb {
    $sdk = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
    $platformTools = Join-Path $sdk 'platform-tools'
    $adb = Join-Path $platformTools 'adb.exe'
    if (-not (Test-Path -LiteralPath $adb -PathType Leaf)) {
        throw "ADB was not found at $adb. Install Android SDK Platform-Tools."
    }

    & $adb version | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "ADB could not start at $adb." }

    $env:ANDROID_HOME = $sdk
    $env:Path = (@($platformTools) + @($env:Path -split ';' | Where-Object {
        $_ -and $_ -ne $platformTools
    })) -join ';'
    return $adb
}

function Get-AdbDevices ([string]$Adb) {
    $lines = & $Adb devices -l
    if ($LASTEXITCODE -ne 0) { throw 'ADB could not list connected devices.' }

    foreach ($line in $lines) {
        if ($line -notmatch '^(\S+)\s+(device|unauthorized|offline)(?:\s+(.*))?$') { continue }
        $serial, $state, $details = $Matches[1], $Matches[2], $Matches[3]
        if ($serial -like 'emulator-*') { continue }

        $model = if ($details -match '(?:^|\s)model:(\S+)') { $Matches[1] -replace '_', ' ' }
        $transport = if ($serial -match ':|\._adb-tls-connect\._tcp\.?$') { 'Wi-Fi' } else { 'USB' }
        [pscustomobject]@{ Serial = $serial; State = $state; Model = $model; Transport = $transport }
    }
}

function Select-AdbDevice ($Devices) {
    if ($Devices.Count -eq 1) { return $Devices[0] }

    Write-Host 'Select a device:'
    for ($index = 0; $index -lt $Devices.Count; $index++) {
        $device = $Devices[$index]
        $label = if ($device.Model) { $device.Model } else { 'Android device' }
        Write-Host ("  [{0}] {1} ({2}, {3})" -f ($index + 1), $label, $device.Transport, $device.Serial)
    }
    Write-Host '  [0] Exit'
    while ($true) {
        $choice = 0
        if ([int]::TryParse((Read-Host 'Device number'), [ref]$choice) -and
            $choice -ge 0 -and $choice -le $Devices.Count) {
            if ($choice -eq 0) { return }
            return $Devices[$choice - 1]
        }
        Write-Host 'Enter one of the listed numbers.'
    }
}
