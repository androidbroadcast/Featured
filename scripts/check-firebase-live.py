#!/usr/bin/env python3
"""Build the isolated Firebase probe, rehearse it offline or run it against a designated test project."""
import argparse
import json
from pathlib import Path
import re
import secrets
import shlex
import shutil
import subprocess
import sys
import tempfile
import threading

ROOT = Path(__file__).resolve().parents[1]
PACKAGE = "dev.androidbroadcast.featured.firebase.live"
RUNNER = PACKAGE + ".test/androidx.test.runner.AndroidJUnitRunner"
STATUS = "INSTRUMENTATION_STATUS: featured375="


def configuration(path, project):
    """Select one Android client. No secrets in command arguments, APKs or Gradle inputs."""
    if ROOT in path.absolute().parents or ROOT in path.resolve().parents:
        raise ValueError("Keep google-services.json outside the checkout")
    try:
        config = json.loads(path.read_text(encoding="utf-8"))
        if "private_key" in config or "type" in config:
            raise ValueError
        info = config["project_info"]
        sender = info["project_number"]
        if not isinstance(sender, str) or not sender.isdecimal() or info["project_id"] != project:
            raise ValueError
        client, = [c for c in config["client"]
                   if c["client_info"].get("android_client_info", {}).get("package_name") == PACKAGE]
        app_id = client["client_info"]["mobilesdk_app_id"]
        key, = client["api_key"]
        api_key = key["current_key"]
        if not re.fullmatch(rf"1:{sender}:android:[a-f0-9]+", app_id) or not re.fullmatch(r"A[a-zA-Z0-9_-]{38}", api_key):
            raise ValueError
    except (OSError, KeyError, TypeError, AttributeError, ValueError):
        raise ValueError(f"Expected google-services.json for the selected project and one {PACKAGE} client/key") from None
    return dict(project=project, sender=sender, appId=app_id, apiKey=api_key)


def build(work, offline, lint):
    project = work / "probe"
    repo = work / "repo"
    template = ROOT / "integration/firebase-live"
    (project / "gradle").mkdir(parents=True)
    for name in ("settings.gradle.kts", "build.gradle.kts"):
        shutil.copyfile(template / name, project / name)
    for pattern in ("*.kt", "AndroidManifest.xml"):
        for source in (template / "src").rglob(pattern):
            target = project / source.relative_to(template)
            target.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(source, target)
    shutil.copyfile(ROOT / "gradle/libs.versions.toml", project / "gradle/libs.versions.toml")
    (project / "gradle.properties").write_text(
        "android.useAndroidX=true\norg.gradle.jvmargs=-Xmx2048M -Dfile.encoding=UTF-8\n")
    version = re.search(r"^VERSION_NAME=(.+)$", (ROOT / "gradle.properties").read_text(), re.M)[1].strip()
    print("Building local core and Firebase provider", version, flush=True)
    wrapper = [ROOT / "gradlew", "--quiet", "--no-scan", "--console=plain", "--max-workers=4"]
    if offline:
        wrapper.append("--offline")
    # Real SDK registrations are opaque. The existing two-session unit test checks remove() calls.
    listener_test = "*FirebaseConfigValueProviderTest.overflowInvalidatesOnceAndClosingOneSessionKeepsTheOtherListener"
    subprocess.run(wrapper + [f"-Dmaven.repo.local={repo}", ":core:publishToMavenLocal",
                              ":providers:firebase:publishToMavenLocal",
                              ":providers:firebase:testDebugUnitTest", "--tests", listener_test], cwd=ROOT, check=True)
    print("Mock SDK listener cleanup check passed.", flush=True)
    tasks = ["assembleDebug", "assembleOnlineDebugAndroidTest", "assembleOfflineDebugAndroidTest"]
    if lint:
        tasks += ["lintOnlineDebug", "lintOfflineDebug"]
    subprocess.run(wrapper + [f"-PcandidateRepo={repo.as_uri()}", f"-PfeaturedVersion={version}"] + tasks,
                   cwd=project, check=True)
    return project / "build/outputs/apk"


def read_report(lines, mode, phase, token):
    """A skipped AndroidJUnitRunner test can also print 'OK (1 test)'."""
    codes = []
    finished = passed = ok = False
    for line in lines:
        line = line.rstrip()
        if line.startswith(STATUS):
            message = line[len(STATUS):]
            if message.startswith("PASS "):
                passed = message == f"PASS {mode} {phase} {token}"
            else:
                print(message, flush=True)
        elif line.startswith("INSTRUMENTATION_STATUS_CODE: "):
            codes.append(line.split()[-1])
        elif line == "OK (1 test)":
            ok = True
        elif line == "INSTRUMENTATION_CODE: -1":
            finished = True
    if not (finished and passed and ok and [c for c in codes if c != "2"] == ["1", "0"]):
        raise RuntimeError(f"{mode} {phase} failed or skipped. See the last checkpoint above.")


