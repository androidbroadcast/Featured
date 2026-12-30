#!/usr/bin/env python3
"""Build a library once and link three independent applications against its unchanged binaries."""
import argparse
import hashlib
import io
import json
import os
from pathlib import Path
import re
import runpy
import shutil
import subprocess
import tempfile
from xml.etree import ElementTree
from zipfile import ZipFile

from android_dex import BUILD_TOOLS, dex_instructions, find_dexdump
from android_r8 import OPCODE
from candidate_version import GROUP, read_version
from central_consumer import fixture_publication, use_central

ROOT = Path(__file__).resolve().parents[1]
FIXTURE = ROOT / "integration/policies"
PROBE = ROOT / "integration/removal"
VERIFY = runpy.run_path(str(ROOT / "scripts/verify-flag-removal.py"))
DIAGNOSTIC = b"FT_DIAGNOSTIC_2194"
RUNTIME_STAT = re.compile(rb"^[0-9a-f]+: [0-9a-f .]+\|[0-9a-f]+: invoke-static(?:/range)? \{[^}]*\}, Landroid/os/Debug;\.getRuntimeStat:"
                          rb"\(Ljava/lang/String;\)Ljava/lang/String;")
PRODUCTS = {"alpha": "false", "beta": "true", "control": "dynamic"}
EXPECTED = {"false": "OFF force(false)", "true": "ON force(true)", "dynamic": "DYNAMIC remote(express,"}


def require(condition, message):
    if not condition:
        raise RuntimeError(message)


def stage(work, name, project):
    target = work / name
    shutil.copytree(FIXTURE / name, target, ignore=shutil.ignore_patterns("build", ".gradle", ".kotlin", "local.properties"))
    shutil.copytree(ROOT / "gradle/wrapper", target / "gradle/wrapper")
    for path in ("gradlew", "gradle.properties", "gradle/libs.versions.toml"):
        shutil.copy2(ROOT / path, target / path)
    settings = (FIXTURE / "settings.gradle.kts").read_text() + f'\nrootProject.name = "{project}"\n'
    if name == "producer":
        shutil.copytree(PROBE / "feature/src", target / "src", dirs_exist_ok=True)
    else:
        settings += (target / "projects.txt").read_text()
        for product in PRODUCTS:
            shutil.copytree(target / "launcher", target / product)
            for source_set in ("jvmDebug", "iosDebug"):
                directory = target / product / "src" / source_set / "kotlin"
                directory.mkdir(parents=True)
                shutil.copy2(FIXTURE / "Panel.kt", directory)
        shutil.copy2(PROBE / "app/src/main/AndroidManifest.xml", target / "app/src/main")
    (target / "settings.gradle.kts").write_text(settings)
    return target


def inventory(repo, ios):
    group = repo / "dev/androidbroadcast/featured/fixture"
    result = {}
    targets = {"android": "aar", "jvm": "jar"}
    if ios:
        targets.update({t.lower(): "klib" for t in VERIFY["TARGETS"]})
    for target, ext in targets.items():
        name = f"feature-{target}"
        binary = group / name / "1.0" / f"{name}-1.0.{ext}"
        result[binary.name] = hashlib.sha256(binary.read_bytes()).hexdigest()
        with ZipFile(binary) as archive:
            if ext == "klib":
                require(b"dev.androidbroadcast.featured.link.v1" in archive.read("default/manifest"),
                        f"Missing contract dependency in {binary}")
            else:
                entries = archive.namelist()
                if ext == "aar":
                    with ZipFile(io.BytesIO(archive.read("classes.jar"))) as classes:
                        entries = classes.namelist()
                require(not any(p.startswith("dev/androidbroadcast/featured/link/") for p in entries),
                        f"Compile-only stubs shipped in {binary}")
    return result


