$ErrorActionPreference = 'Stop'
$repo = Split-Path -Parent $PSScriptRoot
Push-Location $repo
try {
    $tests = @{
        'DesktopAuthorizationCodeHttpTest' = 2
        'DesktopSessionHttpTest' = 1
        'DirectConversationHttpTest' = 1
        'EmployeeDirectoryHttpTest' = 1
        'DiscussionDraftHandoffHttpTest' = 1
        'DiscussionDraftCompletionHttpTest' = 1
        'WorkflowDevFlowAuthorizationHttpTest' = 1
        'WorkflowHttpTest' = 3
    }
    $selection = ($tests.Keys | Sort-Object) -join ','
    foreach ($name in $tests.Keys) {
        $oldReport = "msgflow-app/target/surefire-reports/TEST-com.yunect.msgflow.app.$name.xml"
        if (Test-Path -LiteralPath $oldReport) { Remove-Item -LiteralPath $oldReport }
    }
    & mvn '-Pworkflow,desktop-session' -pl msgflow-app -am test "-Dtest=$selection" '-Dsurefire.failIfNoSpecifiedTests=false' `
        '-Dmsgflow.desktop-session-http-test=true' '-Dmsgflow.desktop-login-code-test=true' '-Dmsgflow.direct-http-test=true' '-Dmsgflow.directory-http-test=true' `
        '-Dmsgflow.draft-handoff-http-test=true' '-Dmsgflow.draft-completion-http-test=true' `
        '-Dmsgflow.workflow-devflow-http-test=true' '-Dmsgflow.workflow-http-test=true'
    if ($LASTEXITCODE -ne 0) { throw 'Trial-chain tests failed.' }
    foreach ($name in $tests.Keys) {
        $report = "msgflow-app/target/surefire-reports/TEST-com.yunect.msgflow.app.$name.xml"
        if (-not (Test-Path -LiteralPath $report)) { throw "Missing test report: $name" }
        [xml]$result = Get-Content -LiteralPath $report -Raw
        if ([int]$result.testsuite.tests -ne $tests[$name] -or [int]$result.testsuite.failures -ne 0 -or
            [int]$result.testsuite.errors -ne 0 -or [int]$result.testsuite.skipped -ne 0) { throw "Incomplete test report: $name" }
    }
    Write-Output 'PASS: 11 local trial-chain tests; Identity and DevFlow endpoints are simulated.'
} finally { Pop-Location }
