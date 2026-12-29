#!/usr/bin/env python3
"""Check the real Checkout lab outputs after assembly. See sample/README.md."""

import argparse
import base64
import re
import subprocess
from pathlib import Path
from zipfile import ZipFile

from android_dex import dex_instructions, find_dexdump

SAMPLE = Path(__file__).resolve().parents[1] / "sample"
EXPERIMENTS = {"checkout.enabled", "checkout.restricted", "ui.compact"}
KEYS = EXPERIMENTS | {"promo.banner", "checkout.limit", "checkout.timeout", "checkout.factor", "checkout.title"}
EXPERIMENT_UI = {"New checkout", "Restricted preview", "FEATURED   /   CHECKOUT", "new-checkout"}
CONTROL_UI = {"Classic checkout", "Standard access", "FEATURED   /   2.0", "classic-checkout", "Free shipping"}
TOOLS = {"Inspect feature flags", "Close inspector", "Search flags", "Flag details",
         "Overrides only", "Edit override", "Reset all", "Reset simulation", "Review import",
         "Undo last edit", "Preview report", "Capture A", "Capture B"}
QA_PACKAGES = {"dev.androidbroadcast.featured." + name for name in ("inspector", "overrides", "testing")}


def require(condition, message):
    if not condition:
        raise RuntimeError(message)


def verify_policy(build, output, debug, schema=None):
    root = build / "featured"
    rows = (root / (schema or output) / "schema.txt").read_text().splitlines()
    keys = [base64.urlsafe_b64decode(row.split("|")[3] + "===").decode() for row in rows if not row.startswith("cfg1|")]
    require(sorted(keys) == sorted(KEYS), f"{output}: unexpected or duplicate keys {keys}")
    profile = "debug" if debug else "release"
    header, *decisions = (root / output / "policy.txt").read_text().splitlines()
    require(header.endswith(" / " + profile), f"{output}: incorrect profile {header}")
    expected = {f"[{key}] {'DYNAMIC' if debug else 'OFF'} " for key in EXPERIMENTS}
    expected.add("[promo.banner] DYNAMIC remote(promo,")
    require(len(decisions) == len(expected) and all(any(e in line for line in decisions) for e in expected),
            f"{output}: unexpected decisions {decisions}")


def compare_outputs(module, before, after):
    root = SAMPLE.parent
    subprocess.run([str(root / "gradlew"), f":sample:{module}:compareFeaturedPolicies",
                    f"-Pfeatured.before=build/featured/{before}/policy.json",
                    f"-Pfeatured.after=build/featured/{after}/policy.json"], cwd=root, check=True)
    header, target, *rows = (SAMPLE / module / "build/featured/comparison.txt").read_text().splitlines()
    require(f" / {before} / debug" in header and f" / {after} / release" in target, "Wrong outputs")
    for key in EXPERIMENTS:
        require(any(row.startswith(f'CHANGED "{key}"') and "dynamic()" in row and "force(false)" in row
                    and "[profile]" in row for row in rows), f"Missing change for {key}")
    require(any(row.startswith('UNCHANGED "promo.banner"') and "dynamic()" in row and "[base]" in row
                for row in rows), "Unexpected change to the rollout")


def verify_code(label, code, debug, native=False, ui_only=False):
    def contains(text):
        return text.encode() in code or (native and text.encode("utf-16le") in code)

    missing = {s for s in CONTROL_UI if not contains(s)}
    require(not missing, f"{label}: missing control code {missing}")
    for text in EXPERIMENT_UI | (set() if ui_only else TOOLS):
        require(contains(text) == debug, f"{label}: unexpected presence or absence of {text!r}")
    if not debug:
        for marker in ("bench.tracing", "bench/tracing", "ReadTrace", "sample1in100"):
            require(not contains(marker), f"{label}: leaked tracing experiment {marker}")
        for package in QA_PACKAGES:
            require(not contains(package) and not contains(package.replace(".", "/")), f"{label}: leaked {package}")