def launch_simulator(framework, decision, simulator, panel=False):
    exe = framework.parent / "smoke"
    flags = ["-D", "FEATURED_QA"] if panel else []
    subprocess.run(["xcrun", "--sdk", "iphonesimulator", "swiftc", "-target", "arm64-apple-ios16.0-simulator",
                    *flags, "-F", framework.parent, "-framework", "Removal", "-Xlinker", "-rpath", "-Xlinker",
                    "@executable_path", FIXTURE / "Smoke.swift", "-o", exe], check=True)
    result = subprocess.check_output([*simulator, exe], text=True)
    expected = []
    for enabled in (False, True):
        route = decision == "true" or (decision == "dynamic" and enabled)
        expected.append((VERIFY["EXPRESS"] if route else VERIFY["STANDARD"]) + "/" +
                        (VERIFY["GIFT"] if enabled else VERIFY["REGULAR"]))
    (exe.parent / "runtime.txt").write_text(result)
    require(result.strip().splitlines() == expected, f"Unexpected simulator output in {framework}: {result}")
    print(f"PASS Swift caller on simulator: {framework} {expected}", flush=True)


def check_report(source, destination, origin):
    report = source.read_text()
    expected = f"probe.CheckoutFlags.express [checkout.express] {origin}"
    require(expected in report and "probe.CheckoutFlags.gift [checkout.gift] DYNAMIC remote(gift," in report,
            f"Wrong policy in {source}\n{report}")
    require("probe.bridge.BridgeFlags.bridge [bridge.enabled] DYNAMIC local(" in report,
            f"Missing intermediate library in {source}")
    require(report.count("[checkout.express]") == 1, f"Duplicate paths indexed in {source}")
    shutil.copyfile(source, destination)


def verify_product(work, consumer, name, decision, args, *, relinked=False):
    output = work / "evidence" / ("relinked" if relinked else name)
    output.mkdir(parents=True)
    android = consumer / "app/build"
    launcher = consumer / name
    origin = "ON force(true)" if relinked else EXPECTED[decision]
    check_report(android / f"featured/{name}Release/policy.txt", output / "android.txt", origin)
    check_report(launcher / "build/featured/jvmDistribution/policy.txt", output / "jvm.txt", origin)
    for ext, folder in (("apk", f"apk/{name}/release"), ("aab", f"bundle/{name}Release")):
        source, = (android / "outputs" / folder).glob(f"*.{ext}")
        target = output / f"app.{ext}"
        shutil.copyfile(source, target)
        VERIFY["check_code"](target, decision)
        with ZipFile(target) as archive:
            code = b"".join(archive.read(f) for f in archive.namelist() if f.endswith(".dex"))
            for banned in (b"featured/inspector/", b"featured/testing/", b"featured/overrides/", b"featured/rules/"):
                require(banned not in code, f"Unexpected {banned!r} in {source}")
        # Parse method instructions with the same completeness checks as the standalone R8 recipe.
        # A string-pool entry alone cannot prove a call, nor can a renamed method prove removal.
        entries = list(dex_instructions(target, find_dexdump(), lambda row: OPCODE.match(row) or RUNTIME_STAT.match(row)))
        loads = [line for _, lines in entries for line in lines if OPCODE.match(line)]
        calls = [line for _, lines in entries for line in lines if RUNTIME_STAT.match(line)]
        VERIFY["check_markers"](target, b"".join(loads), decision)
        marker_loaded = any(DIAGNOSTIC in line for line in loads)
        require((DIAGNOSTIC in code) == marker_loaded == bool(calls) == (name == "beta"),
                f"{name} {ext} unexpected Android diagnostic")
        relevant = [line for line in loads if b"FT_" in line]
        (output / f"{ext}-guards.txt").write_bytes(b"".join([*relevant, *calls]))
        markers = sorted({match.decode() for line in relevant for match in re.findall(rb"FT_[A-Z]+_[0-9]+", line)})
        stats = {"dex": [path for path, _ in entries], "runtimeStatCalls": len(calls), "markers": markers}
        (output / f"{ext}-guards.json").write_text(json.dumps(stats, indent=2) + "\n")
        for marker, wanted in ((b"FT_PRIORITY_8410", decision != "false"), (b"FT_ECONOMY_3512", decision != "true")):
            require(any(marker in line for line in loads) == wanted, f"{name} {ext} facade expected {marker}={wanted}")
        require(any(b"FT_PREVIOUS_1749" in line for line in loads), f"{name} {ext} lost the remote fallback")
        require(any(b"FT_ROLLOUT_9926" in line for line in loads) == (name != "alpha"),
                f"{name} {ext} has the wrong short-circuit branch")
    shutil.copytree(android / f"outputs/mapping/{name}Release", output / "mapping")
    programs = (f"{name}-jvm.jar", "bridge-jvm.jar", "feature-jvm-1.0.jar")
    runtime = sorted(jar.name for jar in (launcher / "build/desktop").glob("*.jar"))
    require(all(jar in runtime for jar in programs), f"Missing program JARs in {runtime}")
    require(not any(re.search("featured-(inspector|testing|overrides)", jar) for jar in runtime), str(runtime))
    VERIFY["desktop"](launcher, output, decision, programs)
    if args.ios:
        for target in VERIFY["TARGETS"]:
            check_report(launcher / f"build/featured/{target}ReleaseFramework/policy.txt", output / f"{target}.txt", origin)
            source = launcher / f"build/bin/{target}/releaseFramework/Removal.framework"
            framework = shutil.copytree(source, output / target / source.name)
            VERIFY["verify_native"](framework, decision)
            header = (framework / "Headers/Removal.h").read_text()
            require(not re.search(r"featured\.link|FlagCatalog[0-9a-f]{64}|FeatureFlagsDebugScreen", header),
                    f"Policy implementation or inspector exported from {framework}")
            if args.simulator and target == "iosSimulatorArm64":
                launch_simulator(framework, decision, args.simulator)
        # Native partial linkage can produce a runnable binary that fails on the first flag read.
        source = launcher / "build/bin/iosSimulatorArm64/debugFramework/Removal.framework"
        debug = shutil.copytree(source, output / "debug" / source.name)
        assembly = subprocess.check_output(["otool", "-tvV", debug / "Removal"], text=True)
        calls = set(re.findall(r"\sbl\s+.*_kfun:dev\.androidbroadcast\.featured\.link\.v1#(FlagCatalog[0-9a-f]{64})", assembly))
        require(len(calls) == 3, f"Missing linked debug functions for {name}, got {calls}")
        if args.simulator:
            launch_simulator(debug, "dynamic", args.simulator)
    print(f"PASS {name} ({decision}) · APK, AAB, JVM" + (", iOS device + simulator, debug linkage" if args.ios else ""), flush=True)


