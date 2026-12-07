param([Parameter(Mandatory)][string]$DevFlowRepository,[Parameter(Mandatory)][string]$BindAddress)
$ErrorActionPreference='Stop'
$repo=Split-Path -Parent $PSScriptRoot
$devRepo=(Resolve-Path -LiteralPath $DevFlowRepository).Path
if(-not (Test-Path -LiteralPath (Join-Path $devRepo 'devflow-app/src/test/java/com/yunect/devflow/app/MsgFlowIsolatedHandoffTest.java'))){throw 'DevFlow cross-product test is missing.'}
$ip=$null;if(-not [Net.IPAddress]::TryParse($BindAddress,[ref]$ip) -or $ip.AddressFamily -ne [Net.Sockets.AddressFamily]::InterNetwork -or [Net.IPAddress]::IsLoopback($ip) -or -not (Get-NetIPAddress -AddressFamily IPv4 | Where-Object IPAddress -eq $BindAddress)){throw 'BindAddress must be an assigned non-loopback IPv4 address.'}
$dir=Join-Path $env:TEMP ('msgflow-open-api-test-'+[Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $dir | Out-Null
$variables=@('MSGFLOW_CROSS_DIR','MSGFLOW_CROSS_KEYSTORE','MSGFLOW_CROSS_HOST');$previous=@{};foreach($name in $variables){$previous[$name]=[Environment]::GetEnvironmentVariable($name,'Process')}
$process=$null
try {
 $env:MSGFLOW_CROSS_DIR=$dir;$env:MSGFLOW_CROSS_KEYSTORE=Join-Path $dir 'server.p12';$env:MSGFLOW_CROSS_HOST=$BindAddress
 & keytool -genkeypair -alias test -keyalg RSA -keysize 2048 -storetype PKCS12 -keystore $env:MSGFLOW_CROSS_KEYSTORE -storepass temporary-test-password -keypass temporary-test-password -dname "CN=$BindAddress" -ext "SAN=ip:$BindAddress" -validity 2 -noprompt *> $null
 if($LASTEXITCODE -ne 0){throw 'Could not create the temporary test certificate.'}
 $launcher=Join-Path $repo 'tools/serve-open-api-harness.ps1'
 $process=Start-Process -FilePath (Get-Command pwsh).Source -ArgumentList @('-NoProfile','-File',('"'+$launcher+'"')) -WorkingDirectory $repo -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $dir 'server.log') -RedirectStandardError (Join-Path $dir 'server.err')
 $deadline=[DateTime]::UtcNow.AddMinutes(2);$ready=Join-Path $dir 'ready.json'
 while(-not (Test-Path -LiteralPath $ready) -and -not $process.HasExited -and [DateTime]::UtcNow -lt $deadline){Start-Sleep -Milliseconds 500;$process.Refresh()}
 if(-not (Test-Path -LiteralPath $ready)){throw 'The temporary msgFlow HTTPS server did not become ready.'}
 Push-Location $devRepo
 try {
  & mvn -q -pl devflow-app -am '-Dtest=MsgFlowIsolatedHandoffTest' '-Dsurefire.failIfNoSpecifiedTests=false' '-Ddevflow.msgflow-isolated-cross-test=true' "-Djavax.net.ssl.trustStore=$env:MSGFLOW_CROSS_KEYSTORE" '-Djavax.net.ssl.trustStorePassword=temporary-test-password' '-Djavax.net.ssl.trustStoreType=PKCS12' test
  if($LASTEXITCODE -ne 0){throw 'DevFlow cross-product test failed.'}
  [xml]$result=Get-Content -Raw 'devflow-app/target/surefire-reports/TEST-com.yunect.devflow.app.MsgFlowIsolatedHandoffTest.xml'
  if([int]$result.testsuite.tests -ne 1 -or [int]$result.testsuite.failures -ne 0 -or [int]$result.testsuite.errors -ne 0 -or [int]$result.testsuite.skipped -ne 0){throw 'Cross-product test did not complete.'}
 } finally {Pop-Location}
 New-Item -ItemType File -Path (Join-Path $dir 'done') -Force | Out-Null
 if(-not $process.WaitForExit(30000)){throw 'The temporary msgFlow server did not stop.'}
 $process.Refresh();if($process.ExitCode -ne 0){throw 'The msgFlow harness failed.'}
 Write-Output 'PASS: msgFlow HTTPS Open API and DevFlow isolated project/work-item stores (test-only guard bypass).'
} finally {
 if($process -and -not $process.HasExited){New-Item -ItemType File -Path (Join-Path $dir 'done') -Force | Out-Null;$process.WaitForExit(30000) | Out-Null;$process.Refresh()}
 foreach($name in $variables){[Environment]::SetEnvironmentVariable($name,$previous[$name],'Process')}
 if(-not $process -or $process.HasExited){foreach($name in @('ready.tmp','ready.json','done','server.p12','server.log','server.err','fail-next-completion')){$file=Join-Path $dir $name;if(Test-Path -LiteralPath $file){Remove-Item -LiteralPath $file}};Remove-Item -LiteralPath $dir}
 else {Write-Warning "Temporary server still running; test files retained at $dir"}
}
