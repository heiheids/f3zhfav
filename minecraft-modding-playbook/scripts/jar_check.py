# -*- coding: utf-8 -*-
"""jar_check.py - catch the failures that survive a green build.

A Minecraft mod jar can build cleanly and still be dead on arrival. This script
checks the things a compiler cannot see, in the order that they actually bite:

  1. metadata presence + shape (fabric.mod.json / neoforge.mods.toml)
  2. unexpanded ${placeholders}  -> "Invalid bare key: '${mod_id}'", game exits
  3. mixin configs declared AND present in the jar (undeclared = never applied)
  4. stray <id>-client.entrypoints.json (26.x Loom does not merge it -> client
     initializer never loads, with no log line at all)
  5. loaderVersion vs the target instance's FancyModLoader
  6. lang key parity between en_us and each other language file
  7. class loading: every class resolves against the real instance classpath
     (catches NoClassDefFoundError, e.g. server code importing client classes)

Usage
-----
    python jar_check.py <mod.jar>
    python jar_check.py <mod.jar> --classpath <cp.txt> [--loader 12] [--java <java.exe>]
    python jar_check.py --make-classpath <instance-dir> -o <cp.txt>

<cp.txt> is a semicolon-separated list of jars. Build it from a real instance so
that the probe sees the exact library versions the player will run.

Exit codes: 0 = clean, 1 = problems found, 2 = arguments/env problem.
"""
import io
import json
import os
import re
import subprocess
import sys
import tempfile
import zipfile

for _s in (sys.stdout, sys.stderr):
    try:
        _s.reconfigure(encoding="utf-8", errors="replace")
    except Exception:
        pass

PROBLEMS = []


def problem(msg):
    PROBLEMS.append(msg)
    print("  [!] " + msg)


def ok(msg):
    print("  [ok] " + msg)


def info(msg):
    print("       " + msg)


# --------------------------------------------------------------------------- #
# metadata
# --------------------------------------------------------------------------- #
PLACEHOLDER = re.compile(r"\$\{[^}]*\}")


def read_text(z, name):
    return z.read(name).decode("utf-8", "replace")


def check_metadata(z):
    names = z.namelist()
    fmt = None
    version = loader_range = None

    print("=== 元数据 ===")
    if "fabric.mod.json" in names:
        fmt = "fabric"
        raw = read_text(z, "fabric.mod.json")
        try:
            data = json.loads(raw)
        except Exception as e:
            problem("fabric.mod.json 解析失败：%s" % e)
            return fmt, None, None
        version = data.get("version")
        ok("fabric.mod.json 存在且可解析")
        info("id=%s  version=%s  environment=%s"
             % (data.get("id"), version, data.get("environment", "*")))
        if not data.get("entrypoints", {}).get("main"):
            problem("fabric.mod.json 没有 entrypoints.main —— 模组初始化器永远不会被调用")
        if data.get("depends", {}).get("fabric") is not None:
            problem("依赖里写了 mod id 'fabric' —— 26.x 起该 id 不存在，应依赖 'fabric-api'")
        for m in data.get("mixins", []):
            check_mixin_config(z, m, "fabric.mod.json")
        entry_client = data.get("entrypoints", {}).get("client") or []
        if not entry_client:
            info("没有 entrypoints.client（纯服务端模组则可以忽略）")

    elif "META-INF/neoforge.mods.toml" in names:
        fmt = "neoforge"
        raw = read_text(z, "META-INF/neoforge.mods.toml")
        ok("META-INF/neoforge.mods.toml 存在")
        for line in raw.splitlines():
            s = line.strip()
            if s.startswith("version =") and version is None:
                version = s.split("=", 1)[1].strip().strip('"')
            elif s.startswith("loaderVersion ="):
                loader_range = s.split("=", 1)[1].strip().strip('"')
        info("version=%s  loaderVersion=%s" % (version, loader_range))
        # Every mixin config must be listed under [[mixins]] or it never applies.
        for m in re.findall(r'config\s*=\s*"([^"]+)"', raw):
            check_mixin_config(z, m, "neoforge.mods.toml")
        if "[[mixins]]" not in raw.replace(" ", ""):
            info("没有 [[mixins]] 段（不用 mixin 就正常；用了却漏写会静默不生效）")

    else:
        problem("jar 里既没有 fabric.mod.json 也没有 META-INF/neoforge.mods.toml —— 没有任何加载器会识别它")
        return None, None, None

    # Unexpanded build placeholders: TOML/JSON becomes invalid -> mod judged broken.
    for name in ("fabric.mod.json", "META-INF/neoforge.mods.toml"):
        if name in names:
            hits = PLACEHOLDER.findall(read_text(z, name))
            if hits:
                problem("%s 里还有未展开的占位符 %s —— 手工打包忘了 processResources，"
                        "游戏会报 Invalid bare key / 直接退出" % (name, sorted(set(hits))[:4]))

    return fmt, version, loader_range


