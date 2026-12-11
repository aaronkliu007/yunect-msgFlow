param([Parameter(Mandatory=$true)][string]$Bundle, [string]$MysqlImage='mysql:8.0')
$ErrorActionPreference='Stop'
$repo=Split-Path -Parent $PSScriptRoot
$context=(Resolve-Path -LiteralPath $Bundle).Path
$jar=Join-Path $context 'msgflow-app.jar'
$dockerfile=Join-Path $repo 'msgflow-app/deploy/Dockerfile'
if(!(Test-Path -LiteralPath $jar -PathType Leaf)){throw '试用包缺少 msgflow-app.jar。'}
if(!(Test-Path -LiteralPath $dockerfile -PathType Leaf)){throw '缺少 msgFlow 镜像构建文件。'}
$suffix=[guid]::NewGuid().ToString('N').Substring(0,12)
$image='msgflow-smoke-'+$suffix
$container='msgflow-smoke-'+$suffix
$db='msgflow-smoke-db-'+$suffix
$network='msgflow-smoke-net-'+$suffix
$names=@('MYSQL_ROOT_PASSWORD','MYSQL_PASSWORD','MYSQL_PWD','SPRING_DATASOURCE_URL','SPRING_DATASOURCE_USERNAME','SPRING_DATASOURCE_PASSWORD','MANAGEMENT_HEALTH_REDIS_ENABLED')
$original=@{}; foreach($name in $names){$original[$name]=[Environment]::GetEnvironmentVariable($name,'Process')}
try {
    & docker image inspect $MysqlImage *> $null
    if($LASTEXITCODE -ne 0){throw '本地缺少指定的 MySQL 测试镜像。'}
    & docker build --pull=false -f $dockerfile --build-arg 'APP_JAR=msgflow-app.jar' -t $image $context
    if($LASTEXITCODE -ne 0){throw '镜像构建失败。'}
    $user=(& docker image inspect $image --format '{{.Config.User}}' | Out-String).Trim()
    if($LASTEXITCODE -ne 0 -or $user -ne '10001:10001'){throw '镜像未使用预期的非 root 用户。'}
    & docker network create $network *> $null
    if($LASTEXITCODE -ne 0){throw '无法创建隔离测试网络。'}
    $env:MYSQL_ROOT_PASSWORD=[Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(24))
    $env:MYSQL_PASSWORD=[Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(24))
    $env:MYSQL_PWD=$env:MYSQL_ROOT_PASSWORD
    & docker run -d --name $db --network $network --network-alias mysql --tmpfs '/var/lib/mysql:rw' -e MYSQL_ROOT_PASSWORD -e MYSQL_PASSWORD -e MYSQL_USER=msgflow_smoke -e MYSQL_DATABASE=msgflow_smoke $MysqlImage *> $null
    if($LASTEXITCODE -ne 0){throw '无法启动隔离 MySQL。'}
    $ready=$false
    for($attempt=0;$attempt -lt 120;$attempt++){
        & docker exec -e MYSQL_PWD $db mysqladmin ping -h 127.0.0.1 -u root --silent *> $null
        if($LASTEXITCODE -eq 0){$ready=$true;break}
        Start-Sleep -Seconds 1
    }
    if(!$ready){throw '隔离 MySQL 未就绪。'}
    $env:SPRING_DATASOURCE_URL='jdbc:mysql://mysql:3306/msgflow_smoke?connectionTimeZone=UTC'
    $env:SPRING_DATASOURCE_USERNAME='msgflow_smoke'
    $env:SPRING_DATASOURCE_PASSWORD=$env:MYSQL_PASSWORD
    $env:MANAGEMENT_HEALTH_REDIS_ENABLED='false'
    & docker run -d --name $container --network $network --read-only --tmpfs '/tmp:rw,noexec,nosuid,size=64m' -e SPRING_DATASOURCE_URL -e SPRING_DATASOURCE_USERNAME -e SPRING_DATASOURCE_PASSWORD -e MANAGEMENT_HEALTH_REDIS_ENABLED -p '127.0.0.1::8080' $image *> $null
    if($LASTEXITCODE -ne 0){throw '隔离测试容器启动失败。'}
    $mapping=(& docker port $container '8080/tcp' | Select-Object -First 1)
    if($mapping -notmatch '^127\.0\.0\.1:(\d+)$'){throw '测试端口不是本机地址。'}
    $base='http://127.0.0.1:'+$Matches[1];$ready=$false
    for($attempt=0;$attempt -lt 90;$attempt++){
        $running=(& docker inspect $container --format '{{.State.Running}}' | Out-String).Trim()
        if($running -ne 'true'){throw '应用容器提前退出。'}
        try{$response=Invoke-RestMethod -Uri ($base+'/actuator/health') -TimeoutSec 2;if($response.status -eq 'UP'){$ready=$true;break}}catch{}
        Start-Sleep -Seconds 1
    }
    if(!$ready){throw '镜像未在预期时间内通过健康检查。'}
    $page=Invoke-WebRequest -Uri ($base+'/login.html') -TimeoutSec 5
    if($page.StatusCode -ne 200 -or $page.Content -notmatch 'login-form'){throw '镜像没有提供本地登录页面。'}
    $uid=(& docker exec $container id -u | Out-String).Trim()
    if($LASTEXITCODE -ne 0 -or $uid -ne '10001'){throw '应用容器未以非 root 身份运行。'}
    Write-Output 'PASS: isolated non-root msgFlow container starts with MySQL and serves health and local login page.'
} finally {
    $ErrorActionPreference='Continue'
    & docker rm -f $container $db *> $null
    & docker network rm $network *> $null
    & docker image rm $image *> $null
    foreach($name in $names){[Environment]::SetEnvironmentVariable($name,$original[$name],'Process')}
}
