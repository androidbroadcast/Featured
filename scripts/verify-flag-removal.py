#!/usr/bin/env python3
"""Verify constant branches against a dynamic control using locally built Featured artifacts."""
import argparse
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[1]
EXPRESS, STANDARD = "FT_EXPRESS_8392", "FT_STANDARD_6321"
GIFT, REGULAR = "FT_GIFT_1945", "FT_REGULAR_2076"
TARGETS = ("iosArm64", "iosSimulatorArm64")


def check_markers(path, code, decision):
    for symbol in (b"bench/tracing", b"bench.tracing", b"ReadTrace", b"snapshotSample1in100"):
        if symbol in code:
            raise RuntimeError(f"{path} contains a QA read tracing hook: {symbol!r}")
    expected = {EXPRESS: decision != "false", STANDARD: decision != "true", GIFT: True, REGULAR: True}
    for marker, wanted in expected.items():
        found = any(marker.encode(enc) in code for enc in ("utf-8", "utf-16le"))
        if found != wanted:
            raise RuntimeError(f"{path} expected {marker} present={wanted}")


def check_code(path, decision):
    path = Path(path)
    if path.suffix in (".apk", ".aab", ".jar"):
        suffix = ".class" if path.suffix == ".jar" else ".dex"
        with ZipFile(path) as archive:
            code = b"".join(archive.read(f) for f in archive.namelist() if f.endswith(suffix))
    else:
        code = path.read_bytes()
    check_markers(path, code, decision)


def verify_dex(output, decision):
    sdk = Path(os.environ.get("ANDROID_HOME") or os.environ["ANDROID_SDK_ROOT"])
    tool = next(iter(sorted((sdk / "build-tools").glob("*/dexdump"), reverse=True)), None)
    if not tool:
        raise RuntimeError("Install Android SDK build-tools with dexdump")
    for ext in ("apk", "aab"):
        package = output / f"app.{ext}"
        with ZipFile(package) as archive, (output / f"{ext}.asm").open("wb") as stream:
            for index, name in enumerate(n for n in archive.namelist() if n.endswith(".dex")):
                dex = output / f"{ext}-{index}.dex"
                dex.write_bytes(archive.read(name))
                subprocess.run([tool, "-d", dex], stdout=stream, check=True)
        instructions = (output / f"{ext}.asm").read_bytes()
        loads = b"\n".join(line for line in instructions.splitlines() if b"const-string" in line)
        check_markers(package, loads, decision)


def verify_native(framework, decision):
    binary = framework / "Removal"
    check_code(binary, decision)
    assembly = subprocess.check_output(["otool", "-tvV", binary], text=True)
    calls = [line for line in assembly.splitlines() if re.search(r'\sbl\s+.*_kfun:probe#is', line)]
    (framework.parent / "calls.txt").write_text("\n".join(calls) + "\n")
    if not any("isGiftEnabled" in line for line in calls):
        raise RuntimeError(f"{binary} missing dynamic control call, review the disassembly")
    if any("isExpressEnabled" in line for line in calls) != (decision == "dynamic"):
        raise RuntimeError(f"{binary} unexpected Express call sites for {decision}")


