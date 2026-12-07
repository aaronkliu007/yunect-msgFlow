param()
$ErrorActionPreference = 'Stop'
$repo = Split-Path -Parent $PSScriptRoot
Write-Host '环信测试应用预检：仅验证服务端认证，不创建用户或发送消息。'
Write-Host '请从环信控制台的应用概览复制 REST API 域名、AppKey、Client ID 和 Client Secret。'
$origin = Read-Host 'REST API HTTPS 域名，例如 https://a1.easemob.com'
$appKey = Read-Host '测试应用 AppKey'
$secureId = Read-Host 'Client ID（输入不显示）' -AsSecureString
$secureSecret = Read-Host 'Client Secret（输入不显示）' -AsSecureString
$names = @('MSGFLOW_IM_TEST_ORIGIN','MSGFLOW_IM_TEST_APPKEY','MSGFLOW_IM_TEST_CLIENT_ID','MSGFLOW_IM_TEST_CLIENT_SECRET')
$previous = @{}
foreach ($name in $names) { $previous[$name] = [Environment]::GetEnvironmentVariable($name, 'Process') }
$idPtr = [IntPtr]::Zero; $secretPtr = [IntPtr]::Zero
try {
    $idPtr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secureId)
    $secretPtr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secureSecret)
    [Environment]::SetEnvironmentVariable('MSGFLOW_IM_TEST_ORIGIN', $origin, 'Process')
    [Environment]::SetEnvironmentVariable('MSGFLOW_IM_TEST_APPKEY', $appKey, 'Process')
    [Environment]::SetEnvironmentVariable('MSGFLOW_IM_TEST_CLIENT_ID', [Runtime.InteropServices.Marshal]::PtrToStringBSTR($idPtr), 'Process')
    [Environment]::SetEnvironmentVariable('MSGFLOW_IM_TEST_CLIENT_SECRET', [Runtime.InteropServices.Marshal]::PtrToStringBSTR($secretPtr), 'Process')
    Push-Location $repo
    try {
        $startedUtc=[DateTime]::UtcNow
        & mvn -B -ntp -pl msgflow-im-easemob -am test '-Dtest=EasemobLiveAppTokenTest' '-Dsurefire.failIfNoSpecifiedTests=false' '-Dmsgflow.easemob-live-test=true' -q
        if ($LASTEXITCODE -ne 0) { throw '环信预检未通过；未输出凭据。' }
        $report='msgflow-im-easemob/target/surefire-reports/TEST-com.yunect.msgflow.im.easemob.EasemobLiveAppTokenTest.xml'
        if (-not (Test-Path -LiteralPath $report) -or (Get-Item -LiteralPath $report).LastWriteTimeUtc -lt $startedUtc) { throw '缺少本次预检报告。' }
        [xml]$result=Get-Content -Raw -LiteralPath $report
        if ([int]$result.testsuite.tests -ne 1 -or [int]$result.testsuite.failures -ne 0 -or [int]$result.testsuite.errors -ne 0 -or [int]$result.testsuite.skipped -ne 0) { throw '环信预检未执行或未通过。' }
        Write-Host '环信测试应用认证通过；这不代表聊天联调完成。'
    } finally { Pop-Location }
} finally {
    foreach ($name in $names) { [Environment]::SetEnvironmentVariable($name, $previous[$name], 'Process') }
    if ($idPtr -ne [IntPtr]::Zero) { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($idPtr) }
    if ($secretPtr -ne [IntPtr]::Zero) { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($secretPtr) }
    $secureId.Dispose(); $secureSecret.Dispose()
}