def check_android():
    compare_outputs("android-app", "debug", "release")
    build = SAMPLE / "android-app/build"
    outputs = build / "outputs"
    tool = find_dexdump()
    for mode in ("debug", "release"):
        verify_policy(build, mode, mode == "debug")
    for name in ("apk/debug/android-app-debug.apk", "apk/release/android-app-release-unsigned.apk",
                 "bundle/release/android-app-release.aab"):
        debug = "debug" in name
        # Keep the sample's existing assertions over instruction text, not the string pool.
        loads = (line for _, lines in dex_instructions(outputs / name, tool, lambda line: b"const-string" in line)
                 for line in lines)
        verify_code(name, b"\n".join(loads), debug)
        print(f"PASS {name} (DEX string loads)")
    mapping = (outputs / "mapping/release/mapping.txt").read_text()
    for package in QA_PACKAGES:
        require(package not in mapping, f"Unexpected R8 input {package}")


def check_desktop():
    compare_outputs("desktop", "jvmLocal", "jvmDistribution")
    build = SAMPLE / "desktop/build"
    verify_policy(build, "jvmLocal", True, "jvmDebug")
    verify_policy(build, "jvmDistribution", False, "jvm")
    # Positive control in the actual producer JARs, before ProGuard inlines into SampleAppKt.
    classes = []
    for module in ("shared", "feature-checkout", "feature-ui"):
        with ZipFile(SAMPLE / module / "build/libs" / f"{module}-jvm.jar") as jar:
            classes.extend(jar.read(n) for n in jar.namelist() if n.endswith(".class"))
    verify_code("JVM libraries", b"".join(classes), True, ui_only=True)
    jars = list((build / "compose/jars").glob("*-release.jar"))
    require(len(jars) == 1, f"Expected one optimized Desktop JAR, found {jars}")
    with ZipFile(jars[0]) as jar:
        require(b"Main-Class: dev.androidbroadcast.featured.MainDesktop" in jar.read("META-INF/MANIFEST.MF"),
                "Incorrect release entry point")
        classes = [n for n in jar.namelist() if n.endswith(".class")]
        verify_code(jars[0], b"".join(jar.read(n) for n in classes), False)
    # ProGuard can leave a getter in its library or inline it into a Compose lambda.
    product = [n[:-6].replace("/", ".") for n in classes if n.startswith("dev/androidbroadcast/featured/")]
    disassembly = subprocess.check_output(["javap", "-c", "-p", "-classpath", jars[0], *product])
    loads = b"\n".join(line for line in disassembly.splitlines() if b"// String " in line)
    verify_code("Desktop bytecode", loads, False)
    require(not re.search(rb"invoke\w+ .*\.is(NewCheckout|Restricted|CompactHeader)Enabled:", disassembly),
            "An experimental getter call survived in the Desktop distribution")
    print(f"PASS {jars[0].name} (ProGuard, JVM bytecode)")


def check_swift_api(framework, debug):
    # Kotlin opt-in does not restrict Swift. Check the actual exported surface on both targets.
    header = (framework.parent / "Headers/FeaturedSampleApp.h").read_text()
    require('swift_name("isNewCheckoutEnabled(_:)")' in header, f"{framework}: missing Boolean getter")
    require(('swift_name("DebugViewControllerKt")' in header) == debug, f"{framework}: incorrect UI entry points")
    fields = [line for line in header.splitlines() if 'swift_name("newCheckout")' in line]
    require(len(fields) == 1 and "FeatureFlag *newCheckout" in fields[0], f"{framework}: unexpected exports {fields}")
    for name in ("generatedParam", "parameter(", "parameters(", "inspectAll(", "observeInspections(",
                 "FeaturedOverrides", "FileOverrideStorage", "GeneratedInspectorGroups", "resolverPolicy(",
                 "InspectorDeclaration", "generatedInspectorDeclarations(", "resetOverrides("):
        require(name not in header, f"{framework}: unexpected Swift export {name}")


