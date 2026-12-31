#!/usr/bin/env python3
"""Exercise only Maven publications, in a new directory outside the source build."""
import argparse
import os
import platform
import re
import sys
from pathlib import Path
import shutil
import subprocess
import tempfile
import zipfile
import xml.etree.ElementTree as ET

from candidate_version import GROUP, check_featured_pins, read_version
from central_consumer import ANDROID_VARIANTS, prepare_consumer, verify_consumer_tests

ROOT = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser()
parser.add_argument("--offline", action="store_true")
parser.add_argument("--catalog-only", action="store_true", help="run the standalone build-logic and profile checks only")
parser.add_argument("--compatibility", action="store_true", help="include the minimum and recommended toolchains")
parser.add_argument("--compatibility-only", action="store_true", help="run just the toolchain checks")
source = parser.add_mutually_exclusive_group()
source.add_argument("--repo", type=Path, help="custom Maven Local path used during publication")
source.add_argument("--central", action="store_true", help="resolve Featured only through Maven Central")
parser.add_argument("--ios", action="store_true", help="also run the Kotlin/Native simulator suite")
parser.add_argument("--minimum-xcode", type=Path, help="Xcode 26.4.1 Developer directory for an additional simulator run")
args = parser.parse_args()
if args.minimum_xcode and not (args.ios and (args.compatibility or args.compatibility_only)):
    parser.error("--minimum-xcode requires --ios and --compatibility or --compatibility-only")
if args.ios and (sys.platform != "darwin" or platform.machine() != "arm64"):
    parser.error("--ios needs Apple Silicon macOS")
if args.catalog_only and (args.compatibility_only or args.compatibility):
    parser.error("--catalog-only cannot run the compatibility matrix")
if args.central and args.offline:
    parser.error("Use --central without --offline to verify the publication")
VERSION = read_version(ROOT)
if args.central:
    print("Maven Central only: Featured", VERSION, flush=True)
WORK = Path(tempfile.mkdtemp(prefix="featured-independent-"))
print("Consumer and logs:", WORK, flush=True)
LOGS = WORK / "logs"
LOGS.mkdir()


def prepare(name, destination=None, gradle=None):
    target = WORK / (destination or name)
    shutil.copytree(ROOT / "integration" / name, target,
                    ignore=shutil.ignore_patterns(".gradle", ".idea", "build", ".kotlin", "local.properties"))
    shutil.copytree(ROOT / "gradle/wrapper", target / "gradle/wrapper")
    for filename in ["gradlew", "gradlew.bat"]:
        shutil.copy2(ROOT / filename, target)
    if gradle:
        props = target / "gradle/wrapper/gradle-wrapper.properties"
        lines = props.read_text().splitlines()
        url = f"https\\://services.gradle.org/distributions/gradle-{gradle}-bin.zip"
        props.write_text("".join(("distributionUrl=" + url if line.startswith("distributionUrl=") else line) + "\n"
                                 for line in lines))
    for script in target.rglob("*.kts"):
        text = script.read_text()
        if name == "version-catalog" and script == target / "settings.gradle.kts":
            assert text.count('includeBuild("build-logic")') == 1
            text = text.replace('includeBuild("build-logic")', "")
        assert "includeBuild" not in text and "dependencySubstitution" not in text and str(ROOT) not in text
    check_featured_pins(target, VERSION)
    if args.central:
        prepare_consumer(target, name)
    return target


project = prepare("maven-local")
quick = prepare("android-quick-start")
fallback = prepare("version-fallback")
catalog = prepare("version-catalog")


def run(label, *tasks, failure=False, cwd=project, env=None):
    command = ["./gradlew", "--console=plain", "--max-workers=4", *tasks]
    if "--no-build-cache" not in tasks:
        command.append("--build-cache")
    if args.offline:
        command.append("--offline")
    if args.repo:
        command.append("-Dmaven.repo.local=" + str(args.repo.resolve()))
    log = LOGS / (label + ".log")
    print(label, *tasks, flush=True)
    with log.open("w") as stream:
        result = subprocess.run(command, cwd=cwd, stdout=stream, stderr=subprocess.STDOUT, env=env)
    out = log.read_text()
    if (result.returncode != 0) != failure:
        raise RuntimeError(f"Unexpected exit {result.returncode} in {log}\n{out[-3500:]}")
    return out


def replace(path, old, new):
    text = path.read_text()
    assert text.count(old) == 1, (path, old)
    path.write_text(text.replace(old, new))