def check_mixin_config(z, cfg, declared_in):
    names = z.namelist()
    if cfg not in names:
        problem("%s 声明了 mixin 配置 %s，但 jar 里没有这个文件 -> mixin 永不应用"
                % (declared_in, cfg))
        return
    try:
        data = json.loads(read_text(z, cfg))
    except Exception as e:
        problem("%s 解析失败：%s" % (cfg, e))
        return
    pkg = data.get("package", "")
    total_missing = 0
    for key in ("mixins", "client", "server"):
        for cls in data.get(key, []):
            path = (pkg + "." + cls).replace(".", "/") + ".class"
            if path not in names:
                problem("%s 的 %s 列了 %s，但 jar 里没有对应类" % (cfg, key, cls))
                total_missing += 1
    if not total_missing:
        ok("%s 存在，列出的类都在" % cfg)
    if data.get("injectors", {}).get("defaultRequire") == 0:
        problem("%s 的 injectors.defaultRequire = 0 —— 目标写错会静默跳过，开发期应为 1" % cfg)


def check_stray_entrypoints(z):
    print()
    print("=== 入口点 ===")
    stray = [n for n in z.namelist() if n.endswith("entrypoints.json") and "/" not in n]
    if stray:
        for s in stray:
            problem("jar 里有游离的 %s —— 26.x 的非 remap Loom 不合并它，"
                    "客户端入口永远不会加载（无日志、无按键、无界面）" % s)
    else:
        ok("没有游离的 *-client.entrypoints.json")


# --------------------------------------------------------------------------- #
# lang files
# --------------------------------------------------------------------------- #
def check_lang(z):
    print()
    print("=== 语言文件 ===")
    lang = [n for n in z.namelist()
            if re.match(r"assets/[^/]+/lang/[^/]+\.json$", n)]
    if not lang:
        info("没有语言文件（不奇怪，纯逻辑模组可以没有）")
        return
    tables = {}
    for n in lang:
        try:
            tables[n] = json.loads(read_text(z, n))
        except Exception as e:
            problem("%s 解析失败：%s" % (n, e))
    for n, t in tables.items():
        info("%s：%d 键" % (n, len(t)))
        # A key with CJK in it can never be produced by code -> dead entry that
        # looks like a translation but is silently unreachable.
        bad = [k for k in t if any(ord(ch) > 127 for ch in k)]
        if bad:
            problem("%s 里混入非 ASCII 键 %s —— 最隐蔽的脏数据，游戏永远查不到这些键"
                    % (n, bad[:3]))
        if "{0}" in read_text(z, n):
            problem("%s 里有词条用了 MessageFormat 的 {0} —— Component.translatable 走 %%s，"
                    "界面会原样显示 {0}" % n)
    base = next((n for n in tables if n.endswith("/en_us.json")), None)
    if base:
        base_keys = set(tables[base])
        for n, t in tables.items():
            if n == base:
                continue
            overlap = len(base_keys & set(t)) / max(1, len(base_keys))
            missing = sorted(base_keys - set(t))
            # Only a near-complete translation is expected to cover en_us; a
            # intentionally partial file (vanilla "deprecated") is not a defect.
            if overlap >= 0.5 and missing:
                problem("%s 覆盖了 %.0f%% 的 en_us 键，还缺 %d 个 —— 缺的会显示原始键名（例：%s）"
                        % (n, overlap * 100, len(missing), missing[:3]))
            elif missing:
                info("%s 是部分翻译（覆盖 %.0f%%），不按缺失判错" % (n, overlap * 100))


