# -*- coding: utf-8 -*-
"""self_test.py - prove the skill's own checks actually fire.

A check that has never failed is not known to work. This script plants every
defect that jar_check.py claims to catch, then asserts each one is reported.

    python self_test.py [--jar-check <path>] [--api-probe <path>]

Exit code 0 = every planted defect was caught (and the clean jar passed).
Exit code 1 = a check is blind, or reported a false positive.

Run this after editing either script, and after any change to the check list.
"""
import json
import os
import shutil
import subprocess
import sys
import tempfile
import zipfile

for _s in (sys.stdout, sys.stderr):
    try:
        _s.reconfigure(encoding="utf-8", errors="replace")
    except Exception:
        pass

HERE = os.path.dirname(os.path.abspath(__file__))

# defect id -> (jar entry path, content builder, expected substring in report)
# Broken references a class that exists at COMPILE time but is deliberately left
# out of the jar, which is exactly the shape of "server code imports a client
# class": it compiles in the monorepo and fails to resolve at runtime.
JAVA_BROKEN = """package demo;
public class Broken {
    public demo.Missing thing = new demo.Missing();
}
"""
JAVA_MISSING = """package demo;
public class Missing {
    public String hello() { return "compiled but never packaged"; }
}
"""

JAVA_FINE = """package demo;
public class Fine {
    public String hello() { return "hi"; }
}
"""


def write_zip(path, entries):
    with zipfile.ZipFile(path, "w", zipfile.ZIP_DEFLATED) as z:
        for name, data in entries.items():
            z.writestr(name, data)


def build_broken(out_jar, classes):
    entries = {
        "fabric.mod.json": json.dumps({
            "schemaVersion": 1,
            "id": "demo",
            "version": "${version}",
            "depends": {"fabricloader": ">=0.19.5", "fabric": "*"},
            "mixins": ["demo.mixins.json"],
        }, indent=2),
        "demo-client.entrypoints.json": json.dumps({"client": ["demo.DemoClient"]}),
        "assets/demo/lang/en_us.json": json.dumps({
            "demo.title": "Demo",
            "demo.hint": "Press {0} to open",
        }, ensure_ascii=False),
        "assets/demo/lang/zh_cn.json": json.dumps({
            "demo.title": "示例",
            "demo.汉化键": "错误的键",
        }, ensure_ascii=False),
    }
    entries.update(classes)
    write_zip(out_jar, entries)


def build_clean(out_jar, classes):
    entries = {
        "fabric.mod.json": json.dumps({
            "schemaVersion": 1,
            "id": "demo",
            "version": "1.0.0",
            "entrypoints": {"main": ["demo.Fine"], "client": ["demo.Fine"]},
            "mixins": ["demo.mixins.json"],
            "depends": {"fabricloader": ">=0.19.5", "minecraft": "~26.3", "fabric-api": "*"},
        }, indent=2),
        "demo.mixins.json": json.dumps({
            "required": True,
            "package": "demo.mixin",
            "compatibilityLevel": "JAVA_25",
            "mixins": [],
            "injectors": {"defaultRequire": 1},
        }, indent=2),
        "assets/demo/lang/en_us.json": json.dumps({
            "demo.title": "Demo",
            "demo.hint": "Press %s to open",
        }, ensure_ascii=False),
        "assets/demo/lang/zh_cn.json": json.dumps({
            "demo.title": "示例",
            "demo.hint": "按 %s 打开",
        }, ensure_ascii=False),
    }
    entries.update(classes)
    write_zip(out_jar, entries)


def compile_classes(tmp, sources, out_name="classes"):
    """Compile {file base name: source} into <tmp>/<out_name>. Returns {jar entry: bytes}."""
    src_dir = os.path.join(tmp, "src-" + out_name)
    out_dir = os.path.join(tmp, out_name)
    os.makedirs(src_dir, exist_ok=True)
    os.makedirs(out_dir, exist_ok=True)
    sources_paths = []
    for name, source in sources.items():
        p = os.path.join(src_dir, name + ".java")
        with open(p, "w", encoding="utf-8", newline="\n") as f:
            f.write(source)
        sources_paths.append(p)
    javac = shutil.which("javac")
    if not javac:
        return None
    r = subprocess.run([javac, "-d", out_dir, *sources_paths], capture_output=True)
    if r.returncode != 0:
        return None
    out = {}
    for dirpath, _, files in os.walk(out_dir):
        for fn in files:
            if fn.endswith(".class"):
                full = os.path.join(dirpath, fn)
                rel = os.path.relpath(full, out_dir).replace(os.sep, "/")
                with open(full, "rb") as fh:
                    out[rel] = fh.read()
    return out


def run(cmd):
    r = subprocess.run(cmd, capture_output=True)
    text = (r.stdout or b"").decode("utf-8", "replace") + (r.stderr or b"").decode("utf-8", "replace")
    return r.returncode, text


