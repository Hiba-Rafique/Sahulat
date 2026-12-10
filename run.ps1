$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $false

function Read-AdbEndpoint ([string]$Prompt) {
    while ($true) {
        $endpoint = (Read-Host $Prompt).Trim()
        if (-not $endpoint) { return }

        $address = $null
        if ($endpoint -match '^(?:\[([^\]]+)\]|([^:]+)):(\d{1,5})$') {
            $ip = $Matches[1] + $Matches[2]
            $port = [int]$Matches[3]
            if ($port -ge 1 -and $port -le 65535 -and
                [System.Net.IPAddress]::TryParse($ip, [ref]$address)) {
                if ($address.AddressFamily -eq [System.Net.Sockets.AddressFamily]::InterNetworkV6) {
                    return "[$address]:$port"
                }
                return "${address}:$port"
            }
        }
        Write-Host 'Enter the IP address and port shown on the phone, or press Enter to return.'
    }
}

function Invoke-AdbPair ([string]$Adb, [string]$Endpoint) {
    # Let ADB read the code from the terminal. Capture only its output to verify pairing.
    $startInfo = New-Object System.Diagnostics.ProcessStartInfo
    $startInfo.FileName = $Adb
    $startInfo.Arguments = "pair $Endpoint"
    $startInfo.UseShellExecute = $false
    $startInfo.RedirectStandardOutput = $true
    $output = New-Object System.Text.StringBuilder
    $process = [System.Diagnostics.Process]::Start($startInfo)
    try {
        while (($nextCharacter = $process.StandardOutput.Read()) -ge 0) {
            $character = [char]$nextCharacter
            [Console]::Write($character)
            [void]$output.Append($character)
        }
        $process.WaitForExit()
        if ($process.ExitCode -eq 0 -and
            $output.ToString() -match '(?m)^(?:Enter pairing code:\s*)?Successfully paired to [^\r\n]+\[guid=([^\]\s]+)\]') {
            return $Matches[1]
        }
    } finally {
        $process.Dispose()
    }
    Write-Host 'Pairing failed. Open a fresh pairing code on the phone and try again.'
}

function Find-AuthorizedWirelessDevices ([string]$Adb, [string]$Guid, [string]$Endpoint) {
    for ($attempt = 0; $attempt -lt 6; $attempt++) {
        $services = & $Adb mdns services
        $serials = @($Endpoint, "$Guid._adb-tls-connect._tcp")
        foreach ($service in $services) {
            if ($service -match '^(\S+)\s+_adb-tls-connect\._tcp\.?\s+(\S+)') {
                $instance, $address = $Matches[1], $Matches[2]
                if (($Guid -and $instance -eq $Guid) -or ($Endpoint -and $address -eq $Endpoint)) {
                    $serials += @($address, "$instance._adb-tls-connect._tcp")
                }
            }
        }
        $online = @(Get-AdbDevices $Adb | Where-Object {
            $_.State -eq 'device' -and $_.Transport -eq 'Wi-Fi' -and
            ((-not $Guid -and -not $Endpoint) -or $serials -contains $_.Serial.TrimEnd('.'))
        })
        if ($online.Count) { return $online }
        if ($attempt -lt 5) { Start-Sleep -Seconds 1 }
    }
}

function Connect-AdbWirelessDevice ([string]$Adb, [switch]$Pair) {
    Write-Host 'Connect the PC and phone to the same Wi-Fi network.'
    Write-Host 'On the phone, open Developer Options > Wireless debugging and turn it on.'
    $guid = $null
    if ($Pair) {
        Write-Host 'Tap Pair device with pairing code. Keep that screen open while pairing.'
        $pairingEndpoint = Read-AdbEndpoint 'Pairing IP address and port (Enter to cancel)'
        if (-not $pairingEndpoint) { return }
        $guid = Invoke-AdbPair $Adb $pairingEndpoint
        if (-not $guid) { return }
        Write-Host 'Pairing confirmed.'
    }

    Write-Host 'Waiting for ADB to discover and connect to the phone over mDNS...'
    $wirelessDevices = @(Find-AuthorizedWirelessDevices $Adb -Guid $guid)
    if ($wirelessDevices.Count) { return $wirelessDevices }

    Write-Host 'Automatic connection did not complete. Use IP address & Port on the main Wireless debugging screen.'
    Write-Host 'The connection port is different from the port on the pairing-code screen.'
    $connectionEndpoint = Read-AdbEndpoint 'Connection IP address and port (Enter to cancel)'
    if (-not $connectionEndpoint) { return }
    & $Adb connect $connectionEndpoint | Out-Host
    if ($LASTEXITCODE -ne 0) {
        Write-Host 'ADB could not connect. Check the current connection address on the phone.'
        return
    }

    $wirelessDevices = @(Find-AuthorizedWirelessDevices $Adb -Endpoint $connectionEndpoint)
    if ($wirelessDevices.Count) { return $wirelessDevices }
    Write-Host 'The phone did not become authorized. Check Wireless debugging and try reconnecting or pairing again.'
}