# --------------------------------------------------------------------------- #
# loader compatibility
# --------------------------------------------------------------------------- #
def check_loader(loader_range, want):
    if loader_range is None or want is None:
        return
    print()
    print("=== loaderVersion ===")
    m = re.match(r"[\[\(]\s*(\d+)", loader_range.strip())
    if not m:
        info("loaderVersion 不是数字下界形式（%s），跳过比较" % loader_range)
        return
    need = int(m.group(1))
    info("jar 要求 FancyModLoader >= %d；目标实例是 %d" % (need, want))
    if want < need:
        problem("loaderVersion 要求 %d+，但目标实例的 FancyModLoader 是 %d "
                "-> 会被拒绝加载（Language loader javafml version X is incompatible）"
                % (need, want))
    else:
        ok("与目标实例的 FML %d 兼容" % want)


# --------------------------------------------------------------------------- #
# class loading
# --------------------------------------------------------------------------- #
PROBE_SRC = r"""
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

public final class Probe {
    public static void main(String[] args) throws Exception {
        Path jar = Path.of(args[0]);
        List<URL> urls = new ArrayList<>();
        urls.add(jar.toUri().toURL());
        if (args.length > 1 && !args[1].isBlank()) {
            for (String p : Files.readString(Path.of(args[1])).split(";")) {
                if (!p.isBlank()) urls.add(Path.of(p.trim()).toUri().toURL());
            }
        }
        URLClassLoader cl = new URLClassLoader(urls.toArray(new URL[0]), Probe.class.getClassLoader());

        List<String> names = new ArrayList<>();
        try (ZipFile z = new ZipFile(jar.toFile())) {
            Enumeration<? extends ZipEntry> e = z.entries();
            while (e.hasMoreElements()) {
                String n = e.nextElement().getName();
                if (n.endsWith(".class") && !n.startsWith("META-INF/")) {
                    names.add(n.substring(0, n.length() - 6).replace('/', '.'));
                }
            }
        }
        Collections.sort(names);

        int ok = 0;
        List<String> fail = new ArrayList<>();
        for (String n : names) {
            try {
                Class<?> c = Class.forName(n, false, cl);   // initialize=false: no static init
                c.getDeclaredMethods();
                c.getDeclaredFields();
                ok++;
            } catch (Throwable t) {
                fail.add(n + "  ->  " + t.getClass().getSimpleName() + ": " + t.getMessage());
            }
        }
        System.out.println("CLASSES=" + names.size());
        System.out.println("LOADED=" + ok);
        for (String f : fail) System.out.println("FAIL|" + f);
        System.out.println("RESULT=" + (fail.isEmpty() ? "PASS" : "FAIL"));
    }
}
"""


def find_java(explicit):
    if explicit:
        return explicit
    home = os.environ.get("JAVA_HOME")
    if home:
        cand = os.path.join(home, "bin", "java.exe" if os.name == "nt" else "java")
        if os.path.exists(cand):
            return cand
    return "java"


