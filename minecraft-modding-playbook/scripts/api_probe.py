# -*- coding: utf-8 -*-
"""api_probe.py - ask the jar instead of guessing.

Why this exists
---------------
Minecraft renames and moves API between adjacent versions with no compiler
warning when you are porting from memory (e.g. collectPerFrameGizmos ->
collectPerFrameRenderThreadGizmos, ResourceLocation -> Identifier). Reading the
real jar answers "does this exist / what is the signature / what changed"
in seconds and cannot be wrong.

Usage
-----
    python api_probe.py <jar> <class>              # javap public+protected members
    python api_probe.py <jar> <class> -p           # javap -p (private too)
    python api_probe.py <jar> <class> -c           # javap -c (bytecode: proves semantics)
    python api_probe.py <jar> --package gizmos     # classes whose path contains "gizmos"
    python api_probe.py <jar> --diff <jar2> <class>  # member diff, for porting
    python api_probe.py <jar> --has <class>        # exit 0 = present, 1 = absent
    python api_probe.py <jar> --count              # how many classes the jar has
    python api_probe.py <jar> --javap <path> <class> # explicit javap.exe

Notes
-----
* Standard library only. Needs a JDK (javap) on PATH, or --javap.
* On 26.1+ the game is unobfuscated, so class/member names here are the real
  runtime names. On <=1.21.11 the jar holds obfuscated names; use the
  mapping-based index (see the minecraft-mod-dev skill) or your patched jar.
* `--package` matches anywhere in the path, case-insensitively.
"""
import os
import re
import subprocess
import sys
import zipfile

# Windows consoles default to GBK; mixed Chinese/ASCII output raises
# UnicodeEncodeError or prints mojibake, which then gets misread as a tool bug.
for _s in (sys.stdout, sys.stderr):
    try:
        _s.reconfigure(encoding="utf-8", errors="replace")
    except Exception:
        pass


def die(msg, code=2):
    print(msg)
    return code


def inner_name(class_name):
    return class_name.replace(".", "/").lstrip("/") + ".class"


def find_class(z, class_name):
    """Resolve a dotted/slashed name to a jar entry, allowing a unique suffix match."""
    want = inner_name(class_name)
    names = z.namelist()
    if want in names:
        return want
    base = os.path.basename(want)
    hits = [n for n in names if n.endswith("/" + base)]
    if len(hits) == 1:
        return hits[0]
    if len(hits) > 1:
        # Prefer an exact path-segment match over an arbitrary hit.
        seg = [n for n in hits if n.replace("/", ".")[:-6].endswith(class_name)]
        if len(seg) == 1:
            return seg[0]
        print("  歧义：%d 个同名类，请写全名：" % len(hits))
        for h in hits[:12]:
            print("    " + h[:-6].replace("/", "."))
    return None


def binary_name(entry):
    return entry[:-6].replace("/", ".")


def javap(jar, binary, javap_path, flags=()):
    cmd = [javap_path, "-classpath", jar, *flags, binary]
    try:
        out = subprocess.run(cmd, capture_output=True, timeout=180)
    except FileNotFoundError:
        return None, "找不到 javap：请把 JDK 的 bin 加进 PATH，或用 --javap 指定完整路径"
    except subprocess.TimeoutExpired:
        return None, "javap 超时"
    text = (out.stdout or b"").decode("utf-8", "replace") or (out.stderr or b"").decode("utf-8", "replace")
    return text, None


def list_package(jar, keyword):
    # Accept dotted package names ("com.mojang.blaze3d") as well as fragments
    # ("gizmos"): jar entries use '/', so a raw dotted query silently matches
    # nothing, which reads as "this API does not exist" - a dangerous false
    # negative for a tool whose whole job is answering that question.
    needle = keyword.replace(".", "/").lower()
    with zipfile.ZipFile(jar) as z:
        hits = [n for n in z.namelist()
                if n.endswith(".class") and needle in n.lower()]
    print("包含 '%s' 的类：%d 个" % (keyword, len(hits)))
    for h in sorted(hits)[:80]:
        print("  " + binary_name(h))
    if len(hits) > 80:
        print("  ... 还有 %d 个（缩小关键词或直接用 --has 验证单个类）" % (len(hits) - 80))
    if not hits:
        print("  0 个 —— 注意：这不等于「该版本没有这个 API」。")
        print("  混淆版本（<=1.21.11）的 jar 里只有混淆名，需用映射；")
        print("  加载器 API（Fabric / NeoForge）不在游戏 jar 里，要 javap 它们自己的 jar。")
    return 0


