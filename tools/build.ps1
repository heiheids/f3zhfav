# 构建脚本：共享代码编译一次，按游戏版本组装 NeoForge 与 Fabric 两个 jar（无第三方构建工具）
# 用法: pwsh -File tools/build.ps1 [-GameVer 26.4] [-Deploy]
param([string]$GameVer = '26.4', [switch]$Deploy)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$modVersion = '1.0.2'

# 游戏根目录（迁移工程时只需改 tools/game.path.txt）
$gamePathFile = Join-Path $PSScriptRoot 'game.path.txt'
if (-not (Test-Path $gamePathFile)) { throw 'missing tools/game.path.txt' }
$anyGameDir = (Get-Content $gamePathFile -TotalCount 1).Trim()   # .../versions/26.4-NeoForge
$versionsDir = Split-Path $anyGameDir -Parent
$mcRoot = Split-Path $versionsDir -Parent
$libDir = Join-Path $mcRoot 'libraries'
if (-not (Test-Path $libDir)) { throw "libraries dir not found: $libDir" }

$neoDir = Join-Path $versionsDir "$GameVer-NeoForge"
$fabDir = Join-Path $versionsDir "$GameVer-Fabric"
if (-not (Test-Path $neoDir)) { throw "missing game dir: $neoDir" }
$neoGameJar = (Get-ChildItem $neoDir -Filter '*.jar' | Select-Object -First 1).FullName
$fabGameJar = $null
if (Test-Path $fabDir) {
    $fabGameJar = (Get-ChildItem $fabDir -Filter '*.jar' | Select-Object -First 1).FullName
}
$sharedRefJar = if ($fabGameJar) { $fabGameJar } else { $neoGameJar }

# 下一版本号（26.4 -> 26.5），用于元数据版本区间
$gv = [version]$GameVer
$nextVer = '{0}.{1}' -f $gv.Major, ($gv.Minor + 1)

function Find-Jar([string]$pattern, [string]$verProp) {
    $c = Get-ChildItem $pattern -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -match $verProp } |
        Sort-Object { try { [version]($_.BaseName -replace '.*-(\d+(\.\d+)+).*', '$1') } catch { [version]'0' } } -Descending |
        Select-Object -First 1
    if (-not $c) { throw "jar not found: $pattern ($verProp)" }
    return $c.FullName
}

# 加载器版本：优先从版本 json 解析
$neoJson = Get-Content (Join-Path $neoDir "$GameVer-NeoForge.json") -Raw
$loaderVer = [regex]::Match($neoJson, 'net\.neoforged\.fancymodloader:loader:([0-9.]+)').Groups[1].Value
if (-not $loaderVer) { $loaderVer = '13.0.0' }
$loaderJar = Join-Path $libDir "net\neoforged\fancymodloader\loader\$loaderVer\loader-$loaderVer.jar"
if (-not (Test-Path $loaderJar)) { throw "loader jar missing: $loaderJar" }

$fabLoaderVer = '0.20.1'
$mixinDirPrefix = $null
if ($fabGameJar) {
    $fabJson = Get-Content (Join-Path $fabDir "$GameVer-Fabric.json") -Raw
    $m1 = [regex]::Match($fabJson, 'net\.fabricmc:fabric-loader:([0-9.]+)').Groups[1].Value
    if ($m1) { $fabLoaderVer = $m1 }
    $m2 = [regex]::Match($fabJson, 'net\.fabricmc:sponge-mixin:([0-9.]+)').Groups[1].Value
    if ($m2) { $mixinDirPrefix = $m2 }
}
$fabLoaderJar = Join-Path $libDir "net\fabricmc\fabric-loader\$fabLoaderVer\fabric-loader-$fabLoaderVer.jar"
if (-not (Test-Path $fabLoaderJar)) { throw "fabric loader jar missing: $fabLoaderJar" }
if ($mixinDirPrefix) {
    $mixDir = Get-ChildItem (Join-Path $libDir 'net\fabricmc\sponge-mixin') -Directory |
        Where-Object { $_.Name -like "$mixinDirPrefix*" } | Select-Object -First 1
    if (-not $mixDir) { throw "sponge-mixin dir missing for $mixinDirPrefix" }
    $mixinJar = (Get-ChildItem $mixDir.FullName -Filter '*.jar' | Select-Object -First 1).FullName
} else {
    $mixinJar = Find-Jar (Join-Path $libDir 'net\fabricmc\sponge-mixin\*\sponge-mixin-*.jar') '^sponge-mixin-'
}