def check_facade_visibility(consumer, build):
    source = consumer / "app/src/main/kotlin/HiddenFlags.kt"
    shutil.copy2(FIXTURE / "HiddenFlags.kt", source)
    try:
        log = build("hidden-flags", [":app:compileAlphaReleaseKotlin"], expected="Cannot access")
        for symbol in ("CheckoutFlags", "isExpressEnabled", "isGiftEnabled"):
            require(any("HiddenFlags.kt" in line and "Cannot access" in line and "internal" in line and symbol in line
                        for line in log.splitlines()), f"Unverified internal declaration: {symbol}")
    finally:
        source.unlink()
    build("facade-restored", [":app:compileAlphaReleaseKotlin"])
    print("PASS public facade and internal group, raw accessor and sibling", flush=True)


def check_edge_cases(consumer, build, args):
    ios = args.ios

    def run_jar(product, expected):
        jars = consumer / product / "build/desktop"
        java = Path(os.environ["JAVA_HOME"]) / "bin/java"
        actual = subprocess.check_output([java, "-cp", str(jars / "*"), "probe.MainKt", "false"], text=True).strip()
        require(actual == expected + "/" + VERIFY["REGULAR"], f"Stale {product} JAR: {actual}")

    for variant in ["alphaDebug", *(product + "Release" for product in PRODUCTS)]:
        graph = build(variant, [":app:dependencies", "--configuration", variant + "RuntimeClasspath"])
        require("dev.androidbroadcast.featured:featured-core" in graph, f"Empty runtime graph for {variant}")
        for library in ("inspector", "overrides", "testing"):
            expected = variant == "alphaDebug" and library != "testing"
            require((f"dev.androidbroadcast.featured:featured-{library}" in graph) == expected,
                    f"Wrong {library} dependency in {variant}")

    path = consumer / "control/build.gradle.kts"
    android_rules = consumer / "app/build.gradle.kts"
    original = path.read_text()
    original_android = android_rules.read_text()
    for jar in (consumer / "control/build/desktop").glob("*.jar"):
        with ZipFile(jar) as archive:
            require(not any(name.startswith("featured/rules/") for name in archive.namelist()),
                    f"Rule classes entered {jar.name}")
    tasks = [":control:desktopInputs", ":alpha:desktopInputs"]
    relink = [*tasks, ":app:assembleControlRelease", ":app:bundleControlRelease", ":app:assembleAlphaRelease"]
    unaffected = [":bridge:compileKotlinJvm", ":alpha:jvmJar",
                  ":bridge:compileAndroidMain", ":app:minifyAlphaReleaseWithR8"]
    if ios:
        relink += ["linkReleaseFrameworkIosSimulatorArm64", ":control:linkReleaseFrameworkIosArm64"]
        unaffected += [":bridge:compileKotlinIosSimulatorArm64", ":bridge:compileKotlinIosArm64",
                       ":alpha:linkReleaseFrameworkIosSimulatorArm64"]
    try:
        path.write_text(original.replace('if (product == "control") remote("express")', 'if (product == "control") force(true)'))
        android_rules.write_text(original_android.replace('profile("control") { remote("express") }', 'profile("control") { force(true) }'))
        changed = build("changed", relink)
        for task in unaffected:
            require(f"{task} UP-TO-DATE" in changed, f"Unnecessary rebuild after changing a single policy: {task}")
        verify_product(consumer.parent, consumer, "control", "true", args, relinked=True)
        run_jar("control", VERIFY["EXPRESS"])
        run_jar("alpha", VERIFY["STANDARD"])
        check = (consumer / "control/build/featured/jvmDistribution/policy.txt").read_text()
        require("ON force(true)" in check, "Stale per-flag rule")
        require("OFF force(false)" in (consumer / "alpha/build/featured/jvmDistribution/policy.txt").read_text(),
                "Changed a sibling profile")
        for label, key in [("stale", "checkout.removed"), ("scalar", "checkout.limit")]:
            path.write_text(original.replace('"checkout.express"', f'"{key}"'))
            build(label, tasks, expected="Unknown or non-catalog Boolean key")
        path.write_text(original.replace('"checkout.express"', '"checkout.gift"'))
        build("duplicate", tasks, expected="Conflicting configs for checkout.gift")
    finally:
        path.write_text(original)
        android_rules.write_text(original_android)
    restored = build("restored", relink)
    require(":control:generateFeaturedPolicyJvmDistribution FROM-CACHE" in restored, "Missing policy build cache hit")
    run_jar("control", VERIFY["STANDARD"])
    apk, = (consumer / "app/build/outputs/apk/control/release").glob("*.apk")
    VERIFY["check_code"](apk, "dynamic")
    if ios:
        for target in VERIFY["TARGETS"]:
            VERIFY["verify_native"](consumer / f"control/build/bin/{target}/releaseFramework/Removal.framework", "dynamic")
    require("DYNAMIC remote(express," in (consumer / "control/build/featured/jvmDistribution/policy.txt").read_text(),
            "Failed to restore dynamic exception")
    log = build("debug-only", ["-PdebugOnly", ":app:testAlphaDebugUnitTest"])
    require("generateFeaturedPolicyAlphaRelease" not in log, "Disabled release was configured")
    launcher = consumer / "alpha/build.gradle.kts"
    original = launcher.read_text()
    try:
        start = original.index("    profiles {")
        end = original.index("\n}", start)
        launcher.write_text(original[:start] + original[end:])
        build("unbound-jvm", [":alpha:jvmJar"], expected="Missing featured.profiles")
        if ios:
            build("unbound-ios", [":alpha:linkReleaseFrameworkIosArm64"], expected="Missing featured.profiles")
    finally:
        launcher.write_text(original)
    android = consumer / "app/build.gradle.kts"
    original = android.read_text()
    try:
        start = original.index("    profiles {")
        end = original.index("\n}", start)
        android.write_text(original[:start] + original[end:])
        build("unbound-android", [":app:assembleAlphaRelease"], expected="Unknown profile")
        android.write_text(original.replace('profile("control")', 'profile("contorl")'))
        build("unknown-profile", [":app:assembleAlphaRelease"], expected="Unknown profile contorl")
        start = original.index('        "app.entry" {')
        end = original.index('    profiles {', start)
        android.write_text(original[:start] + "    }\n" + original[end:])
        build("missing-rule", [":app:assembleAlphaRelease"], expected="Missing required config for app.entry")
    finally:
        android.write_text(original)
    bridge = consumer / "bridge/build.gradle.kts"
    original = bridge.read_text()
    try:
        bridge.write_text(original.replace('"bridge.enabled"', '"checkout.express"'))
        duplicate = "Duplicate Featured key 'checkout.express'"
        build("two-owners-android", [":app:assembleAlphaRelease"], expected=duplicate)
        build("two-owners-desktop", [":alpha:jvmJar"], expected=duplicate)
        if ios:
            build("two-owners-ios", [":alpha:linkReleaseFrameworkIosArm64"], expected=duplicate)
    finally:
        bridge.write_text(original)
    # Even a valid implementation from another product must never satisfy this graph by accident.
    launcher = consumer / "control/build.gradle.kts"
    original = launcher.read_text()
    try:
        foreign = consumer / "alpha/build"
        shutil.copyfile(foreign / "featured/jvmDistribution/bindings.jar", launcher.parent / "foreign.jar")
        launcher.write_text(original + '\ndependencies { add("jvmMainImplementation", files("foreign.jar")) }\n')
        build("prelinked-jvm", [":control:jvmJar"], expected="Prelinked Featured policy")
        if ios:
            root = foreign / "classes/kotlin/iosArm64/featuredReleaseFrameworkPolicy/klib"
            library, = root.glob("*/default/manifest")
            with ZipFile(launcher.parent / "foreign.klib", "w") as archive:
                for file in library.parent.rglob("*"):
                    if file.is_file():
                        archive.write(file, file.relative_to(library.parent.parent))
            launcher.write_text(original + '\ndependencies { add("iosArm64MainImplementation", files("foreign.klib")) }\n')
            build("prelinked-ios", [":control:linkReleaseFrameworkIosArm64"], expected="Prelinked Featured policy")
    finally:
        launcher.write_text(original)
    print("PASS typed exceptions, sibling isolation, missing bindings, stale references and disabled variants", flush=True)


