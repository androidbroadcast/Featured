#!/usr/bin/env python3
"""Check the complete Featured 2.0 bundle in an isolated Maven repository, without network access."""
import argparse
import io
from pathlib import Path
import zipfile

from candidate_version import GROUP, read_version
from publication import BINARIES, COORDINATES, MARKERS, PLUGIN_IDS, check, check_inventory, check_metadata, check_pom

VERSION = read_version(Path(__file__).resolve().parents[1])
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--repo", type=Path, default=Path.home() / ".m2/repository")
parser.add_argument("--include-inspector", action="store_true", help="retained for compatibility, Inspector is required")
parser.add_argument("--signed", action="store_true", help="require detached signatures on staged publications")
args = parser.parse_args()
repo = args.repo.expanduser().resolve()


def artifact(module, extension, group=GROUP):
    root = repo.joinpath(*group.split("."), module, VERSION)
    path = root / f"{module}-{VERSION}.{extension}"
    check(path.is_file() and path.stat().st_size, f"Missing or empty artifact: {path}")
    return path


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


check_inventory(repo, VERSION)
for group, module in sorted(COORDINATES):
    path = artifact(module, "pom", group)
    check_pom(path, group, module, VERSION)
    if (group, module) not in MARKERS:
        check_metadata(artifact(module, "module"), module, VERSION)
    if args.signed:
        for payload in path.parent.glob(f"{module}-{VERSION}*"):
            if not payload.name.endswith(".asc"):
                signature = payload.with_name(payload.name + ".asc")
                check(signature.is_file() and signature.stat().st_size, f"Unsigned artifact: {payload}")

for module, extension in sorted(BINARIES.items()):
    path = artifact(module, extension)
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
    for plugin_id in PLUGIN_IDS:
        check(f"META-INF/gradle-plugins/{plugin_id}.properties" in plugin.namelist(), plugin_id)
with zipfile.ZipFile(artifact("featured-compiler-plugin", "jar")) as plugin:
    service = plugin.read("META-INF/services/org.jetbrains.kotlin.compiler.plugin.CompilerPluginRegistrar")
    check(GROUP.encode() + b".compiler.FeaturedRegistrar" in service, "Compiler plugin service")

print(f"PASS {len(COORDINATES)} publications including the BOM and both plugin markers at {VERSION}")
