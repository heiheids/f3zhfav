# 构建、编码与 Windows 环境

> 这一章几乎全是「报错信息和真实原因毫无关系」的坑。
> 判据：**构建类的错误，先怀疑环境，再怀疑代码。**

---

## 一、编码：四类文件要求**相反**，别搞混

这是本领域最常见的元错误 —— 你会以为「统一 UTF-8」就行，实际不是。

| 文件 | 要求 | 踩过的现象 |
|---|---|---|
| `.java` | **UTF-8 无 BOM + LF** | PS 5.1 的 `-Encoding UTF8` 会写 BOM ⇒ `非法字符: '\ufeff'` |
| `.ps1` | 有中文就**必须带 UTF-8 BOM** | 无 BOM 时 PS 5.1 按 ANSI(GBK) 读，中文把引号「吃掉」⇒ `The string is missing the terminator` |
| `.cmd` | **纯 ASCII**（连注释也别写中文） | `cmd.exe` 用 cp936 读无 BOM UTF-8 ⇒ 行尾中文**吃掉换行** ⇒ `'nul）' is not recognized…` |
| `java @argfile` | 按**平台 ANSI 代码页**（cp936）写 | 写 UTF-8 ⇒ `错误: 找不到或无法加载主类 Hello` |
| `gradle.properties` | **纯 ASCII，中文路径写 `\uXXXX`** | 见 §二 |

### 推荐的写文件方式

**含中文的文件优先用编辑工具，不用 shell 拼字符串。**

必须用脚本时：

```powershell
[System.IO.File]::WriteAllText($p, $s, (New-Object System.Text.UTF8Encoding($false)))
```
```python
io.open(path, "w", encoding="utf-8", newline="\n")
```

### 检查方式

按码点扫描 `U+9381` / `U+951B` 等 GBK-mojibake 高频字。

### 读日志也要注意编码

**读 `latest.log` 必须按 GBK/936** —— 按 UTF-8 读成乱码，按中文关键字匹配永远失败。

### PS 里 `java -version` 把版本写到 stderr

**症状**：`$ErrorActionPreference = 'Stop'` 下用 `2>&1` 变成 `NativeCommandError` 终止脚本
⇒ 永远探测不到 Java 版本。

**修法**：临时放宽成 `'Continue'`，`finally` 恢复；或一律 `Out-File` 再 `Get-Content`。

### PS 把 `javac` 的「注:」当 stderr → 退出码 1，但构建其实成功

```
> Task :compileJava
.\gradlew.bat : 注: 某些输入文件使用或覆盖了已过时的 API。
    + FullyQualifiedErrorId : NativeCommandError
BUILD SUCCESSFUL in 8s                        ← 第 35 行
```

**判据：以 `BUILD SUCCESSFUL` 为准，不以退出码为准。**
更稳的是绕开 PS 管道（用 `.cmd` 启动）。

---

## 二、中文路径与 Gradle

### `gradle.properties` 按 ISO-8859-1 解析

**症状**：`mods_dir=D:\最新快照\.minecraft\mods` 直接写中文 → 在 `D:\` 下建出
`D:\æå¿«ç` 乱码目录。

**根因**：Gradle 用 `java.util.Properties` 读（**Latin-1 语义**）。

**修法**：用 `\uXXXX` 转义，**纯 ASCII 才安全**：

```properties
mods_dir=D:/\u6700\u65B0\u5FEB\u7167/.minecraft/mods
```

**同源**：所有非 ASCII 值写 `\uXXXX`（Java Properties 正确还原，与文件物理编码无关）。

⚠ **不要试图用 `\\u5DE5`** —— 会被解释成一个反斜杠 + 字面 `u5DE5`。
**更稳的做法是干脆不要让路径进 properties**：

```properties
# 坏
org.gradle.jvmargs=-Xmx3G -Djava.io.tmpdir=D:/最新快照/tmp
# 好
org.gradle.jvmargs=-Xmx3G -Dfile.encoding=UTF-8
```

（`java.io.tmpdir is set to a directory that doesn't exist` 这个错就是这个坑，见过连炸两次。）

### `org.gradle.java.installations.paths` 不要转义反斜杠

```properties
# 好
org.gradle.java.installations.paths=C:/Users/me/jdk25
org.gradle.java.installations.auto-detect=false
# 坏：写成 C:\\Users\\... 会失败
```

### Gradle 自身跑的 JDK 与编译目标是两件事

