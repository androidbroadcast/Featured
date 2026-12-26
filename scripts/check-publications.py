#!/usr/bin/env python3
"""Check all alpha publication coordinates in a Maven Local repository, without network access."""
import argparse
import io
import json
from pathlib import Path
import xml.etree.ElementTree as ET
import zipfile

from candidate_version import GROUP, read_version

VERSION = read_version(Path(__file__).resolve().parents[1])
MULTIPLATFORM = {"featured-core", "featured-compose", "featured-testing", "featured-overrides"}
TARGETS = {"android": "aar", "jvm": "jar", "iosarm64": "klib", "iossimulatorarm64": "klib"}
PLUGINS = {"featured-gradle-plugin", "featured-compiler-plugin"}
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--repo", type=Path, default=Path.home() / ".m2/repository")
parser.add_argument("--include-inspector", action="store_true", help="require the inspector and its BOM entry")
args = parser.parse_args()
repo = args.repo.expanduser().resolve()


def check(condition, message):
    if not condition:
        raise ValueError(message)


def artifact(module, extension, group=GROUP):
    root = repo.joinpath(*group.split("."), module, VERSION)
    path = root / f"{module}-{VERSION}.{extension}"
    check(path.is_file() and path.stat().st_size, f"Missing or empty artifact: {path}")
    return path


def pom(module, group=GROUP):
    root = ET.parse(artifact(module, "pom", group)).getroot()
    for element in root.iter():
        element.tag = element.tag.rsplit("}", 1)[-1]
    expected = (group, module, VERSION)
    coordinates = tuple(root.findtext(key) for key in ("groupId", "artifactId", "version"))
    check(coordinates == expected, f"Expected {expected}, found {coordinates}")
    for dependency in root.findall(".//dependency"):
        name = dependency.findtext("artifactId")
        if dependency.findtext("groupId") == GROUP:
            check(dependency.findtext("version") == VERSION, f"{module} references stale {name}")
            check("legacy" not in name, f"Unexpected dependency {module} -> {name}")
        check(name != "kotlin-reflect", f"Unexpected kotlin-reflect dependency: {module}")
    return root


def inspect_classes(archive, module):
    prefix = "dev/androidbroadcast/featured/"
    own = [entry for entry in archive.namelist() if entry.startswith(prefix) and entry.endswith(".class")]
    check(own, f"Missing Featured classes in {module}")
    for name in own:
        code = archive.read(name)
        for marker in (b"java/lang/reflect/", b"kotlin/reflect/full/", b"kotlin/reflect/jvm/",
                       b"getDeclaredField", b"getDeclaredMethod", b"forName"):
            check(marker not in code, f"Review reflection reference {name}: {marker!r}")
        if module.startswith("featured-core-"):
            check(not name.startswith((prefix + "testing/", prefix + "overrides/")), name)
            check(b"resetOverride" not in code, f"Unexpected QA API in {name}")


bom = pom("featured-bom")
managed = {dep.findtext("artifactId") for dep in bom.findall("dependencyManagement/dependencies/dependency")}
# The inspector is mandatory when requested, even if its BOM entry is missing.
if args.include_inspector or "featured-inspector" in managed:
    MULTIPLATFORM.add("featured-inspector")
libraries = MULTIPLATFORM | {"featured-firebase-provider", "featured-testing-junit4"}
check(managed == libraries, f"BOM entries differ: {managed ^ libraries}")

modules = {name: "jar" for name in MULTIPLATFORM | PLUGINS | {"featured-testing-junit4"}}
modules["featured-firebase-provider"] = "aar"
for name in MULTIPLATFORM:
    for target, ext in TARGETS.items():
        modules[f"{name}-{target}"] = ext

for module, extension in sorted(modules.items()):
    pom(module)
    path = artifact(module, extension)
    metadata = json.loads(artifact(module, "module").read_text())
    variants = metadata["variants"]
    if module in MULTIPLATFORM:
        links = [variant["available-at"] for variant in variants if "available-at" in variant]
        check({link["module"] for link in links} == {f"{module}-{target}" for target in TARGETS}, module)
        check(all(link["version"] == VERSION and link["group"] == GROUP for link in links), module)
    if extension == "aar":
        with zipfile.ZipFile(path) as aar:
            properties = aar.read("META-INF/com/android/build/gradle/aar-metadata.properties").splitlines()
            sdk = 37 if module == "featured-inspector-android" else 36
            check(f"minCompileSdk={sdk}".encode() in properties, f"Unexpected Android SDK metadata: {module}")
            with zipfile.ZipFile(io.BytesIO(aar.read("classes.jar"))) as classes:
                inspect_classes(classes, module)
    elif module.endswith("-jvm") or module == "featured-testing-junit4":
        with zipfile.ZipFile(path) as classes:
            inspect_classes(classes, module)
    print(f"OK {module} ({extension})")

with zipfile.ZipFile(artifact("featured-gradle-plugin", "jar")) as plugin:
    check(plugin.read("dev/androidbroadcast/featured/version.txt").decode().strip() == VERSION, "Plugin version")
    for plugin_id in (GROUP, GROUP + ".application"):
        marker = pom(plugin_id + ".gradle.plugin", plugin_id)
        dependencies = marker.findall("dependencies/dependency")
        coordinates = [
            tuple(dependency.findtext(key) for key in ("groupId", "artifactId", "version"))
            for dependency in dependencies
        ]
        check(coordinates == [(GROUP, "featured-gradle-plugin", VERSION)],
              f"Unexpected implementation coordinates for {plugin_id}: {coordinates}")
        check(f"META-INF/gradle-plugins/{plugin_id}.properties" in plugin.namelist(), plugin_id)
with zipfile.ZipFile(artifact("featured-compiler-plugin", "jar")) as plugin:
    service = plugin.read("META-INF/services/org.jetbrains.kotlin.compiler.plugin.CompilerPluginRegistrar")
    check(GROUP.encode() + b".compiler.FeaturedRegistrar" in service, "Compiler plugin service")

print(f"PASS {len(modules) + 3} publications including the BOM and both plugin markers at {VERSION}")
