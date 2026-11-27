param(
    [string]$MavenSettings = '',
    [string]$FoundationRepository = '',
    [string]$MavenLocalRepository = ''
)
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root
$base = @('-B', '-ntp')
if ($MavenSettings) { $base += @('-s', $MavenSettings) }
if ($FoundationRepository) { $base += "-Dfoundation.repository.url=$FoundationRepository" }
if ($MavenLocalRepository) { $base += "-Dmaven.repo.local=$MavenLocalRepository" }
function Build-And-Inspect([bool]$enableNotification) {
    $argsForMaven = $base.Clone()
    if ($enableNotification) { $argsForMaven += '-Pnotification' }
    $argsForMaven += 'package'
    & mvn @argsForMaven
    if ($LASTEXITCODE -ne 0) { throw 'Maven package failed' }
    $entries = & jar tf 'msgflow-app/target/msgflow-app-0.1.0-SNAPSHOT.jar'
    if ($LASTEXITCODE -ne 0) { throw 'Unable to inspect application archive' }
    $hasFeature = [bool]($entries | Where-Object { $_ -match '^BOOT-INF/lib/msgflow-notification-0\.1\.0-SNAPSHOT\.jar$' })
    if ($hasFeature -ne $enableNotification) { throw "Unexpected notification artifact in assembled application: expected=$enableNotification actual=$hasFeature" }
}
Build-And-Inspect $false
Build-And-Inspect $true
Build-And-Inspect $false
Write-Output 'PASS: default → notification → default archive composition'
