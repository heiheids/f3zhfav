# 生成模组图标：深色底 + 红色像素心形（结构简明，无第三方依赖）
# 用法: pwsh -File tools/make_icon.ps1
param([int]$Size = 64)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$outDir = Join-Path $root 'src\main\resources\assets\f3zhfav'
if (-not (Test-Path $outDir)) { New-Item -ItemType Directory -Path $outDir -Force | Out-Null }
$outFile = Join-Path $outDir 'icon.png'

$px = New-Object 'byte[]' ($Size * $Size * 4)
function Set-Pixel([int]$x, [int]$y, [int]$r, [int]$g, [int]$b, [int]$a) {
    if ($x -lt 0 -or $y -lt 0 -or $x -ge $Size -or $y -ge $Size) { return }
    $i = ($y * $Size + $x) * 4
    $script:px[$i] = $r; $script:px[$i + 1] = $g; $script:px[$i + 2] = $b; $script:px[$i + 3] = $a
}

# 背景与边框
for ($y = 0; $y -lt $Size; $y++) {
    for ($x = 0; $x -lt $Size; $x++) {
        Set-Pixel $x $y 38 43 54 255
    }
}
for ($i = 0; $i -lt $Size; $i++) {
    Set-Pixel $i 0 74 81 96 255
    Set-Pixel $i ($Size - 1) 74 81 96 255
    Set-Pixel 0 $i 74 81 96 255
    Set-Pixel ($Size - 1) $i 74 81 96 255
}

# 像素心形（7x6），缩放 8 倍居中
$heart = @(
    '.XX.XX.',
    'XXXXXXX',
    'XXXXXXX',
    '.XXXXX.',
    '..XXX..',
    '...X...'
)
$scale = 8
$hw = $heart[0].Length * $scale
$hh = $heart.Count * $scale
$ox = [int](($Size - $hw) / 2)
$oy = [int](($Size - $hh) / 2)
for ($r = 0; $r -lt $heart.Count; $r++) {
    for ($c = 0; $c -lt $heart[$r].Length; $c++) {
        if ($heart[$r][$c] -eq 'X') {
            for ($dy = 0; $dy -lt $scale; $dy++) {
                for ($dx = 0; $dx -lt $scale; $dx++) {
                    Set-Pixel ($ox + $c * $scale + $dx) ($oy + $r * $scale + $dy) 226 85 85 255
                }
            }
        }
    }
}

# ---- 手工编码 PNG（zlib = 78 9C + raw deflate + adler32）----
function Get-Crc32([byte[]]$data, [int]$start, [int]$len) {
    $poly = [uint32]3988292384  # 0xEDB88320
    $table = New-Object 'uint32[]' 256
    for ($n = 0; $n -lt 256; $n++) {
        $c = [uint32]$n
        for ($k = 0; $k -lt 8; $k++) {
            if (($c -band 1) -ne 0) { $c = [uint32]($poly -bxor ($c -shr 1)) } else { $c = [uint32]($c -shr 1) }
        }
        $table[$n] = $c
    }
    $crc = [uint32]4294967295  # 0xFFFFFFFF
    for ($i = $start; $i -lt ($start + $len); $i++) {
        $crc = $table[(($crc -bxor $data[$i]) -band 0xFF)] -bxor ($crc -shr 8)
    }
    return [uint32]($crc -bxor [uint32]4294967295)
}

function New-Chuck([string]$type, [byte[]]$data) {
    $len = $data.Length
    $chunk = New-Object 'byte[]' (12 + $len)
    $chunk[0] = [byte](($len -shr 24) -band 0xFF); $chunk[1] = [byte](($len -shr 16) -band 0xFF)
    $chunk[2] = [byte](($len -shr 8) -band 0xFF);  $chunk[3] = [byte]($len -band 0xFF)
    $tb = [System.Text.Encoding]::ASCII.GetBytes($type)
    [Array]::Copy($tb, 0, $chunk, 4, 4)
    [Array]::Copy($data, 0, $chunk, 8, $len)
    $crc = Get-Crc32 $chunk 4 ($len + 4)
    $chunk[8 + $len] = [byte](($crc -shr 24) -band 0xFF); $chunk[9 + $len] = [byte](($crc -shr 16) -band 0xFF)
    $chunk[10 + $len] = [byte](($crc -shr 8) -band 0xFF); $chunk[11 + $len] = [byte]($crc -band 0xFF)
    return $chunk
}

# 扫描线（filter 0）
$stride = $Size * 4 + 1
$raw = New-Object 'byte[]' ($stride * $Size)
for ($y = 0; $y -lt $Size; $y++) {
    $rowOff = $y * $stride
    $pxOff = $y * $Size * 4
    [Array]::Copy($px, $pxOff, $raw, $rowOff + 1, $Size * 4)
}
$ms = New-Object System.IO.MemoryStream
$ds = New-Object System.IO.Compression.DeflateStream($ms, [System.IO.Compression.CompressionMode]::Compress)
$ds.Write($raw, 0, $raw.Length)
$ds.Dispose()
$deflated = $ms.ToArray()
$ms.Dispose()

$a = 1; $b = 0
foreach ($byte in $raw) { $a = ($a + $byte) % 65521; $b = ($b + $a) % 65521 }
$adler = ([uint32]$b -shl 16) -bor [uint32]$a

$zlib = New-Object 'byte[]' ($deflated.Length + 6)
$zlib[0] = 0x78; $zlib[1] = 0x9C
[Array]::Copy($deflated, 0, $zlib, 2, $deflated.Length)
$zlib[$zlib.Length - 4] = [byte](($adler -shr 24) -band 0xFF)
$zlib[$zlib.Length - 3] = [byte](($adler -shr 16) -band 0xFF)
$zlib[$zlib.Length - 2] = [byte](($adler -shr 8) -band 0xFF)
$zlib[$zlib.Length - 1] = [byte]($adler -band 0xFF)

$ihdr = New-Object 'byte[]' 13
$ihdr[0] = [byte](($Size -shr 24) -band 0xFF); $ihdr[1] = [byte](($Size -shr 16) -band 0xFF)
$ihdr[2] = [byte](($Size -shr 8) -band 0xFF);  $ihdr[3] = [byte]($Size -band 0xFF)
$ihdr[4] = [byte](($Size -shr 24) -band 0xFF); $ihdr[5] = [byte](($Size -shr 16) -band 0xFF)
$ihdr[6] = [byte](($Size -shr 8) -band 0xFF);  $ihdr[7] = [byte]($Size -band 0xFF)
$ihdr[8] = 8; $ihdr[9] = 6; $ihdr[10] = 0; $ihdr[11] = 0; $ihdr[12] = 0

$sig = [byte[]](137, 80, 78, 71, 13, 10, 26, 10)
$out = New-Object System.IO.MemoryStream
$out.Write($sig, 0, 8)
$c1 = New-Chuck 'IHDR' $ihdr; $out.Write($c1, 0, $c1.Length)
$c2 = New-Chuck 'IDAT' $zlib; $out.Write($c2, 0, $c2.Length)
$c3 = New-Chuck 'IEND' (New-Object 'byte[]' 0); $out.Write($c3, 0, $c3.Length)
[System.IO.File]::WriteAllBytes($outFile, $out.ToArray())
Write-Output "icon written: $outFile ($($out.Length) bytes)"