# 备份脚本：修改源码前先备份
# 用法: pwsh -File tools/backup.ps1 -Operation "本次操作说明"
param(
    [Parameter(Mandatory = $true)]
    [string]$Operation
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot          # 工程根目录（tools 的上级）
$backupDir = Join-Path $root 'F3设置中文显示工程备份'
if (-not (Test-Path $backupDir)) { New-Item -ItemType Directory -Path $backupDir | Out-Null }

$recordFile = Join-Path $backupDir '操作记录.txt'
$stamp = Get-Date -Format 'yyyyMMdd_HHmmss'
$zipPath = Join-Path $backupDir "backup_$stamp.zip"

# 收集需要备份的源码与资源（排除备份目录自身与构建输出）
$includeDirs = @('src', 'tools', 'docs')
$includeFiles = @('AGENTS.md')
$items = @()
foreach ($d in $includeDirs) {
    $p = Join-Path $root $d
    if (Test-Path $p) { $items += (Get-Item $p) }
}
foreach ($f in $includeFiles) {
    $p = Join-Path $root $f
    if (Test-Path $p) { $items += (Get-Item $p) }
}

if ($items.Count -gt 0) {
    Compress-Archive -Path $items.FullName -DestinationPath $zipPath -CompressionLevel Optimal
} else {
    # 首次运行、源码尚未存在时生成空标记包
    Set-Content -Path (Join-Path $backupDir "_empty_$stamp.txt") -Value 'no source yet' -Encoding UTF8
    Compress-Archive -Path (Join-Path $backupDir "_empty_$stamp.txt") -DestinationPath $zipPath
    Remove-Item (Join-Path $backupDir "_empty_$stamp.txt")
}

$entry = @"
==================================================
时间: $(Get-Date -Format 'yyyy-MM-dd HH:mm:ss')
即将进行的操作: $Operation
备份文件: $(Split-Path -Leaf $zipPath)
==================================================

"@
Add-Content -Path $recordFile -Value $entry -Encoding UTF8
Write-Output "backup ok: $zipPath"