def check_classes(jar, cp, java):
    print()
    print("=== 类加载 ===")
    if not cp:
        info("未提供 --classpath，跳过（强烈建议对真实实例跑一次）")
        return
    if not os.path.exists(cp):
        problem("classpath 文件不存在：%s" % cp)
        return
    with tempfile.TemporaryDirectory() as tmp:
        src = os.path.join(tmp, "Probe.java")
        with open(src, "w", encoding="utf-8", newline="\n") as f:
            f.write(PROBE_SRC)
        try:
            out = subprocess.run([java, src, jar, cp], capture_output=True, timeout=900)
        except FileNotFoundError:
            problem("找不到 java：用 --java 指定，或设置 JAVA_HOME")
            return
        except subprocess.TimeoutExpired:
            problem("类加载超时（900s）")
            return
    text = (out.stdout or b"").decode("utf-8", "replace") + (out.stderr or b"").decode("utf-8", "replace")
    total = loaded = None
    for line in text.splitlines():
        if line.startswith("CLASSES="):
            total = int(line.split("=", 1)[1])
        elif line.startswith("LOADED="):
            loaded = int(line.split("=", 1)[1])
        elif line.startswith("FAIL|"):
            problem("类加载失败: " + line[5:])
        elif line.startswith("RESULT="):
            if line.split("=", 1)[1] == "PASS":
                ok("全部类都能在目标类路径下解析")
    if total is not None and loaded is not None:
        info("成功加载 %d/%d" % (loaded, total))
    if total is None:
        info("探针没有产出结果，原始输出前 20 行：")
        for line in text.splitlines()[:20]:
            info("  " + line)


# --------------------------------------------------------------------------- #
# classpath helper
# --------------------------------------------------------------------------- #
def make_classpath(instance, out_path):
    jars = []
    lib = instance
    for dirpath, _, files in os.walk(lib):
        for f in files:
            if f.endswith(".jar") and not f.endswith(("-sources.jar", "-javadoc.jar", "-natives.jar")):
                jars.append(os.path.join(dirpath, f))
    jars.sort()
    with open(out_path, "w", encoding="utf-8", newline="\n") as f:
        f.write(";".join(jars))
    print("写入 %d 个 jar -> %s" % (len(jars), out_path))
    return 0


def main(argv):
    if len(argv) < 2:
        print(__doc__)
        return 2

    if argv[1] == "--make-classpath":
        if len(argv) < 3:
            return problem_out("--make-classpath 后面要跟实例目录", 2)
        out = "classpath.txt"
        if "-o" in argv:
            out = argv[argv.index("-o") + 1]
        return make_classpath(argv[2], out)

    jar = argv[1]
    if not os.path.exists(jar):
        return problem_out("jar 不存在：%s" % jar, 2)

    cp = None
    if "--classpath" in argv:
        i = argv.index("--classpath")
        if i + 1 < len(argv):
            cp = argv[i + 1]
    want = None
    if "--loader" in argv:
        i = argv.index("--loader")
        if i + 1 < len(argv):
            try:
                want = int(argv[i + 1])
            except ValueError:
                want = None
    java = None
    if "--java" in argv:
        i = argv.index("--java")
        if i + 1 < len(argv):
            java = argv[i + 1]

    print("jar: %s (%d 字节)" % (os.path.basename(jar), os.path.getsize(jar)))
    print()
    with zipfile.ZipFile(jar) as z:
        fmt, version, loader_range = check_metadata(z)
        check_stray_entrypoints(z)
        check_lang(z)
    check_loader(loader_range, want)
    check_classes(jar, cp, find_java(java))

    print()
    if PROBLEMS:
        print("=== 发现 %d 个问题 ===" % len(PROBLEMS))
        for p in PROBLEMS:
            print("  - " + p)
        return 1
    print("=== 全部通过 ===")
    print("注意：这只证明“不会因为这些原因挂”，不证明功能正确。功能正确必须进世界看。")
    return 0


def problem_out(msg, code):
    print(msg)
    return code


if __name__ == "__main__":
    sys.exit(main(sys.argv))