def check_desktop_launchers(consumer, build):
    tasks = ["-PdesktopProbe", ":desktop:run", ":desktop:jvmRun", ":desktop:runFeaturedDebug",
             ":desktop:jvmTest", ":desktop:runPackaged"]
    for label, dependency in (("base", False), ("add", True), ("repeat", True), ("remove", False)):
        output = build("desktop-launchers-" + label, tasks + (["-PqaDependency"] if dependency else []))
        require(output.count("Desktop policy = true") == 3, "A launcher lost the local profile")
        require(output.count("Desktop policy = false") == 1, "The packaged JAR lost the distribution profile")
        groups = "[BridgeFlags, CheckoutFlags, LocalFlags]" if dependency else "[LocalFlags]"
        require("QA groups = " + groups in output, f"Unexpected desktop catalog after {label}")
        directory = consumer / "desktop/build/featured"
        local = (directory / "jvmLocal/policy.txt").read_text()
        shipped = (directory / "jvmDistribution/policy.txt").read_text()
        for key in ("bridge.enabled", "checkout.express", "checkout.gift"):
            require((key in local) == dependency and key not in shipped, f"Wrong graph for {key} after {label}")
        if label == "repeat":
            require("Configuration cache entry reused" in output, "Desktop configuration was not reused")
    test = consumer / "desktop/build/test-results/jvmTest/TEST-probe.desktop.LocalPolicyTest.xml"
    suite = ElementTree.parse(test).getroot()
    require(suite.get("tests") == "1" and suite.get("skipped") == "0", "Missing local JVM test")


