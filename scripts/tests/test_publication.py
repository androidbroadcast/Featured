"""Reproduce incomplete releases and injected dependencies without Gradle or credentials."""

import json
from pathlib import Path
import sys
import tempfile
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import publication as bundle

VERSION = "2.0.0-rc01"
GROUP = bundle.GROUP


class PublicationTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)

    def test_inventory_is_closed_even_for_orphan_binaries(self):
        self.assertEqual(len(bundle.COORDINATES), 32)
        for group, module in bundle.COORDINATES:
            directory = self.root.joinpath(*group.split("."), module, VERSION)
            directory.mkdir(parents=True)
            (directory / f"{module}-{VERSION}.pom").touch()
        bundle.check_inventory(self.root, VERSION)
        orphan = directory.parent.parent / "featured-debug-ui" / VERSION
        orphan.mkdir(parents=True)
        (orphan / f"featured-debug-ui-{VERSION}.aar").touch()
        with self.assertRaisesRegex(ValueError, "featured-debug-ui"):
            bundle.check_inventory(self.root, VERSION)

    def test_rejects_missing_project_or_extra_publication_task(self):
        graph = "".join(f":{project}:publish{name}PublicationToMavenCentralRepository SKIPPED\n"
                        for project, publications in bundle.PROJECTS.items() for name in publications)
        bundle.verify_graph(graph)
        for invalid in [graph.replace(":core:", ":legacy-core:"), graph[graph.index("\n"):],
                        graph.replace("FeaturedPluginMarkerMaven", "UnknownPluginMarkerMaven"),
                        graph + ":providers:configcat:publishJvmPublicationToMavenCentralRepository SKIPPED\n"]:
            with self.assertRaisesRegex(ValueError, "Unexpected Central tasks"):
                bundle.verify_graph(invalid)

    def test_rejects_legacy_pom_dependency_in_a_transitive_library(self):
        path = self.root / "provider.pom"

        def pom(module):
            path.write_text(f"""<project xmlns="http://maven.apache.org/POM/4.0.0">
                <groupId>{GROUP}</groupId><artifactId>featured-firebase-provider</artifactId>
                <version>{VERSION}</version><dependencies><dependency>
                <groupId>{GROUP}</groupId><artifactId>{module}</artifactId><version>{VERSION}</version>
                </dependency></dependencies></project>""")
            bundle.check_pom(path, GROUP, "featured-firebase-provider", VERSION)

        pom("featured-core")
        for legacy in ["featured-legacy-core", "featured-platform", "featured-datastore-provider"]:
            with self.assertRaisesRegex(ValueError, legacy):
                pom(legacy)

    def test_rejects_gradle_only_dependency_and_stale_constraint(self):
        path = self.root / "core.module"
        dependency = {"group": GROUP, "module": "featured-legacy-core", "version": {"requires": VERSION}}
        component = {"group": GROUP, "module": "featured-core", "version": VERSION,
                     "url": f"../../featured-core/{VERSION}/featured-core-{VERSION}.module"}
        variant = {"name": "jvmRuntime", "dependencies": [dependency]}

        def verify():
            path.write_text(json.dumps({"component": component, "variants": [variant]}))
            bundle.check_metadata(path, "featured-core-jvm", VERSION)

        with self.assertRaisesRegex(ValueError, "featured-legacy-core"):
            verify()
        variant["dependencyConstraints"] = variant.pop("dependencies")
        dependency.update(module="featured-core", version={"requires": "1.2.0"})
        with self.assertRaisesRegex(ValueError, "Stale dependency"):
            verify()

    def test_bom_requires_exact_group_and_one_entry_per_library(self):
        entries = [(GROUP, module) for module in bundle.LIBRARIES]
        bundle.check_bom(entries, "API")
        for wrong in [entries[:-1], entries + entries[:1], [("other", entries[0][1]), *entries[1:]]]:
            with self.assertRaisesRegex(ValueError, "BOM"):
                bundle.check_bom(wrong, "API")