def bytecode(mode):
    source = next((project / "app/build/intermediates/built_in_kotlinc/prodStaging").rglob("MainActivityKt.class"))
    text = subprocess.check_output(["javap", "-c", str(source)], text=True)
    (LOGS / f"{mode}.javap").write_text(text)
    assert "Function0.invoke" in text and "isSafeEnabled" in text
    for name in ("isBannerEnabled", "isEntryEnabled", "getLow", "getDelay", "getRate", "getMessage"):
        assert (name in text) == (mode == "off"), text
    if mode == "on":
        assert "iconst_0" in text and "iconst_1" in text


def verify_catalog():
    def build(label, *tasks, failure=False):
        local = [] if args.repo or args.central else [f"-Dmaven.repo.local={Path.home() / '.m2/repository'}"]
        return run("catalog-" + label, *tasks, *local, cwd=catalog, failure=failure)

    reader = build("reader", ":reader:testDebugUnitTest")
    assert "> Task :app:" not in reader and ":reader:testDebugUnitTest NO-SOURCE" not in reader
    build("app", ":app:assembleDebug", ":app:assembleRelease", ":app:testDebugUnitTest")
    graph = build("debug-graph", ":app:dependencies", "--configuration", "debugRuntimeClasspath")
    assert ":featured-overrides" in graph and ":featured-inspector" not in graph and "androidx.compose" not in graph
    production = build("release-graph", ":app:dependencies", "--configuration", "releaseRuntimeClasspath")
    for artifact in ("featured-bom", "featured-core"):
        assert f"{GROUP}:{artifact}:{VERSION}" in production, production[-2000:]
    assert not any(name in production for name in (":featured-overrides", ":featured-inspector",
                                                    ":featured-testing", ":featured-legacy-core", " FAILED"))
    print(f"PASS production BOM and core {VERSION}, no QA or testing artifacts", flush=True)
    comparison = [":app:compareFeaturedPolicies", "-Pfeatured.before=build/featured/debug/policy.json",
                  "-Pfeatured.after=build/featured/release/policy.json"]
    build("compare", *comparison)
    report = (catalog / "app/build/featured/comparison.txt").read_text()
    assert 'CHANGED "demo.banner"' in report and 'UNCHANGED "demo.rollout"' in report
    assert 'UNCHANGED "demo.badge"' in report and "force(false)" in report
    repeat = build("repeat", *comparison)
    assert "Reusing configuration cache" in repeat and ":app:compareFeaturedPolicies UP-TO-DATE" in repeat
    flags = catalog / "flags/build.gradle.kts"
    rule = 'profile("production") { force(false) }'
    original = flags.read_text()
    for mode, line in (("LOCAL", ""), ("FORCED_ON", rule.replace("false", "true"))):
        flags.write_text(original.replace(rule, line))
        out = build(mode, ":app:assembleRelease", failure=True)
        for token in ("demo.banner", "DemoFlags.banner", mode, "allowModes", "FORCED_OFF"):
            assert token in out, out[-1500:]
    flags.write_text(original)
    rollouts = catalog / "rollouts/build.gradle.kts"
    replace(rollouts, '"demo.rollout" { remote("demo_rollout") }', '')
    out = build("required", ":app:assembleRelease", failure=True)
    assert "Missing required config for demo.rollout" in out and "DemoFlags.rollout" in out


def verify_apple(version, developer_dir=None):
    env = os.environ.copy()
    if developer_dir:
        env["DEVELOPER_DIR"] = str(developer_dir)
    selected = subprocess.check_output(["xcodebuild", "-version"], env=env, text=True)
    print(selected, flush=True)
    assert selected.splitlines()[0] == f"Xcode {version}", selected
    directory = prepare("maven-local", "xcode-" + version)
    run("xcode-" + version, "--no-daemon", "--no-configuration-cache", "--no-build-cache",
        ":shared:compileKotlinIosArm64", ":shared:iosSimulatorArm64Test", cwd=directory, env=env)
    reports = directory / "shared/build/test-results/iosSimulatorArm64Test"
    executed = [case for report in reports.glob("TEST-*.xml") for case in ET.parse(report).iter("testcase")
                if "simulatorValue" in case.attrib["name"] and case.find("skipped") is None]
    assert executed, f"No simulatorValue test result under {reports}"
    print(f"PASS Xcode {version} device compilation and Apple Silicon simulator test", flush=True)