def desktop(project, output, decision, program_jars=("feature-jvm.jar", "removal-jvm.jar")):
    inputs = project / "build/desktop"
    java = Path(os.environ["JAVA_HOME"]) / "bin/java"
    rules = output / "desktop.pro"
    runtime = []
    lines = [
        "-libraryjars <java.home>/jmods/java.base.jmod(!**.jar;!module-info.class)",
        "-keep public class probe.MainKt { public static void main(java.lang.String[]); }",
        "-dontobfuscate",
        "-optimizationpasses 5",
    ]
    for jar in sorted(inputs.glob("*.jar")):
        if jar.name in (*program_jars, "core-jvm.jar") or jar.name.startswith("featured-core-jvm-"):
            lines.append(f"-injars '{jar}'(!META-INF/MANIFEST.MF)")
        else:
            lines.append(f"-libraryjars '{jar}'")
            runtime.append(str(jar))
    app = output / "app.jar"
    lines.append(f"-outjars '{app}'")
    rules.write_text("\n".join(lines) + "\n")
    subprocess.run([java, "-cp", str(inputs / "tools/*"), "proguard.ProGuard", f"@{rules}"], check=True)
    check_code(app, decision)
    code = subprocess.check_output([java.parent / "javap", "-c", "-p", "-classpath", app, "probe.CheckoutKt"], text=True)
    (output / "checkout.javap").write_text(code)
    # IR can reduce the entire helper to a literal, which ProGuard then inlines everywhere.
    method = code.partition(" checkout(")[2].split("\n\n", 1)[0]
    check_markers(app, code.encode(), decision)
    if ("isExpressEnabled" in code) != (decision == "dynamic") or (
        bool(re.search(r": if\w+\s", method)) != (decision == "dynamic")
    ):
        raise RuntimeError(f"Unexpected checkout bytecode for {decision}\n{method}")
    cp = os.pathsep.join([str(app), *runtime])
    for remote in ("false", "true"):
        express = remote if decision == "dynamic" else decision
        route = EXPRESS if express == "true" else STANDARD
        expected = route + "/" + (GIFT if remote == "true" else REGULAR)
        actual = subprocess.check_output([java, "-cp", cp, "probe.MainKt", remote], text=True).strip()
        if actual != expected:
            raise RuntimeError(f"{decision=} {remote=} {actual=} {expected=}")


def verify(project, args, decision):
    output = project / "evidence" / decision
    output.mkdir(parents=True)
    cmd = ["./gradlew", "--console=plain", "--no-scan", "--max-workers=3",
           f"-Dmaven.repo.local={args.repo.resolve()}", f"-Pdecision={decision}",
           ":app:assembleRelease", ":app:bundleRelease", ":desktopInputs"]
    if args.offline:
        cmd.append("--offline")
    if args.ir:
        cmd.append("-Pir")
    if args.ios:
        cmd += ["-Papple", ":linkReleaseFrameworkIosArm64", ":linkReleaseFrameworkIosSimulatorArm64"]
    print(f"Building {decision} with IR {'on' if args.ir else 'off'}", flush=True)
    log = output / "build.log"
    with log.open("w") as stream:
        result = subprocess.run(cmd, cwd=project, stdout=stream, stderr=subprocess.STDOUT)
    if result.returncode:
        raise RuntimeError(f"Build failed, see {log}\n{log.read_text()[-2500:]}")
    if args.ir and "Featured IR disabled" in log.read_text():
        raise RuntimeError(f"IR was requested but disabled, see {log}")
    artifacts = project / "app/build/outputs"
    for folder, ext in (("apk", "apk"), ("bundle", "aab")):
        source, = (artifacts / folder / "release").glob("*." + ext)
        check_code(shutil.copy(source, output / f"app.{ext}"), decision)
    shutil.copytree(artifacts / "mapping/release", output / "mapping")
    verify_dex(output, decision)
    desktop(project, output, decision)
    if args.ios:
        for target in TARGETS:
            source = project / "build/bin" / target / "releaseFramework/Removal.framework"
            framework = shutil.copytree(source, output / target / source.name)
            verify_native(framework, decision)
    print(f"PASS {decision} · APK, AAB, JVM" + (", iOS device and simulator binaries" if args.ios else ""), flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repo", type=Path, default=Path.home() / ".m2/repository")
    parser.add_argument("--ios", action="store_true", help="link both Apple frameworks on macOS")
    parser.add_argument("--offline", action="store_true")
    parser.add_argument("--ir", action="store_true", help="enable the optional Featured IR plugin")
    args = parser.parse_args()
    project = Path(tempfile.mkdtemp(prefix="featured-removal-"))
    print("Project and results", project, flush=True)
    shutil.copytree(ROOT / "integration/removal", project, dirs_exist_ok=True,
                    ignore=shutil.ignore_patterns("build", ".gradle", ".kotlin", "local.properties"))
    shutil.copytree(ROOT / "gradle/wrapper", project / "gradle/wrapper")
    for name in ("gradlew", "gradle.properties", "gradle/libs.versions.toml"):
        shutil.copy2(ROOT / name, project / name)
    for decision in ("dynamic", "false", "true"):
        verify(project, args, decision)


if __name__ == "__main__":
    main()
