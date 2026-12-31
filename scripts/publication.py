"""The complete Featured 2.0 publication set, shared by staging, release and verification."""

from collections import Counter
import hashlib
import json
from pathlib import Path
import re
import xml.etree.ElementTree as ET

from candidate_version import GROUP

KMP = {"featured-core", "featured-compose", "featured-testing", "featured-overrides", "featured-inspector"}
TARGETS = {"android": "aar", "jvm": "jar", "iosarm64": "klib", "iossimulatorarm64": "klib"}
LIBRARIES = KMP | {"featured-firebase-provider", "featured-testing-junit4"}
BOM = "featured-bom"
PLUGIN_IDS = (GROUP, GROUP + ".application")
MARKERS = {(plugin, plugin + ".gradle.plugin") for plugin in PLUGIN_IDS}
PLATFORMS = {f"{name}-{target}": name for name in KMP for target in TARGETS}
BINARIES = {
    **dict.fromkeys(KMP | {"featured-gradle-plugin", "featured-compiler-plugin", "featured-testing-junit4"}, "jar"),
    "featured-firebase-provider": "aar",
    **{name: TARGETS[name.rsplit("-", 1)[1]] for name in PLATFORMS},
}
COORDINATES = {(GROUP, name) for name in [BOM, *BINARIES]} | MARKERS

# Only these projects may contribute publications. Do not select a root aggregate task.
KMP_PUBLICATIONS = ("Android", "IosArm64", "IosSimulatorArm64", "Jvm", "KotlinMultiplatform")
PROJECTS = {
    "core": KMP_PUBLICATIONS,
    "featured-bom": ("Maven",),
    "featured-compiler-plugin": ("Maven",),
    "featured-compose": KMP_PUBLICATIONS,
    "featured-gradle-plugin": ("PluginMaven", "FeaturedPluginMarkerMaven", "FeaturedApplicationPluginMarkerMaven"),
    "featured-inspector": KMP_PUBLICATIONS,
    "featured-overrides": KMP_PUBLICATIONS,
    "featured-testing": KMP_PUBLICATIONS,
    "featured-testing-junit4": ("Maven",),
    "providers:firebase": ("Maven",),
}


def check(condition, message):
    if not condition:
        raise ValueError(message)


def verify_graph(output):
    """Check actual Central leaf tasks, including the included plugin build."""
    tasks = Counter(re.findall(r"^(:\S*:publish\w+PublicationToMavenCentralRepository)[ \t]+SKIPPED[ \t]*$",
                               output, flags=re.MULTILINE))
    expected = Counter(f":{project}:publish{name}PublicationToMavenCentralRepository"
                       for project, publications in PROJECTS.items() for name in publications)
    check(tasks == expected, f"Unexpected Central tasks: {tasks - expected}, missing: {expected - tasks}")
    print(f"PASS Central task graph: {len(tasks)} publications from {len(PROJECTS)} projects", flush=True)


def check_inventory(repo, version):
    """An isolated stage must not include extra projects, versions or orphan binaries."""
    expected = {Path(*group.split("."), module, version) for group, module in COORDINATES}
    actual = set()
    for path in repo.rglob("*"):
        if not path.is_file() or path.name.startswith("maven-metadata-"):
            continue
        directory = path.parent.relative_to(repo)
        actual.add(directory)
        prefix = f"{path.parent.parent.name}-{version}"
        check(path.name.startswith((prefix + ".", prefix + "-")), f"Unexpected file: {path}")
    check(actual == expected, f"Unexpected coordinates: {actual - expected}, missing: {expected - actual}")


def check_dependency(owner, group, name, version, expected):
    if group == GROUP or group.startswith(GROUP + "."):
        check((group, name) in COORDINATES, f"Unsupported dependency: {owner} -> {group}:{name}")
        check(version == expected, f"Stale dependency: {owner} -> {name}:{version}, expected {expected}")
    check(name != "kotlin-reflect", f"Unexpected kotlin-reflect dependency: {owner}")


def check_bom(entries, owner):
    expected = sorted((GROUP, name) for name in LIBRARIES)
    check(sorted(entries) == expected, f"Wrong {owner} BOM entries: {entries}, expected {expected}")


def check_pom(path, group, module, version):
    root = ET.parse(path).getroot()
    for element in root.iter():
        element.tag = element.tag.rsplit("}", 1)[-1]
    expected = (group, module, version)
    coordinates = tuple(root.findtext(key) for key in ("groupId", "artifactId", "version"))
    check(coordinates == expected, f"Expected {expected}, found {coordinates}")
    for dependency in root.findall(".//dependency") + root.findall("parent"):
        check_dependency(module, dependency.findtext("groupId", ""), dependency.findtext("artifactId"),
                         dependency.findtext("version"), version)
    if module == BOM:
        check_bom([(d.findtext("groupId"), d.findtext("artifactId"))
                   for d in root.findall("dependencyManagement/dependencies/dependency")], "Maven")
    if (group, module) in MARKERS:
        coordinates = [tuple(d.findtext(key) for key in ("groupId", "artifactId", "version"))
                       for d in root.findall("dependencies/dependency")]
        check(coordinates == [(GROUP, "featured-gradle-plugin", version)],
              f"Unexpected implementation coordinates for {group}: {coordinates}")


def check_metadata(path, module, version):
    metadata = json.loads(path.read_text())
    owner = PLATFORMS.get(module, module)

    def verify_link(link, target):
        check((link["group"], link["module"], link["version"]) == (GROUP, target, version),
              f"Invalid metadata reference from {module}: {link}")
        if target != module:
            url = f"../../{target}/{version}/{target}-{version}.module"
            check(link.get("url") == url, f"Invalid metadata URL from {module}: {link}")
        else:
            check("url" not in link, f"Unexpected metadata redirect from {module}: {link}")

    verify_link(metadata["component"], owner)
    links = set()
    files = set()
    variants = metadata["variants"]
    check(variants, f"No variants for {module}")
    if module == BOM:
        check({v["name"] for v in variants} == {"apiElements", "runtimeElements"}, "Missing Gradle BOM variants")
    for variant in variants:
        if "available-at" in variant:
            link = variant["available-at"]
            verify_link(link, link["module"])
            links.add(link["module"])
        constraints = variant.get("dependencyConstraints", [])
        if module == BOM:
            check_bom([(d["group"], d["module"]) for d in constraints], variant["name"])
        for dep in [*variant.get("dependencies", []), *constraints]:
            check_dependency(module, dep["group"], dep["module"], dep.get("version", {}).get("requires"), version)
        for file in variant.get("files", []):
            name = file["url"]
            check(name == Path(name).name and name.startswith(f"{module}-{version}"), f"Invalid file: {name}")
            artifact = path.parent / name
            check(artifact.stat().st_size == file["size"] and
                  hashlib.sha512(artifact.read_bytes()).hexdigest() == file["sha512"],
                  f"Artifact does not match Gradle metadata: {artifact}")
            files.add(name)
    expected_links = {f"{module}-{target}" for target in TARGETS} if module in KMP else set()
    check(links == expected_links, f"Wrong {module} platform links: {links}, expected {expected_links}")
    if module in BINARIES:
        check(f"{module}-{version}.{BINARIES[module]}" in files, f"Missing {module} binary in Gradle metadata")
