"""Restrict a copied consumer to the two Featured groups served by Maven Central."""
from candidate_version import GROUP

LOCAL = f'mavenLocal {{ content {{ includeGroupAndSubgroups("{GROUP}") }} }}'
CENTRAL = f'''exclusiveContent {{
            forRepository {{ mavenCentral() }}
            filter {{
                includeGroup("{GROUP}")
                includeGroup("{GROUP}.application")
            }}
        }}'''


def use_central(project, fixture_group=None):
    """Use a separate file repository only for the test's own binary dependency."""
    settings = project / "settings.gradle.kts"
    text = settings.read_text()
    if text.count(LOCAL) != 2 or "includeBuild" in text or "dependencySubstitution" in text:
        raise ValueError(f"{settings}: expected standalone plugin and dependency repositories")
    text = text.replace(LOCAL, CENTRAL, 1)
    dependency = CENTRAL
    if fixture_group:
        if fixture_group in (GROUP, GROUP + ".application"):
            raise ValueError("The test fixture must have its own group")
        dependency += f'''
        exclusiveContent {{
            forRepository {{ maven {{ url = uri("../repo") }} }}
            filter {{ includeGroup("{fixture_group}") }}
        }}'''
    text = text.replace(LOCAL, dependency, 1)
    if "mavenLocal" in text:
        raise ValueError(f"Unexpected Maven Local lookup in {settings}")
    settings.write_text(text + '\nbuildCache { local { directory = rootDir.resolve(".task-cache") } }\n')


def fixture_publication(project, relative_path):
    script = project / "build.gradle.kts"
    with script.open("a") as out:
        out.write(f'''
publishing.repositories.maven {{
    name = "probe"
    url = uri("{relative_path}")
}}
''')


def prepare_consumer(project, name):
    """Prepare a fresh copy. The only unpublished dependency is our own Android test AAR."""
    settings = project / "settings.gradle.kts"
    if name == "version-catalog":
        for directory in (project, project / "build-logic"):
            path = directory / "settings.gradle.kts"
            source = path.read_text()
            choice = 'if (providers.systemProperty("maven.repo.local").isPresent) mavenLocal() else mavenCentral()'
            count = 2 if directory == project else 1
            if source.count(choice) != count or source.count(f'includeGroupAndSubgroups("{GROUP}")') != count:
                raise ValueError(f"{path}: expected exclusive Featured repositories")
            path.write_text(source.replace(choice, "mavenCentral()")
                            + '\nbuildCache { local { directory = rootDir.resolve(".task-cache") } }\n')
    elif name == "maven-local":
        aar = '''mavenLocal {
            content {
                includeGroupAndSubgroups("dev.androidbroadcast.featured")
                includeGroup("local.featured.qa")
            }
        }'''
        if settings.read_text().count(aar) != 1:
            raise ValueError(f"{settings}: expected one consumer AAR repository")
        settings.write_text(settings.read_text().replace(aar, LOCAL))
        use_central(project, "local.featured.qa")
        fixture_publication(project / "binary", "../../repo")
        build = project / "buildSrc/build.gradle.kts"
        if build.read_text().count(LOCAL) != 1:
            raise ValueError(f"{build}: unexpected marker repository")
        build.write_text(build.read_text().replace(LOCAL, CENTRAL))
    else:
        use_central(project)
    for path in project.rglob("*.kts"):
        content = path.read_text()
        if path == settings and name == "version-catalog":
            # The consumer's own convention plugin depends on the public Gradle implementation.
            content = content.replace('includeBuild("build-logic")', "", 1)
        for forbidden in ("mavenLocal", "maven.repo.local", "includeBuild", "dependencySubstitution"):
            if forbidden in content:
                raise ValueError(f"{path}: unexpected {forbidden} in a Central consumer")