def verify_toolchains():
    def toolchain(label, directory, gradle):
        out = run(f"{label}-versions", "--version", cwd=directory)
        assert f"Gradle {gradle}\n" in out and re.search(r"Launcher JVM:\s+17[. ]", out), out

    def fallback_diagnostic(out, kotlin):
        warning = f"Featured IR disabled for Kotlin {kotlin} (tested with 2.4.21). Generated readers still work."
        assert warning in out, out[-2500:]
        assert f"featured-compiler-plugin-{VERSION}.jar" not in out
        assert "error during rewriting of Kotlin metadata" not in out

    minimum = prepare("android-quick-start", "agp-9", gradle="9.1.0")
    toolchain("android-minimum", minimum, "9.1.0")
    out = run("agp-9", "assembleDebug", "assembleRelease", "testDebugUnitTest", "-PagpVersion=9.0.0",
              "-PkotlinVersion=2.3.0", "--info", cwd=minimum)
    fallback_diagnostic(out, "2.3.0")
    jvm = prepare("version-fallback", "gradle-9", gradle="9.0.0")
    toolchain("jvm-minimum", jvm, "9.0.0")
    out = run("gradle-9", "run", "-PkotlinVersion=2.3.0", "--info", cwd=jvm)
    fallback_diagnostic(out, "2.3.0")
    assert "Fallback OK" in out

    toolchain("recommended", quick, "9.4.1")
    out = run("quick-start", "assembleDebug", "assembleRelease", "testDebugUnitTest", cwd=quick)
    assert "generateFeaturedInspector" not in out and "Featured IR disabled" not in out
    out = run("jvm-recommended", "run", "-PkotlinVersion=2.4.21", cwd=fallback)
    assert "Fallback OK" in out and "Featured IR disabled" not in out
    out = run("unsupported", "run", "--info", cwd=fallback)
    fallback_diagnostic(out, "2.4.20")
    assert "Fallback OK" in out

    # The headless editor can use SDK 36. Adding Inspector raises the consumer floor.
    low = prepare("android-quick-start", "inspector-sdk-36")
    replace(low / "build.gradle.kts", "dependencies {",
            f'dependencies {{\n    debugImplementation("dev.androidbroadcast.featured:featured-inspector:{VERSION}")')
    out = run("inspector-sdk-36", "checkDebugAarMetadata", cwd=low, failure=True)
    assert "featured-inspector-android" in out and "37" in out and "android-36" in out, out[-3500:]
    replace(low / "build.gradle.kts", "compileSdk = 36", "compileSdk = 37")
    run("inspector-sdk-37", "checkDebugAarMetadata", cwd=low)
    print("PASS Android and JVM toolchains", VERSION, flush=True)
    if args.ios:
        if args.minimum_xcode:
            verify_apple("26.4.1", args.minimum_xcode)
        verify_apple("26.6")


if args.compatibility or args.compatibility_only:
    verify_toolchains()
    if args.compatibility_only:
        sys.exit(0)

verify_catalog()
if args.catalog_only:
    sys.exit(0)

if not args.compatibility:
    out = run("quick-start", "assembleDebug", "assembleRelease", "testDebugUnitTest", cwd=quick)
    assert "generateFeaturedInspector" not in out

if args.central:
    markers = run("plugin-markers", ":buildSrc:dependencies", "--configuration", "runtimeClasspath")
    for group in (GROUP, GROUP + ".application"):
        assert f"{group}:{group}.gradle.plugin:{VERSION}" in markers, markers[-2300:]
    assert f"{GROUP}:featured-gradle-plugin:{VERSION}" in markers and " FAILED" not in markers
    print(f"PASS both plugin markers and implementation {VERSION}", flush=True)
    run("binary", ":binary:publishAllPublicationsToProbeRepository")
else:
    run("binary", ":binary:publishToMavenLocal")
reader_tasks = [":reader:testDebugUnitTest", ":reader:testReleaseUnitTest"]
out = run("isolated-reader", *reader_tasks)
assert "> Task :app:" not in out
for task in reader_tasks:
    assert f"> Task {task}" in out and f"{task} NO-SOURCE" not in out
assert "Reusing configuration cache" in run("repeat-reader", *reader_tasks)
app = project / "app"
out = run("release-only", ":app:assembleProdRelease")
assert "generateFeaturedInspector" not in out
assert not list((app / "build").rglob("inspector-groups.txt"))
matrix = [":app:assemble", ":app:test", ":client:test", ":client:run", ":shared:jvmTest"]
if sys.platform == "darwin":
    matrix.append(":shared:compileKotlinIosArm64")
