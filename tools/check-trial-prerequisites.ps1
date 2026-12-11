param(
    [Parameter(Mandatory=$true)][string]$MsgFlowBundle,
    [string]$DevFlowBundle,
    [Parameter(Mandatory=$true)][string]$BindAddress,
    [int[]]$Ports
)
$ErrorActionPreference='Stop'

function Read-VerifiedBundle([string]$directory,[string[]]$required) {
    $root=(Resolve-Path -LiteralPath $directory).Path.TrimEnd('\','/')
    $manifestPath=Join-Path $root 'manifest.json'
    $manifest=Get-Content -LiteralPath $manifestPath -Raw -Encoding utf8 | ConvertFrom-Json
    if(!$manifest.files -or @($manifest.files).Count -eq 0){throw '交付包清单为空。'}
    $seen=[Collections.Generic.HashSet[string]]::new([StringComparer]::OrdinalIgnoreCase)
    foreach($entry in $manifest.files){
        $relative=[string]$entry.path
        if([string]::IsNullOrWhiteSpace($relative) -or [IO.Path]::IsPathRooted($relative) -or $relative.Contains('\') -or $relative.Contains(':') -or @($relative.Split('/') | Where-Object {$_ -eq '..' -or $_ -eq '.' -or $_ -eq ''}).Count){throw '交付包清单包含无效路径。'}
        if(!$seen.Add($relative) -or [string]$entry.sha256 -notmatch '^[0-9a-fA-F]{64}$'){throw '交付包清单存在重复路径或无效摘要。'}
        $target=[IO.Path]::GetFullPath((Join-Path $root $relative))
        if(!$target.StartsWith($root+[IO.Path]::DirectorySeparatorChar,[StringComparison]::OrdinalIgnoreCase) -or !(Test-Path -LiteralPath $target -PathType Leaf)){throw "交付包文件缺失：$relative"}
        if((Get-FileHash -LiteralPath $target -Algorithm SHA256).Hash -ne [string]$entry.sha256){throw "交付包文件校验失败：$relative"}
    }
    foreach($path in $required){if(!$seen.Contains($path)){throw "交付包缺少必要文件：$path"}}
    return $manifest
}

$withDevFlow=$PSBoundParameters.ContainsKey('DevFlowBundle')
if($withDevFlow -and [string]::IsNullOrWhiteSpace($DevFlowBundle)){throw 'DevFlow 包目录不能为空；独立试用时省略该参数。'}
$requiredMsg=@('msgflow-app.jar','schema-preview.json','schema/core.sql','schema/identity.sql','docs/deployment/msgFlow试用部署.md')
if($withDevFlow){$requiredMsg+=@('schema/workflow.sql','docs/deployment/双产品试用接入.md')}
$msg=Read-VerifiedBundle $MsgFlowBundle $requiredMsg
$dev=$null
if($withDevFlow){$dev=Read-VerifiedBundle $DevFlowBundle @('devflow-app.jar','schema-preview.json','web/index.html','docs/integrations/devflow-open-api.md')}
if($msg.isolatedMysqlTest -ne 'passed' -or $msg.standaloneChatTest -ne 'passed'){throw 'msgFlow 包未记录所需的本地验证。'}
if($withDevFlow -and $dev.devflowDatabaseMode -ne 'shared-test-only'){throw 'DevFlow 包不是本检查支持的共享测试库验证包。'}
if(!$PSBoundParameters.ContainsKey('Ports')){$Ports=if($withDevFlow){@(18443,18444,18445)}else{@(18443)}}
$address=$null
if(![Net.IPAddress]::TryParse($BindAddress,[ref]$address) -or $address.AddressFamily -ne [Net.Sockets.AddressFamily]::InterNetwork){throw '绑定地址须为本机 IPv4 地址。'}
if($withDevFlow -and [Net.IPAddress]::IsLoopback($address)){throw '绑定地址须为本机非环回 IPv4 地址。'}
if([Net.IPAddress]::IsLoopback($address)){if($BindAddress -ne '127.0.0.1'){throw '本机独立试用的环回地址须为 127.0.0.1。'}}
elseif(!(Get-NetIPAddress -AddressFamily IPv4 -IPAddress $BindAddress -ErrorAction SilentlyContinue)){throw '绑定地址须为本机非环回 IPv4 地址。'}
if(!$Ports.Count -or @($Ports | Where-Object {$_ -lt 1 -or $_ -gt 65535}).Count -or @($Ports | Select-Object -Unique).Count -ne $Ports.Count){throw '端口须为不重复的有效端口。'}
foreach($port in $Ports){if(Get-NetTCPConnection -State Listen -LocalPort $port -ErrorAction SilentlyContinue){throw "端口已被占用：$port"}}
foreach($command in @('java','keytool','docker')){if(!(Get-Command $command -ErrorAction SilentlyContinue)){throw "缺少命令：$command"}}
$version=(& java -version 2>&1 | Out-String)
if($LASTEXITCODE -ne 0 -or $version -notmatch 'version "(\d+)'){throw '无法读取 Java 版本。'}
if([int]$Matches[1] -lt 21){throw '需要 Java 21 或更新版本。'}
& docker info *> $null;if($LASTEXITCODE -ne 0){throw 'Docker 服务不可用。'}
& docker image inspect 'mysql:8.4.13' *> $null;if($LASTEXITCODE -ne 0){throw '本机没有 mysql:8.4.13 镜像。'}
$remaining=if($withDevFlow){@('审阅数据库结构并确认各自目标数据库和账号','分别初始化产品管理员及 DevFlow 租户和项目','配置 HTTPS、两种 API Key 和产品间地址','启动产品并按员工权限进行实际验收')}else{@('审阅数据库结构并确认 msgFlow 目标数据库和账号','初始化 msgFlow 管理员及员工账号','配置 HTTPS 和运行参数','启动产品并按员工权限进行实际验收')}
[ordered]@{
    result='prerequisites-checked'
    mode=if($withDevFlow){'cross-product'}else{'standalone'}
    msgFlowFiles=@($msg.files).Count
    devFlowFiles=if($withDevFlow){@($dev.files).Count}else{0}
    bindAddress=$BindAddress
    ports=$Ports
    javaMajor=[int]$Matches[1]
    docker='available'
    mysqlImage='mysql:8.4.13'
    devFlowDatabaseMode=if($withDevFlow){'shared-test-only'}else{$null}
    remaining=$remaining
} | ConvertTo-Json -Depth 4
