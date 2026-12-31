"""Verify the narrow retry boundary for the CI formatting check."""
import subprocess
import unittest
from unittest.mock import patch

from check_spotless import check, rate_limited

CENTRAL = "https://repo.maven.apache.org/maven2"
URL = CENTRAL + "/org/jetbrains/kotlin/kotlin-stdlib/2.3.0/kotlin-stdlib-2.3.0.jar"
PREAMBLE = """FAILURE: Build failed with an exception.

* What went wrong:
Error resolving plugin [id: 'org.gradle.toolchains.foojay-resolver-convention', version: '1.0.0']
> A problem occurred configuring project ':featured-gradle-plugin'.
   > Could not resolve all artifacts for configuration 'classpath'.
"""
LIMIT = f"""      > Could not download kotlin-stdlib-2.3.0.jar (org.jetbrains.kotlin:kotlin-stdlib:2.3.0)
         > Could not get resource '{URL}'.
            > Could not GET '{URL}'. Received status code 429 from server: Too Many Requests
"""
LOG = PREAMBLE + LIMIT + "\n* Try:\n> Run with --info\n"


class SpotlessTest(unittest.TestCase):
    def invoke(self, attempts, expected_delays):
        results = [subprocess.CompletedProcess([], code, log) for code, log in attempts]
        with patch("time.sleep") as delay, patch("subprocess.run", side_effect=results) as run, patch("builtins.print"):
            self.assertEqual(check(), attempts[-1][0])
        self.assertEqual(run.call_count, len(attempts))
        for call in run.call_args_list:
            self.assertEqual(call.args[0], ["./gradlew", "--console=plain", "spotlessCheck"])
        self.assertEqual([call.args[0] for call in delay.call_args_list], expected_delays)

    def test_initial_success_and_recovery(self):
        self.invoke([(0, "OK")], [])
        self.invoke([(1, LOG), (0, "OK")], [30])
        self.invoke([(1, LOG), (1, LOG), (2, LOG)], [30, 120])

    def test_multiple_central_downloads_with_interleaved_cache_message(self):
        self.assertTrue(rate_limited(PREAMBLE + LIMIT + "Configuration cache entry stored.\n" + LIMIT))

    def test_no_retry_after_formatting_or_any_other_failure(self):
        formatting = "Execution failed for task ':spotlessKotlinCheck'."
        self.invoke([(1, LOG), (2, formatting)], [30])
        for failure in (
            formatting,
            LOG.replace("'classpath'", "'runtimeClasspath'"),
            LOG.replace("Error resolving plugin", "A different error"),
            LOG.replace("   > Could not resolve all", "   > Failed to compile script.\n   > Could not resolve all"),
            LOG.replace(CENTRAL, "https://plugins.gradle.org/m2"),
            LOG.replace("429", "403"),
            LOG.replace("429", "500"),
            LOG.replace("GET", "PUT"),
            LOG.replace("Received status code 429", "Read timed out"),
            PREAMBLE + LIMIT + LIMIT.replace("429", "503"),
            PREAMBLE + LIMIT + "> Could not find another dependency.\n",
            PREAMBLE + LIMIT + "> Read timed out\n",
            LOG + LOG,
            "> Task :spotlessKotlinCheck FAILED\n" + LOG,
        ):
            with self.subTest(failure=failure):
                self.invoke([(1, failure)], [])
