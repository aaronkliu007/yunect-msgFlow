param([string]$MysqlImage='mysql:8.4.13')
$ErrorActionPreference='Stop'
$repo=Split-Path -Parent $PSScriptRoot
$jar=Join-Path $repo 'msgflow-app/target/msgflow-app-0.1.0-SNAPSHOT.jar'
if(!(Test-Path -LiteralPath $jar -PathType Leaf)){throw '请先使用 -Pworkflow 构建 msgFlow 应用包。'}
$initialHash=(Get-FileHash -LiteralPath $jar -Algorithm SHA256).Hash
$image='msgflow-business-test-'+[guid]::NewGuid().ToString('N').Substring(0,12)
try {
    & docker build --pull=false -f (Join-Path $repo 'msgflow-app/deploy/Dockerfile') -t $image (Join-Path $repo 'msgflow-app')
    if($LASTEXITCODE -ne 0){throw '容器镜像构建失败。'}
    $user=(& docker image inspect $image --format '{{.Config.User}}' | Out-String).Trim()
    if($LASTEXITCODE -ne 0 -or $user -ne '10001:10001'){throw '镜像未使用预期的非 root 用户。'}
    & pwsh -NoProfile -File (Join-Path $PSScriptRoot 'test-local-chat-mysql.ps1') -Image $MysqlImage -OpenGrant -PackagedTrial -UseExistingJar -ContainerImage $image
    if($LASTEXITCODE -ne 0){throw '容器业务验证失败。'}
    if((Get-FileHash -LiteralPath $jar -Algorithm SHA256).Hash -ne $initialHash){throw '验证期间应用包发生变化。'}
    Write-Output 'PASS: non-root container login, chat, Open API authorization, module isolation and restart with isolated MySQL.'
} finally {
    & docker image rm $image *> $null
}