def describe(jar, class_name, javap_path, flags):
    with zipfile.ZipFile(jar) as z:
        entry = find_class(z, class_name)
    if entry is None:
        print("  jar 里没有：%s" % class_name)
        print("  排除前先用 --has 确认；常见三个原因：")
        print("   1. 代际不对 —— 例如 ResourceLocation(<=1.21.11) / Identifier(>=1.21.11)；")
        print("      用 --package <关键词> 模糊找，或 --diff 两个 jar 对照")
        print("   2. 这个版本的 jar 是混淆的（<=1.21.11），里面只有混淆名（ame/aXX 之类），")
        print("      需要配 Mojang 映射用，别直接按真名找")
        print("   3. 它是加载器 API（Fabric / NeoForge），根本不在游戏 jar 里 ->")
        print("      javap 那个加载器自己的 jar")
        return 1
    text, err = javap(jar, binary_name(entry), javap_path, flags)
    if err:
        print("  " + err)
        return 2
    print(text.rstrip())
    return 0


def members(jar, class_name, javap_path):
    with zipfile.ZipFile(jar) as z:
        entry = find_class(z, class_name)
    if entry is None:
        return set()
    text, err = javap(jar, binary_name(entry), javap_path)
    if err:
        return set()
    out = set()
    for line in (text or "").splitlines():
        s = line.strip()
        if s.startswith(("public ", "protected ")):
            # Normalise whitespace so formatting differences do not fake a diff.
            out.add(re.sub(r"\s+", " ", s))
    return out


def diff_class(jar_a, jar_b, class_name, javap_path):
    a = members(jar_a, class_name, javap_path)
    b = members(jar_b, class_name, javap_path)
    if not a and not b:
        print("  两个 jar 里都没有 %s" % class_name)
        return 1
    only_a, only_b = sorted(a - b), sorted(b - a)
    print("=== %s" % class_name)
    print("  A = %s  (%d 个公开成员)" % (os.path.basename(jar_a), len(a)))
    print("  B = %s  (%d 个公开成员)" % (os.path.basename(jar_b), len(b)))
    if not only_a and not only_b:
        print("  公开成员完全一致 —— 这个类可以直接平移")
        return 0
    if only_a:
        print("  只在 A 里（%d）：" % len(only_a))
        for x in only_a:
            print("    - " + x[:120])
    if only_b:
        print("  只在 B 里（%d）：" % len(only_b))
        for x in only_b:
            print("    + " + x[:120])
    return 0


def main(argv):
    if len(argv) < 3:
        print(__doc__)
        return 2
    jar = argv[1]
    if not os.path.exists(jar):
        return die("jar 不存在：%s" % jar, 2)

    args = argv[2:]
    javap_path = "javap"
    if "--javap" in args:
        i = args.index("--javap")
        if i + 1 >= len(args):
            return die("--javap 后面要跟 javap.exe 的路径", 2)
        javap_path = args[i + 1]
        args = args[:i] + args[i + 2:]

    flags = []
    for f, jf in (("-p", "-p"), ("-c", "-c")):
        if f in args:
            flags.append(jf)
            args.remove(f)

    if not args:
        print(__doc__)
        return 2

    if args[0] == "--package":
        return list_package(jar, args[1] if len(args) > 1 else "")

    if args[0] == "--count":
        with zipfile.ZipFile(jar) as z:
            print(len([n for n in z.namelist() if n.endswith(".class")]))
        return 0

    if args[0] == "--has":
        if len(args) < 2:
            return die("--has 后面要跟类名", 2)
        with zipfile.ZipFile(jar) as z:
            entry = find_class(z, args[1])
        print(("PRESENT  " if entry else "ABSENT   ") + args[1])
        return 0 if entry else 1

    if args[0] == "--diff":
        if len(args) < 3:
            return die("--diff 的用法：--diff <另一个 jar> <类名>", 2)
        return diff_class(jar, args[1], args[2], javap_path)

    return describe(jar, args[0], javap_path, flags)


if __name__ == "__main__":
    sys.exit(main(sys.argv))