if args.ios:
    matrix.append(":shared:iosSimulatorArm64Test")
assert "JVM consumer: target=2, fixed=true, calls=1" in run("matrix", "clean", *matrix)
bytecode("on")
verify_consumer_tests(project)
if args.central:
    runtime = run("jvm-production", ":client:dependencies", "--configuration", "runtimeClasspath")
    assert f"{GROUP}:featured-core" in runtime
    assert not any(name in runtime for name in (":featured-overrides", ":featured-inspector",
                                                ":featured-testing", ":featured-legacy-core", " FAILED"))
    print(f"PASS standalone JVM execution and production classpath {VERSION}", flush=True)

# Switching only the test profile must invalidate the test bindings and leave both
# the shared producer and the application's linked policy byte-for-byte unchanged.
shared = project / "shared/build.gradle.kts"
library_jar = project / "shared/build/libs/shared-jvm.jar"
application_jar = project / "client/build/featured/jvmLocal/bindings.jar"
before = (library_jar.read_bytes(), application_jar.read_bytes())
replace(shared, 'testProfile("development")', '// base mode')
out = run("isolated-base", ":shared:jvmTest", ":client:run", "--continue", failure=True)
result = project / "shared/build/test-results/jvmTest/TEST-qa.shared.SharedProfileTest.xml"
assert "Cannot change forced parameter 'shared.experiment'" in result.read_text()
assert "JVM consumer: target=2, fixed=true, calls=1" in out
assert before == (library_jar.read_bytes(), application_jar.read_bytes())
replace(shared, '// base mode', 'testProfile("development")')
run("isolated-development", ":shared:jvmTest")

run("disabled", ":app:testProdStagingUnitTest", ":app:testQaDebugUnitTest", ":client:test", ":client:run", "-PwithoutIr")
bytecode("off")
if not args.compatibility:
    out = run("unsupported", "run", "--info", cwd=fallback)
    assert "Featured IR disabled" in out and "Fallback OK" in out
    assert f"featured-compiler-plugin-{VERSION}.jar" not in out
keys = app / "build/featured/qaDebug/keys.txt"
groups = keys.with_name("inspector-groups.txt")
apk = app / "build/outputs/apk/qa/debug/app-qa-debug.apk"
assert keys.read_text().count("lib.entry=") == 1
assert "binary.banner=" in keys.read_text()
assert groups.read_text().splitlines() == [
    "qa/binary/BinaryFlags", "qa/bridge/BridgeFlags", "qa/hidden/LibraryFlags",
    "qa/library/LibraryFlags", "qa/rules/PolicyFlags", "qa/shared/SharedFlags",
]

for variant in ANDROID_VARIANTS:
    assert (app / f"build/featured/{variant}/inspector-groups.txt").exists() == (variant == "qaDebug")
    for kind in ["CompileClasspath", "RuntimeClasspath"]:
        config = variant + kind
        out = run(config, ":app:dependencies", "--configuration", config)
        assert ("featured-overrides" in out) == (variant == "qaDebug")
        assert ("featured-inspector" in out) == (variant == "qaDebug")
        assert ("project :hidden" in out) == (kind == "RuntimeClasspath")
        assert "featured-testing" not in out and "featured-legacy-core" not in out and " FAILED" not in out
        assert "org.jetbrains.kotlin:kotlin-reflect:" not in out

apks = list((app / "build/outputs/apk").rglob("*.apk"))
assert len(apks) == 6, apks
for path in apks:
    with zipfile.ZipFile(path) as archive:
        dex = b"".join(archive.read(x) for x in archive.namelist() if x.endswith(".dex"))
        assert dex and b"dev/androidbroadcast/featured/testing/" not in dex
        assert (b"dev/androidbroadcast/featured/overrides/" in dex) == (path == apk), path
        assert (b"dev/androidbroadcast/featured/inspector/" in dex) == (path == apk), path
        assert (b"dev/androidbroadcast/featured/inspector/GeneratedInspectorGroups;" in dex) == (path == apk), path
        assert (b"dev/androidbroadcast/featured/inspector/InspectorDeclaration;" in dex) == (path == apk), path
        assert (b"FileOverrideStorage" in dex) == (path == apk), path

