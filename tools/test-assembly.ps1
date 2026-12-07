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
function Build-And-Inspect([bool]$enableNotification, [bool]$enableWorkflow, [bool]$enableStorage = $false) {
    $argsForMaven = $base.Clone()
    $profiles = @()
    if ($enableNotification) { $profiles += 'notification' }
    if ($enableWorkflow) { $profiles += 'workflow' }
    if ($enableStorage) { $profiles += 'core-storage' }
    if ($profiles.Count) { $argsForMaven += ('-P' + ($profiles -join ',')) }
    $argsForMaven += 'package'
    & mvn @argsForMaven
    if ($LASTEXITCODE -ne 0) { throw 'Maven package failed' }
    $entries = & jar tf 'msgflow-app/target/msgflow-app-0.1.0-SNAPSHOT.jar'
    if ($LASTEXITCODE -ne 0) { throw 'Unable to inspect application archive' }
    $hasFeature = [bool]($entries | Where-Object { $_ -match '^BOOT-INF/lib/msgflow-notification-0\.1\.0-SNAPSHOT\.jar$' })
    if ($hasFeature -ne $enableNotification) { throw "Unexpected notification artifact in assembled application: expected=$enableNotification actual=$hasFeature" }
    $hasWorkflow = [bool]($entries | Where-Object { $_ -match '^BOOT-INF/lib/msgflow-workflow-0\.1\.0-SNAPSHOT\.jar$' })
    if ($hasWorkflow -ne $enableWorkflow) { throw "Unexpected workflow artifact in assembled application: expected=$enableWorkflow actual=$hasWorkflow" }
    foreach ($pattern in @('^BOOT-INF/lib/yun-starter-jdbc-mysql-', '^BOOT-INF/lib/mysql-connector-j-', '^BOOT-INF/lib/HikariCP-')) {
        $present = [bool]($entries | Where-Object { $_ -match $pattern })
        if ($present -ne $enableStorage) { throw "Unexpected core storage library: $pattern expected=$enableStorage actual=$present" }
    }
}
Build-And-Inspect $false $false
Build-And-Inspect $false $true
Build-And-Inspect $true $true
Build-And-Inspect $true $false
Build-And-Inspect $false $false $true
Build-And-Inspect $false $false
Write-Output 'PASS: default → workflow → both → notification → core storage → default archive composition'
