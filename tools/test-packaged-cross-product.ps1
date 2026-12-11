param(
 [Parameter(Mandatory=$true)][string]$DevFlowRepository,
 [string]$DevFlowJar,
 [string]$MysqlImage='mysql:8.4.13',
 [string]$MsgFlowContainerImage,
 [Parameter(Mandatory=$true)][string]$BindAddress,
 [switch]$PackagedMsgFlow,
 [switch]$BuiltDevFlowWeb,
 [string]$ExistingDevFlowWeb,
 [switch]$OnboardUsers,
 [switch]$DirectApiKey,
 [switch]$TestIsolatedDevFlow,
 [switch]$TestIsolatedPackagedDevFlow,
 [switch]$UseExistingMsgFlowJar,
 [int]$BrowserDebugPort=19227,
 [int]$FrontendPort=15175
)
$ErrorActionPreference='Stop'
if($OnboardUsers -and !$PackagedMsgFlow){throw 'OnboardUsers requires PackagedMsgFlow.'}
if($OnboardUsers -and $DirectApiKey){foreach($name in @('MSGFLOW_TEST_LONG_DISCUSSION','MSGFLOW_TEST_CANCEL_RETURN','MSGFLOW_TEST_DIRECT_RELOAD','MSGFLOW_TEST_DURABLE_RECOVERY','MSGFLOW_TEST_ACTUAL_LINK_FAILURE')){if([Environment]::GetEnvironmentVariable($name,'Process') -eq 'true'){throw "OnboardUsers with DirectApiKey does not support $name."}}}
if($TestIsolatedDevFlow -and (!$PackagedMsgFlow -or !$DirectApiKey)){throw 'TestIsolatedDevFlow requires PackagedMsgFlow and DirectApiKey.'}
if($TestIsolatedPackagedDevFlow -and (!$PackagedMsgFlow -or !$DirectApiKey -or $TestIsolatedDevFlow)){throw 'TestIsolatedPackagedDevFlow requires PackagedMsgFlow and DirectApiKey and cannot use the in-process fixture.'}
if($UseExistingMsgFlowJar -and !$PackagedMsgFlow){throw 'UseExistingMsgFlowJar requires PackagedMsgFlow.'}
if($MsgFlowContainerImage -and !($PackagedMsgFlow -and $UseExistingMsgFlowJar)){throw 'MsgFlowContainerImage requires PackagedMsgFlow and UseExistingMsgFlowJar.'}
if($ExistingDevFlowWeb -and !$BuiltDevFlowWeb){throw 'ExistingDevFlowWeb requires BuiltDevFlowWeb.'}
if($ExistingDevFlowWeb){$ExistingDevFlowWeb=(Resolve-Path -LiteralPath $ExistingDevFlowWeb).Path;if(!(Test-Path -LiteralPath (Join-Path $ExistingDevFlowWeb 'index.html') -PathType Leaf)){throw 'Existing DevFlow frontend is missing index.html.'}}
if(!$TestIsolatedDevFlow -and [string]::IsNullOrWhiteSpace($DevFlowJar)){throw 'DevFlowJar is required for the packaged DevFlow test.'}
if($OnboardUsers){$env:MSGFLOW_TEST_ONBOARDING='true'}else{$env:MSGFLOW_TEST_ONBOARDING='false'}
$msg=Split-Path -Parent $PSScriptRoot
$dev=(Resolve-Path -LiteralPath $DevFlowRepository).Path
if(!$TestIsolatedDevFlow){$env:DEVFLOW_PACKAGED_JAR=(Resolve-Path -LiteralPath $DevFlowJar).Path}
elseif(!(Test-Path -LiteralPath (Join-Path $dev 'devflow-app/src/test/java/com/yunect/devflow/app/MsgFlowIsolatedBrowserHarnessTest.java'))){throw 'DevFlow isolated browser fixture is missing.'}
if($TestIsolatedPackagedDevFlow -and !(Test-Path -LiteralPath (Join-Path $dev 'devflow-app/src/test/java/com/yunect/devflow/app/MsgFlowIsolatedPackagedBrowserHarnessTest.java'))){throw 'DevFlow isolated packaged browser fixture is missing.'}
$ip=$null
if(![System.Net.IPAddress]::TryParse($BindAddress,[ref]$ip) -or $ip.AddressFamily -ne [System.Net.Sockets.AddressFamily]::InterNetwork -or [System.Net.IPAddress]::IsLoopback($ip)){throw 'BindAddress must be a local non-loopback IPv4 address.'}
if(!(Get-NetIPAddress -AddressFamily IPv4 -IPAddress $BindAddress -ErrorAction SilentlyContinue)){throw 'BindAddress must belong to this host.'}
if($BrowserDebugPort -lt 1024 -or $BrowserDebugPort -gt 65535 -or $FrontendPort -lt 1024 -or $FrontendPort -gt 65535){throw 'Test ports must be between 1024 and 65535.'}
foreach($port in $FrontendPort,18444,18445,18446,$BrowserDebugPort){if(Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue){throw "Test port $port is already in use."}}
$env:MSGFLOW_TEST_VITE_PORT=[string]$FrontendPort
$env:MSGFLOW_TEST_DIRECT_API=if($DirectApiKey){'true'}else{'false'}
$env:MSGFLOW_TEST_MSGFLOW_CONTAINER=if($MsgFlowContainerImage){'true'}else{'false'}
$env:MSGFLOW_TEST_GROUP_HANDOFF='true'
$dir=Join-Path $msg ('build\reports\link-recovery-'+[guid]::NewGuid().ToString('N'));New-Item -ItemType Directory $dir | Out-Null
$originalTemp=[Environment]::GetEnvironmentVariable('TEMP','Process');$originalTmp=[Environment]::GetEnvironmentVariable('TMP','Process')
$testTemp=Join-Path $dir 'tmp';New-Item -ItemType Directory -Path $testTemp | Out-Null
$env:TEMP=$testTemp;$env:TMP=$testTemp
$env:MSGFLOW_CROSS_DIR=$dir;$env:MSGFLOW_CROSS_HOST=$BindAddress;$env:MSGFLOW_CROSS_KEYSTORE=Join-Path $dir 'server.p12';$env:MSGFLOW_CROSS_CLIENT_ORIGIN='https://127.0.0.1:18444';$env:MSGFLOW_CDP_PORT=[string]$BrowserDebugPort;if($env:MSGFLOW_TEST_GROUP_HANDOFF -eq 'true'){$env:MSGFLOW_TEST_FAIL_LINK='false';$env:MSGFLOW_BROWSER_CHAT_TEST='true'}else{$env:MSGFLOW_TEST_FAIL_LINK='true'}
$san="SAN=ip:$BindAddress,ip:127.0.0.1";if($MsgFlowContainerImage){$san+=',dns:host.docker.internal'}
& keytool -genkeypair -alias test -keyalg RSA -keysize 2048 -storetype PKCS12 -keystore $env:MSGFLOW_CROSS_KEYSTORE -storepass temporary-test-password -keypass temporary-test-password -dname "CN=$BindAddress" -ext $san -validity 2 -noprompt *> $null
if($LASTEXITCODE -ne 0){throw 'certificate generation failed'}
if($DirectApiKey){
 $cert=Join-Path $dir 'test-cert.pem';$env:MSGFLOW_CROSS_TRUSTSTORE=Join-Path $dir 'trust.p12'
 & keytool -exportcert -rfc -alias test -keystore $env:MSGFLOW_CROSS_KEYSTORE -storepass temporary-test-password -file $cert *> $null
 if($LASTEXITCODE -ne 0){throw 'test certificate export failed'}
 & keytool -importcert -noprompt -alias test -file $cert -keystore $env:MSGFLOW_CROSS_TRUSTSTORE -storetype PKCS12 -storepass temporary-test-password *> $null
 if($LASTEXITCODE -ne 0){throw 'test truststore creation failed'}
}
$pwsh=(Get-Command pwsh).Source;$processes=@()
function Start-Logged([string]$name,[string]$exe,[string[]]$arguments,[string]$cwd){$p=Start-Process -FilePath $exe -ArgumentList $arguments -WorkingDirectory $cwd -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $dir "$name.log") -RedirectStandardError (Join-Path $dir "$name.err");$script:processes+= $p;return $p}
function Wait-File([string]$name,[int]$seconds,[System.Diagnostics.Process]$p){$until=[DateTime]::UtcNow.AddSeconds($seconds);while(!(Test-Path (Join-Path $dir $name)) -and [DateTime]::UtcNow -lt $until){$p.Refresh();if($p.HasExited){throw "$name process exited: $($p.ExitCode)"};Start-Sleep -Milliseconds 300};if(!(Test-Path (Join-Path $dir $name))){throw "$name timed out"}}
try{
 $msgflowMode=if($PackagedMsgFlow){'-ServePackagedOpenApi'}else{'-ServeOpenApi'}
 $serverArgs=@('-NoProfile','-File',('"'+(Join-Path $msg 'tools\test-local-chat-mysql.ps1')+'"'),'-OpenGrant',$msgflowMode,'-Image',$MysqlImage)
 if($UseExistingMsgFlowJar){$serverArgs+='-UseExistingJar'}
 if($MsgFlowContainerImage){$serverArgs+=@('-ContainerImage',$MsgFlowContainerImage)}
 $server=Start-Logged 'msgflow' $pwsh $serverArgs $msg
 Wait-File 'ready.json' 150 $server
 if($env:MSGFLOW_TEST_BUNDLE_SCHEMA_DIRECTORY){$marker=Join-Path $dir 'bundle-schema-applied.txt';if(!(Test-Path -LiteralPath $marker -PathType Leaf) -or (Get-Content -LiteralPath $marker -Raw).Trim() -ne 'identity,core,workflow'){throw '测试服务未确认使用试用包中的模块结构文件。'}}
 if($env:MSGFLOW_TEST_ACTUAL_LINK_FAILURE -eq 'true'){
  if(!$DirectApiKey -or !$PackagedMsgFlow -or $TestIsolatedDevFlow -or $TestIsolatedPackagedDevFlow){throw 'Actual link failure requires the packaged direct API scenario.'}
  $faultCode=@'
const https=require('https'),fs=require('fs');const dir=process.env.MSGFLOW_CROSS_DIR;const origin=new URL(JSON.parse(fs.readFileSync(dir+'/ready.json','utf8')).origin);let failed=false;
https.createServer({pfx:fs.readFileSync(process.env.MSGFLOW_CROSS_KEYSTORE),passphrase:'temporary-test-password'},(req,res)=>{
 if(!failed&&req.url==='/open-api/v1/discussion-grants/complete'&&fs.existsSync(dir+'/fail-next-completion')){failed=true;fs.writeFileSync(dir+'/completion-failed','503');res.writeHead(503);res.end();req.resume();return}
 const upstream=https.request({hostname:origin.hostname,port:origin.port,path:req.url,method:req.method,headers:req.headers,ca:fs.readFileSync(dir+'/test-cert.pem')},r=>{res.writeHead(r.statusCode,r.headers);r.pipe(res)});upstream.on('error',()=>{res.writeHead(502);res.end()});req.pipe(upstream);
}).listen(18446,process.env.MSGFLOW_CROSS_HOST);
'@
  $fault=Join-Path $dir 'fault-proxy.cjs';Set-Content -LiteralPath $fault -Value $faultCode -Encoding utf8
  $faultProcess=Start-Logged 'fault-proxy' (Get-Command node).Source @('"'+$fault+'"') $msg
 }
 if($env:MSGFLOW_TEST_RUNTIME_ORIGIN -eq 'true'){$env:VITE_MSGFLOW_ORIGIN=''}else{$env:VITE_MSGFLOW_ORIGIN=(Get-Content (Join-Path $dir 'ready.json') -Raw | ConvertFrom-Json).origin}
 $child=Join-Path $dir 'devflow-launch.ps1'
 if($TestIsolatedPackagedDevFlow){Set-Content -LiteralPath $child -Encoding utf8 -Value @'
& mvn -q -pl devflow-app -am '-Dtest=MsgFlowIsolatedPackagedBrowserHarnessTest' '-Dsurefire.failIfNoSpecifiedTests=false' '-Ddevflow.msgflow-isolated-packaged-browser=true' "-Djavax.net.ssl.trustStore=$env:MSGFLOW_CROSS_KEYSTORE" '-Djavax.net.ssl.trustStorePassword=temporary-test-password' '-Djavax.net.ssl.trustStoreType=PKCS12' test
exit $LASTEXITCODE
'@}elseif($TestIsolatedDevFlow){Set-Content -LiteralPath $child -Encoding utf8 -Value @'
& mvn -q -pl devflow-app -am '-Dtest=MsgFlowIsolatedBrowserHarnessTest' '-Dsurefire.failIfNoSpecifiedTests=false' '-Ddevflow.msgflow-isolated-browser=true' "-Djavax.net.ssl.trustStore=$env:MSGFLOW_CROSS_KEYSTORE" '-Djavax.net.ssl.trustStorePassword=temporary-test-password' '-Djavax.net.ssl.trustStoreType=PKCS12' test
exit $LASTEXITCODE
'@}else{Set-Content -LiteralPath $child -Encoding utf8 -Value @'
& mvn -q -pl devflow-app -am '-Dtest=MsgFlowPackagedBrowserHarnessTest' '-Dsurefire.failIfNoSpecifiedTests=false' '-Ddevflow.msgflow-browser-harness=true' "-Djavax.net.ssl.trustStore=$env:MSGFLOW_CROSS_KEYSTORE" '-Djavax.net.ssl.trustStorePassword=temporary-test-password' '-Djavax.net.ssl.trustStoreType=PKCS12' test
exit $LASTEXITCODE
'@}
 $backendStarted=[DateTime]::UtcNow
 $backend=Start-Logged 'devflow' $pwsh @('-NoProfile','-File',('"'+$child+'"')) $dev
 Wait-File 'dev-ready.json' 180 $backend
 $meta=Get-Content (Join-Path $dir 'dev-ready.json') -Raw | ConvertFrom-Json;$env:DEVFLOW_TEST_BACKEND_PORT=([uri]$meta.origin).Port;$env:VITE_LOCAL_AUTH='true'
 $qa=Join-Path $dev ('devflow-web\build\msgflow-packaged-'+[guid]::NewGuid().ToString('N'));New-Item -ItemType Directory -Path $qa -Force | Out-Null
 $config=Join-Path $qa 'vite.config.ts';Set-Content -LiteralPath $config -Encoding utf8 -Value "import { mergeConfig } from 'vite'; import config from '../../vite.config'; export default mergeConfig(config, { cacheDir: process.env.MSGFLOW_VITE_CACHE });"
 $env:MSGFLOW_VITE_CACHE=Join-Path $dir 'vite-cache';$env:MSGFLOW_TEST_VITE_CONFIG=('build/'+(Split-Path $qa -Leaf)+'/vite.config.ts')
 $viteScript=Join-Path $dir 'vite-launch.ps1'
 if($BuiltDevFlowWeb){
  $env:MSGFLOW_TEST_WEB_DIST=if($ExistingDevFlowWeb){$ExistingDevFlowWeb}else{Join-Path $dir 'devflow-web-dist'}
  Push-Location (Join-Path $dev 'devflow-web')
  try{
   if(!$ExistingDevFlowWeb){
    & pnpm run typecheck *> (Join-Path $dir 'web-typecheck.log');if($LASTEXITCODE -ne 0){throw 'DevFlow frontend typecheck failed; see web-typecheck.log'}
    & pnpm exec vite build --config $env:MSGFLOW_TEST_VITE_CONFIG --outDir $env:MSGFLOW_TEST_WEB_DIST *> (Join-Path $dir 'web-build.log');if($LASTEXITCODE -ne 0){throw 'DevFlow frontend build failed; see web-build.log'}
   }else{Set-Content -LiteralPath (Join-Path $dir 'web-typecheck.log') -Value 'Existing frontend artifact used; current source typecheck was not run.' -Encoding utf8}
  }finally{Pop-Location}
  Set-Content -LiteralPath $viteScript -Encoding utf8 -Value '& pnpm exec vite preview --config $env:MSGFLOW_TEST_VITE_CONFIG --outDir $env:MSGFLOW_TEST_WEB_DIST --host 127.0.0.1 --port $env:MSGFLOW_TEST_VITE_PORT --strictPort'
 }else{Set-Content -LiteralPath $viteScript -Encoding utf8 -Value '& pnpm exec vite --config $env:MSGFLOW_TEST_VITE_CONFIG --host 127.0.0.1 --port $env:MSGFLOW_TEST_VITE_PORT --strictPort'}
 $vite=Start-Logged 'vite' $pwsh @('-NoProfile','-File',('"'+$viteScript+'"')) (Join-Path $dev 'devflow-web')
 if($BuiltDevFlowWeb){
  $until=[DateTime]::UtcNow.AddSeconds(30);$page=$null
  do{Start-Sleep -Milliseconds 400;try{$page=Invoke-WebRequest "http://127.0.0.1:$FrontendPort/" -TimeoutSec 1}catch{}}while(!$page -and [DateTime]::UtcNow -lt $until)
  if(!$page -or $page.Content -notmatch '/assets/[^" ]+\.js' -or $page.Content -match '@vite/client'){throw 'Built DevFlow frontend did not start; see vite logs'}
 }
 $proxyCode=@'
const https=require('https'),http=require('http'),fs=require('fs');const options={pfx:fs.readFileSync(process.env.MSGFLOW_CROSS_KEYSTORE),passphrase:'temporary-test-password'};const handler=(req,res)=>{const port=Number(process.env.MSGFLOW_TEST_VITE_PORT),headers={...req.headers,host:'127.0.0.1:'+port};const upstream=http.request({hostname:'127.0.0.1',port,path:req.url,method:req.method,headers},r=>{if(req.url.startsWith('/api/'))fs.appendFileSync(process.env.MSGFLOW_CROSS_DIR+'/proxy-status.log',req.method+' '+req.url.split('?')[0]+' '+r.statusCode+' key='+(req.headers['x-api-key']?'present':'absent')+' type='+(r.headers['content-type']||'none')+'\n');res.writeHead(r.statusCode,r.headers);r.pipe(res)});upstream.on('error',()=>{res.writeHead(502);res.end()});req.pipe(upstream)};https.createServer(options,handler).listen(18444,'127.0.0.1');if(process.env.MSGFLOW_TEST_DIRECT_API==='true')https.createServer(options,handler).listen(18445,process.env.MSGFLOW_TEST_MSGFLOW_CONTAINER==='true'?'127.0.0.1':process.env.MSGFLOW_CROSS_HOST);
'@
 $proxy=Join-Path $dir 'proxy.cjs';Set-Content -LiteralPath $proxy -Value $proxyCode -Encoding utf8
 $node=(Get-Command node).Source;$proxyProcess=Start-Logged 'proxy' $node @('"'+$proxy+'"') $msg
 if($DirectApiKey){$health='';$proxyHost=if($MsgFlowContainerImage){'127.0.0.1'}else{$BindAddress};for($attempt=0;$attempt -lt 30;$attempt++){Start-Sleep -Milliseconds 400;$health=(& curl.exe -s -o NUL -w '%{http_code}' --noproxy '*' --cacert $cert "https://${proxyHost}:18445/api/open/v1/me" 2>$null);if($health -eq '401'){break}};if($health -ne '401'){throw "Test DevFlow proxy health failed: $health"}}
 $chrome='C:\Program Files\Google\Chrome\Application\chrome.exe';$profile=Join-Path $dir 'chrome-profile'
 $browser=Start-Logged 'chrome' $chrome @('--headless=new','--disable-gpu','--ignore-certificate-errors',('--remote-debugging-port='+$BrowserDebugPort),('--user-data-dir="'+$profile+'"'),'about:blank') $msg
 $until=[DateTime]::UtcNow.AddSeconds(30);do{Start-Sleep -Milliseconds 500;try{$ok=(Invoke-WebRequest "http://127.0.0.1:$BrowserDebugPort/json/version" -TimeoutSec 1).StatusCode -eq 200}catch{$ok=$false}}while(!$ok -and [DateTime]::UtcNow -lt $until);if(!$ok){throw 'browser unavailable'}
 $scenario=if($env:MSGFLOW_TEST_REQUIREMENT_E2E -eq 'true'){'tools\test-browser-requirement-live.cjs'}elseif($DirectApiKey){'tools\test-browser-direct-live.cjs'}else{'tools\test-browser-cross-flow.cjs'}
 & node (Join-Path $msg $scenario);if($LASTEXITCODE -ne 0){throw 'browser scenario failed'}
 New-Item -ItemType File -Path (Join-Path $dir 'dev-done') -Force | Out-Null;New-Item -ItemType File -Path (Join-Path $dir 'done') -Force | Out-Null
 if(!$backend.WaitForExit(30000) -or !$server.WaitForExit(30000)){throw 'test servers did not stop'}
 $backend.Refresh();$server.Refresh();if($backend.ExitCode -ne 0 -or $server.ExitCode -ne 0){throw 'test server failure'}
 $testName=if($TestIsolatedPackagedDevFlow){'MsgFlowIsolatedPackagedBrowserHarnessTest'}elseif($TestIsolatedDevFlow){'MsgFlowIsolatedBrowserHarnessTest'}else{'MsgFlowPackagedBrowserHarnessTest'}
 $report=Join-Path $dev "devflow-app/target/surefire-reports/TEST-com.yunect.devflow.app.$testName.xml"
 if(!(Test-Path -LiteralPath $report) -or (Get-Item -LiteralPath $report).LastWriteTimeUtc -lt $backendStarted.AddSeconds(-2)){throw 'DevFlow test report missing or stale'}
 [xml]$testResult=Get-Content -LiteralPath $report -Raw
 if([int]$testResult.testsuite.tests -ne 1 -or [int]$testResult.testsuite.failures -ne 0 -or [int]$testResult.testsuite.errors -ne 0 -or [int]$testResult.testsuite.skipped -ne 0){throw 'DevFlow browser harness did not complete successfully'}
 if($TestIsolatedPackagedDevFlow){Write-Output "PASS isolation-dev packaged DevFlow cross-product browser (pilot guard remains enabled): $dir"}elseif($TestIsolatedDevFlow){Write-Output "PASS test-only isolated DevFlow browser (production guard remains enabled): $dir"}else{Write-Output "PASS packaged cross-product browser: $dir"}
} finally {
 New-Item -ItemType File -Path (Join-Path $dir 'dev-done') -Force | Out-Null;New-Item -ItemType File -Path (Join-Path $dir 'done') -Force | Out-Null
 foreach($p in @($server,$backend)){if($p){$p.WaitForExit(30000) | Out-Null}}
 foreach($p in @($browser,$proxyProcess,$faultProcess,$vite)){if($p -and !$p.HasExited){Stop-Process -Id $p.Id -ErrorAction SilentlyContinue}}
 $listener=Get-NetTCPConnection -State Listen -LocalPort $FrontendPort -ErrorAction SilentlyContinue | Select-Object -First 1
 if($listener){$owner=Get-CimInstance Win32_Process -Filter "ProcessId=$($listener.OwningProcess)";if($owner.CommandLine -like ('*vite.js*'+$env:MSGFLOW_TEST_VITE_CONFIG+'*')){Stop-Process -Id $owner.ProcessId -ErrorAction SilentlyContinue}}
 if($DirectApiKey){foreach($name in @('ready.json','server.p12','test-cert.pem','trust.p12')){$file=Join-Path $dir $name;if(Test-Path -LiteralPath $file){Remove-Item -LiteralPath $file -Force}}}
 [Environment]::SetEnvironmentVariable('TEMP',$originalTemp,'Process');[Environment]::SetEnvironmentVariable('TMP',$originalTmp,'Process')
 Write-Output "Test logs: $dir"
}