prod = app / "src/prodDebug/kotlin/qa/app/Illegal.kt"
prod.parent.mkdir(parents=True, exist_ok=True)
prod.write_text((app / "src/qaDebug/kotlin/qa/app/QA.kt").read_text())
out = run("production-negative", ":app:compileProdDebugKotlin", failure=True)
assert "Unresolved reference" in out and "overrides" in out
prod.unlink()

# Compile as an ordinary consumer, with working imports and no infrastructure opt-in.
# Each line must fail independently, including reads of flags that are dynamic in this build.
forbidden = [
    "values[AppFlags.checkout]",
    "values.inspect(AppFlags.checkout)",
    "values.defaultValue(AppFlags.checkout)",
    "values.observe(AppFlags.checkout)",
    "values.collectAsState(AppFlags.checkout)",
    "snapshot.checkout",
    "AppFlags.checkout.defaultValue",
    "AppFlags.checkout.parameter()",
    'dev.androidbroadcast.featured.generatedParam("rogue", true)',
    "values[qa.library.LibraryFlags.entry]",
    "values[qa.shared.SharedFlags.locked]",
    "values[qa.binary.BinaryFlags.banner]",
]
header = """package qa.app
import androidx.compose.runtime.Composable
import dev.androidbroadcast.featured.ConfigValues
import dev.androidbroadcast.featured.compose.collectAsState
import dev.androidbroadcast.featured.parameter
@Composable
internal fun illegal(values: ConfigValues, snapshot: AppFlagsSnapshot) {
"""
prod.write_text(header + "".join(f"    {read}\n" for read in forbidden) + "}\n")
out = run("flag-read-negative", ":app:compileProdDebugKotlin", failure=True)
assert "Featured infrastructure only" in out and "FeatureFlag" in out
for line, read in enumerate(forbidden, start=header.count("\n") + 1):
    assert f"Illegal.kt:{line}:" in out, (read, out[-4000:])
prod.unlink()

# Kotlin opt-in alone has no effect on a Java caller.
bad_java = project / "client/src/main/java/qa/client/Bypass.java"
bad_java.parent.mkdir(parents=True, exist_ok=True)
bad_java.write_text("""package qa.client;
import dev.androidbroadcast.featured.*;
import qa.shared.SharedFlags;
class Bypass {
    Object descriptor() { return ConfigParamKt.parameter(SharedFlags.INSTANCE.getLocked()); }
    Object fields() { return ConfigParamKt.parameters(SharedFlags.INSTANCE); }
    Object factory() { return ConfigParamKt.generatedParam("x", true, true, null, Policy.Standard, null); }
    Object manual() { return new ConfigParam<Boolean>("x", true, true, null, Policy.Standard, null); }
}
""")
out = run("java-flag-negative", ":client:compileJava", failure=True)
for line in range(5, 9):
    assert f"Bypass.java:{line}:" in out, out[-4000:]
bad_java.unlink()

# A custom testing builder must never receive the raw descriptor via a default implementation.
capture = project / "client/src/test/kotlin/qa/client/Capture.kt"
capture.write_text("""package qa.client
import dev.androidbroadcast.featured.ConfigParam
import dev.androidbroadcast.featured.FeatureFlag
import dev.androidbroadcast.featured.testing.TestValuesBuilder
class Capture : TestValuesBuilder {
    lateinit var descriptor: ConfigParam<*>
    override fun <T : Any> set(param: ConfigParam<T>, value: T) { descriptor = param }
    override fun set(flag: FeatureFlag, value: Boolean) = super.set(flag, value)
}
""")
out = run("flag-builder-negative", ":client:compileTestKotlin", failure=True)
assert "Capture.kt:8:" in out and "abstract" in out.lower(), out[-4000:]
capture.unlink()

bad = project / "client/src/test/kotlin/qa/client/Bad.kt"
bad.write_text('''package qa.client
import dev.androidbroadcast.featured.testing.testConfigValues
import qa.shared.SharedFlags
val bad = testConfigValues { set(SharedFlags.targetNumber, "not an Int") }
''')
out = run("wrong-type", ":client:compileTestKotlin", failure=True)
assert "Bad.kt" in out and ("mismatch" in out or "inference" in out)
bad.unlink()

client = project / "client/build.gradle.kts"
replace(client, "client.local", "shared.target")
out = run("jvm-duplicate", ":client:jar", failure=True)
assert "Duplicate Featured key 'shared.target'" in out and ":client:" in out and ":shared:" in out
replace(client, "shared.target", "client.local")
run("jvm-fixed", ":client:jar")

