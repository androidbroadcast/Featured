"""Build isolated quick-start consumers and keep diagnostic evidence outside their work trees."""

import difflib
import hashlib
import json
import os
import re
import shlex
import shutil
import subprocess
import sys
import tempfile
import warnings
from contextlib import contextmanager
from pathlib import Path
from xml.etree import ElementTree
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[1]
CLI = ROOT / "scripts/verify-android-r8.py"
FIXTURE = ROOT / "integration/android-quick-start"
GROUP = "dev.androidbroadcast.featured"
PACKAGE = "example/checkout"
APK = "apk/release/Checkout-release-unsigned.apk"
AAB = "bundle/release/Checkout-release.aab"
ARTIFACTS = {APK: "classes.dex", AAB: "base/dex/classes.dex"}
REPORTS = ("configuration.txt", "mapping.txt", "usage.txt")
# Cached R8 reports can carry the source paths of a previous build.
GRADLE = ("./gradlew", "--no-daemon", "--no-build-cache", "--console=plain", "--max-workers=3")
GATE = "                if (values.isRestrictedEnabled()) showRestrictedCheckout()"
MAVEN_LOCAL = f'mavenLocal {{ content {{ includeGroupAndSubgroups("{GROUP}") }} }}'
EXCLUSIVE_LOCAL = f'''exclusiveContent {{
            forRepository {{ mavenLocal() }}
            filter {{ includeGroupAndSubgroups("{GROUP}") }}
        }}'''
DEFAULT_PROPERTIES_ABSENT = "Android R8 default-off: restricted and withoutIr are absent"
CHECK_DEFAULT_PROPERTIES = f"""gradle.lifecycle.beforeProject {{
    if (path == ":") {{
        for (name in listOf("restricted", "withoutIr")) {{
            check(!providers.gradleProperty(name).isPresent) {{
                "Android R8 default-off requires Gradle property '$name' to be absent"
            }}
        }}
        println("{DEFAULT_PROPERTIES_ABSENT}")
    }}
}}
"""


def require(condition, message):
    if not condition:
        raise RuntimeError(message)


def write_json(path, data):
    path.write_text(json.dumps(data, indent=2) + "\n")


def run(cwd, evidence, label, command, *, expected=0):
    command = [str(arg) for arg in command]
    (evidence / f"{label}.command").write_text(f"cd {shlex.quote(str(cwd))} && {shlex.join(command)}\n")
    stdout, stderr = (evidence / f"{label}.{stream}" for stream in ("stdout", "stderr"))
    print(f"{evidence.name}/{label}", flush=True)
    with stdout.open("w") as out, stderr.open("w") as err:
        try:
            status = subprocess.run(command, cwd=cwd, stdout=out, stderr=err).returncode
        except OSError as error:
            print(error, file=err)
            status = 127
    (evidence / f"{label}.rc").write_text(f"{status}\n")
    log = stdout.read_text(errors="replace"), stderr.read_text(errors="replace")
    require(status == expected, f"{stderr}: unexpected exit {status}\n{log[0][-2500:]}\n{log[1][-2500:]}")
    return log


def setup(project):
    shutil.copytree(FIXTURE, project, ignore=shutil.ignore_patterns(
        "build", ".gradle", ".idea", ".kotlin", "local.properties",
    ))
    shutil.copytree(ROOT / "gradle/wrapper", project / "gradle/wrapper")
    for name in ("gradlew", "gradlew.bat"):
        shutil.copy2(ROOT / name, project / name)
    settings = project / "settings.gradle.kts"
    text = settings.read_text()
    require(text.count(MAVEN_LOCAL) == 2 and "includeBuild" not in text,
            f"{settings}: expected mavenLocal in both repository blocks and no source substitution")
    settings.write_text(text.replace(MAVEN_LOCAL, EXCLUSIVE_LOCAL))


