param([Parameter(Mandatory=$true)][string]$DevFlowRepository,[switch]$Session)
$ErrorActionPreference = 'Stop'
$repo = Split-Path -Parent $PSScriptRoot
$devRepo = (Resolve-Path -LiteralPath $DevFlowRepository).Path
$launcher = Join-Path $devRepo 'tools/test-cross-product-harness.ps1'
if (-not (Test-Path -LiteralPath $launcher)) { throw 'DevFlow test harness is missing.' }
$testDir = Join-Path $env:TEMP ('msgflow-cross-' + [Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $testDir | Out-Null
$previous = [Environment]::GetEnvironmentVariable('DEVFLOW_CROSS_TEST_DIR', 'Process')
$env:DEVFLOW_CROSS_TEST_DIR = $testDir
$process = $null
try {
    $stdout = Join-Path $testDir 'devflow.stdout.log'
    $stderr = Join-Path $testDir 'devflow.stderr.log'
    $process = Start-Process -FilePath (Get-Command pwsh).Source -ArgumentList @('-NoProfile','-File',('"' + $launcher + '"')) `
        -WorkingDirectory $devRepo -WindowStyle Hidden -PassThru -RedirectStandardOutput $stdout -RedirectStandardError $stderr
    $deadline = [DateTime]::UtcNow.AddMinutes(2)
    $ready = Join-Path $testDir 'ready.json'
    while (-not (Test-Path -LiteralPath $ready) -and -not $process.HasExited -and [DateTime]::UtcNow -lt $deadline) { Start-Sleep -Seconds 1; $process.Refresh() }
    if (-not (Test-Path -LiteralPath $ready)) {
        if (Test-Path -LiteralPath $stdout) { Get-Content -LiteralPath $stdout -Tail 50 }
        if (Test-Path -LiteralPath $stderr) { Get-Content -LiteralPath $stderr -Tail 30 }
        throw 'DevFlow test harness did not become ready.'
    }
    Push-Location $repo
    try {
        $testName = if ($Session) { 'CrossProductSessionNetworkTest' } else { 'CrossProductDraftNetworkTest' }
        $report = "msgflow-app/target/surefire-reports/TEST-com.yunect.msgflow.app.$testName.xml"
        if (Test-Path -LiteralPath $report) { Remove-Item -LiteralPath $report }
        & mvn '-Pworkflow,desktop-session' -pl msgflow-app -am test "-Dtest=$testName" '-Dsurefire.failIfNoSpecifiedTests=false' '-Dmsgflow.cross-product-http-test=true' '-Dmsgflow.cross-product-session-test=true' -q
        if ($LASTEXITCODE -ne 0) { throw 'msgFlow cross-product test failed.' }
        if (-not (Test-Path -LiteralPath $report)) { throw 'Missing msgFlow cross-product test report.' }
        [xml]$result = Get-Content -LiteralPath $report -Raw
        if ([int]$result.testsuite.tests -ne 1 -or [int]$result.testsuite.failures -ne 0 -or [int]$result.testsuite.errors -ne 0 -or [int]$result.testsuite.skipped -ne 0) { throw 'msgFlow cross-product test did not execute successfully.' }
    } finally { Pop-Location }
    New-Item -ItemType File -Path (Join-Path $testDir 'done') -Force | Out-Null
    if (-not $process.WaitForExit(60000)) { throw 'DevFlow test harness did not stop in time.' }
    $process.Refresh()
    if ($process.ExitCode -ne 0) { Get-Content -LiteralPath $stdout -Tail 50; Get-Content -LiteralPath $stderr -Tail 30; throw 'DevFlow test harness failed.' }
    Write-Output 'PASS: msgFlow to DevFlow HTTP contract with temporary databases and simulated Identity.'
} finally {
    if ($process -and -not $process.HasExited) {
        New-Item -ItemType File -Path (Join-Path $testDir 'done') -Force | Out-Null
        $process.WaitForExit(60000) | Out-Null
        $process.Refresh()
    }
    [Environment]::SetEnvironmentVariable('DEVFLOW_CROSS_TEST_DIR', $previous, 'Process')
    if (-not $process -or $process.HasExited) {
        foreach ($name in @('ready.tmp','ready.json','done','devflow.stdout.log','devflow.stderr.log')) {
            $file = Join-Path $testDir $name
            if (Test-Path -LiteralPath $file) { Remove-Item -LiteralPath $file }
        }
        Remove-Item -LiteralPath $testDir
    } else { Write-Warning "Local test process still running; temporary files retained in $testDir" }
}