build = app / "build.gradle.kts"
for label, path, old, new, diagnostic in [
    ("bad-inspector", build, 'enableFor("qaDebug")', 'enableFor("debug")', "Unknown inspector variants"),
    ("bad-variant", build, 'defaultFor("prodDebug", 30)', 'defaultFor("debug", 30)', "Unknown target or variant"),
    ("bad-target", shared, 'target("iosArm64")', 'target("iosUnknown")', "Unknown target or variant"),
    ("force-default", build, 'defaultFor("qaDebug", 40)', 'defaultFor("qaDebug", 40)\n            forceFor("qaDebug", 1)',
     "Conflicting forceFor"),
    ("force-resolver", build, 'resolver(Resolver.RemoteRequired)', 'forceFor("qaDebug", true)', "Conflicting forceFor"),
    ("no-remote", build, 'remoteKey("on")', '// missing remote key', "requires Boolean and remoteKey"),
    ("bad-resolver", build, 'remoteKey("size")', 'remoteKey("size")\n            resolver(Resolver.AnyOf)',
     "requires Boolean and remoteKey"),
]:
    replace(path, old, new)
    out = run(label, ":app:generateConfigParamQaDebug", failure=True)
    assert diagnostic in out, out[-1200:]
    replace(path, new, old)

task = ":app:assembleQaDebug"
verify = ":app:verifyFeaturedKeysQaDebug"
generate = ":app:generateFeaturedInspectorQaDebug"
run("first", task)
out = run("warm", task)
assert "Reusing configuration cache" in out and verify + " UP-TO-DATE" in out
assert generate + " UP-TO-DATE" in out
body = project / "bridge/src/main/kotlin/qa/bridge/Model.kt"
replace(body, "41", "42")
out = run("body", task)
assert "Reusing configuration cache" in out and verify + " UP-TO-DATE" in out
assert generate + " UP-TO-DATE" in out
keys.unlink()
source, = (app / "build/generated").rglob("GeneratedFeaturedInspector.kt")
source.unlink()
out = run("cache", task)
assert verify + " FROM-CACHE" in out and generate + " FROM-CACHE" in out
assert '"bridge.badge"' in source.read_text()
bridge = project / "bridge/build.gradle.kts"
for label, path, old, new, left, right in [
    ("app-duplicate", build, "app.limit", "lib.count", ":app", ":library"),
    ("library-duplicate", bridge, "bridge.badge", "lib.entry", ":bridge", ":library"),
    ("binary-duplicate", build, "app.checkout", "binary.banner", ":app", ":binary"),
]:
    apk.unlink(missing_ok=True)
    replace(path, old, new)
    out = run(label, task, failure=True)
    message = next(line for line in out.splitlines() if "Duplicate Featured key" in line)
    assert new in message and left in message and right in message and not apk.exists(), message
    replace(path, new, old)
    run(label + "-fixed", task)
    assert apk.exists()

library = project / "library/featured.gradle.kts"
original = library.read_text()
identical = '    flags("BridgeFlags") { "badge"(key = "bridge.badge", default = false) }'
assert identical in bridge.read_text()
library.write_text(original.rstrip()[:-1] + identical + "\n}\n")
apk.unlink(missing_ok=True)
out = run("identical-duplicate", task, failure=True)
message = next(line for line in out.splitlines() if "Duplicate Featured key" in line)
assert "bridge.badge" in message and ":bridge" in message and ":library" in message and not apk.exists()
library.write_text(original)
run("identical-fixed", task)
assert apk.exists()

original = bridge.read_text()
bridge.write_text("\n".join(line for line in original.splitlines() if 'flags("BridgeFlags")' not in line) + "\n")
run("remove-last", task)
assert "bridge.badge=" not in keys.read_text()
assert "qa/bridge/BridgeFlags" not in groups.read_text()
assert '"bridge.badge"' not in source.read_text()
bridge.write_text(original)
run("restore", task)
assert "bridge.badge=" in keys.read_text()
assert "qa/bridge/BridgeFlags" in groups.read_text()
assert '"bridge.badge"' in source.read_text()
assert "JVM consumer: target=2, fixed=true, calls=1" in run("clean-repeat", "clean", *matrix, "--rerun-tasks")
bytecode("on")
verify_consumer_tests(project)
print("PASS", WORK)