$nfJar = Find-Jar (Join-Path $libDir "net\neoforged\neoforge\$GameVer*\*-universal.jar") '^neoforge-'
$busJar = Find-Jar (Join-Path $libDir 'net\neoforged\bus\*\bus-*.jar') '^bus-'
$slf4jJar = Find-Jar (Join-Path $libDir 'org\slf4j\slf4j-api\*\slf4j-api-*.jar') '^slf4j-api-'
$jspecifyJar = Find-Jar (Join-Path $libDir 'org\jspecify\jspecify\*\jspecify-*.jar') '^jspecify-'
$mergeToolJar = Find-Jar (Join-Path $libDir 'net\neoforged\mergetool\*\*-api.jar') '^mergetool-'
$fastutilJar = Find-Jar (Join-Path $libDir 'it\unimi\dsi\fastutil\*\fastutil-*.jar') '^fastutil-'
$brigadierJar = Find-Jar (Join-Path $libDir 'com\mojang\brigadier\*\brigadier-*.jar') '^brigadier-'
$datafixerJar = Find-Jar (Join-Path $libDir 'com\mojang\datafixerupper\*\datafixerupper-*.jar') '^datafixerupper-'
$commonDeps = @($slf4jJar, $jspecifyJar, $mergeToolJar, $fastutilJar, $brigadierJar, $datafixerJar)

# 编译器：loader jar 为 class 69，需 JDK 25+；产物 --release 21
$jdk25 = Get-ChildItem 'C:\Program Files\Microsoft' -Directory -Filter 'jdk-25*' -ErrorAction SilentlyContinue | Select-Object -First 1
$javac = if ($jdk25 -and (Test-Path (Join-Path $jdk25.FullName 'bin\javac.exe'))) {
    Join-Path $jdk25.FullName 'bin\javac.exe'
} else { 'javac' }

$buildDir = Join-Path $root 'build'
if (Test-Path $buildDir) { Remove-Item $buildDir -Recurse -Force }
foreach ($d in 'classes-shared', 'classes-neo', 'classes-fab', 'libs', 'res-neo', 'res-fab') {
    New-Item -ItemType Directory -Path (Join-Path $buildDir $d) | Out-Null
}

function Write-List([string]$out, [System.IO.FileInfo[]]$files) {
    $files | ForEach-Object { $_.FullName } | Set-Content -Encoding UTF8 $out
}

# ---- 元数据模板生成 ----
$neoRange = switch -Wildcard ($GameVer) {
    '26.4'   { '[26.4.0.0-beta,)' }
    '26.4.1' { '[26.4.1.0-beta,)' }
    '26.3'   { '[26.3,)' }
    default  { "[$GameVer,)" }
}
$tplNeo = Get-Content (Join-Path $PSScriptRoot 'templates\neoforge.mods.toml.tmpl') -Raw
$tplNeo = $tplNeo.Replace('{MODVER}', $modVersion).Replace('{NEO_RANGE}', $neoRange)
$tplNeo = $tplNeo.Replace('{GAMEVER_NEXT}', $nextVer).Replace('{GAMEVER}', $GameVer)
New-Item -ItemType Directory -Path (Join-Path $buildDir 'res-neo\META-INF') | Out-Null
Set-Content -Encoding UTF8 -Path (Join-Path $buildDir 'res-neo\META-INF\neoforge.mods.toml') -Value $tplNeo -NoNewline

Copy-Item (Join-Path $root 'src\main\resources\assets') (Join-Path $buildDir 'res-neo\assets') -Recurse

if ($fabGameJar) {
    Copy-Item (Join-Path $root 'src\main\resources\assets') (Join-Path $buildDir 'res-fab\assets') -Recurse
    Copy-Item (Join-Path $root 'src\fabric\resources\*') (Join-Path $buildDir 'res-fab') -Recurse -Force
    $tplFab = Get-Content (Join-Path $PSScriptRoot 'templates\fabric.mod.json.tmpl') -Raw
    $tplFab = $tplFab.Replace('{MODVER}', $modVersion).Replace('{FABLOADER}', $fabLoaderVer)
    $tplFab = $tplFab.Replace('{GAMEVER_NEXT}', $nextVer).Replace('{GAMEVER}', $GameVer)
    Set-Content -Encoding UTF8 -Path (Join-Path $buildDir 'res-fab\fabric.mod.json') -Value $tplFab -NoNewline
}