- `≤1.20.4` → 17；`1.20.5 – 1.21.11` → **21**；`26.1+` → **25**
- **Gradle 自己跑的 JDK 也必须够新**（Loom 1.14+ 需 21，Loom 1.18 用 Java 25 的 FFM API）

所以「只有 JDK 17 的机器建 1.21.1 模组」即使目标只是 17/21 也会失败。
用 `org.gradle.java.home` 或 Java toolchain 把两者解耦。

### 工具链自包含（不往系统目录写任何东西）

```properties
org.gradle.java.installations.auto-download=false
org.gradle.java.installations.paths=D:/.../toolchain/jdk-25
```

```cmd
:: tools\gradle.cmd
set JAVA_HOME=%PROJECT_ROOT%\toolchain\jdk-25
set GRADLE_USER_HOME=%PROJECT_ROOT%\.gradle-home
```

`toolchain/` `.gradle-home/` `build/` `run/` 全是产物目录，**备份脚本必须跳过**。

---

## 三、Gradle 报错：报错信息与真实原因无关的四个

### 1. `Failed to load native library 'native-platform.dll'` `[实机]`

**根因**：Gradle 9.7.1 跑在 JDK 25 上会崩在 native services 初始化。
**和权限、中文路径、发行包损坏都无关**（DLL 确实在 jar 里）。

**修法**：Gradle 自身用 JDK 21 启动，toolchain 单独指向 25。

### 2. `ERROR Line: 1, ...package-info...: null` + 空的问题报告 `[实机，本项目最坑的一个]`

**现象**：NeoForm 编译 6882 个 Minecraft 源文件时失败，报错指向 `package-info.java`，
但问题报告是空的 `[]`。看起来像某行源码有错，**加堆到 6G 也无效**。

**真实原因**：JDK 子进程无法创建临时文件。`java.io.tmpdir` 默认指向
`%LOCALAPPDATA%\Temp`，而该 JVM 进程在那个位置没有写权限。
于是「解压 → 建临时文件」这一步失败，**错误被包装成了一个莫名其妙的编译错误**。

**诊断手法：用一个最小的 Java 程序测试目标进程到底能写哪里。**

```java
import java.io.*;
public class W {
    public static void main(String[] a) throws Exception {
        for (String dir : a) {
            try {
                File f = File.createTempFile("probe", ".x", new File(dir));
                System.out.println("  OK   " + dir);
                f.delete();
            } catch (Exception e) {
                System.out.println("  FAIL " + dir + " -> " + e.getClass().getSimpleName());
            }
        }
    }
}
```

拿同一个 `java.exe` 跑它，就能立刻区分「目录权限问题」和「进程限制问题」。

### 3. `Unexpected lock protocol found in lock file. Expected 3, found 0` `[实机]`

**根因**：手工删锁文件时，把 Gradle 的 journal 锁删成了 0 字节。
正常应该是 **17 字节、首字节 `0x03`**。

**诊断**：直接看字节。

```python
with open(path, 'rb') as f:
    print(os.path.getsize(path), f.read(4).hex(' '))
```

正常：`11 03 xx xx`。坏的：`39 00 00 00 00`。

**修法**：从另一个健康的 Gradle Home 复制一个正常的锁过去，
或删掉整个 `caches/journal-1` 让 Gradle 重建。

### 4. `Failed to split minecraft: ReadOnlyFileSystemException` / `AccessDeniedException`

**根因**：缓存目录权限 / 只读属性；或者 JDK 进程被限制。

**诊断**：**JDK 25 进程只能写 workspace 内**这类限制绑定在**特定的 java.exe 可执行文件**上，
不是目录权限 —— 实测同一目录、同一时刻：

```
JDK 21 → D:\...\config    OK
JDK 25 → 同一目录          AccessDeniedException
JDK 25 → <workspace>\tmp   OK
```

即使把会话切到「完全权限」、即使修好了目录 ACL，JDK 25 仍被拒。

**识别方法**就是上面那个最小探针。

**应对**：把需要 JDK 25 的构建/运行放在 workspace 内，并把 `java.io.tmpdir` 显式指到 workspace 里。

---

## 四、构建缓存与产物

### 构建产物已经在 `build/moddev/artifacts` 但 Gradle 还是重新编译 `[实机]`

**根因**：NeoForm 的缓存按**输入内容哈希**匹配，不是按「文件存在与否」。
把别人的成品 jar 拷进 `build/moddev/artifacts` 不会让 Gradle 跳过任务。

**正确做法**：要么让上游节点的中间结果真的落进缓存
（`caches/neoformruntime/intermediate_results`），要么直接绕过 MDG、
用现成的 jar 当 `compileOnly` 类路径。

