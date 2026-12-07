param(
    [Parameter(Mandatory=$true)][string]$MsgFlowBundle,
    [Parameter(Mandatory=$true)][string]$DevFlowBundle,
    [Parameter(Mandatory=$true)][string]$BindAddress,
    [int[]]$Ports=@(18443,18444,18445)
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

$msg=Read-VerifiedBundle $MsgFlowBundle @('msgflow-app.jar','schema-preview.json','schema/core.sql','schema/workflow.sql','schema/identity.sql','docs/deployment/双产品试用接入.md')
$dev=Read-VerifiedBundle $DevFlowBundle @('devflow-app.jar','schema-preview.json','web/index.html','docs/integrations/devflow-open-api.md')
if($msg.isolatedMysqlTest -ne 'passed' -or $msg.standaloneChatTest -ne 'passed'){throw 'msgFlow 包未记录所需的本地验证。'}
if($dev.devflowDatabaseMode -ne 'shared-test-only'){throw 'DevFlow 包不是本检查支持的共享测试库验证包。'}
$address=$null
if(![Net.IPAddress]::TryParse($BindAddress,[ref]$address) -or $address.AddressFamily -ne [Net.Sockets.AddressFamily]::InterNetwork -or [Net.IPAddress]::IsLoopback($address) -or !(Get-NetIPAddress -AddressFamily IPv4 -IPAddress $BindAddress -ErrorAction SilentlyContinue)){throw '绑定地址须为本机非环回 IPv4 地址。'}
if(!$Ports.Count -or @($Ports | Where-Object {$_ -lt 1 -or $_ -gt 65535}).Count -or @($Ports | Select-Object -Unique).Count -ne $Ports.Count){throw '端口须为不重复的有效端口。'}
foreach($port in $Ports){if(Get-NetTCPConnection -State Listen -LocalPort $port -ErrorAction SilentlyContinue){throw "端口已被占用：$port"}}
foreach($command in @('java','keytool','docker')){if(!(Get-Command $command -ErrorAction SilentlyContinue)){throw "缺少命令：$command"}}
$version=(& java -version 2>&1 | Out-String)
if($LASTEXITCODE -ne 0 -or $version -notmatch 'version "(\d+)'){throw '无法读取 Java 版本。'}
if([int]$Matches[1] -lt 21){throw '需要 Java 21 或更新版本。'}
& docker info *> $null;if($LASTEXITCODE -ne 0){throw 'Docker 服务不可用。'}
& docker image inspect 'mysql:8.4.13' *> $null;if($LASTEXITCODE -ne 0){throw '本机没有 mysql:8.4.13 镜像。'}
[ordered]@{
    result='prerequisites-checked'
    msgFlowFiles=@($msg.files).Count
    devFlowFiles=@($dev.files).Count
    bindAddress=$BindAddress
    ports=$Ports
    javaMajor=[int]$Matches[1]
    docker='available'
    mysqlImage='mysql:8.4.13'
    devFlowDatabaseMode='shared-test-only'
    remaining=@('审阅数据库结构并确认各自目标数据库和账号','分别初始化产品管理员及 DevFlow 租户和项目','配置 HTTPS、两种 API Key 和产品间地址','启动产品并按员工权限进行实际验收')
} | ConvertTo-Json -Depth 4