$srcShared = if ($GameVer -eq '26.3') {
    Join-Path $root 'src\v26.3\java'      # 26.3 API 平行树
} else {
    Join-Path $root 'src\main\java'
}
$neoGlue = @('F3ZhFavMod.java', 'F3ZhFavClient.java', 'DebugOptionsHook.java')
$allShared = Get-ChildItem $srcShared -Recurse -Filter '*.java' |
    Where-Object { $neoGlue -notcontains $_.Name }
Write-List (Join-Path $buildDir 'src-shared.txt') $allShared
Write-List (Join-Path $buildDir 'src-neo.txt') (Get-ChildItem $srcShared -Recurse -Filter '*.java' |
    Where-Object { $neoGlue -contains $_.Name })
Write-List (Join-Path $buildDir 'src-fab.txt') (Get-ChildItem (Join-Path $root 'src\fabric\java') -Recurse -Filter '*.java')

Write-Output "compiling shared ($($allShared.Count)) for $GameVer..."
& $javac -encoding UTF-8 --release 21 -cp (($commonDeps + @($sharedRefJar)) -join ';') `
    -d (Join-Path $buildDir 'classes-shared') "@$($buildDir)\src-shared.txt"
if ($LASTEXITCODE -ne 0) { throw 'javac shared failed' }

Write-Output 'compiling neoforge glue...'
& $javac -encoding UTF-8 --release 21 -cp (((@($buildDir + '\classes-shared') + $commonDeps +
        @($neoGameJar, $nfJar, $busJar, $loaderJar))) -join ';') `
    -d (Join-Path $buildDir 'classes-neo') "@$($buildDir)\src-neo.txt"
if ($LASTEXITCODE -ne 0) { throw 'javac neoforge failed' }

if ($fabGameJar) {
    Write-Output 'compiling fabric glue...'
    & $javac -encoding UTF-8 --release 21 -cp (((@($buildDir + '\classes-shared') + $commonDeps +
            @($fabGameJar, $fabLoaderJar, $mixinJar))) -join ';') `
        -d (Join-Path $buildDir 'classes-fab') "@$($buildDir)\src-fab.txt"
    if ($LASTEXITCODE -ne 0) { throw 'javac fabric failed' }
}

$neoOut = Join-Path $buildDir "libs\f3zhfav-neoforge-$GameVer-$modVersion.jar"
& jar --create --file $neoOut `
    -C (Join-Path $buildDir 'classes-shared') . `
    -C (Join-Path $buildDir 'classes-neo') . `
    -C (Join-Path $buildDir 'res-neo') .
if ($LASTEXITCODE -ne 0) { throw 'jar neoforge failed' }
Write-Output "built: $neoOut ($((Get-Item $neoOut).Length) bytes)"

if ($fabGameJar) {
    $fabOut = Join-Path $buildDir "libs\f3zhfav-fabric-$GameVer-$modVersion.jar"
    & jar --create --file $fabOut `
        -C (Join-Path $buildDir 'classes-shared') . `
        -C (Join-Path $buildDir 'classes-fab') . `
        -C (Join-Path $buildDir 'res-fab') .
    if ($LASTEXITCODE -ne 0) { throw 'jar fabric failed' }
    Write-Output "built: $fabOut ($((Get-Item $fabOut).Length) bytes)"
}

if ($Deploy) {
    $neoMods = Join-Path $neoDir 'mods'
    if (-not (Test-Path $neoMods)) { New-Item -ItemType Directory -Path $neoMods | Out-Null }
    Copy-Item $neoOut (Join-Path $neoMods (Split-Path $neoOut -Leaf)) -Force
    Write-Output "deployed: $(Join-Path $neoMods (Split-Path $neoOut -Leaf))"
    if ($fabGameJar) {
        $fabMods = Join-Path $fabDir 'mods'
        if (-not (Test-Path $fabMods)) { New-Item -ItemType Directory -Path $fabMods | Out-Null }
        Copy-Item (Join-Path $buildDir "libs\f3zhfav-fabric-$GameVer-$modVersion.jar") `
            (Join-Path $fabMods "f3zhfav-fabric-$GameVer-$modVersion.jar") -Force
        Write-Output "deployed: $(Join-Path $fabMods "f3zhfav-fabric-$GameVer-$modVersion.jar")"
    }
}