def generated(build, evidence, variant, effective, fixed):
    target = evidence / f"{variant}-CheckoutFlags.kt"
    shutil.copy2(build / f"generated/featured/{variant}/{PACKAGE}/CheckoutFlags.kt", target)
    text = target.read_text()
    param = re.findall(r'generatedParam<Boolean>\("checkout\.restricted", (.*?)\)', text)
    getter = re.findall(r'^.*fun ConfigReader\.isRestrictedEnabled\(\): Boolean = (.*)$', text, re.M)
    literal = "null" if fixed is None else str(fixed).lower()
    require(len(param) == 1 and re.fullmatch(
        rf"false, {str(effective).lower()}, null, Policy\.\w+, {literal}", param[0]
    ), f"{target}: unexpected restricted generatedParam {param}")
    require(getter == ["this[CheckoutFlags.restricted.parameter()]" if fixed is None else literal],
            f"{target}: unexpected restricted getter {getter}")


def check_debug_test(xml):
    try:
        suite = ElementTree.parse(xml).getroot()
    except ElementTree.ParseError as error:
        raise RuntimeError(f"{xml}: invalid JUnit XML: {error}") from error
    name = "readsDebugRestrictedDefaultWithoutOverride"
    cases = suite.findall(f"./testcase[@classname='example.checkout.CheckoutTest'][@name='{name}']")
    require(suite.tag == "testsuite" and len(cases) == 1, f"{xml}: expected exactly one {name} testcase")
    require(not any(child.tag in ("skipped", "failure", "error") for child in cases[0]),
            f"{xml}: {name} did not pass")


@contextmanager
def retain_reports(project, evidence, variant):
    build = project / "build"
    try:
        yield build
    finally:
        # Save only known diagnostic files, even if a Gradle invocation failed halfway through.
        paths = {f"{variant}-CheckoutFlags.kt": f"generated/featured/{variant}/{PACKAGE}/CheckoutFlags.kt"}
        if variant == "debug":
            paths["TEST-example.checkout.CheckoutTest.xml"] = "test-results/testDebugUnitTest/TEST-example.checkout.CheckoutTest.xml"
        else:
            paths.update({name: f"outputs/mapping/release/{name}" for name in REPORTS})
        for name, relative in paths.items():
            source = build / relative
            if source.is_file():
                shutil.copy2(source, evidence / name)
        if variant == "release":
            write_json(evidence / "artifacts.json", [
                {"path": str(file), "sha256": digest(file.read_bytes())}
                for name in ARTIFACTS if (file := build / "outputs" / name).is_file()
            ])


def digest(data):
    return hashlib.sha256(data).hexdigest()


def artifact_check(file, tool, expect, evidence, label, *, errors=()):
    stdout, stderr = run(ROOT, evidence, label,
                         [sys.executable, "-B", CLI, "--artifact", file, "--expect", expect, "--dexdump", tool],
                         expected=1 if errors else 0)
    if errors:
        require(all(fragment in stderr for fragment in errors) and not any(
            line.startswith("PASS ") for line in stdout.splitlines()
        ), f"{evidence}/{label}: wrong failure: {stdout}{stderr}")
    else:
        require(f"PASS {file} expected={expect.upper()}" in stdout.splitlines(),
                f"{evidence}/{label}: missing PASS")


def classpath(project, evidence, gradle, version):
    stdout, stderr = run(project, evidence, "classpath", [*gradle, "dependencies", "--configuration", "releaseRuntimeClasspath"])
    graph = [line for line in stdout.splitlines() if line.startswith(("+--- ", "\\--- ", "|    ", "     "))]
    text = "\n".join(graph) + "\n"
    (evidence / "releaseRuntimeClasspath.txt").write_text(text)
    require(f"{GROUP}:featured-core:{version}" in text and not any(
        word in stdout + stderr for word in ("FAILED", "featured-overrides", "featured-inspector", "featured-testing")
    ), f"{evidence}/classpath: expected core and no QA or unresolved dependencies")
    return text


# javap -c -p prints member declarations at two spaces and their Code bodies below them.
JAVAP_MEMBER = re.compile(r"(?=^ {2}\S.*;$)", re.M)
JAVAP_INVOKE = re.compile(r"^[ \t]*\d+: invoke\w+[ \t]+.*// (?:Interface)?Method ([\w/.$]+):", re.M)


