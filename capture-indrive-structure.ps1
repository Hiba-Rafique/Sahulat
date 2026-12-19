param(
    [Parameter(Mandatory = $true)]
    [ValidateSet('searching', 'offers', 'offer-details', 'assigned', 'approaching', 'arrival', 'active', 'cancellation', 'complete', 'payment', 'feedback', 'other')]
    [string]$Stage
)

$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $false
. (Join-Path $PSScriptRoot 'adb-tools.ps1')
$adb = Initialize-SahulatAdb
$devices = @(Get-AdbDevices $adb | Where-Object State -eq 'device')
if (!$devices.Count) { throw 'Connect an authorized phone using USB or wireless debugging.' }
$device = Select-AdbDevice $devices
if (!$device) { return }

$sessionId = [Guid]::NewGuid().ToString('N')
$deviceFile = "/data/local/tmp/sahulat-structure-$sessionId.xml"
$folder = Join-Path ([System.IO.Path]::GetTempPath()) 'Sahulat-structure'
$out = Join-Path $folder "$Stage-$sessionId.json"
$idWords = 'header footer title subtitle description name label button action menu navbar nav list grid container content fragment screen view root info details detail map card cell row item icon text value edit field address from to pickup destination fare price quote offer offers passenger driver trip ride status state photo rating completed count eta time minute progress arrival arrived assigned search searching confirm cancel complete payment contact call share safety feedback support vehicle model type plate enabled selected amount current option close empty error loading scroll layout message hidden sheet sbs n'.Split(' ')

function Get-TextKind([string]$Value) {
    switch -Regex ($Value.Trim()) {
        '^(?i:searching for drivers|looking for drivers|driver arrived|trip completed|back|close|support|contact driver|cancel ride|share trip|accept|payment|rate your ride)$' {
            return $Value.Trim().ToLowerInvariant().Replace(' ', '-')
        }
        '^(?i:(?:PKR|Rs\.?|USD|EUR)\s*[\p{Nd},.]+|[\p{Nd},.]+\s*(?:PKR|Rs\.?|USD|EUR))$' { return 'currency-amount' }
        '^(?i:(?:pickup in |arrives in )?[\p{Nd}]{1,3}\s*(?:min|minutes?))$' { return 'time-estimate' }
        '^(?i:(?:rating\s*[: ]\s*)?[\p{Nd}][.,][\p{Nd}]{1,2}\s*(?:stars?)?)$' { return 'decimal-value' }
        '^(?i:[\p{Nd},]+\s*(?:completed )?(?:rides|trips))$' { return 'trip-count' }
        '^$' { return $null }
        default { return 'redacted-text' }
    }
}

try {
    & $adb -s $device.Serial shell uiautomator dump $deviceFile | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'The phone did not return an accessibility snapshot.' }
    $raw = & $adb -s $device.Serial shell cat $deviceFile | Out-String
    if ($LASTEXITCODE -ne 0 -or $raw.Length -gt 2000000 -or $raw -match '<!DOCTYPE') {
        throw 'The accessibility snapshot could not be read safely.'
    }
    try { [xml]$tree = $raw } catch { throw 'The phone returned an invalid accessibility snapshot.' }
    $raw = $null
    $rows = [System.Collections.Generic.List[object]]::new()
    function Add-SafeNode($Node, $Parent) {
        if ($Node.package -ne 'sinet.startup.inDriver' -or $Node.password -eq 'true' -or $rows.Count -ge 300) { return }
        $id = $Node.'resource-id' -replace '^.*:id/','' -replace '[\p{Nd}]+','_n_'
        if ($id -notmatch '^[a-z][a-z_]{0,78}$' -or $id -notmatch
            '^(?:[a-z_]*(?:trip|offer|driver|ride|pickup|fare|price|rating|review|payment|cancel|contact|share|message|scroll|list|item|title|card|button|dialog|field|container|arrival|vehicle|status|detail|support|nav)[a-z_]*)$') {
            $id = $null
        }
        if ($id) {
            $id = ($id.Split('_', [StringSplitOptions]::RemoveEmptyEntries) | ForEach-Object {
                if ($_ -in $idWords) { $_ } else { 'redacted' }
            }) -join '_'
        }
        $class = $Node.class -replace '^.*\.',''
        if ($class -notmatch '^[a-zA-Z]+(?:View|Layout|Button|Text|Box|Group|List)?$') { $class = 'View' }
        $index = $rows.Count
        $rows.Add([ordered]@{
            index = $index
            parent = $Parent
            id = $id
            role = $class
            visible = $Node.bounds -ne '[0,0][0,0]'
            interactive = $Node.clickable -eq 'true'
            enabled = $Node.enabled -eq 'true'
            selected = $Node.selected -eq 'true'
            checked = if ($Node.checkable -eq 'true') { $Node.checked -eq 'true' } else { $null }
            textKind = Get-TextKind $Node.text
            descriptionKind = Get-TextKind $Node.'content-desc'
        })
        foreach ($child in $Node.SelectNodes('./node')) { Add-SafeNode $child $index }
    }
    foreach ($root in $tree.SelectNodes('/hierarchy/node')) { Add-SafeNode $root $null }
    if (!$rows.Count) { throw 'Open inDrive in the foreground, then take a snapshot.' }
    New-Item -ItemType Directory -Path $folder -Force | Out-Null
    [ordered]@{ stage = $Stage; nodes = $rows.ToArray() } |
        ConvertTo-Json -Depth 5 | Set-Content -LiteralPath $out -Encoding UTF8
    Write-Output $out
} finally {
    & $adb -s $device.Serial shell rm -f $deviceFile | Out-Null
}