class Device:
    def __init__(self, serial, simlock):
        self.adb = (["simlock"] if simlock else []) + ["adb", "-s", serial]

    def command(self, *args, data=None):
        result = subprocess.run(self.adb + list(args), input=data, capture_output=True, timeout=120)
        if result.returncode:
            raise RuntimeError(f"Device command failed ({args[0]}). Check the device, debug build and run-as.")
        return result.stdout.decode(errors="replace").strip()

    def install(self, output, flavor, replace, installed):
        apk = f"FirebaseLive-{flavor}-debug"
        for package, path in (
            (PACKAGE, output / flavor / "debug" / f"{apk}.apk"),
            (PACKAGE + ".test", output / "androidTest" / flavor / "debug" / f"{apk}-androidTest.apk"),
        ):
            flags = ["-r", "-t"] if replace else ["-t"]
            if "Success" not in self.command("install", *flags, str(path)):
                raise RuntimeError(f"Cannot install {package}")
            if not replace:
                installed.append(package)

    def instrument(self, mode, phase, test, settings):
        # The device shell sees a fixed command. Only the child process receives the JSON on stdin.
        payload = json.dumps(settings).encode()
        write = "umask 077; mkdir -p no_backup && cat > no_backup/featured-run.json"
        self.command("shell", "-T", "run-as", PACKAGE, "sh", "-c", shlex.quote(write), data=payload)
        token = settings["token"]
        command = self.adb + ["shell", "am", "instrument", "-w", "-r", "-e", "class", f"{PACKAGE}.{test}",
                              "-e", "featuredMode", mode, "-e", "featuredRun", token, RUNNER]
        with subprocess.Popen(command, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True) as process:
            limit = threading.Timer(780 if test == "LiveTest" else 120, process.kill)
            limit.start()
            try:
                read_report(process.stdout, mode, phase, token)
                if process.wait():
                    raise RuntimeError(f"Instrumentation transport failed during {phase}")
            finally:
                limit.cancel()
                if process.poll() is None:
                    process.kill()

    def run(self, output, mode, options):
        packages = self.command("shell", "pm", "list", "packages", "-u", PACKAGE).splitlines()
        if any(f"package:{name}" in packages for name in (PACKAGE, PACKAGE + ".test")):
            raise RuntimeError(f"{PACKAGE} or its test package already exists. Use a clean test device.")
        live = mode == "live"
        settings = dict(options, live=live, token=secrets.token_hex(16), package=PACKAGE)
        installed = []
        try:
            self.install(output, "online" if live else "offline", False, installed)
            self.instrument(mode, "scenario", "LiveTest" if live else "RehearsalTest", settings)
            print("Stopping the probe and replacing it with the INTERNET-free build.", flush=True)
            self.command("shell", "am", "force-stop", PACKAGE)
            self.install(output, "offline", True, installed)
            self.instrument(mode, "restart", "RestartTest", settings)
        finally:
            failed = []
            for package in reversed(installed):
                try:
                    if "Success" not in self.command("uninstall", package):
                        failed.append(package)
                except (RuntimeError, OSError, subprocess.TimeoutExpired):
                    failed.append(package)
            if failed:
                raise RuntimeError("Cleanup incomplete. Remove the probe packages: " + ", ".join(failed))


def arguments(argv):
    parser = argparse.ArgumentParser(description=__doc__, allow_abbrev=False)
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--build-only", dest="mode", action="store_const", const="build", help="build and lint both variants")
    mode.add_argument("--rehearse", dest="mode", action="store_const", const="rehearse", help="no server or credentials")
    mode.add_argument("--live", dest="mode", action="store_const", const="live", help="requires manual B and C publishes")
    parser.add_argument("--device", help="explicit serial of a clean, unlocked test device")
    parser.add_argument("--simlock", action="store_true", help="use simlock adb and the active lease environment")
    parser.add_argument("--offline-gradle", action="store_true", help="resolve Gradle dependencies from cache")
    parser.add_argument("--config", type=Path, help="external google-services.json for the probe package")
    parser.add_argument("--project", help="expected Firebase test project ID")
    args = parser.parse_args(argv)
    if args.mode == "build":
        if args.device or args.simlock:
            parser.error("--build-only does not use a device")
    elif not args.device:
        parser.error("--device is required")
    if args.mode == "live":
        if not args.config or not args.project:
            parser.error("--live requires --config and --project")
    elif args.config is not None or args.project is not None:
        parser.error("Only --live accepts Firebase configuration")
    return args


def main(argv):
    args = arguments(argv)
    settings = configuration(args.config, args.project) if args.mode == "live" else {}
    with tempfile.TemporaryDirectory(prefix="featured-375-") as directory:
        output = build(Path(directory).resolve(), args.offline_gradle, args.mode == "build")
        if args.mode == "build":
            print("BUILD ONLY: APKs and lint completed. No device or Firebase checks.")
            return
        Device(args.device, args.simlock).run(output, args.mode, settings)
    print("LIVE PASS: scenario and offline restart." if args.mode == "live" else
          "REHEARSAL PASS: local SDK cache and restart only. Live Firebase checks remain unverified.")


if __name__ == "__main__":
    try:
        main(sys.argv[1:])
    except (OSError, ValueError, RuntimeError, subprocess.SubprocessError) as error:
        sys.exit(str(error))
