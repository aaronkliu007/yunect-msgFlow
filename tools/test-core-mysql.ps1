param([string]$Image = 'mysql:8.4.13', [switch]$Http, [switch]$Boot, [switch]$Card, [switch]$Isolation, [switch]$Direct, [switch]$Directory, [switch]$ImStorage, [switch]$ExternalLinks, [string]$CandidateRepository = '', [string]$FoundationVersion = '', [string]$MavenSettings = '')
if (@($Http, $Boot, $Card, $Isolation, $Direct, $Directory, $ImStorage, $ExternalLinks).Where({ $_ }).Count -gt 1) { throw 'Choose one test mode.' }
$ErrorActionPreference = 'Stop'
$repo = Split-Path -Parent $PSScriptRoot
$container = 'msgflow-core-test-' + [Guid]::NewGuid().ToString('N').Substring(0, 12)
$names = @('MYSQL_ROOT_PASSWORD', 'MYSQL_PASSWORD', 'MYSQL_PWD', 'MSGFLOW_TEST_MYSQL_URL', 'MSGFLOW_TEST_MYSQL_USER', 'MSGFLOW_TEST_MYSQL_PASSWORD', 'MSGFLOW_TEST_WORKFLOW_MYSQL_URL', 'MSGFLOW_TEST_WORKFLOW_MYSQL_USER', 'MSGFLOW_TEST_WORKFLOW_MYSQL_PASSWORD', 'MSGFLOW_TEST_IM_MYSQL_URL', 'MSGFLOW_TEST_IM_MYSQL_USER', 'MSGFLOW_TEST_IM_MYSQL_PASSWORD')
$original = @{}
foreach ($name in $names) { $original[$name] = [Environment]::GetEnvironmentVariable($name, 'Process') }
$random = [Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(24))
$rootPassword = [Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(24))
try {
    $env:MYSQL_ROOT_PASSWORD = $rootPassword
    $env:MYSQL_PASSWORD = $random
    $env:MYSQL_PWD = $rootPassword
    $env:MSGFLOW_TEST_MYSQL_USER = 'msgflow_core_test'
    $env:MSGFLOW_TEST_MYSQL_PASSWORD = $random
    & docker image inspect $Image *> $null
    if ($LASTEXITCODE -ne 0) { throw 'The requested local MySQL test image is unavailable.' }
    & docker run -d --rm --name $container --tmpfs '/var/lib/mysql:rw' `
        -e MYSQL_ROOT_PASSWORD -e MYSQL_PASSWORD -e MYSQL_USER=msgflow_core_test -e MYSQL_DATABASE=msgflow_test `
        -p '127.0.0.1::3306' $Image *> $null
    if ($LASTEXITCODE -ne 0) { throw 'Could not start the isolated MySQL test container.' }
    $ready = $false
    for ($attempt = 0; $attempt -lt 120; $attempt++) {
        & docker exec -e MYSQL_PWD $container mysqladmin ping -h 127.0.0.1 -u root --silent *> $null
        if ($LASTEXITCODE -eq 0) { $ready = $true; break }
        Start-Sleep -Seconds 1
    }
    if (-not $ready) { throw 'The isolated MySQL test container did not become ready.' }
    $portMapping = (& docker port $container '3306/tcp' | Select-Object -First 1)
    if ($LASTEXITCODE -ne 0 -or $portMapping -notmatch '^127\.0\.0\.1:(\d+)$') { throw 'Unexpected test port mapping.' }
    $env:MSGFLOW_TEST_MYSQL_URL = "jdbc:mysql://127.0.0.1:$($Matches[1])/msgflow_test?connectionTimeZone=UTC"
    if ($Isolation -or $ExternalLinks) {
        $env:MSGFLOW_TEST_WORKFLOW_MYSQL_URL = "jdbc:mysql://127.0.0.1:$($Matches[1])/msgflow_workflow_test?connectionTimeZone=UTC"
        $env:MSGFLOW_TEST_WORKFLOW_MYSQL_USER = 'msgflow_workflow_test'
        $env:MSGFLOW_TEST_WORKFLOW_MYSQL_PASSWORD = [Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(24))
        $sql = "CREATE DATABASE msgflow_workflow_test; CREATE USER 'msgflow_workflow_test'@'%' IDENTIFIED BY '$($env:MSGFLOW_TEST_WORKFLOW_MYSQL_PASSWORD)'; GRANT ALL ON msgflow_workflow_test.* TO 'msgflow_workflow_test'@'%';"
        $sql | & docker exec -i -e MYSQL_PWD $container mysql -h 127.0.0.1 -u root *> $null
        if ($LASTEXITCODE -ne 0) { throw 'Could not provision the isolated workflow test account.' }
    }
    if ($ImStorage) {
        $env:MSGFLOW_TEST_IM_MYSQL_URL = "jdbc:mysql://127.0.0.1:$($Matches[1])/msgflow_im_test?connectionTimeZone=UTC"
        $env:MSGFLOW_TEST_IM_MYSQL_USER = 'msgflow_im_test'
        $env:MSGFLOW_TEST_IM_MYSQL_PASSWORD = [Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(24))
        $sql = "CREATE DATABASE msgflow_im_test; CREATE USER 'msgflow_im_test'@'%' IDENTIFIED BY '$($env:MSGFLOW_TEST_IM_MYSQL_PASSWORD)';"
        $sql | & docker exec -i -e MYSQL_PWD $container mysql -h 127.0.0.1 -u root *> $null
        if ($LASTEXITCODE -ne 0) { throw 'Could not provision the isolated IM test account.' }
        Get-Content -Raw -Encoding UTF8 'msgflow-im-easemob/src/main/resources/db/easemob/mysql/V1__account_mapping.sql' | & docker exec -i -e MYSQL_PWD $container mysql -h 127.0.0.1 -u root msgflow_im_test *> $null
        if ($LASTEXITCODE -ne 0) { throw 'Could not prepare the isolated IM test schema.' }
        "GRANT SELECT, INSERT, UPDATE ON msgflow_im_test.msgflow_easemob_account TO 'msgflow_im_test'@'%';" | & docker exec -i -e MYSQL_PWD $container mysql -h 127.0.0.1 -u root *> $null
        if ($LASTEXITCODE -ne 0) { throw 'Could not grant isolated IM test privileges.' }
    }
    Push-Location $repo
    try {
        if ($ImStorage) {
            & mvn -B -ntp -pl msgflow-im-easemob -am '-Dmsgflow.mysql-im-test=true' '-Dtest=MySqlEasemobIsolationTest' '-Dsurefire.failIfNoSpecifiedTests=false' test
            $reportPath = 'msgflow-im-easemob/target/surefire-reports/TEST-com.yunect.msgflow.im.easemob.MySqlEasemobIsolationTest.xml'
            $expectedTests = 1
        } elseif ($Directory) {
            & mvn -B -ntp -pl msgflow-core -am '-Dmsgflow.mysql-directory-test=true' '-Dtest=MySqlEmployeeDirectoryTest' '-Dsurefire.failIfNoSpecifiedTests=false' test
            $reportPath = 'msgflow-core/target/surefire-reports/TEST-com.yunect.msgflow.core.MySqlEmployeeDirectoryTest.xml'
            $expectedTests = 1
        } elseif ($Direct) {
            & mvn -B -ntp -pl msgflow-core -am '-Dmsgflow.mysql-direct-test=true' '-Dtest=MySqlDirectConversationsTest' '-Dsurefire.failIfNoSpecifiedTests=false' test
            $reportPath = 'msgflow-core/target/surefire-reports/TEST-com.yunect.msgflow.core.MySqlDirectConversationsTest.xml'
            $expectedTests = 1
        } elseif ($ExternalLinks) {
            & mvn -B -ntp -pl msgflow-workflow -am '-Dmsgflow.mysql-external-link-test=true' '-Dtest=MySqlExternalDiscussionLinkTest' '-Dsurefire.failIfNoSpecifiedTests=false' test
            $reportPath = 'msgflow-workflow/target/surefire-reports/TEST-com.yunect.msgflow.workflow.MySqlExternalDiscussionLinkTest.xml'
            $expectedTests = 1
        } elseif ($Isolation) {
            & mvn -B -ntp -pl msgflow-workflow -am '-Dmsgflow.mysql-module-isolation-test=true' '-Dtest=MySqlModuleIsolationTest' '-Dsurefire.failIfNoSpecifiedTests=false' test
            $reportPath = 'msgflow-workflow/target/surefire-reports/TEST-com.yunect.msgflow.workflow.MySqlModuleIsolationTest.xml'
            $expectedTests = 1
        } elseif ($Card) {
            & mvn -B -ntp -pl msgflow-workflow -am '-Dmsgflow.mysql-card-test=true' '-Dtest=MySqlWorkItemCardStoreTest' '-Dsurefire.failIfNoSpecifiedTests=false' test
            $reportPath = 'msgflow-workflow/target/surefire-reports/TEST-com.yunect.msgflow.workflow.MySqlWorkItemCardStoreTest.xml'
            $expectedTests = 1
        } elseif ($Boot) {
            $mvnArgs = @('-B', '-ntp', '-Pcore-storage', '-pl', 'msgflow-app', '-am', '-Dmsgflow.mysql-boot-test=true', '-Dtest=MySqlApplicationStorageTest', '-Dsurefire.failIfNoSpecifiedTests=false')
            if ($MavenSettings) { $mvnArgs += @('-s', $MavenSettings) }
            if ($CandidateRepository) { $mvnArgs += "-Dfoundation.repository.url=$CandidateRepository" }
            if ($FoundationVersion) { $mvnArgs += "-Dyun.foundation.version=$FoundationVersion" }
            $mvnArgs += 'test'
            & mvn @mvnArgs
            $reportPath = 'msgflow-app/target/surefire-reports/TEST-com.yunect.msgflow.app.MySqlApplicationStorageTest.xml'
            $expectedTests = 1
        } elseif ($Http) {
            & mvn -B -ntp -pl msgflow-app -am '-Dtest=IdentityHttpTest' '-Dsurefire.failIfNoSpecifiedTests=false' test
            $reportPath = 'msgflow-app/target/surefire-reports/TEST-com.yunect.msgflow.app.IdentityHttpTest.xml'
            $expectedTests = 4
        } else {
            & mvn -B -ntp -pl msgflow-core -am '-Dtest=MySqlIdentityIsolationTest' '-Dsurefire.failIfNoSpecifiedTests=false' test
            $reportPath = 'msgflow-core/target/surefire-reports/TEST-com.yunect.msgflow.core.MySqlIdentityIsolationTest.xml'
            $expectedTests = 1
        }
        if ($LASTEXITCODE -ne 0) { throw 'MySQL integration test failed.' }
        [xml]$report = Get-Content -LiteralPath $reportPath -Raw
        if ([int]$report.testsuite.tests -ne $expectedTests -or [int]$report.testsuite.failures -ne 0 -or [int]$report.testsuite.errors -ne 0 -or [int]$report.testsuite.skipped -ne 0) { throw 'The real MySQL integration test did not run successfully.' }
        Write-Output "PASS: isolated MySQL $(if ($ExternalLinks) { 'independent product discussion links' } elseif ($ImStorage) { 'IM account mapping and database isolation' } elseif ($Directory) { 'employee directory and revocation' } elseif ($Direct) { 'direct conversation concurrency' } elseif ($Isolation) { 'module database account isolation' } elseif ($Card) { 'work item card storage' } elseif ($Boot) { 'application datasource and core storage' } elseif ($Http) { 'HTTP identity and messages' } else { 'identity boundary and writes' })"
    } finally { Pop-Location }
} finally {
    & docker stop $container *> $null
    foreach ($name in $names) { [Environment]::SetEnvironmentVariable($name, $original[$name], 'Process') }
}