def check_apple_klibs():
    # The host and the inspector can bring different versions of the same KLIB.
    # Compile their combined QA graph, not just the published libraries.
    targets = {"iosSimulatorArm64": "ios_simulator_arm64", "iosArm64": "ios_arm64"}
    compilations = ("featuredDebugFrameworkQa", "featuredDebugFrameworkPolicy", "featuredReleaseFrameworkPolicy")
    tasks = [f":sample:ios-app:compile{unit[0].upper() + unit[1:]}Kotlin{target[0].upper() + target[1:]}"
             for target in targets for unit in compilations]
    subprocess.run([str(SAMPLE.parent / "gradlew"), *tasks], cwd=SAMPLE.parent, check=True)
    build = SAMPLE / "ios-app/build"
    for target, native in targets.items():
        for unit in ("main", "featuredDebugFrameworkQaInspectorCatalog", *compilations):
            directory = build / "classes/kotlin" / target / unit / "klib"
            manifests = list(directory.glob("*/default/manifest"))
            require(len(manifests) == 1, f"Expected one compiled KLIB in {directory}, found {manifests}")
            manifest = manifests[0].read_text().splitlines()
            require(f"native_targets={native}" in manifest, f"Wrong target in {directory}")
            dependencies = next(line for line in manifest if line.startswith("depends="))
            if unit == "featuredDebugFrameworkQaInspectorCatalog":
                require("featured-inspector" in dependencies, f"Missing Inspector in {directory}")
                require(dependencies.count("kotlinx-serialization-core") == 1,
                        f"Expected a single Serialization runtime in {directory}")
            if unit in ("main", "featuredReleaseFrameworkPolicy"):
                for module in ("featured-inspector", "featured-overrides", "featured-testing"):
                    require(module not in dependencies, f"{directory} depends on {module}")
        for mode in ("Debug", "Release"):
            verify_policy(build, target + mode + "Framework", mode == "Debug")
        print(f"PASS {target} QA and policy KLIBs, main dependencies and policy reports")
    compare_outputs("ios-app", "iosSimulatorArm64DebugFramework", "iosSimulatorArm64ReleaseFramework")


def check_apple(products):
    compare_outputs("ios-app", "iosSimulatorArm64DebugFramework", "iosSimulatorArm64ReleaseFramework")
    build = SAMPLE / "ios-app/build"
    for target, sdk, mode in (("iosSimulatorArm64", "iphonesimulator", "Debug"),
                              ("iosSimulatorArm64", "iphonesimulator", "Release"),
                              ("iosArm64", "iphoneos", "Release")):
        debug = mode == "Debug"
        verify_policy(build, target + mode + "Framework", debug)
        framework = build / "bin" / target / f"{mode.lower()}Framework/FeaturedSampleApp.framework/FeaturedSampleApp"
        check_swift_api(framework, debug)
        app = products / f"{mode}-{sdk}/Featured.app"
        binary = app / ("Featured.debug.dylib" if debug and (app / "Featured.debug.dylib").exists() else "Featured")
        for path in (framework, binary):
            verify_code(path, path.read_bytes(), debug, native=True)
        if not debug:
            # Static frameworks still have Mach-O relocations. Swift exports may keep Objective-C
            # bridges by name, so check branch targets to the Kotlin implementations.
            with subprocess.Popen(["xcrun", "llvm-objdump", "-r", "-j", "__text", framework],
                                  stdout=subprocess.PIPE) as dump:
                calls = [line for line in dump.stdout
                         if b"ARM64_RELOC_BRANCH26" in line and b"_kfun:dev.androidbroadcast.featured.sample." in line]
                require(dump.wait() == 0, f"Cannot disassemble {framework}")
            getters = set(re.findall(rb"#(is\w+Enabled)__at__", b"".join(calls)))
            require(getters == {b"isPromoBannerEnabled"}, f"{target}: unexpected Kotlin getter calls {getters}")
        print(f"PASS {mode}-{sdk} (Kotlin/Native framework and linked app)")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    apple = parser.add_mutually_exclusive_group()
    apple.add_argument("--apple-products", type=Path, help="Check iOS only, using Xcode's Build/Products directory")
    apple.add_argument("--apple-klibs", action="store_true", help="Compile iOS QA and policy KLIBs without running Xcode")
    args = parser.parse_args()
    if args.apple_products:
        check_apple(args.apple_products)
    elif args.apple_klibs:
        check_apple_klibs()
    else:
        check_android()
        check_desktop()
