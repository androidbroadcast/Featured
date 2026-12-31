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