def caller_methods(file, text, ir):
    for member in JAVAP_MEMBER.split(text):
        declaration, code_header, code = member.partition("\n    Code:\n")
        if not code_header:
            continue
        # Match invoked names, not declarations, and never merge instructions from different methods.
        calls = {name.rsplit(".", 1)[-1] for name in JAVAP_INVOKE.findall(code)}
        if "isNewCheckoutEnabled" not in calls:
            continue
        location = f"{file}: {declaration.strip()}"
        require(("isRestrictedEnabled" in calls) == (not ir), f"{location}: wrong restricted getter call for IR={ir}")
        if not ir:
            require(calls & {"showRestrictedCheckout", "access$showRestrictedCheckout"},
                    f"{location}: missing pre-R8 invoke of the guarded function or its access bridge")
        yield location


def check_caller(project, build, evidence, ir):
    classes = sorted((build / "intermediates/built_in_kotlinc/release").rglob("MainActivity*.class"))
    require(classes, f"{build}: missing MainActivity classes before R8")
    callers = []
    for index, file in enumerate(classes):
        text, _ = run(project, evidence, f"javap-{index}-{file.stem}", ["javap", "-c", "-p", file])
        callers.extend(caller_methods(file, text, ir))
    require(len(callers) == 1, f"{project}: expected one actual dynamic getter caller, got {callers}")
    (evidence / "caller.txt").write_text(f"{callers[0]} (IR {'enabled' if ir else 'disabled'})\n")


def release(project, evidence, gradle, tool, version, *, ir, on, leak=False):
    with retain_reports(project, evidence, "release") as build:
        graph = classpath(project, evidence, gradle, version)
        stdout, stderr = run(project, evidence, "release", [*gradle, "assembleRelease", "bundleRelease"])
        if evidence.name == "default-off":
            require(DEFAULT_PROPERTIES_ABSENT in stdout.splitlines(),
                    f"{evidence}/release.stdout: missing default-off property check")
        require(re.search(r"^> Task :minifyReleaseWithR8$", stdout, re.M),
                f"{evidence}/release.stdout: minifyReleaseWithR8 did not run")
        require("Featured IR disabled" not in stdout + stderr or not ir, f"{evidence}: unexpected IR fallback")
        generated(build, evidence, "release", False, on)
        check_caller(project, build, evidence, ir)
        rules = build / "outputs/mapping/release"
        config = (rules / "configuration.txt").read_text()
        require(re.search(r"^# .* is Android Gradle plugin .*proguard-android-optimize\.txt", config, re.M),
                f"{rules}: missing AGP optimization rules source")
        require(all((rules / name).is_file() for name in REPORTS), f"{rules}: missing R8 reports")
        for relative in ARTIFACTS:
            file = build / "outputs" / relative
            # The leaked marker deliberately fails OFF, but must first pass ON with the control present.
            if leak:
                artifact_check(file, tool, "on", evidence, f"{file.suffix[1:]}-positive")
            artifact_check(file, tool, "on" if on else "off", evidence, file.suffix[1:],
                           errors=("unexpected guarded load", f"{file}!/") if leak else ())
        return graph, config


def compare(out, label, off, on):
    diff = "".join(difflib.unified_diff(off.splitlines(keepends=True), on.splitlines(keepends=True), "OFF", "ON"))
    (out / f"{label}.diff").write_text(diff)
    require(off == on, f"{out}/{label}.diff: OFF/ON differ")


def zip_probe(path, inputs):
    with warnings.catch_warnings(), ZipFile(path, "w") as archive:
        warnings.filterwarnings("ignore", message="Duplicate name:.*", category=UserWarning)
        for name, dex in inputs:
            archive.writestr(name, dex)
    with ZipFile(path) as archive:
        observed = [(item.filename, digest(archive.read(item))) for item in archive.infolist()]
    expected = [(name, digest(dex)) for name, dex in inputs]
    require(observed == expected, f"{path}: probe ZIP order or bytes differ from inputs")
    return observed