function Get-RunDevices ([string]$Adb) {
    $devices = @(Get-AdbDevices $Adb | Where-Object State -eq 'device')
    while ($devices.Count -eq 0) {
        Write-Host 'No authorized Android phone is connected. Choose a connection method:'
        Write-Host '  [1] Connect via USB'
        Write-Host '  [2] Pair a new wireless device'
        Write-Host '  [3] Reconnect an already paired wireless device'
        Write-Host '  [4] Exit'
        switch (Read-Host 'Option') {
            '1' {
                Write-Host 'Enable USB debugging, connect the phone with a data cable, and accept the prompt on the unlocked phone.'
                [void](Read-Host 'Press Enter to check for the phone')
                $devices = @(Get-AdbDevices $Adb | Where-Object {
                    $_.State -eq 'device' -and $_.Transport -eq 'USB'
                })
                if (-not $devices.Count) { Write-Host 'No authorized USB phone found. Check the cable and the prompt on the phone.' }
            }
            '2' { $devices = @(Connect-AdbWirelessDevice $Adb -Pair) }
            '3' { $devices = @(Connect-AdbWirelessDevice $Adb) }
            '4' { return }
            default { Write-Host 'Enter a number from 1 to 4.' }
        }
    }
    return $devices
}

try {
    . (Join-Path $PSScriptRoot 'adb-tools.ps1')
    $adb = Initialize-SahulatAdb

    $studioLocations = @(
        (Get-ItemProperty -Path @(
            'HKLM:\SOFTWARE\Android Studio',
            'HKLM:\SOFTWARE\WOW6432Node\Android Studio'
        ) -Name Path -ErrorAction SilentlyContinue).Path
        (Join-Path $env:ProgramFiles 'Android\Android Studio')
    )
    $jbr = $studioLocations | Where-Object { $_ } | ForEach-Object {
        Join-Path $_ 'jbr'
    } | Where-Object {
        (Test-Path -LiteralPath (Join-Path $_ 'bin\java.exe') -PathType Leaf) -and
        (Test-Path -LiteralPath (Join-Path $_ 'bin\javac.exe') -PathType Leaf)
    } | Select-Object -First 1
    if (-not $jbr) {
        throw 'Android Studio''s bundled JDK (jbr) was not found. Check your Android Studio installation.'
    }

    $sdk = $env:ANDROID_HOME
    if (-not (Test-Path -LiteralPath (Join-Path $sdk 'platforms') -PathType Container)) {
        throw "Android SDK platforms were not found under $sdk."
    }
    $gradlew = Join-Path $PSScriptRoot 'gradlew.bat'
    if (-not (Test-Path -LiteralPath $gradlew -PathType Leaf)) {
        throw "Gradle wrapper was not found at $gradlew."
    }

    $javaBin = Join-Path $jbr 'bin'
    $env:JAVA_HOME = $jbr
    $env:Path = (@($javaBin) + @($env:Path -split ';' | Where-Object {
        $_ -and $_ -ne $javaBin
    })) -join ';'

    & (Join-Path $javaBin 'java.exe') --version | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "The bundled Java runtime could not start at $jbr." }

    $devices = @(Get-RunDevices $adb)
    if (-not $devices.Count) { return }
    $device = Select-AdbDevice $devices
    if (-not $device) { return }
    $serial = $device.Serial

    Write-Host 'Building the Sahulat debug APK...'
    $previousGradleHome = $env:GRADLE_USER_HOME
    Push-Location -LiteralPath $PSScriptRoot
    try {
        if (-not $previousGradleHome -and $env:USERPROFILE) {
            $env:GRADLE_USER_HOME = Join-Path $env:USERPROFILE '.gradle'
        }
        & $gradlew :app:assembleDebug
        if ($LASTEXITCODE -ne 0) {
            throw "Gradle assembleDebug failed (exit code $LASTEXITCODE). See the Gradle output above."
        }
    } finally {
        $env:GRADLE_USER_HOME = $previousGradleHome
        Pop-Location
    }

    $apk = Join-Path $PSScriptRoot 'app\build\outputs\apk\debug\app-debug.apk'
    if (-not (Test-Path -LiteralPath $apk -PathType Leaf)) {
        throw "Gradle finished, but the debug APK was not found at $apk."
    }
    Write-Host "Installing Sahulat over $($device.Transport)..."
    & $adb -s $serial install -r $apk
    if ($LASTEXITCODE -ne 0) {
        throw "ADB installation failed (exit code $LASTEXITCODE). See the ADB output above."
    }

    Write-Host 'Launching Sahulat...'
    $launchOutput = & $adb -s $serial shell am start -W --activity-clear-top --activity-single-top `
        -n 'com.example.sahulat/.MainActivity'
    if ($LASTEXITCODE -ne 0 -or ($launchOutput -join "`n") -notmatch '(?m)^Status:\s+ok\s*$') {
        throw "Android could not launch Sahulat. $($launchOutput -join ' ')"
    }
    Write-Host 'Sahulat is running.'
} catch {
    [Console]::Error.WriteLine("Error: $($_.Exception.Message)")
    exit 1
}
