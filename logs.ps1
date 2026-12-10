$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $false

try {
    . (Join-Path $PSScriptRoot 'adb-tools.ps1')
    $adb = Initialize-SahulatAdb
    $devices = @(Get-AdbDevices $adb | Where-Object State -eq 'device')
    if ($devices.Count -eq 0) {
        throw 'No authorized phone is connected. Connect one with run.ps1 or authorize USB debugging on the phone.'
    }
    $device = Select-AdbDevice $devices
    if (-not $device) { return }

    Write-Host "Streaming Sahulat logs over $($device.Transport). Press Ctrl+C to stop."
    & $adb -s $device.Serial logcat 'Sahulat:D' '*:S'
    if ($LASTEXITCODE -ne 0) {
        throw 'Logcat stopped with an error. Check adb devices for an authorized phone.'
    }
} catch {
    [Console]::Error.WriteLine("Error: $($_.Exception.Message)")
    exit 1
}