def negative_zips(work, out, tool):
    out.mkdir()
    probes = work / "probes"
    probes.mkdir()
    fixtures = {}
    for relative, primary in ARTIFACTS.items():
        off, on = [work / mode / "build/outputs" / relative for mode in ("no-ir-off", "no-ir-on")]
        # The real OFF and ON artifacts already passed; verify the exact primary DEX inputs independently.
        with ZipFile(off) as archive:
            off_dex = archive.read(primary)
        with ZipFile(on) as archive:
            on_dex = archive.read(primary)
        suffix = off.suffix
        kind = suffix[1:]
        late = "classes2.dex" if kind == "apk" else "other/dex/classes.dex"
        for name, dex, expect in (("primary-off", off_dex, "off"), ("primary-on", on_dex, "on")):
            file = probes / (name + suffix)
            fixtures[file.name] = zip_probe(file, [(primary, dex)])
            write_json(out / "zip-entries.json", fixtures)
            artifact_check(file, tool, expect, out, f"{name}-{kind}")
        cases = {
            "duplicate": ([(primary, on_dex), (primary, off_dex)], (f"duplicate DEX path {primary}",)),
            "late": ([(primary, off_dex), (late, on_dex)], ("unexpected guarded load", f"!/{late} (expected OFF)")),
            "no-dex": ([("README.txt", b"no code")], (f"missing primary DEX {primary}",)),
            "empty": ([(primary, b"")], (f"!/{primary}: empty DEX",)),
            "broken": ([(primary, off_dex), (late, b"dex\n035\0truncated")], (f"!/{late}: dexdump failed",)),
        }
        if kind == "aab":
            cases["no-base"] = ([(late, off_dex)], (f"missing primary DEX {primary}",))
        for name, (inputs, errors) in cases.items():
            file = probes / (name + suffix)
            fixtures[file.name] = zip_probe(file, inputs)
            write_json(out / "zip-entries.json", fixtures)
            artifact_check(file, tool, "off", out, f"{name}-{kind}", errors=errors)
        missing = probes / f"missing{suffix}"
        artifact_check(missing, tool, "off", out, f"missing-{kind}", errors=(str(missing), "No such file"))
        artifact_check(on, tool, "off", out, f"on-as-off-{kind}", errors=("unexpected guarded load", f"{on}!/"))
        artifact_check(off, tool, "on", out, f"off-as-on-{kind}", errors=(str(off), "missing guarded load"))


def verify_local_publications(repo):
    props = (ROOT / "gradle.properties").read_text()
    versions = re.findall(r"^VERSION_NAME=(\S+)$", props, re.M)
    require(len(versions) == 1, "Expected one VERSION_NAME in gradle.properties")
    version = versions[0]
    coordinates = [(GROUP, f"featured-{artifact}") for artifact in ("core", "testing", "overrides", "compiler-plugin")]
    marker = f"{GROUP}.application"
    coordinates.append((marker, f"{marker}.gradle.plugin"))
    for group, artifact in coordinates:
        pom = repo / group.replace(".", "/") / artifact / version / f"{artifact}-{version}.pom"
        require(pom.is_file(), f"missing local publication: {pom}")
    for name, tokens in {
        "settings.gradle.kts": (f'id("{marker}") version "{version}"',),
        "build.gradle.kts": tuple(f'"{GROUP}:featured-{artifact}:{version}"' for artifact in ("core", "testing")),
    }.items():
        require(all(token in (FIXTURE / name).read_text() for token in tokens), f"{FIXTURE / name}: should use {version}")
    return version


