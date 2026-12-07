param([Parameter(Mandatory)][string]$DevFlowRepository)
$ErrorActionPreference='Stop'
$msgRepo=Split-Path -Parent $PSScriptRoot
$devRepo=(Resolve-Path -LiteralPath $DevFlowRepository).Path
if(-not (Test-Path -LiteralPath (Join-Path $devRepo 'devflow-app/src/test/java/com/yunect/devflow/app/OpenDirectoryNetworkHarnessTest.java'))){throw 'DevFlow directory test harness is missing.'}
$dir=Join-Path $env:TEMP ('devflow-directory-test-'+[Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $dir | Out-Null
$previous=[Environment]::GetEnvironmentVariable('DEVFLOW_DIRECTORY_TEST_DIR','Process')
$env:DEVFLOW_DIRECTORY_TEST_DIR=$dir
$process=$null
try {
 $out=Join-Path $dir 'server.log';$err=Join-Path $dir 'server.err'
 $runner=Join-Path $dir 'runner.ps1'
 Set-Content -LiteralPath $runner -Encoding UTF8 -Value "& mvn -q -o -pl devflow-app -am '-Dtest=OpenDirectoryNetworkHarnessTest' '-Dsurefire.failIfNoSpecifiedTests=false' '-Ddevflow.directory-network-harness=true' test`nexit `$LASTEXITCODE"
 $process=Start-Process -FilePath (Get-Command pwsh).Source -ArgumentList @('-NoProfile','-File',('"'+$runner+'"')) -WorkingDirectory $devRepo -WindowStyle Hidden -PassThru -RedirectStandardOutput $out -RedirectStandardError $err
 $deadline=[DateTime]::UtcNow.AddMinutes(3);$ready=Join-Path $dir 'ready.json'
 while(-not (Test-Path -LiteralPath $ready) -and -not $process.HasExited -and [DateTime]::UtcNow -lt $deadline){Start-Sleep -Milliseconds 500;$process.Refresh()}
 if(-not (Test-Path -LiteralPath $ready)){if(Test-Path -LiteralPath $out){Get-Content -LiteralPath $out -Tail 30};if(Test-Path -LiteralPath $err){Get-Content -LiteralPath $err -Tail 20};throw 'DevFlow directory harness failed to start.'}
 Push-Location $msgRepo
 try {
  & mvn -q -o -pl msgflow-app -am '-Dtest=OpenDirectoryNetworkTest' '-Dsurefire.failIfNoSpecifiedTests=false' '-Dmsgflow.directory-network-test=true' test
  if($LASTEXITCODE -ne 0){throw 'msgFlow directory network test failed.'}
  [xml]$report=Get-Content -Raw 'msgflow-app/target/surefire-reports/TEST-com.yunect.msgflow.app.OpenDirectoryNetworkTest.xml'
  if([int]$report.testsuite.tests -ne 1 -or [int]$report.testsuite.failures -ne 0 -or [int]$report.testsuite.errors -ne 0 -or [int]$report.testsuite.skipped -ne 0){throw 'Directory network test did not run successfully.'}
 } finally {Pop-Location}
 New-Item -ItemType File -Path (Join-Path $dir 'done') -Force | Out-Null
 if(-not $process.WaitForExit(60000)){throw 'DevFlow directory harness did not stop.'}
 $process.Refresh();if($process.ExitCode -ne 0){throw 'DevFlow directory harness failed.'}
 Write-Output 'PASS: msgFlow directory proxy to isolated DevFlow over local HTTP and MySQL.'
} finally {
 if($process -and -not $process.HasExited){New-Item -ItemType File -Path (Join-Path $dir 'done') -Force | Out-Null;$process.WaitForExit(60000) | Out-Null;$process.Refresh()}
 [Environment]::SetEnvironmentVariable('DEVFLOW_DIRECTORY_TEST_DIR',$previous,'Process')
 if(-not $process -or $process.HasExited){foreach($name in @('ready.tmp','ready.json','done','server.log','server.err','runner.ps1')){$file=Join-Path $dir $name;if(Test-Path -LiteralPath $file){Remove-Item -LiteralPath $file}};Remove-Item -LiteralPath $dir}
 else {Write-Warning "Temporary harness still running; test files retained at $dir"}
}
