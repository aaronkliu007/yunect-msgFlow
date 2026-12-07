param([Parameter(Mandatory=$true)][string]$OutputDirectory)
$ErrorActionPreference='Stop'
$repo=Split-Path -Parent $PSScriptRoot
$output=[IO.Path]::GetFullPath($OutputDirectory)
if(Test-Path -LiteralPath $output){
    if(!(Test-Path -LiteralPath $output -PathType Container) -or (Get-ChildItem -LiteralPath $output -Force | Select-Object -First 1)){throw '输出目录必须不存在或为空。'}
}
Push-Location $repo
try {
    & pwsh -NoProfile -File (Join-Path $PSScriptRoot 'test-local-chat-mysql.ps1') -OpenGrant -PackagedTrial
    if($LASTEXITCODE -ne 0){throw '隔离 MySQL 产品包验证失败，未生成交付包。'}
    $jar=Join-Path $repo 'msgflow-app/target/msgflow-app-0.1.0-SNAPSHOT.jar'
    if(!(Test-Path -LiteralPath $jar -PathType Leaf)){throw '未找到已验证的应用包。'}
    $jarHash=(Get-FileHash -LiteralPath $jar -Algorithm SHA256).Hash
    & pwsh -NoProfile -File (Join-Path $PSScriptRoot 'test-local-chat-mysql.ps1') -PackagedStandalone -UseExistingJar
    if($LASTEXITCODE -ne 0){throw '独立聊天验证失败，未生成交付包。'}
    if((Get-FileHash -LiteralPath $jar -Algorithm SHA256).Hash -ne $jarHash){throw '独立聊天验证期间应用包发生变化。'}
    $entries=@(& jar tf $jar)
    if($LASTEXITCODE -ne 0 -or !($entries -contains 'BOOT-INF/classes/static/login.html') -or !($entries -contains 'BOOT-INF/classes/static/index.html') -or !($entries -match '^BOOT-INF/lib/msgflow-workflow-[^/]+\.jar$')){throw '应用包缺少电脑端页面或工作协作模块。'}
    $preview=(& node (Join-Path $PSScriptRoot 'preview-trial-schema.cjs') --identity --group --open-api --read-state --replies | Out-String)
    if($LASTEXITCODE -ne 0){throw '无法生成表结构预览。'}
    $plan=$preview | ConvertFrom-Json
    if($plan.executed -ne $false -or (($plan.modules.module -join ',') -ne 'core,workflow,identity')){throw '表结构预览不完整。'}
    $temporaryPreview=Join-Path ([IO.Path]::GetTempPath()) ('msgflow-schema-'+[guid]::NewGuid().ToString('N')+'.json')
    try {
        Set-Content -LiteralPath $temporaryPreview -Value $preview -Encoding utf8NoBOM
        & pwsh -NoProfile -File (Join-Path $PSScriptRoot 'verify-trial-schema-jar.ps1') -Jar $jar -Preview $temporaryPreview
        if($LASTEXITCODE -ne 0){throw '表结构预览与应用包校验失败，未生成交付包。'}
        if((Get-FileHash -LiteralPath $jar -Algorithm SHA256).Hash -ne $jarHash){throw '验证期间应用包发生变化。'}
    } finally {Remove-Item -LiteralPath $temporaryPreview -ErrorAction SilentlyContinue}
    New-Item -ItemType Directory -Path $output -Force | Out-Null
    New-Item -ItemType Directory -Path (Join-Path $output 'docs/deployment'),(Join-Path $output 'docs/architecture'),(Join-Path $output 'tools') -Force | Out-Null
    Copy-Item -LiteralPath $jar -Destination (Join-Path $output 'msgflow-app.jar')
    if((Get-FileHash -LiteralPath (Join-Path $output 'msgflow-app.jar') -Algorithm SHA256).Hash -ne $jarHash){throw '复制后的应用包与验证版本不一致。'}
    Copy-Item -LiteralPath (Join-Path $repo 'docs/deployment/msgFlow试用部署.md') -Destination (Join-Path $output 'docs/deployment/msgFlow试用部署.md')
    Copy-Item -LiteralPath (Join-Path $repo 'docs/deployment/双产品试用接入.md') -Destination (Join-Path $output 'docs/deployment/双产品试用接入.md')
    Copy-Item -LiteralPath (Join-Path $repo 'tools/check-trial-prerequisites.ps1') -Destination (Join-Path $output 'tools/check-trial-prerequisites.ps1')
    Copy-Item -LiteralPath (Join-Path $repo 'docs/architecture/msgFlow-OpenAPI业务交接.md') -Destination (Join-Path $output 'docs/architecture/msgFlow-OpenAPI业务交接.md')
    Set-Content -LiteralPath (Join-Path $output 'schema-preview.json') -Value $preview -Encoding utf8NoBOM
    & node (Join-Path $PSScriptRoot 'render-trial-schema.cjs') (Join-Path $output 'schema-preview.json') (Join-Path $output 'schema')
    if($LASTEXITCODE -ne 0){throw '无法生成模块 SQL 文件，未生成完整交付包。'}
    $readme=@'
# msgFlow 电脑端试用包

本包包含通过隔离 MySQL 测试的 msgFlow 可执行包、各模块的表结构预览和部署说明。同一应用包已分别验证启用工作协作，以及不配置工作协作、DevFlow、Identity 和外部 IM 时的独立聊天。它不包含数据库、账号、密钥或 DevFlow。

1. 查看 `schema-preview.json` 和 `schema/` 中按模块排序的 SQL，由部署者确认目标库、数据库账号及执行顺序；本包不会自动执行 SQL。
2. 按 `docs/deployment/msgFlow试用部署.md` 准备独立 MySQL 库和账号，并配置本地登录。说明中构建命令可跳过；运行时将原 JAR 路径替换为本目录的 `msgflow-app.jar`。
3. 如需工作项交接，可先使用 `tools/check-trial-prerequisites.ps1` 只读检查两个交付包及本机环境；再按 `docs/deployment/双产品试用接入.md` 分别部署和配置独立的 DevFlow 及 msgFlow Open API。
4. 使用 `manifest.json` 中的 SHA-256 校验文件。正式环境证书、网络、真实 IM 和实际部署须单独验证。
'@
    Set-Content -LiteralPath (Join-Path $output 'README.md') -Value $readme -Encoding utf8NoBOM
    $files=@('README.md','msgflow-app.jar','schema-preview.json','schema/core.sql','schema/workflow.sql','schema/identity.sql','docs/deployment/msgFlow试用部署.md','docs/deployment/双产品试用接入.md','docs/architecture/msgFlow-OpenAPI业务交接.md','tools/check-trial-prerequisites.ps1')
    $manifest=[ordered]@{isolatedMysqlTest='passed';standaloneChatTest='passed';generatedAtUtc=[DateTime]::UtcNow.ToString('o');files=@($files | ForEach-Object {[ordered]@{path=$_;sha256=(Get-FileHash -LiteralPath (Join-Path $output $_) -Algorithm SHA256).Hash.ToLowerInvariant()}})}
    $manifest | ConvertTo-Json -Depth 5 | Set-Content -LiteralPath (Join-Path $output 'manifest.json') -Encoding utf8NoBOM
    Write-Output "试用包：$output"
} finally { Pop-Location }