def run_matrix(repo, out, tool):
    require(not out.is_relative_to(repo) and not repo.is_relative_to(out), "Evidence and Maven Local must not overlap")
    out.mkdir(parents=True, exist_ok=True)
    require(not any(out.iterdir()), f"{out}: use an empty evidence directory")
    version = verify_local_publications(repo)
    for name in ("restricted", "withoutIr"):
        require(f"ORG_GRADLE_PROJECT_{name}" not in os.environ, f"unset ORG_GRADLE_PROJECT_{name} before the matrix")
    os.environ["LC_ALL"] = "C"  # Stable tool diagnostics and bytecode output.
    gradle = [*GRADLE, f"-Dmaven.repo.local={repo}"]
    write_json(out / "versions.json", {
        "featured": version, "python": sys.version, "dexdump": str(tool),
        "wrapper": (ROOT / "gradle/wrapper/gradle-wrapper.properties").read_text(),
    })
    run(ROOT, out, "java", ["java", "-version"])
    run(ROOT, out, "javap", ["javap", "-version"])
    # dexdump has no version switch. Android's installation metadata records its Build Tools revision.
    metadata = tool.parent / "source.properties"
    if metadata.is_file():
        shutil.copy2(metadata, out / "dexdump-source.properties")

    with tempfile.TemporaryDirectory(prefix="featured-android-r8-") as temp:
        work = Path(temp).resolve()

        def scenario(label):
            project, evidence = work / label, out / label
            evidence.mkdir()
            setup(project)
            shutil.copy2(project / "settings.gradle.kts", evidence / "settings.gradle.kts")
            return project, evidence

        project, evidence = scenario("debug")
        run(project, evidence, "gradle-version", [*gradle, "--version"])
        with retain_reports(project, evidence, "debug") as build:
            run(project, evidence, "debug", [*gradle, "testDebugUnitTest"])
            generated(build, evidence, "debug", True, None)
            xml = build / "test-results/testDebugUnitTest/TEST-example.checkout.CheckoutTest.xml"
            check_debug_test(xml)

        project, evidence = scenario("default-off")
        # Ask Gradle for effective presence, without logging any property values or listing other properties.
        guard = evidence / "check-default-properties.init.gradle.kts"
        guard.write_text(CHECK_DEFAULT_PROPERTIES)
        release(project, evidence, [*gradle, "--init-script", guard], tool, version, ir=True, on=False)
        artifact_check(project / "build/outputs" / APK, tool, "on", evidence, "apk-as-on",
                       errors=("missing guarded load", "classes.dex"))
        stdout, stderr = run(project, evidence, "invalid-property", [*gradle, "-Prestricted=invalid", "assembleRelease"],
                             expected=1)
        require("restricted must be true or false (-Prestricted=true|false)" in stdout + stderr,
                f"{evidence}: unexpected reason for invalid property failure")

        for ir, mode in ((False, "no-ir"), (True, "ir")):
            graphs, configs = [], []
            for on in (False, True):
                project, evidence = scenario(f"{mode}-{'on' if on else 'off'}")
                properties = [f"-Prestricted={str(on).lower()}"] + ([] if ir else ["-PwithoutIr"])
                graph, config = release(project, evidence, [*gradle, *properties], tool, version, ir=ir, on=on)
                graphs.append(graph)
                configs.append(config.replace(str(project) + "/", "<PROJECT>/"))
            compare(out, f"{mode}-classpath", *graphs)
            compare(out, f"{mode}-r8-configuration", *configs)

        project, evidence = scenario("leak-off")
        activity = project / f"src/main/kotlin/{PACKAGE}/MainActivity.kt"
        original = activity.read_bytes()
        text = original.decode("utf-8")
        require(text.count(GATE) == 1, f"{activity}: expected one injection point")
        off_gradle = [*gradle, "-Prestricted=false", "-PwithoutIr"]
        try:
            activity.write_text(text.replace(GATE, GATE + "\n                showRestrictedCheckout()"), encoding="utf-8")
            shutil.copy2(activity, evidence / activity.name)
            release(project, evidence, off_gradle, tool, version, ir=False, on=False, leak=True)
        finally:
            activity.write_bytes(original)

        # Rebuild the formerly leaking project from restored source, not a pre-injection artifact.
        restored = out / "restored-off"
        restored.mkdir()
        shutil.copy2(activity, restored / activity.name)
        run(project, restored, "clean", [*off_gradle, "clean"])
        require(not (project / "build/outputs").exists(), f"{project}: clean left previous build outputs")
        release(project, restored, off_gradle, tool, version, ir=False, on=False)
        negative_zips(work, out / "negative-zips", tool)
    print(f"PASS Android R8 matrix; evidence: {out}")
