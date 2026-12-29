"""Shared version checks for publication and standalone consumer verification."""

from pathlib import Path
import re

GROUP = "dev.androidbroadcast.featured"
_VERSION_KEY = re.compile(r"^\s*VERSION_NAME(?=\s|[:=]|$)")
_VERSION_PROPERTY = re.compile(
    r"\s*VERSION_NAME\s*=\s*((?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*)"
    r"(?:-[0-9A-Za-z-]+(?:\.[0-9A-Za-z-]+)*)?)"
)

# The standalone fixtures pin Featured with literal Kotlin DSL plugin versions and
# Maven coordinates. Versionless dependencies are resolved by the BOM or plugin settings.
_GROUP = re.escape(GROUP)
_PLUGIN_PIN = re.compile(
    rf'\bid\s*\(\s*"(?P<coordinate>{_GROUP}(?:\.application)?)"\s*\)\s*version\b'
    r'\s*(?:\(\s*)?(?:"(?P<version>[^"\n]*)"|[^\s]+)'
)
_DEPENDENCY_PIN = re.compile(
    rf'"(?P<coordinate>{_GROUP}(?:\.[\w.-]+)?:[^:"\s]+):(?P<version>[^"\n]*)"'
)


def read_version(root: Path) -> str:
    properties = root / "gradle.properties"
    entries = [line for line in properties.read_text().splitlines() if _VERSION_KEY.match(line)]
    if len(entries) != 1:
        raise ValueError(f"{properties}: expected one VERSION_NAME, found {len(entries)}")
    match = _VERSION_PROPERTY.fullmatch(entries[0])
    if not match:
        raise ValueError(f"{properties}: invalid VERSION_NAME: {entries[0]!r}")
    return match[1]


def check_featured_pins(project: Path, version: str) -> None:
    catalog = project / "gradle/libs.versions.toml"
    if catalog.exists():
        versions = re.findall(r'^featured\s*=\s*"([^"]+)"', catalog.read_text(), re.MULTILINE)
        if versions != [version]:
            raise ValueError(f"{catalog}: expected one featured version {version}, found {versions}")
    for script in sorted(project.rglob("*.kts")):
        text = script.read_text()
        for pattern in (_PLUGIN_PIN, _DEPENDENCY_PIN):
            for pin in pattern.finditer(text):
                actual = pin["version"]
                if actual != version:
                    line = text.count("\n", 0, pin.start()) + 1
                    found = repr(actual) if actual is not None else "a non-literal version"
                    raise ValueError(f"{script}:{line}: {pin['coordinate']} pins {found}; expected {version}")