### ⚠ 不要随便 `clean` NeoForge 模块 `[实机]`

`build/moddev/artifacts` 里是**反混淆后的 Minecraft + NeoForge 补丁**，
`clean` 会触发几 GB 重下载。

应急走手工编译：`neoformruntime intermediate_results` 取 `recompile_*.jar` + universal jar
+ libraries + engine jar，`javac --release 25`，再按模板改 jar。

### Gradle `Copy` 任务「跳过未变化文件」导致部署旧 jar `[实机]`

**症状**：部署后 jar 哈希不变，测试的还是旧版。

**修法**：`Files.copy(src, dst, StandardCopyOption.REPLACE_EXISTING)` 强制覆盖。

### Gradle 隐式任务依赖

```
Task uses this output of task ':engine:langToJson' without declaring ... dependency
```

**修法**：`tasks.named('processResources') { dependsOn ':engine:langToJson' }`
（把自己的输出目录当别人的源目录时必写）。

### 重复资源无策略

```
Entry ... is a duplicate but no duplicate handling strategy has been set
```

**修法**：`duplicatesStrategy = DuplicatesStrategy.INCLUDE`

### 多模块仓库未在模块内声明

```
Cannot resolve org.junit.jupiter:junit-jupiter because no repositories are defined
```

**修法**：各模块自己声明仓库；`settings.gradle` 声明插件仓库
（**插件解析发生在 `pluginManagement` 阶段**）。

### 缓存复制 / junction 删除

**症状**：磁盘爆掉；`Remove-Item` 删 junction 报 `NonInteractive` 错误
（它想去删目标内容）。

**修法**：

- `GRADLE_USER_HOME` 指到工程内 `.gradle-home`，构建时用 junction 临时链接、用完 `rmdir`
- `.gradle-home` 进 `.gitignore`
- 交付 zip 用 `robocopy /XD` 剔除
- **断言打包体积在几百 KB 量级**（异常即误打包）

---

## 五、命令行与进程

### `Start-Process -ArgumentList` 会破坏带空格的参数

**修法**：用 argfile（`java @args.txt`）。

⚠ **argfile 有两个陷阱**：

1. **主类名必须夹在 `-cp` 和程序参数之间。** 漏了主类，`--launchTarget` 会被当成 JVM 选项，
   报 `Unrecognized option: --launchTarget`。
