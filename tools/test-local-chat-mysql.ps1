param([string]$Image = 'mysql:8.4.13', [switch]$Workflow, [switch]$OpenGrant, [switch]$ServeOpenApi, [switch]$PackagedTrial, [switch]$ServePackagedOpenApi, [switch]$PackagedStandalone, [switch]$UseExistingJar, [string]$ContainerImage)
if($ContainerImage -and !(($PackagedTrial -or $ServePackagedOpenApi) -and $UseExistingJar)){throw 'ContainerImage requires a packaged test and UseExistingJar.'}
if($Workflow -and $OpenGrant){throw 'Choose one test mode.'}
if(($ServeOpenApi -or $PackagedTrial -or $ServePackagedOpenApi) -and -not $OpenGrant){throw 'This test mode requires OpenGrant.'}
if($PackagedStandalone -and ($Workflow -or $OpenGrant)){throw 'PackagedStandalone must run without optional workflow storage.'}
if(@($ServeOpenApi,$PackagedTrial,$ServePackagedOpenApi,$PackagedStandalone).Where({$_}).Count -gt 1){throw 'Choose one test mode.'}
if($UseExistingJar -and !($PackagedTrial -or $ServePackagedOpenApi -or $PackagedStandalone)){throw 'UseExistingJar requires a packaged test mode.'}
$ErrorActionPreference = 'Stop'
$repo = Split-Path -Parent $PSScriptRoot
if($PackagedTrial -or $ServePackagedOpenApi -or $PackagedStandalone){
    if($UseExistingJar){if(!(Test-Path -LiteralPath (Join-Path $repo 'msgflow-app/target/msgflow-app-0.1.0-SNAPSHOT.jar') -PathType Leaf)){throw 'Packaged product is missing.'}}
    else {Push-Location $repo
    try{ & mvn -B -ntp -Pworkflow -pl msgflow-app -am '-DskipTests' package; if($LASTEXITCODE -ne 0){throw 'Could not build the packaged product.'} }finally{Pop-Location}}
}
$container = 'msgflow-local-chat-test-' + [Guid]::NewGuid().ToString('N').Substring(0,12)
$network = 'msgflow-chat-net-' + [Guid]::NewGuid().ToString('N').Substring(0,12)
$names = @('MYSQL_ROOT_PASSWORD','MYSQL_PASSWORD','MYSQL_PWD','MSGFLOW_LOCAL_TEST_CORE_URL','MSGFLOW_LOCAL_TEST_CORE_USER','MSGFLOW_LOCAL_TEST_CORE_PASSWORD','MSGFLOW_LOCAL_TEST_ACCOUNT_URL','MSGFLOW_LOCAL_TEST_ACCOUNT_USER','MSGFLOW_LOCAL_TEST_ACCOUNT_PASSWORD','MSGFLOW_TEST_WORKFLOW_MYSQL_URL','MSGFLOW_TEST_WORKFLOW_MYSQL_USER','MSGFLOW_TEST_WORKFLOW_MYSQL_PASSWORD','MSGFLOW_TEST_CONTAINER_IMAGE','MSGFLOW_TEST_CONTAINER_NETWORK')
$original = @{}; foreach($name in $names){$original[$name]=[Environment]::GetEnvironmentVariable($name,'Process')}
try {
    [Environment]::SetEnvironmentVariable('MSGFLOW_TEST_CONTAINER_IMAGE',$null,'Process')
    [Environment]::SetEnvironmentVariable('MSGFLOW_TEST_CONTAINER_NETWORK',$null,'Process')
    $env:MYSQL_ROOT_PASSWORD=[Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(24))
    $env:MYSQL_PASSWORD=[Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(24))
    $env:MYSQL_PWD=$env:MYSQL_ROOT_PASSWORD
    $env:MSGFLOW_LOCAL_TEST_CORE_USER='msgflow_core_test'
    $env:MSGFLOW_LOCAL_TEST_CORE_PASSWORD=$env:MYSQL_PASSWORD
    $env:MSGFLOW_LOCAL_TEST_ACCOUNT_USER='msgflow_account_test'
    $env:MSGFLOW_LOCAL_TEST_ACCOUNT_PASSWORD=[Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(24))
    & docker image inspect $Image *> $null
    if($LASTEXITCODE -ne 0){throw 'Local MySQL test image is unavailable.'}
    $networkArgs=@()
    if($ContainerImage){
        & docker network create $network *> $null
        if($LASTEXITCODE -ne 0){throw 'Cannot create isolated test network.'}
        $networkArgs=@('--network',$network,'--network-alias','mysql')
        $env:MSGFLOW_TEST_CONTAINER_IMAGE=$ContainerImage;$env:MSGFLOW_TEST_CONTAINER_NETWORK=$network
    }
    & docker run -d --rm --name $container @networkArgs --tmpfs '/var/lib/mysql:rw' -e MYSQL_ROOT_PASSWORD -e MYSQL_PASSWORD -e MYSQL_USER=msgflow_core_test -e MYSQL_DATABASE=msgflow_test -p '127.0.0.1::3306' $Image *> $null
    if($LASTEXITCODE -ne 0){throw 'Cannot start isolated test container.'}
    $ready=$false
    for($attempt=0;$attempt -lt 120;$attempt++){& docker exec -e MYSQL_PWD $container mysqladmin ping -h 127.0.0.1 -u root --silent *> $null;if($LASTEXITCODE -eq 0){$ready=$true;break};Start-Sleep -Seconds 1}
    if(-not $ready){throw 'Isolated MySQL did not become ready.'}
    $mapping=(& docker port $container '3306/tcp' | Select-Object -First 1)
    if($mapping -notmatch '^127\.0\.0\.1:(\d+)$'){throw 'Unexpected port mapping.'}
    $port=$Matches[1]
    $env:MSGFLOW_LOCAL_TEST_CORE_URL="jdbc:mysql://127.0.0.1:$port/msgflow_test?connectionTimeZone=UTC"
    $env:MSGFLOW_LOCAL_TEST_ACCOUNT_URL="jdbc:mysql://127.0.0.1:$port/msgflow_account_test?connectionTimeZone=UTC"
    $sql="CREATE DATABASE msgflow_account_test; CREATE USER 'msgflow_account_test'@'%' IDENTIFIED BY '$($env:MSGFLOW_LOCAL_TEST_ACCOUNT_PASSWORD)'; GRANT ALL ON msgflow_account_test.* TO 'msgflow_account_test'@'%';"
    $sql | & docker exec -i -e MYSQL_PWD $container mysql -h 127.0.0.1 -u root *> $null
    if($LASTEXITCODE -ne 0){throw 'Cannot provision isolated account database.'}
    if($OpenGrant){
        $env:MSGFLOW_TEST_WORKFLOW_MYSQL_URL="jdbc:mysql://127.0.0.1:$port/msgflow_workflow_test?connectionTimeZone=UTC"
        $env:MSGFLOW_TEST_WORKFLOW_MYSQL_USER='msgflow_workflow_test'
        $env:MSGFLOW_TEST_WORKFLOW_MYSQL_PASSWORD=[Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(24))
        $workflowSql="CREATE DATABASE msgflow_workflow_test; CREATE USER 'msgflow_workflow_test'@'%' IDENTIFIED BY '$($env:MSGFLOW_TEST_WORKFLOW_MYSQL_PASSWORD)'; GRANT ALL ON msgflow_workflow_test.* TO 'msgflow_workflow_test'@'%';"
        $workflowSql | & docker exec -i -e MYSQL_PWD $container mysql -h 127.0.0.1 -u root *> $null
        if($LASTEXITCODE -ne 0){throw 'Cannot provision isolated workflow database.'}
    }
    Push-Location $repo
    try {
        $test = if($PackagedStandalone){'PackagedStandaloneChatNetworkTest'}elseif($PackagedTrial){'PackagedTrialNetworkTest'}elseif($ServePackagedOpenApi){'PackagedOpenApiHandoffHarnessTest'}elseif($ServeOpenApi){'OpenApiHandoffHarnessTest'}elseif($OpenGrant){'OpenDiscussionGrantNetworkTest'}elseif($Workflow){'LocalDiscussionDraftNetworkTest'}else{'LocalChatNetworkTest'}
        $mavenArgs = @('-B','-ntp','-pl','msgflow-app','-am',"-Dtest=$test",'-Dsurefire.failIfNoSpecifiedTests=false')
        if($Workflow){$mavenArgs += @('-Pworkflow','-Dmsgflow.local-workflow-test=true')}
        if($OpenGrant){$mavenArgs += @('-Pworkflow','-Dmsgflow.open-grant-network-test=true')}
        if($PackagedStandalone){$mavenArgs += '-Pworkflow'}
        if($ServeOpenApi){$mavenArgs += '-Dmsgflow.open-api-harness=true'}
        if($ServeOpenApi -and $env:MSGFLOW_TEST_DIRECT_API -eq 'true'){$mavenArgs += @("-Djavax.net.ssl.trustStore=$env:MSGFLOW_CROSS_TRUSTSTORE",'-Djavax.net.ssl.trustStorePassword=temporary-test-password','-Djavax.net.ssl.trustStoreType=PKCS12')}
        if($ServePackagedOpenApi){$mavenArgs += '-Dmsgflow.packaged-open-api-harness=true'}
        if($PackagedTrial){$mavenArgs += '-Dmsgflow.packaged-trial-test=true'}
        if($PackagedStandalone){$mavenArgs += '-Dmsgflow.packaged-standalone-test=true'}
        $mavenArgs += 'test'
        & mvn @mavenArgs
        if($LASTEXITCODE -ne 0){throw 'Local account and chat MySQL test failed.'}
        [xml]$report=Get-Content -Raw "msgflow-app/target/surefire-reports/TEST-com.yunect.msgflow.app.$test.xml"
        if([int]$report.testsuite.tests -ne 1 -or [int]$report.testsuite.failures -ne 0 -or [int]$report.testsuite.errors -ne 0 -or [int]$report.testsuite.skipped -ne 0){throw 'Test did not complete.'}
        if($PackagedStandalone){Write-Output 'PASS: packaged local chat without DevFlow, Identity, workflow or external IM.'}elseif($PackagedTrial -and $ContainerImage){Write-Output 'PASS: containerized msgFlow product with isolated MySQL databases.'}elseif($PackagedTrial){Write-Output 'PASS: packaged msgFlow product with isolated MySQL databases.'}elseif($ServePackagedOpenApi){Write-Output 'PASS: packaged msgFlow HTTPS harness with isolated MySQL databases.'}elseif($ServeOpenApi){Write-Output 'PASS: msgFlow HTTPS harness with isolated MySQL databases.'}elseif($OpenGrant){Write-Output 'PASS: product API key and authorized discussion handoff with isolated MySQL databases.'}elseif($Workflow){Write-Output 'PASS: authorized discussion draft and revocation with isolated MySQL databases.'}else{Write-Output 'PASS: local accounts, employee directory, direct chat and revocation with isolated MySQL databases.'}
    } finally {Pop-Location}
} finally {
    $ErrorActionPreference = 'Continue'
    & docker stop $container *> $null
    if($ContainerImage){& docker network rm $network *> $null}
    foreach($name in $names){[Environment]::SetEnvironmentVariable($name,$original[$name],'Process')}
}
