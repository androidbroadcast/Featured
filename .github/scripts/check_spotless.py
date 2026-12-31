"""Run Spotless and recover from Maven Central throttling during plugin configuration."""
import re
import subprocess
import time


def rate_limited(output):
    if "> Task " in output or output.count("FAILURE:") != 1:
        return False
    cause = output.partition("* What went wrong:")[2].partition("* Try:")[0]
    lines = [line.strip() for line in cause.splitlines()
             if line.strip() and line.strip() != "Configuration cache entry stored."]
    if (len(lines) < 6 or len(lines) % 3 or
            not lines[0].startswith("Error resolving plugin [") or
            not lines[1].startswith("> A problem occurred configuring project ") or
            lines[2] != "> Could not resolve all artifacts for configuration 'classpath'."):
        return False

    # Gradle reports each failed artifact, its repository URL and the HTTP error.
    # Require the entire list to match. A single 429 must not hide another cause.
    for i in range(3, len(lines), 3):
        artifact, resource, error = lines[i:i + 3]
        match = re.fullmatch(r"> Could not get resource '(https://repo\.maven\.apache\.org/maven2/[^']+)'\.", resource)
        if not artifact.startswith("> Could not download ") or not match:
            return False
        if not error.startswith(f"> Could not GET '{match[1]}'. Received status code 429 "):
            return False
    return True


def check():
    for delay in (0, 30, 120):
        if delay:
            print(f"Central rate limited the Gradle classpath. Retrying in {delay}s.", flush=True)
            time.sleep(delay)
        result = subprocess.run(["./gradlew", "--console=plain", "spotlessCheck"],
                                stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
        print(result.stdout, flush=True)
        if result.returncode == 0 or not rate_limited(result.stdout):
            break
    return result.returncode


if __name__ == "__main__":
    raise SystemExit(check())