2. **argfile 把反斜杠当转义** → classpath 的 `\` 被吃掉 → `ClassNotFoundException: ...KnotServer`。
   **argfile 里路径必须用正斜杠。**

### `... | Select-Object -First N` 会杀掉上游命令

PowerShell 的 `Select-Object -First` 在拿到 N 条后**终止整个上游管道**。
如果上游是带副作用的脚本（比如构建完还要安装），它会在安装前被掐断。

**修法**：把输出重定向到文件，从文件里取前 N 行，不要用管道截断。

### 0 字节的 `python.exe` 是应用商店假货

`%LOCALAPPDATA%\Microsoft\WindowsApps\python.exe` 是 0 字节的转发器，
运行会提示 `Python was not found`。

**修法**：用真实安装的 Python，或用 harness 自带的那份。

### 用 `Set-Content -Encoding UTF8` 写 JSON 会带 BOM

`json.load` 遇到 BOM 会抛 `Unexpected UTF-8 BOM`。

**修法**：读时用 `encoding="utf-8-sig"`，或写时用
`open(..., "w", encoding="utf-8", newline="\n")`。

### `.Replace` 找不到目标时静默无操作

**症状**：脚本说「成功」，实际一个字都没改。

**修法**：改完立刻 grep 确认结果；必要时逐行插入并打印 `inserted=True/False`。
替换前把 old / new 各自输出出来比一眼。

### `-replace` 当字面量用

**症状**：处理含 `.` `(` `)` 的类名出意外。

**根因**：`-replace` 是正则，`.Replace` 是字面量。

**修法**：类名、路径这类字面量用 `.Replace()`。

### `Get-Content` 越界索引回绕 `[实机]`

**症状**：「插入」到错误位置（实际插到文件头）。

**根因**：`$lines[($n-1)..($n+5)]` 当 `$n` 超过行数时 PowerShell 回绕到文件头。

**修法**：取数组前先判 `$n -lt $lines.Count`。

---

## 六、手工打包

### 忘了展开元数据模板 `[实机]`

见 `networking-events.md` 的「元数据模板」一节。

### 覆盖式重打包会产生重名 zip 条目

**症状**：`Duplicate name: 'icon.png'`。

**根因**：先复制基础 jar 全部条目，再从源码树写一遍资源。

**修法**：先算「源码树提供的相对路径集合」，复制基础 jar 时**跳过这些名字**。

### NeoForge 的 version JSON 不含 patched Minecraft

**症状**：`javac` 直接编译报「程序包 `net.minecraft.*` 不存在」。

**根因**：NeoForge profile 不列 `minecraft-client-patched`，是**启动器注入的**。

**修法**：手工把 `libraries/net/neoforged/minecraft-client-patched/<ver>/*.jar` 加进 `-classpath`。

### Fabric API 的伞状 jar 不能直接上 `javac` 类路径

**症状**：`程序包 net.fabricmc.fabric.api.client.* 不存在`。

**根因**：伞包把真实模块嵌在 `META-INF/jars/*.jar` 里，`javac` 不会递归读嵌 jar。

**修法**：先把 `META-INF/jars/*.jar` 解压到临时目录，再把每个 jar 加进 classpath。

### wrapper 的换行符决定能不能在 CI 上跑

**症状**：GitHub Actions 上 `./gradlew` 退出码 126（不可执行）。

**根因**：Windows 上提交的 `gradlew` 带 CRLF，Linux 无法执行，`chmod +x` 也救不回来。

**修法**：`.gitattributes` + 给 `gradlew` 打可执行位：

```
* text=auto eol=lf
*.bat text eol=crlf
*.jar binary
*.png binary
```

### 产物命名

- **只设 `archivesName` 不设 `version`** → 产物没有版本号
- 交付前检查 jar 文件名版本与 release 一致
- **Release 附件名用 ASCII**（中文名会被截断成 `-1.2.5-.zip`）

---

## 七、部署

### 部署脚本必须「先删旧 jar，再复制」

**为什么必须先删**：Fabric 容忍两个同 mod id 的 jar 并加载最新的那个，
但旧的那个仍是陷阱（它可能被优先加载）。

`Duplicate mod id` 在 NeoForge 上是**直接启动失败**，不是「选新的」。

**匹配用前缀**（`mymod-fabric-*.jar`），不是当前版本号 —— 改名过的也要能抓到。

### 部署后比对哈希

```powershell
Get-FileHash mods\mymod-*.jar
```

### 「校验」必须在「写入」之后

见过在安装前就校验实例里的 jar ⇒ 任何新版本第一次打包都在最后一步崩。

### 打包工具会清输出目录

**不要把交付物和「要留的东西」混放**（发布说明被删过两次）。
产物一律放固定备份目录，发布说明工程目录里也留一份。

### 临时文件必须建在工程内

**真实事故**：打包暂存目录建在 `C:\` 根（`C:\SwiftMap-1.0.2`、`C:\zip-v102`），
看起来属于工程 → 用户清理临时目录时**把工程目录也一起删了**。

**修法**：所有临时目录建在 `<工程>/tools/`、`<工程>/tmp/`（已进 `.gitignore`）。

### 构建日志不要堆在工程根目录

曾堆到 161 个 txt / 8.8 MB。

---

## 八、版本号锁步（多分支）

**多分支共用一个版本号**，打包时脚本校验一致性。

规则：

1. 每次改动三支一起设成同一个新号
2. **只升不降，步长 +1**
3. 各支验证器里若有 `== "旧号"` 的**等值断言必须同步改**（判据仍用 `==`，不许放宽）
4. 备份脚本每次跑都检查

### 版本号散落在 6 处

```
gradle.properties 的 version / mod_version
Java 常量 MOD_VERSION / VERSION
fabric.mod.json / neoforge.mods.toml
文档「版本」行
文档里的 jar 文件名
文档版本表
```

**改完 grep 旧版本号确认无残留。**

**症状**：文档版本号停在 1.0.1 而代码已到 1.0.3；或游戏内 Mod List 显示 0.35.0
而文件名是 0.36.0（`mods.toml` 版本写死 `1.0.0`，模板替换没生效）。

> 这类问题**只有看游戏内 Mod List 或日志里的 mod 清单才会露馅**。

**以 `gradle.properties` 为准** —— 文档里两处版本号自相矛盾，那就是锁步失效的样子。

---

## 九、危险操作：绝不要 `kill java`

⚠⚠⚠ **不要 `taskkill /IM java.exe`，也不要 `kill java`。**

**会杀掉用户正在玩的游戏**（HMCL 用 Mojang 运行时的 `java.exe`，命令行带 `D:\26.3F\.minecraft`）。

现场是「退出码 1 + 没有任何别的痕迹」，**事后极难归因**。真实触发过一次。

```python
SERVER_MARKERS  = ("run-server", "-dfml.modfolders=", "run-nf1211-server", "run-nf263-server")
PROTECT_MARKERS = (".minecraft", "hmcl", "mojang-java-runtime", "\\.hmcl\\")   # 硬保护
```

四条纪律：

1. 只按**命令行内容**识别自己的测试服务端；命中 `.minecraft` / `hmcl` / `mojang-java-runtime`
   **一律跳过**（硬保护优先）
2. **保守失败**：拿不到进程列表就一个都不杀只打警告；单进程读不到 `CommandLine` 也不杀
   （要**正向命中**才杀）
3. 取命令行必须用 `Get-CimInstance Win32_Process`（`Get-Process` 拿不到 `CommandLine`）
4. 精确杀 `taskkill /F /PID <pid>`，**不带 `/IM`**

### 残留 java 进程导致「卡死」假象

**症状**：`runClient` 卡住、日志读不到、误判卡死。

**根因**：上一个 java 进程还占着 `run/logs` 与存档文件。

**修法**：先按上面四条纪律清残留，再跑。

---

## 十、路径必须从脚本自身位置推导

写死绝对路径会在「拷分支 / 换目录」时指错支，**最坏是拿别人的世界做 `rmtree`**（真发生过）。

```python
HERE = os.path.dirname(os.path.abspath(__file__))
```
```powershell
$ROOT = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
```
```cmd
for %%I in ("%~dp0..\..") do set ROOT=%%~fi
```

**同类：不要写死 jar 名。** 版本一升或 `build/libs` 一清，验证器就抛 `FileNotFoundException`,
看起来跟「验证失败」一模一样 ⇒ 用 `find_jar()`，版本只从 `gradle.properties` 读。

### 打包脚本「取第一个 jar」

**症状**：日志说「打包成功」，产物是旧版本 —— `build/libs` 里 4 个版本时
`Select-Object -First 1` 取到最旧的。

**修法**：按版本号/修改时间显式选。

---

## 十一、启动验证

### 从实例自己的 version JSON 拼命令行

所以类路径永远不会和安装的加载器漂移。

### `-QuickPlay` 对某些功能不是可选项

**没有世界加载时，集成服务端不会 tick**，卡顿测量拿不到任何数据 ——
看起来就是「功能坏了」。

### 1.21.1 启动缺 native

```
UnsatisfiedLinkError: Failed to locate library: lwjgl.dll
```

**修法**：把 `*-natives-windows.jar` 里的 DLL 解压到 `<GameDir>\natives`，
并设 `-Dorg.lwjgl.librarypath` 指向该目录。

### NeoForge 集成服务器在只读盘起不来

```
AccessDeniedException ... config\fml.toml
```

**修法**：`-GameDir` 指向可写目录，`mods` 用目录联接（junction）指回原实例。

### 离线构建

```powershell
$env:JAVA_HOME        = '<工作区>\mcmod\tools\jdk25'           # 必须显式指定
$env:GRADLE_USER_HOME = '<工作区>\mcmod\.gradle-home'          # 必须显式指定，跨支复用
cd <支目录>; .\gradlew.bat build --offline --console=plain --no-daemon
```

- 若 `maven.neoforged.net` 不可达 ⇒ 预热缓存 + `--offline`
- **`pluginManagement` 的仓库 URL 必须保留** —— **缓存的键是仓库 URL**，删了插件就解析不到
- `gradlew runServer` / `prepareServerRun` 可能走不通 ⇒ 自己拼 classpath 起服务端；
  classpath 由 `printRuntimeClasspath` 产出，**用 `compileClasspath` 而非 `runtimeClasspath`**
  （后者含不在离线缓存里的 `DevLaunch`）

---

## 十二、一条元规则

**构建类错误里，报错信息与真实原因无关的比例极高。**

所以：

1. 先确认**环境**（JDK 版本、写权限、临时目录、锁文件、缓存）
2. 再确认**输入**（源码真的变了吗、产物真的更新了吗）
3. 最后才怀疑**代码**

最小探针永远比读报错快：

```java
// 目标进程能不能写这个目录
File.createTempFile("probe", ".x", new File(dir));
```

```bash
# 目标类在不在这个 jar 里
python scripts/api_probe.py <jar> --has <class>
```
