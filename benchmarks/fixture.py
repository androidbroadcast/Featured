"""Generate matched Android consumers of the published 2.0.0-alpha01 plugins."""
from pathlib import Path
import shutil

HERE = Path(__file__).parent.resolve()
ROOT = HERE.parent
MODES = ("plain", "no-ir", "ir")
LIBS = 49


def script(src, dst, plain):
    text = src.read_text()
    if plain:
        # Keep the Android graph and Kotlin toolchain identical, and do not resolve
        # any Featured plugin, compiler artifact or runtime in the baseline build.
        text = text.split("\nfeatured {")[0]
        text = "\n".join(line for line in text.splitlines() if "dev.androidbroadcast.featured" not in line) + "\n"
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


def prepare(project, mode, n):
    plain = mode == "plain"
    template = HERE / "consumer"
    (project / "gradle").mkdir(parents=True)
    shutil.copy2(ROOT / "gradle/libs.versions.toml", project / "gradle")
    shutil.copy2(template / "gradle.properties", project)
    with (project / "gradle.properties").open("a") as stream:
        stream.write(f"flags={n}\nuseIr={str(mode == 'ir').lower()}\n")
    for name in ["settings.gradle.kts", "build.gradle.kts"]:
        script(template / name, project / name, plain)
    main = project / "app/src/main"
    (main / "kotlin").mkdir(parents=True)
    shutil.copy2(template / "app/src/main/AndroidManifest.xml", main)
    script(template / "app/build.gradle.kts", project / "app/build.gradle.kts", plain)
    (main / "kotlin/MainActivity.kt").write_text(activity(plain))
    for i in range(LIBS):
        target = project / f"feature{i}"
        (target / "src/main/kotlin").mkdir(parents=True)
        script(template / "feature/build.gradle.kts", target / "build.gradle.kts", plain)
        (target / "src/main/kotlin/Feature.kt").write_text(library(i, n, plain))