def main(argv):
    jar_check = os.path.join(HERE, "jar_check.py")
    if "--jar-check" in argv:
        jar_check = argv[argv.index("--jar-check") + 1]

    py = sys.executable
    tests = []
    tmp = tempfile.mkdtemp(prefix="mcskill-selftest-")
    try:
        compiled = compile_classes(tmp, {"Broken": JAVA_BROKEN, "Missing": JAVA_MISSING})
        if compiled is None:
            print("警告：找不到 javac，跳过类加载检查的负向测试")
            classes = {}
        else:
            # Package Broken only; Missing exists on the compile path but is
            # absent from the jar -> must fail to resolve at runtime.
            classes = {k: v for k, v in compiled.items() if k == "demo/Broken.class"}

        broken = os.path.join(tmp, "broken.jar")
        build_broken(broken, classes)
        cp = os.path.join(tmp, "cp.txt")
        with open(cp, "w", encoding="utf-8", newline="\n") as f:
            f.write("")   # empty classpath: only the jar itself is visible
        code, text = run([py, jar_check, broken, "--classpath", cp, "--loader", "11"])

        expected = [
            ("没有 entrypoints.main", "缺 main 入口点"),
            ("依赖里写了 mod id 'fabric'", "26.x 的假 fabric 依赖"),
            ("mixin 永不应用", "mixins 声明了但文件缺失"),
            ("未展开的占位符", "未展开的 ${}"),
            ("游离的", "游离的 client entrypoints"),
            ("MessageFormat 的 {0}", "{0} 占位符"),
            ("混入非 ASCII 键", "中文键"),
            ("还缺", "语言键缺失"),
        ]
        if classes:
            expected.append(("类加载失败", "NoClassDefFoundError 类加载"))

        print("=== 负向测试：坏 jar 必须让每条检查都响 ===")
        fails = 0
        for needle, label in expected:
            hit = needle in text
            tests.append((label, hit))
            print(("  [ok] " if hit else "  [!!] ") + label + ("" if hit else "  <- 检查未触发！"))
            if not hit:
                fails += 1
        if code != 1:
            print("  [!!] 坏 jar 的退出码应为 1，实际 %d" % code)
            fails += 1

        print()
        print("=== 正向测试：干净 jar 必须零问题 ===")
        clean = os.path.join(tmp, "clean.jar")
        fine = compile_classes(tmp, {"Fine": JAVA_FINE}, out_name="classes-clean")
        build_clean(clean, fine or {})
        code, text = run([py, jar_check, clean, "--loader", "12"])
        passed = "全部通过" in text
        tests.append(("干净 jar 通过", passed))
        print(("  [ok] " if passed else "  [!!] ") + "干净 jar 无报告")
        if not passed:
            fails += 1
            for line in text.splitlines():
                if "[!]" in line:
                    print("      误报：" + line.strip())
        if code != 0:
            print("  [!!] 干净 jar 的退出码应为 0，实际 %d" % code)
            fails += 1

        # api_probe --has must distinguish present from absent.
        print()
        print("=== api_probe --has ===")
        probe = os.path.join(HERE, "api_probe.py")
        fake = os.path.join(tmp, "probe.jar")
        write_zip(fake, {"a/B.class": b"", "a/C.class": b""})
        code_yes, out_yes = run([py, probe, fake, "--has", "a.B"])
        code_no, out_no = run([py, probe, fake, "--has", "a.Zzz"])
        ok_probe = code_yes == 0 and code_no == 1
        tests.append(("api_probe --has 区分存在/不存在", ok_probe))
        print(("  [ok] " if ok_probe else "  [!!] ") + "存在=0 / 不存在=1")
        if not ok_probe:
            fails += 1
            print("       present -> rc=%d %r" % (code_yes, out_yes.strip()[:120]))
            print("       absent  -> rc=%d %r" % (code_no, out_no.strip()[:120]))
            print("       （用 %s 调用；a.B 为真名，a.Zzz 不存在）" % os.path.basename(probe))

        # --package must accept dotted names. jar entries use '/', so a dotted
        # query that is not normalised matches nothing and reads as "absent" -
        # a false negative in the exact tool built to answer that question.
        print()
        print("=== api_probe --package 点号形式 ===")
        depth = os.path.join(tmp, "pkg.jar")
        write_zip(depth, {
            "com/mojang/blaze3d/platform/Window.class": b"",
            "com/example/Foo.class": b"",
        })
        _, out_a = run([py, probe, depth, "--package", "com.mojang.blaze3d"])
        _, out_b = run([py, probe, depth, "--package", "blaze3d"])
        ok_pkg = "1 个" in out_a and "1 个" in out_b
        tests.append(("api_probe --package 接受点号包名", ok_pkg))
        print(("  [ok] " if ok_pkg else "  [!!] ") + "点号与片段两种写法都命中")
        if not ok_pkg:
            fails += 1
            print("       dotted -> %r" % out_a.strip().splitlines()[:1])
            print("       frag   -> %r" % out_b.strip().splitlines()[:1])

        # An empty result must warn that absent-from-jar is not the same as
        # "this API does not exist" (loader APIs and obfuscated jars).
        _, out_miss = run([py, probe, depth, "--package", "net.other.Thing"])
        ok_warn = "不等于" in out_miss
        tests.append(("api_probe 空结果给出假阴性警告", ok_warn))
        print(("  [ok] " if ok_warn else "  [!!] ") + "0 命中时提示「不等于没有这个 API」")
        if not ok_warn:
            fails += 1
    finally:
        shutil.rmtree(tmp, ignore_errors=True)

    print()
    total = len(tests)
    good = sum(1 for _, ok in tests if ok)
    print("%d/%d 项通过" % (good, total))
    if fails:
        print("自检失败：有检查是瞎的，或存在误报。修脚本，不要改期望。")
        return 1
    print("自检通过：每条检查都在它该响的时候响了，且干净输入不误报。")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
