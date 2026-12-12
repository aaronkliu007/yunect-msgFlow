param(
 [Parameter(Mandatory=$true)][string]$DevFlowRepository,
 [Parameter(Mandatory=$true)][string]$DevFlowJar,
 [Parameter(Mandatory=$true)][string]$DevFlowWeb,
 [Parameter(Mandatory=$true)][string]$BindAddress,
 [string]$MysqlImage='mysql:8.4.13',
 [string]$MsgFlowBundle,
 [switch]$OnboardUsers,
 [switch]$TestIsolatedPackagedDevFlow,
 [switch]$BuildDevFlowWebForRequirement
)
$ErrorActionPreference='Stop'
$repo=Split-Path -Parent $PSScriptRoot
$jar=Join-Path $repo 'msgflow-app/target/msgflow-app-0.1.0-SNAPSHOT.jar'
if(!(Test-Path -LiteralPath $jar -PathType Leaf)){throw '请先使用 -Pworkflow 构建 msgFlow 应用包。'}
$initialHash=(Get-FileHash -LiteralPath $jar -Algorithm SHA256).Hash
if($BuildDevFlowWebForRequirement -and $env:MSGFLOW_TEST_REQUIREMENT_E2E -ne 'true'){throw '需求页面构建模式仅供需求回链测试使用。'}
if($BuildDevFlowWebForRequirement -and $TestIsolatedPackagedDevFlow){throw '当前隔离测试快照不包含需求模块；需求回链测试须使用共享测试库。'}
$bundlePath=$null
if($MsgFlowBundle){
 $bundlePath=(Resolve-Path -LiteralPath $MsgFlowBundle).Path
 & node (Join-Path $PSScriptRoot 'verify-trial-bundle-cross.cjs') $bundlePath $jar
 if($LASTEXITCODE -ne 0){throw '试用包程序或结构文件不匹配，未开始测试。'}
 $schemaPreview=Join-Path $bundlePath 'schema-preview.json';$bundleModules=(Get-Content -LiteralPath $schemaPreview -Raw -Encoding utf8 | ConvertFrom-Json).modules.module
 $jarCheck=@('-Jar',$jar,'-Preview',$schemaPreview);if($bundleModules -contains 'easemob'){$jarCheck+='-Easemob'}
 & pwsh -NoProfile -File (Join-Path $PSScriptRoot 'verify-trial-schema-jar.ps1') @jarCheck
 if($LASTEXITCODE -ne 0){throw '试用包结构预览与程序包不一致。'}
}

$image='msgflow-cross-test-'+[guid]::NewGuid().ToString('N').Substring(0,12)
$previous=[Environment]::GetEnvironmentVariable('MSGFLOW_TEST_RUNTIME_ORIGIN','Process')
$previousSchema=[Environment]::GetEnvironmentVariable('MSGFLOW_TEST_BUNDLE_SCHEMA_DIRECTORY','Process')
$previousLocalAuth=[Environment]::GetEnvironmentVariable('VITE_LOCAL_AUTH','Process')
try{
 & docker build --pull=false -f (Join-Path $repo 'msgflow-app/deploy/Dockerfile') -t $image (Join-Path $repo 'msgflow-app')
 if($LASTEXITCODE -ne 0){throw '容器镜像构建失败。'}
 $user=(& docker image inspect $image --format '{{.Config.User}}' | Out-String).Trim()
 if($LASTEXITCODE -ne 0 -or $user -ne '10001:10001'){throw '镜像未使用预期的非 root 用户。'}
 $env:MSGFLOW_TEST_RUNTIME_ORIGIN=if($BuildDevFlowWebForRequirement){'false'}else{'true'}
 if($BuildDevFlowWebForRequirement){$env:VITE_LOCAL_AUTH='true'}
 if($bundlePath){$env:MSGFLOW_TEST_BUNDLE_SCHEMA_DIRECTORY=Join-Path $bundlePath 'schema'}else{[Environment]::SetEnvironmentVariable('MSGFLOW_TEST_BUNDLE_SCHEMA_DIRECTORY',$null,'Process')}
 $argsList=@('-NoProfile','-File',(Join-Path $PSScriptRoot 'test-packaged-cross-product.ps1'),'-DevFlowRepository',$DevFlowRepository,'-DevFlowJar',$DevFlowJar,'-BindAddress',$BindAddress,'-PackagedMsgFlow','-UseExistingMsgFlowJar','-BuiltDevFlowWeb','-DirectApiKey','-MysqlImage',$MysqlImage,'-MsgFlowContainerImage',$image);if($TestIsolatedPackagedDevFlow){$argsList+='-TestIsolatedPackagedDevFlow'};if($OnboardUsers){$argsList+='-OnboardUsers'};if(!$BuildDevFlowWebForRequirement){$argsList+=@('-ExistingDevFlowWeb',$DevFlowWeb)}
 & pwsh @argsList
 if($LASTEXITCODE -ne 0){throw '容器双产品浏览器验证失败。'}
 if((Get-FileHash -LiteralPath $jar -Algorithm SHA256).Hash -ne $initialHash){throw '验证期间 msgFlow 应用包发生变化。'}
 if($bundlePath){& node (Join-Path $PSScriptRoot 'verify-trial-bundle-cross.cjs') $bundlePath $jar;if($LASTEXITCODE -ne 0){throw '验证期间试用包程序或结构文件发生变化。'};& pwsh -NoProfile -File (Join-Path $PSScriptRoot 'verify-trial-schema-jar.ps1') @jarCheck;if($LASTEXITCODE -ne 0){throw '验证期间结构预览与程序包不一致。'}}
 Write-Output 'PASS: containerized msgFlow and packaged DevFlow cross-product browser scenario.'
}finally{
 [Environment]::SetEnvironmentVariable('MSGFLOW_TEST_RUNTIME_ORIGIN',$previous,'Process')
 [Environment]::SetEnvironmentVariable('MSGFLOW_TEST_BUNDLE_SCHEMA_DIRECTORY',$previousSchema,'Process')
 [Environment]::SetEnvironmentVariable('VITE_LOCAL_AUTH',$previousLocalAuth,'Process')
 & docker image rm $image *> $null
}
