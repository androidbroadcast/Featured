#!/usr/bin/env python3
"""Check direct Kotlin calls and DEX instructions independently of benchmark timings."""
import argparse
import csv
import os
from pathlib import Path
import re
import shutil
import subprocess
import zipfile

from builds import APK, ASSEMBLE, build, isolated, keys, sizes
from fixture import LIBS, MODES, options as fixture_options, prepare

GUARDED = "PROBE_GUARDED_4287"
ALWAYS = "PROBE_ALWAYS_8146"
DYNAMIC = "PROBE_DYNAMIC_3901"
FALLBACK = "PROBE_FALLBACK_7734"


def dexdump():
    sdk = Path(os.environ.get("ANDROID_HOME") or os.environ["ANDROID_SDK_ROOT"])
    return sdk / "build-tools" / "37.0.0" / "dexdump"


def compiled_output(project):
    sizes = [f.stat().st_size for f in (project / "app/build/intermediates/built_in_kotlinc/release").rglob("*.class")]
    for i in range(LIBS):
        with zipfile.ZipFile(project / f"feature{i}/build/libs/feature{i}.jar") as jar:
            sizes.extend(entry.file_size for entry in jar.infolist() if entry.filename.endswith(".class"))
    return len(sizes), sum(sizes)


def require_removed(found):
    if GUARDED in found:
        raise ValueError(f"{GUARDED} is still reachable")


def markers(apk, evidence):
    # Parse every DEX separately, so a multidex app or an inline relocation cannot
    # hide a surviving marker. Do not rely on class names in the obfuscation map.
    found = set()
    with zipfile.ZipFile(apk) as archive, evidence.open("w") as log:
        dex = [entry for entry in archive.namelist() if re.fullmatch(r"classes\d*\.dex", entry)]
        if not dex:
            raise ValueError(f"No DEX in {apk}")
        for name in dex:
            part = evidence.with_suffix(".dex")
            part.write_bytes(archive.read(name))
            output = subprocess.check_output([dexdump(), "-d", part], text=True, errors="replace")
            part.unlink()
            for line in output.splitlines():
                match = re.search(r'const-string(?:/jumbo)?\s+v\d+, "(PROBE_[A-Z]+_\d+)"', line)
                if match:
                    log.write(f"{name} {line}\n")
                    found.add(match.group(1))
    if not {ALWAYS, DYNAMIC} <= found:
        raise ValueError(f"Missing positive controls in {apk}: {found}")
    return found


def inspect(project, label, out, n):
    mode = project.name
    keys(project, n)
    files = list((project / "app/build/intermediates/built_in_kotlinc/release").rglob("MainActivity.class"))
    if len(files) != 1:
        raise ValueError(f"Missing or ambiguous caller: {files}")
    code = subprocess.check_output(["javap", "-c", "-p", files[0]], text=True)
    (out / f"{label}.javap").write_text(code)
    callback = "Method guardedPath:" in code
    fixed = "isGuardedEnabled" in code
    dynamic = "isDynamicEnabled" in code
    if mode != "plain" and (not dynamic or "isFallbackEnabled" not in code or
                            fixed != (mode == "no-ir") or ("isAlwaysEnabled" in code) != fixed):
        raise ValueError(f"Unexpected getter calls in {label}")
    if callback != (mode == "no-ir" or label in ("enabled", "unguarded")):
        raise ValueError(f"Unexpected call to guardedPath in {label}")
    found = markers(project / APK, out / f"{label}.dex.txt")
    if (GUARDED in found) != (label in ("enabled", "unguarded")) or (FALLBACK in found) != (mode != "plain"):
        raise ValueError(f"Unexpected DEX in {label}: {found}")
    if label in (*MODES, "restored"):
        require_removed(found)
    if label == "unguarded":
        try:
            require_removed(found)
        except ValueError as failure:
            print(f"Expected control failure: {failure}", flush=True)
        else:
            raise RuntimeError("The negative control passed the removal check")
    shutil.copyfile(project / APK, out / f"{label}.apk")
    return [n, label, int(fixed), int(dynamic), int(callback), files[0].stat().st_size,
            *compiled_output(project), *sizes(project),
            *(int(key in found) for key in (GUARDED, ALWAYS, DYNAMIC, FALLBACK))]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--sizes", type=int, nargs="+", choices=(10, 50, 100, 1000), default=[50])
    parser.add_argument("--offline", action="store_true")
    fixture_options(parser)
    args = parser.parse_args()
    args.out = args.out.resolve()
    args.out.mkdir(parents=True, exist_ok=False)
    options = ["--configuration-cache", "--no-build-cache", *(["--offline"] if args.offline else []), ASSEMBLE]
    with (args.out / "proof.csv").open("w", newline="") as stream:
        writer = csv.writer(stream, lineterminator="\n")
        writer.writerow("n,case,fixed_getter,dynamic_getter,guarded_call,caller_bytes,classes,class_bytes,apk_bytes,dex_bytes,"
                        "guarded_dex,always_dex,dynamic_dex,fallback_dex".split(","))
        for n in args.sizes:
            out = args.out / str(n)
            with isolated(out):
                for mode in MODES:
                    project = out / mode
                    prepare(project, mode, n, args)
                    build(project, out / f"{mode}.log", options)
                    row = inspect(project, mode, out, n)
                    writer.writerow(row)
                    print(*row, flush=True)
                project = out / "ir"
                inputs = [
                    ("enabled", "app/build.gradle.kts", 'forceFor("release", false)', 'forceFor("release", true)'),
                    ("unguarded", "app/src/main/kotlin/MainActivity.kt", "if (reader.isGuardedEnabled()) guardedPath()",
                     "if (reader.isGuardedEnabled()) guardedPath()\n        guardedPath()"),
                ]
                for name, path, old, new in inputs:
                    source = project / path
                    original = source.read_text()
                    if original.count(old) != 1:
                        raise ValueError(f"Bad fixture: {path}")
                    source.write_text(original.replace(old, new))
                    try:
                        build(project, out / f"{name}.log", options)
                        row = inspect(project, name, out, n)
                        writer.writerow(row)
                        print(*row, flush=True)
                    finally:
                        source.write_text(original)
                build(project, out / "restored.log", options)
                inspect(project, "restored", out, n)


if __name__ == "__main__":
    main()
