param([Parameter(Mandatory=$true)][string]$BindAddress)
$ErrorActionPreference='Stop'
$repo=Split-Path -Parent $PSScriptRoot
$ip=$null
if(![Net.IPAddress]::TryParse($BindAddress,[ref]$ip) -or $ip.AddressFamily -ne [Net.Sockets.AddressFamily]::InterNetwork -or [Net.IPAddress]::IsLoopback($ip)){throw 'BindAddress must be a local non-loopback IPv4 address.'}
if(!(Get-NetIPAddress -AddressFamily IPv4 -IPAddress $BindAddress -ErrorAction SilentlyContinue)){throw 'BindAddress must belong to this host.'}
foreach($port in 19227..19230){if(Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue){throw "Test port $port is already in use."}}
$dir=Join-Path $repo ('build\reports\direct-chat-'+[guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $dir -Force | Out-Null
$env:MSGFLOW_CROSS_DIR=$dir;$env:MSGFLOW_CROSS_HOST=$BindAddress;$env:MSGFLOW_CROSS_KEYSTORE=Join-Path $dir 'server.p12';$env:MSGFLOW_BROWSER_CHAT_TEST='true'
$server=$null;$browsers=@()
try{
 & keytool -genkeypair -alias test -keyalg RSA -keysize 2048 -storetype PKCS12 -keystore $env:MSGFLOW_CROSS_KEYSTORE -storepass temporary-test-password -keypass temporary-test-password -dname "CN=$BindAddress" -ext "SAN=ip:$BindAddress" -validity 2 -noprompt *> $null
 if($LASTEXITCODE -ne 0){throw 'Test certificate generation failed.'}
 $server=Start-Process -FilePath (Get-Command pwsh).Source -ArgumentList @('-NoProfile','-File',('"'+(Join-Path $repo 'tools\test-local-chat-mysql.ps1')+'"'),'-OpenGrant','-ServeOpenApi') -WorkingDirectory $repo -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $dir 'server.log') -RedirectStandardError (Join-Path $dir 'server.err')
 $deadline=[DateTime]::UtcNow.AddSeconds(150)
 while(!(Test-Path (Join-Path $dir 'ready.json')) -and [DateTime]::UtcNow -lt $deadline){$server.Refresh();if($server.HasExited){throw 'Test server failed; see server.log.'};Start-Sleep -Milliseconds 300}
 if(!(Test-Path (Join-Path $dir 'ready.json'))){throw 'Test server timed out; see server.log.'}
 foreach($port in 19227..19230){
  $profile=Join-Path $dir "chrome-$port"
  $browser=Start-Process -FilePath 'C:\Program Files\Google\Chrome\Application\chrome.exe' -ArgumentList @('--headless=new','--disable-gpu','--disable-extensions','--ignore-certificate-errors',"--remote-debugging-port=$port",('--user-data-dir="'+$profile+'"'),'about:blank') -WindowStyle Hidden -PassThru
  $browsers+=$browser;$end=[DateTime]::UtcNow.AddSeconds(30);$ok=$false
  do{Start-Sleep -Milliseconds 300;try{$ok=(Invoke-WebRequest "http://127.0.0.1:$port/json/version" -TimeoutSec 1).StatusCode -eq 200}catch{$ok=$false}}while(!$ok -and [DateTime]::UtcNow -lt $end)
  if(!$ok){throw "Browser $port failed."}
 }
 & node (Join-Path $repo 'tools\test-browser-direct-chat.cjs')
 if($LASTEXITCODE -ne 0){throw 'Browser scenario failed.'}
 New-Item -ItemType File -Path (Join-Path $dir 'done') -Force | Out-Null
 if(!$server.WaitForExit(30000)){throw 'Test server did not stop.'}
 $server.Refresh();if($server.ExitCode -ne 0){throw 'Test server failed; see server.log.'}
}finally{
 New-Item -ItemType File -Path (Join-Path $dir 'done') -Force | Out-Null
 if($server -and !$server.HasExited){$server.WaitForExit(30000)|Out-Null}
 foreach($p in $browsers){if(!$p.HasExited){Stop-Process -Id $p.Id -ErrorAction SilentlyContinue}}
 foreach($name in @('ready.json','server.p12')){$file=Join-Path $dir $name;if(Test-Path -LiteralPath $file){Remove-Item -LiteralPath $file -Force}}
 Write-Output "Test logs: $dir"
}
