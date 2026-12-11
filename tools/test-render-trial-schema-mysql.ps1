param([Parameter(Mandatory=$true)][string]$SchemaDirectory,[switch]$Easemob)
$ErrorActionPreference='Stop'
$directory=(Resolve-Path -LiteralPath $SchemaDirectory).Path
$modules=@('core','workflow','identity')
if($Easemob){$modules+='easemob'}
foreach($module in $modules){if(!(Test-Path -LiteralPath (Join-Path $directory "$module.sql") -PathType Leaf)){throw "Missing $module SQL."}}
$container='msgflow-schema-test-'+[guid]::NewGuid().ToString('N').Substring(0,12)
$previousRoot=$env:MYSQL_ROOT_PASSWORD;$previousPwd=$env:MYSQL_PWD
try{
 $env:MYSQL_ROOT_PASSWORD=[Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(24));$env:MYSQL_PWD=$env:MYSQL_ROOT_PASSWORD
 & docker image inspect 'mysql:8.4.13' *> $null;if($LASTEXITCODE -ne 0){throw 'Local MySQL test image is unavailable.'}
 & docker run -d --rm --name $container --tmpfs '/var/lib/mysql:rw' -e MYSQL_ROOT_PASSWORD 'mysql:8.4.13' *> $null
 if($LASTEXITCODE -ne 0){throw 'Cannot start isolated MySQL container.'}
 $ready=$false
 for($attempt=0;$attempt -lt 120;$attempt++){& docker exec -e MYSQL_PWD $container mysqladmin ping -h 127.0.0.1 -u root --silent *> $null;if($LASTEXITCODE -eq 0){$ready=$true;break};Start-Sleep -Seconds 1}
 if(!$ready){throw 'Isolated MySQL did not become ready.'}
 foreach($module in $modules){
  $sql=Get-Content -LiteralPath (Join-Path $directory "$module.sql") -Raw -Encoding utf8
  $expected=@([regex]::Matches($sql,'(?im)^\s*CREATE\s+TABLE\s+([a-z][a-z0-9_]*)\b') | ForEach-Object {$_.Groups[1].Value} | Sort-Object)
  if(!$expected.Count -or $expected.Count -ne @($expected | Select-Object -Unique).Count){throw "Invalid $module table list."}
  "CREATE DATABASE ``trial_$module`` CHARACTER SET utf8mb4;" | & docker exec -i -e MYSQL_PWD $container mysql -u root *> $null
  if($LASTEXITCODE -ne 0){throw "Cannot create temporary $module database."}
  $sql | & docker exec -i -e MYSQL_PWD $container mysql -u root "trial_$module" *> $null
  if($LASTEXITCODE -ne 0){throw "Generated $module SQL failed on isolated MySQL."}
  $actual=@(& docker exec -e MYSQL_PWD $container mysql -u root --batch --skip-column-names -e "SHOW TABLES FROM ``trial_$module``" | Sort-Object)
  if($LASTEXITCODE -ne 0 -or (Compare-Object $expected $actual)){throw "Generated $module SQL did not produce the expected tables."}
 }
 Write-Output "PASS: generated module SQL applied to $($modules.Count) isolated temporary MySQL databases."
}finally{
 & docker stop $container *> $null
 $env:MYSQL_ROOT_PASSWORD=$previousRoot;$env:MYSQL_PWD=$previousPwd
}
