"""Generate matched Android consumers of the published or locally staged plugins."""
from pathlib import Path
import re
import shutil

HERE = Path(__file__).parent.resolve()
ROOT = HERE.parent
MODES = ("plain", "no-ir", "ir")
LIBS = 49
VERSION = "2.0.0-alpha04"


def options(parser):
    parser.add_argument("--version", default=VERSION, help="published or staged Featured version")
    parser.add_argument("--repo", type=Path, help="isolate Featured resolution to this staging directory")
    parser.add_argument("--large-code-cache", action="store_true",
                        help="reserve a 512 MiB HotSpot code cache for every Gradle daemon")
    parser.add_argument("--large", action="store_true", help="add AppCompat and Material to all consumers")


def script(src, dst, plain, args):
    text = src.read_text()
    if plain:
        # Keep the Android graph and Kotlin toolchain identical, and do not resolve
        # any Featured plugin, compiler artifact or runtime in the baseline build.
        text = text.split("\nfeatured {")[0]
        text = "\n".join(line for line in text.splitlines() if "dev.androidbroadcast.featured" not in line) + "\n"
    if args:
        if not re.fullmatch(r"[0-9]+[.][0-9]+[.][0-9]+(?:-[A-Za-z0-9.]+)?", args.version):
            raise ValueError(f"Bad version: {args.version}")
        text = text.replace(VERSION, args.version)
        if args.large and src.parent.name == "app":
            text = text.replace("dependencies {", "dependencies {\n    implementation(libs.androidx.appcompat)"
                                "\n    implementation(libs.material)")
        if not plain and args.repo and src.name == "settings.gradle.kts":
            repo = args.repo.resolve(strict=True).as_uri()
            source = f"""exclusiveContent {{
            forRepository {{ maven("{repo}") }}
            filter {{ includeGroupByRegex("dev[.]androidbroadcast[.]featured.*") }}
        }}
        mavenCentral()"""
            if text.count("mavenCentral()") != 2:
                raise ValueError("Both plugin and library repositories are required")
            text = text.replace("mavenCentral()", source)
    dst.write_text(text)


def library(i, n, plain):
    arg = "Map<String, String>" if plain else "dev.androidbroadcast.featured.ConfigReader"
    fields = range(i, n - 4, LIBS)
    if plain:
        reads = [f'(reader["rule.{j}"]?.toIntOrNull() ?: {j + 1})' for j in fields]
    else:
        reads = [f'reader.getRule{j}()' for j in fields]
    total = " + ".join(["base()", *reads])
    return f"""package bench.f{i}

private fun base(): Int = 1
public fun score(reader: {arg}): Int = {total}
"""


def activity(plain):
    reader = "Map<String, String>" if plain else "ConfigReader"
    imports = "" if plain else """import dev.androidbroadcast.featured.ConfigReader
import dev.androidbroadcast.featured.Featured
import dev.androidbroadcast.featured.RemoteConfig
import dev.androidbroadcast.featured.RemoteValues
import dev.androidbroadcast.featured.UpdateResult
import dev.androidbroadcast.featured.activeValues
import kotlinx.coroutines.flow.MutableStateFlow"""
    setup = "show(data)" if plain else """val remote = object : RemoteConfig {
                override val active = MutableStateFlow<RemoteValues>(activeValues(data))
                override suspend fun refresh(): UpdateResult = UpdateResult.NoChanges
            }
            Featured.create { provider(remote) }.use { show(it.configValues) }"""
    guards = (["false", "true", 'reader["live"] == "true"', "false"] if plain else
              [f"reader.is{key}Enabled()" for key in ["Guarded", "Always", "Dynamic", "Fallback"]])
    score = " +\n            ".join(f"bench.f{i}.score(reader)" for i in range(LIBS))
    return f"""package bench.app

import android.os.Bundle
import android.util.Log
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
{imports}

class MainActivity : ComponentActivity() {{
    override fun onCreate(savedInstanceState: Bundle?) {{
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {{
            val data = mapOf("live" to intent.getStringExtra("live").orEmpty(),
                             "rule.0" to intent.getStringExtra("number").orEmpty())
            {setup}
        }}
    }}

    private fun guardedPath() {{ Log.i("FeaturedProof", "PROBE_GUARDED_4287") }}

    private fun show(reader: {reader}) {{
        if ({guards[0]}) guardedPath()
        if ({guards[1]}) Log.i("FeaturedProof", "PROBE_ALWAYS_8146")
        if ({guards[2]}) Log.i("FeaturedProof", "PROBE_DYNAMIC_3901")
        if ({guards[3]}) Log.i("FeaturedProof", "PROBE_FALLBACK_7734")
        val score = {score}
        Log.i("FeaturedProof", "score=" + score)
        setContentView(TextView(this).apply {{ text = score.toString() }})
    }}
}}
"""


def prepare(project, mode, n, args=None):
    plain = mode == "plain"
    template = HERE / "consumer"
    (project / "gradle").mkdir(parents=True)
    shutil.copy2(ROOT / "gradle/libs.versions.toml", project / "gradle")
    properties = (template / "gradle.properties").read_text()
    if args and args.large_code_cache:
        key = "org.gradle.jvmargs="
        if properties.count(key) != 1 or "-XX:ReservedCodeCacheSize" in properties:
            raise ValueError("Expected one Gradle JVM configuration with the default code cache")
        properties = properties.replace(key, key + "-XX:ReservedCodeCacheSize=512m ")
    (project / "gradle.properties").write_text(properties + f"flags={n}\nuseIr={str(mode == 'ir').lower()}\n")
    for name in ["settings.gradle.kts", "build.gradle.kts"]:
        script(template / name, project / name, plain, args)
    main = project / "app/src/main"
    (main / "kotlin").mkdir(parents=True)
    shutil.copy2(template / "app/src/main/AndroidManifest.xml", main)
    script(template / "app/build.gradle.kts", project / "app/build.gradle.kts", plain, args)
    (main / "kotlin/MainActivity.kt").write_text(activity(plain))
    for i in range(LIBS):
        target = project / f"feature{i}"
        (target / "src/main/kotlin").mkdir(parents=True)
        script(template / "feature/build.gradle.kts", target / "build.gradle.kts", plain, args)
        (target / "src/main/kotlin/Feature.kt").write_text(library(i, n, plain))
