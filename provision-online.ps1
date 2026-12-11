param(
    [string]$BackendUrl = 'https://sahulat-1ddh.onrender.com'
)

$ErrorActionPreference = 'Stop'

try {
    . (Join-Path $PSScriptRoot 'adb-tools.ps1')
    $adb = Initialize-SahulatAdb
    $devices = @(Get-AdbDevices $adb | Where-Object State -eq 'device')
    if (!$devices.Count) { throw 'Connect and authorize an Android phone first.' }
    $device = Select-AdbDevice $devices
    if (!$device) { return }

    $BackendUrl = $BackendUrl.Trim().TrimEnd('/')
    $uri = [uri]$BackendUrl
    $debugHost = $uri.Scheme -eq 'http' -and $uri.Host -in @('127.0.0.1', 'localhost')
    if (!$uri.IsAbsoluteUri -or (!$debugHost -and $uri.Scheme -ne 'https') -or
        $uri.UserInfo -or $uri.Query -or $uri.Fragment -or $BackendUrl.Length -gt 200) {
        throw 'Use an HTTPS backend URL or an ADB-reversed localhost URL.'
    }

    $envPath = Join-Path $PSScriptRoot 'backend\.env'
    $line = Get-Content -LiteralPath $envPath | Where-Object { $_ -match '^\s*SAHULAT_BACKEND_TOKEN\s*=' } |
        Select-Object -Last 1
    if (!$line) { throw 'Set SAHULAT_BACKEND_TOKEN in backend/.env before provisioning.' }
    $token = ($line -split '=', 2)[1].Trim().Trim('"', "'")
    if ($token -notmatch '^[!-~]{24,256}$') { throw 'Check SAHULAT_BACKEND_TOKEN in backend/.env.' }

    try {
        $health = Invoke-RestMethod -Uri "$BackendUrl/health" -Headers @{ Authorization = "Bearer $token" } `
            -MaximumRedirection 0 -TimeoutSec 70
    } catch {
        throw 'The backend could not be reached. Check its URL and that the service is running.'
    }
    if ($health.status -ne 'ok' -or 'providers' -notin $health.PSObject.Properties.Name) {
        throw 'The backend did not accept the configured credential. Check backend/.env and the server environment.'
    }

    $remote = "run-as com.example.sahulat sh -c 'umask 077 && mkdir -p no_backup && cat > no_backup/sahulat-online-access.new && mv no_backup/sahulat-online-access.new no_backup/sahulat-online-access'"
    @($BackendUrl, $token) | & $adb -s $device.Serial shell -T $remote
    if ($LASTEXITCODE -ne 0) { throw 'Install the Sahulat debug build on the phone first.' }
    Write-Host 'Online help is ready. In Sahulat, choose Online help and tap Yes or No.'
} catch {
    [Console]::Error.WriteLine($_.Exception.Message)
    exit 1
}