def check_native_visibility(consumer, build):
    source = consumer / "alpha/src/iosDebug/kotlin/Visibility.kt"
    shutil.copy2(FIXTURE / "Visibility.kt", source)
    try:
        task = ":alpha:compileFeaturedDebugFrameworkQaKotlinIosSimulatorArm64"
        result = build("private-kotlin-api", ["-Ppanel", task], expected="Cannot access")
        for symbol in ("BridgeFlags", "isBridgeEnabled", "privateUtility"):
            require(any("Cannot access" in line and "internal" in line and symbol in line
                        for line in result.splitlines()), f"QA can access private {symbol}")
    finally:
        source.unlink()


def check_read_only_panel(consumer, build, args):
    flags = ["-Ppanel", "-PreadOnlyPanel"]
    if args.ios:
        # The unmodified QA entry point writes through the overrides API.
        task = ":alpha:compileFeaturedDebugFrameworkQaKotlinIosSimulatorArm64"
        build("no-transitive-writer", flags + [task], expected="Unresolved reference 'overrides'")
    sources = [consumer / f"alpha/src/{platform}Debug/kotlin/Panel.kt" for platform in ("jvm", "ios")]
    tasks = [":app:generateFeaturedInspectorAlphaDebug", ":alpha:runFeaturedDebug"]
    if args.ios:
        tasks.append(":alpha:linkDebugFrameworkIosSimulatorArm64")
    try:
        for path in sources:
            shutil.copy2(FIXTURE / "ReadOnlyPanel.kt", path)
        require("QA passed" in build("read-only-panel", flags + tasks), "Read-only catalog cannot be loaded")
        for project, output in (("app", "generateFeaturedInspectorAlphaDebug"), ("alpha", "jvmDebug")):
            files = (consumer / project / "build").rglob("GeneratedFeaturedInspector.kt")
            source, = (p for p in files if output in p.parts)
            require("allowOverrides = false" in source.read_text(), f"Writable inspector for {output}")
        if args.ios:
            output = consumer / "alpha/build"
            source, = (output / "generated/featuredInspectorScreen").glob("iosSimulatorArm64*/FeaturedInspectorScreen.kt")
            require("allowOverrides = false" in source.read_text(), "Writable iOS inspector")
            if args.simulator:
                root = output / "bin/iosSimulatorArm64/debugFramework/Removal.framework"
                launch_simulator(root, "dynamic", args.simulator, panel=True)
    finally:
        for path in sources:
            shutil.copy2(FIXTURE / "Panel.kt", path)


