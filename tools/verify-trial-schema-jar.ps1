param([Parameter(Mandatory=$true)][string]$Jar,[Parameter(Mandatory=$true)][string]$Preview,[switch]$Easemob)
$ErrorActionPreference='Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem
$plan=Get-Content -LiteralPath $Preview -Raw | ConvertFrom-Json
$expected=if($Easemob){'core,workflow,easemob,identity'}else{'core,workflow,identity'}
if($plan.executed -ne $false -or (($plan.modules.module -join ',') -ne $expected)){throw '表结构预览不完整。'}
$application=[IO.Compression.ZipFile]::OpenRead((Resolve-Path -LiteralPath $Jar).Path)
try {
 foreach($module in $plan.modules){
  $prefix=if($module.module -eq 'easemob'){'msgflow-im-easemob'}else{"msgflow-$($module.module)"}
  $libraries=@($application.Entries | Where-Object {$_.FullName -match ('^BOOT-INF/lib/'+[regex]::Escape($prefix)+'-[0-9][^/]*\.jar$')})
  if($libraries.Count -ne 1 -or !$module.files.Count){throw '应用包的模块制品或预览不完整。'}
  $memory=[IO.MemoryStream]::new();$input=$libraries[0].Open()
  try{$input.CopyTo($memory)}finally{$input.Dispose()};$memory.Position=0
  $nested=[IO.Compression.ZipArchive]::new($memory,[IO.Compression.ZipArchiveMode]::Read)
  try {
   foreach($file in $module.files){
    $sourcePrefix="$prefix/src/main/resources/"
    if(!$file.path.StartsWith($sourcePrefix)){throw '表结构预览路径与模块不匹配。'}
    $name=$file.path.Substring($sourcePrefix.Length)
    $entries=@($nested.Entries | Where-Object {$_.FullName -ceq $name})
    if($entries.Count -ne 1){throw '应用包缺少对应的表结构脚本。'}
    $bytes=[IO.MemoryStream]::new();$input=$entries[0].Open()
    try{$input.CopyTo($bytes)}finally{$input.Dispose()}
    try{$actual=$bytes.ToArray()}finally{$bytes.Dispose()}
    $previewBytes=[Text.Encoding]::UTF8.GetBytes([string]$file.sql)
    $actualHash=[Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($actual)).ToLowerInvariant()
    $previewHash=[Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($previewBytes)).ToLowerInvariant()
    if($actualHash -cne $previewHash -or $actualHash -cne $file.sha256){throw '表结构预览与应用包不一致。'}
   }
  } finally {$nested.Dispose();$memory.Dispose()}
 }
} finally {$application.Dispose()}