def save_results(work, args, before, after, android_tests):
    evidence = work / "evidence"
    catalog = (ROOT / "gradle/libs.versions.toml").read_text()
    versions = dict(re.findall(r'^(agp|kotlin|proguard) = "([^"]+)"', catalog, re.M))
    wrapper = (ROOT / "gradle/wrapper/gradle-wrapper.properties").read_text()
    versions["gradle"] = re.search(r"gradle-([\d.]+)-(?:bin|all)\.zip", wrapper).group(1)
    versions["buildTools"] = BUILD_TOOLS
    if args.ios:
        versions["xcode"] = subprocess.check_output(["xcodebuild", "-version"], text=True).splitlines()[0]
    versions["java"] = subprocess.check_output([Path(os.environ["JAVA_HOME"]) / "bin/java", "--version"],
                                                text=True).splitlines()[0]
    files = ["app.apk", "app.aab", "app.jar"]
    if args.ios:
        files += [f"{target}/Removal.framework/Removal" for target in VERIFY["TARGETS"]]
    outputs = {}
    decisions = dict(PRODUCTS)
    if args.negative:
        decisions["relinked"] = "true"
    for product, decision in decisions.items():
        artifacts = {file: hashlib.sha256((evidence / product / file).read_bytes()).hexdigest() for file in files}
        outputs[product] = {"express": decision, "gift": "dynamic", "sha256": artifacts}
        for extension in ("apk", "aab"):
            folder = evidence / product
            stats = json.loads((folder / f"{extension}-guards.json").read_text())
            outputs[product][extension] = stats
            print(f"{product} {extension} {stats} sha256={artifacts['app.' + extension]}", flush=True)
    checks = {"tools": versions, "ir": args.ir, "producerBefore": before, "producerAfter": after,
              "version": read_version(ROOT), "source": "Maven Central" if args.central else "isolated stage",
              "verified": outputs, "configurationCacheReused": True, "negativeCases": args.negative,
              "panel": args.panel, "simulatorExecuted": bool(args.simulator),
              "androidUnitTests": android_tests, "androidDeviceExecuted": False}
    (evidence / "results.json").write_text(json.dumps(checks, indent=2) + "\n")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    source = parser.add_mutually_exclusive_group(required=True)
    source.add_argument("--repo", type=Path, help="directory with current local Featured artifacts")
    source.add_argument("--central", action="store_true", help="resolve Featured exclusively from Maven Central")
    parser.add_argument("--ios", action="store_true")
    device = parser.add_mutually_exclusive_group()
    device.add_argument("--simlock-udid", help="run Swift smoke tests on this already leased iOS simulator")
    device.add_argument("--simulator-udid", help="run with xcrun simctl on this already booted standard simulator")
    parser.add_argument("--offline", action="store_true")
    parser.add_argument("--ir", action="store_true")
    parser.add_argument("--negative", action="store_true", help="also check invalid rules and incremental rebuilds")
    parser.add_argument("--panel", action="store_true", help="exercise the desktop and optional iOS debug inspector catalog")
    args = parser.parse_args()
    require(not (args.central and args.offline), "Use --central without --offline to check the publication")
    args.simulator = None
    if args.simlock_udid or args.simulator_udid:
        require(args.ios, "The simulator option requires --ios")
        args.simulator = ["simlock" if args.simlock_udid else "xcrun", "simctl", "spawn",
                          args.simlock_udid or args.simulator_udid]
    require("JAVA_HOME" in os.environ, "Set JAVA_HOME to JDK 17")
    work = Path(tempfile.mkdtemp(prefix="featured-policies-"))
    print("Project and results", work, flush=True)
    repo = work / "repo"
    producer = stage(work, "producer", "feature")
    consumer = stage(work, "consumer", "products")
    if args.central:
        print(f"Maven Central only: Featured {read_version(ROOT)}, IR {args.ir}", flush=True)
        use_central(producer)
        use_central(consumer, GROUP + ".fixture")
        fixture_publication(producer, "../repo")
    else:
        group = Path("dev/androidbroadcast/featured")
        shutil.copytree(args.repo / group, repo / group, ignore=shutil.ignore_patterns("fixture"))

    def build(label, tasks, project=consumer, expected=None):
        cmd = ["./gradlew", "--console=plain", "--max-workers=3", "--no-scan", "--configuration-cache",
               "--build-cache", *tasks]
        if not args.central:
            cmd.append(f"-Dmaven.repo.local={repo}")
        if args.offline:
            cmd.append("--offline")
        if args.ios:
            cmd.append("-Papple")
        if args.ir:
            cmd.append("-Pir")
        log = work / f"{label}.log"
        print(label, " ".join(tasks), flush=True)
        with log.open("w") as stream:
            result = subprocess.run(cmd, cwd=project, stdout=stream, stderr=subprocess.STDOUT)
        output = log.read_text()
        valid = result.returncode == 0 if expected is None else result.returncode != 0 and expected in output
        require(valid, f"Unexpected result for {log} (expected {expected})\n{output[-3200:]}")
        if args.ir:
            require("Featured IR disabled" not in output, f"IR silently disabled: {log}")
        return output

    producer_tasks = ["publishAllPublicationsToProbeRepository" if args.central else "publishToMavenLocal", "jvmTest"]
    if args.ios:
        producer_tasks.append("linkDebugTestIosSimulatorArm64")
    build("producer", producer_tasks, producer)
    if args.simulator:
        test = producer / "build/bin/iosSimulatorArm64/debugTest/test.kexe"
        subprocess.run([*args.simulator, test], check=True)
    before = inventory(repo, args.ios)
    (work / "producer-sha256.json").write_text(json.dumps(before, indent=2) + "\n")
    # Detached build. The producer's sources and tasks are unavailable to every consumer.
    producer.rename(work / "producer-built")
    tasks = ["-Pandroid.onlyEnableUnitTestForTheTestedBuildType=false", ":bridge:jvmTest"]
    tasks += [f":{p}:{task}" for p in PRODUCTS for task in ("desktopInputs", "run")]
    tasks += [":app:assembleRelease", ":app:bundleRelease", ":app:assembleAlphaDebug",
              ":app:testAlphaDebugUnitTest", ":app:testBetaDebugUnitTest"]
    tasks += [f":app:test{p.title()}ReleaseUnitTest" for p in PRODUCTS]
    if args.ios:
        tasks += [":bridge:linkDebugTestIosSimulatorArm64", "linkReleaseFrameworkIosArm64", "linkReleaseFrameworkIosSimulatorArm64",
                  "linkDebugFrameworkIosSimulatorArm64"]
    output = build("matrix", tasks)
    if args.simulator:
        test = consumer / "bridge/build/bin/iosSimulatorArm64/debugTest/test.kexe"
        subprocess.run([*args.simulator, test], check=True)
    for result in ("FT_EXPRESS_8392/FT_GIFT_1945", "FT_STANDARD_6321/FT_REGULAR_2076"):
        require(result in output, f"Missing local runtime result {result}")
    variants = {"AlphaDebug": "PolicyTest", "BetaDebug": "PolicyTest"}
    variants.update({p.title() + "Release": "ReleasePolicyTest" for p in PRODUCTS})
    android_tests = 0
    for variant, name in variants.items():
        test = consumer / f"app/build/test-results/test{variant}UnitTest/TEST-probe.app.{name}.xml"
        suite = ElementTree.parse(test).getroot()
        require(suite.get("tests") == "1" and suite.get("skipped") == "0", f"Missing Android test: {test}")
        android_tests += int(suite.get("tests"))
    for name, decision in PRODUCTS.items():
        reports = consumer / f"app/build/test-results/test{name.title()}ReleaseUnitTest"
        suite = ElementTree.parse(reports / "TEST-probe.app.RolloutTest.xml").getroot()
        require(suite.get("tests") == "3" and suite.get("skipped") == "0", f"Missing rollout cases for {name}")
        android_tests += int(suite.get("tests"))
        verify_product(work, consumer, name, decision, args)
    repeat = build("repeat", tasks)
    require("Configuration cache entry reused" in repeat, "Configuration cache was not reused")
    if args.negative:
        check_facade_visibility(consumer, build)
        check_edge_cases(consumer, build, args)
    if args.panel:
        check_desktop_launchers(consumer, build)
        tasks = ["-Ppanel", ":alpha:runFeaturedDebug"]
        if args.ios:
            tasks.append(":alpha:linkDebugFrameworkIosSimulatorArm64")
        require("QA passed" in build("panel", tasks), "Desktop QA catalog was not exercised")
        if args.ios:
            output = consumer / "alpha/build"
            source, = (output / "generated/featuredInspector").glob("iosSimulatorArm64*/GeneratedFeaturedInspector.kt")
            require('"CheckoutFlags" to probe.CheckoutFlags' in source.read_text(), "Missing internal iOS group")
            report = (output / "featured/iosSimulatorArm64DebugFramework/policy.txt").read_text()
            require("checkout.express] DYNAMIC" in report and "checkout.gift] DYNAMIC" in report,
                    "iOS QA lost a dependency from commonMain")
        if args.simulator:
            framework = consumer / "alpha/build/bin/iosSimulatorArm64/debugFramework/Removal.framework"
            launch_simulator(framework, "dynamic", args.simulator, panel=True)
        if args.ios and args.negative:
            check_native_visibility(consumer, build)
        if args.negative:
            check_read_only_panel(consumer, build, args)
    after = inventory(repo, args.ios)
    require(before == after, "An application modified the producer")
    save_results(work, args, before, after, android_tests)
    print("PASS unchanged binaries, QA, configuration cache and all requested artifacts", flush=True)


if __name__ == "__main__":
    main()
