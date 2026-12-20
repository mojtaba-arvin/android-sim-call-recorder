#!/usr/bin/env python3
"""Verify and exercise standalone APK install, in-place upgrade, and downgrade behavior."""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
from pathlib import Path

APP_ID = "com.mojtaba.simcallrecorder"
LOWER_APK = "app-standalone-debug-v3.apk"
HIGHER_APK = "app-standalone-debug-v4.apk"
SCHEMA = "android.standalone-install-upgrade/v1"
MARKER = "sim-call-recorder-upgrade-marker-v1"


class UpgradeSmokeError(RuntimeError):
    """Raised when an APK pair or package-manager transition violates the contract."""


def parse_aapt_badging(output: str) -> dict[str, object]:
    match = re.search(
        r"^package: name='([^']+)' versionCode='([0-9]+)' versionName='([^']+)'",
        output,
        re.MULTILINE,
    )
    if match is None:
        raise UpgradeSmokeError("aapt did not report package name, versionCode and versionName.")
    return {
        "applicationId": match.group(1),
        "versionCode": int(match.group(2)),
        "versionName": match.group(3),
    }


def parse_certificate_sha256(output: str) -> str:
    match = re.search(r"certificate SHA-?256 digest:\s*([0-9A-Fa-f:]+)", output)
    if match is None:
        raise UpgradeSmokeError("apksigner did not report the APK signing certificate SHA-256.")
    digest = match.group(1).replace(":", "").lower()
    if not re.fullmatch(r"[0-9a-f]{64}", digest):
        raise UpgradeSmokeError("APK signing certificate SHA-256 is malformed.")
    return digest


def validate_pair(lower: dict[str, object], higher: dict[str, object]) -> None:
    for label, item in (("lower", lower), ("higher", higher)):
        if item.get("applicationId") != APP_ID:
            raise UpgradeSmokeError(f"{label} APK does not use the canonical standalone application ID.")
        if not isinstance(item.get("versionName"), str) or not item["versionName"]:
            raise UpgradeSmokeError(f"{label} APK has no versionName.")
        if not isinstance(item.get("versionCode"), int) or item["versionCode"] < 1:
            raise UpgradeSmokeError(f"{label} APK versionCode must be positive.")
        if not re.fullmatch(r"[0-9a-f]{64}", str(item.get("certificateSha256", ""))):
            raise UpgradeSmokeError(f"{label} APK certificate digest is invalid.")
    if lower["certificateSha256"] != higher["certificateSha256"]:
        raise UpgradeSmokeError("Standalone APK upgrades must retain the same signing certificate.")
    if int(lower["versionCode"]) >= int(higher["versionCode"]):
        raise UpgradeSmokeError("Higher-version APK must have a strictly greater versionCode.")


def find_tool(name: str) -> str:
    found = shutil.which(name)
    if found:
        return found
    roots = [os.environ.get("ANDROID_HOME"), os.environ.get("ANDROID_SDK_ROOT")]
    for root in filter(None, roots):
        candidates = sorted(Path(root, "build-tools").glob(f"*/{name}"), reverse=True)
        if candidates:
            return str(candidates[0])
    raise UpgradeSmokeError(f"Required Android SDK tool is unavailable: {name}.")


def command(
    args: list[str],
    *,
    check: bool = True,
    input_text: str | None = None,
) -> subprocess.CompletedProcess[str]:
    try:
        result = subprocess.run(args, check=False, capture_output=True, text=True, input=input_text)
    except FileNotFoundError as error:
        raise UpgradeSmokeError(f"Required command is unavailable: {args[0]}") from error
    if check and result.returncode != 0:
        raise UpgradeSmokeError(
            f"Command failed ({result.returncode}): {' '.join(args)}\n"
            f"stdout:\n{result.stdout[-3000:]}\nstderr:\n{result.stderr[-3000:]}"
        )
    return result


def inspect_apk(path: Path) -> dict[str, object]:
    if not path.is_file() or path.stat().st_size == 0:
        raise UpgradeSmokeError(f"Required APK is missing or empty: {path.name}")
    badging = command([find_tool("aapt"), "dump", "badging", str(path)]).stdout
    signing_result = command([find_tool("apksigner"), "verify", "--print-certs", str(path)])
    signing = signing_result.stdout + "\n" + signing_result.stderr
    metadata = parse_aapt_badging(badging)
    metadata.update(
        {
            "fileName": path.name,
            "sizeBytes": path.stat().st_size,
            "sha256": hashlib.sha256(path.read_bytes()).hexdigest(),
            "certificateSha256": parse_certificate_sha256(signing),
        }
    )
    return metadata


def verify_pair(artifact_dir: Path, source_sha: str) -> dict[str, object]:
    if not re.fullmatch(r"[0-9a-f]{40}", source_sha):
        raise UpgradeSmokeError("EXPECTED_SOURCE_SHA must be a full lowercase commit SHA.")
    lower = inspect_apk(artifact_dir / LOWER_APK)
    higher = inspect_apk(artifact_dir / HIGHER_APK)
    validate_pair(lower, higher)
    manifest = {
        "schemaVersion": SCHEMA,
        "sourceCommit": source_sha,
        "applicationId": APP_ID,
        "lower": lower,
        "higher": higher,
    }
    return manifest


def write_candidate_manifest(artifact_dir: Path, manifest: dict[str, object]) -> None:
    manifest_path = artifact_dir / "upgrade-test-manifest.json"
    manifest_path.write_text(json.dumps(manifest, indent=2, sort_keys=True) + "\n", encoding="utf-8")
    checksum_lines = []
    for name in (LOWER_APK, HIGHER_APK, manifest_path.name):
        digest = hashlib.sha256((artifact_dir / name).read_bytes()).hexdigest()
        checksum_lines.append(f"{digest}  {name}")
    (artifact_dir / "SHA256SUMS.txt").write_text("\n".join(checksum_lines) + "\n", encoding="ascii")


def verify_downloaded_manifest(artifact_dir: Path, source_sha: str) -> dict[str, object]:
    manifest_path = artifact_dir / "upgrade-test-manifest.json"
    checksum_path = artifact_dir / "SHA256SUMS.txt"
    if not manifest_path.is_file() or not checksum_path.is_file():
        raise UpgradeSmokeError("Upgrade test manifest or checksum file is missing.")
    for line in checksum_path.read_text(encoding="ascii").splitlines():
        match = re.fullmatch(r"([0-9a-f]{64})  ([A-Za-z0-9._-]+)", line)
        if match is None:
            raise UpgradeSmokeError("Upgrade test checksum file contains an invalid entry.")
        path = artifact_dir / match.group(2)
        if not path.is_file() or hashlib.sha256(path.read_bytes()).hexdigest() != match.group(1):
            raise UpgradeSmokeError(f"Upgrade test artifact checksum mismatch: {match.group(2)}")
    manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    if not isinstance(manifest, dict) or manifest.get("schemaVersion") != SCHEMA:
        raise UpgradeSmokeError("Unsupported standalone install/upgrade manifest schema.")
    if manifest.get("sourceCommit") != source_sha or manifest.get("applicationId") != APP_ID:
        raise UpgradeSmokeError("Upgrade test manifest does not match the exact source or package identity.")
    actual = verify_pair(artifact_dir, source_sha)
    if actual != manifest:
        raise UpgradeSmokeError("Downloaded APK metadata differs from the verified upgrade test manifest.")
    return manifest


def adb(
    args: list[str],
    *,
    check: bool = True,
    input_text: str | None = None,
) -> subprocess.CompletedProcess[str]:
    return command(["adb", *args], check=check, input_text=input_text)


def installed_version_code(application_id: str) -> int:
    output = adb(["shell", "dumpsys", "package", application_id]).stdout
    match = re.search(r"\bversionCode=(\d+)", output)
    if match is None:
        raise UpgradeSmokeError("Package Manager did not expose the installed versionCode.")
    return int(match.group(1))


def assert_marker(application_id: str, *, present: bool) -> None:
    result = adb(["shell", "run-as", application_id, "cat", "files/upgrade-marker"], check=False)
    if present:
        if result.returncode != 0 or result.stdout.strip() != MARKER:
            raise UpgradeSmokeError("App-private marker did not survive the in-place APK upgrade.")
    elif result.returncode == 0:
        raise UpgradeSmokeError("App-private marker unexpectedly survived uninstall/reinstall.")


def write_emulator_result(
    artifact_dir: Path,
    manifest: dict[str, object],
    *,
    api_level: int | None,
    transitions: dict[str, str],
    status: str,
    error: str | None = None,
) -> dict[str, object]:
    result: dict[str, object] = {
        "schemaVersion": 1,
        "sourceCommit": manifest["sourceCommit"],
        "apiLevel": api_level,
        "applicationId": manifest["applicationId"],
        "lower": {
            key: manifest["lower"][key]
            for key in ("versionCode", "versionName", "sha256", "certificateSha256")
        },
        "higher": {
            key: manifest["higher"][key]
            for key in ("versionCode", "versionName", "sha256", "certificateSha256")
        },
        "status": status,
        "transitions": transitions,
    }
    if error is not None:
        result["error"] = error
    result_path = artifact_dir / "upgrade-test-result.json"
    result_path.write_text(json.dumps(result, indent=2, sort_keys=True) + "\n", encoding="utf-8")
    preflight_manifest_path = artifact_dir / "upgrade-test-manifest.json"
    if not preflight_manifest_path.is_file():
        raise UpgradeSmokeError("Preflight upgrade test manifest is missing while writing emulator results.")
    checksum_path = artifact_dir / "SHA256SUMS.txt"
    if not checksum_path.is_file():
        raise UpgradeSmokeError("Standalone upgrade checksum manifest is missing while writing emulator results.")
    checksum_lines = [
        line for line in checksum_path.read_text(encoding="ascii").splitlines()
        if not line.endswith("  upgrade-test-result.json")
    ]
    checksum_lines.append(
        f"{hashlib.sha256(result_path.read_bytes()).hexdigest()}  upgrade-test-result.json"
    )
    checksum_path.write_text("\n".join(checksum_lines) + "\n", encoding="ascii")
    return result


def run_emulator_transitions(artifact_dir: Path, manifest: dict[str, object]) -> None:
    lower = manifest["lower"]
    higher = manifest["higher"]
    package = str(manifest["applicationId"])
    api_level: int | None = None
    transitions: dict[str, str] = {}
    status = "failed"
    error: str | None = None
    try:
        api_output = adb(["shell", "getprop", "ro.build.version.sdk"]).stdout.strip()
        if not re.fullmatch(r"[0-9]+", api_output):
            raise UpgradeSmokeError(f"Emulator returned an invalid Android API level: {api_output!r}")
        api_level = int(api_output)
        transitions["emulatorReady"] = "passed"
        adb(["get-state"])
        adb(["uninstall", package], check=False)
        adb(["install", str(artifact_dir / LOWER_APK)])
        if installed_version_code(package) != int(lower["versionCode"]):
            raise UpgradeSmokeError("Package Manager installed an unexpected lower versionCode.")
        transitions["freshInstallLower"] = "passed"

        adb(["shell", "run-as", package, "mkdir", "-p", "files"])
        # Feed the marker through stdin instead of shell redirection. This keeps
        # the write inside the run-as process on API 24+ and avoids adb shell
        # interpreting the redirection in the outer shell.
        adb(
            ["shell", "run-as", package, "tee", "files/upgrade-marker"],
            input_text=MARKER,
        )
        transitions["appPrivateMarkerCreated"] = "passed"
        adb(["install", "-r", str(artifact_dir / HIGHER_APK)])
        if installed_version_code(package) != int(higher["versionCode"]):
            raise UpgradeSmokeError("In-place upgrade did not install the higher versionCode.")
        transitions["inPlaceUpgrade"] = "passed"
        assert_marker(package, present=True)
        transitions["appDataPreservedAfterUpgrade"] = "passed"

        downgrade = adb(["install", "-r", str(artifact_dir / LOWER_APK)], check=False)
        combined = downgrade.stdout + downgrade.stderr
        if downgrade.returncode == 0 or "INSTALL_FAILED_VERSION_DOWNGRADE" not in combined:
            raise UpgradeSmokeError(
                "Package Manager did not reject a normal in-place downgrade as expected: "
                f"{combined[-3000:]}"
            )
        transitions["normalDowngradeRejected"] = "passed"
        if installed_version_code(package) != int(higher["versionCode"]):
            raise UpgradeSmokeError("Failed downgrade changed the installed higher versionCode.")
        transitions["higherVersionRetainedAfterDowngradeAttempt"] = "passed"
        assert_marker(package, present=True)
        transitions["appDataPreservedAfterDowngradeAttempt"] = "passed"

        adb(["uninstall", package])
        adb(["install", str(artifact_dir / LOWER_APK)])
        if installed_version_code(package) != int(lower["versionCode"]):
            raise UpgradeSmokeError("Clean reinstall did not install the lower versionCode.")
        transitions["cleanUninstallReinstall"] = "passed"
        assert_marker(package, present=False)
        transitions["appDataClearedAfterReinstall"] = "passed"
        status = "passed"
        print(
            f"Verified install/upgrade/downgrade policy on Android API {api_level}: "
            f"{lower['versionCode']} -> {higher['versionCode']}; normal downgrade rejected; "
            "uninstall/reinstall accepted with app data reset."
        )
    except (UpgradeSmokeError, OSError) as exc:
        error = str(exc)
        raise
    finally:
        write_emulator_result(
            artifact_dir,
            manifest,
            api_level=api_level,
            transitions=transitions,
            status=status,
            error=error,
        )


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--artifact-dir", type=Path, default=Path("standalone-upgrade-test"))
    parser.add_argument("--verify-only", action="store_true")
    args = parser.parse_args()
    source_sha = os.environ.get("EXPECTED_SOURCE_SHA", "")
    try:
        if args.verify_only:
            manifest = verify_pair(args.artifact_dir, source_sha)
            write_candidate_manifest(args.artifact_dir, manifest)
            print("Verified two standalone APKs share package identity/signing certificate and monotonic versionCodes.")
        else:
            manifest = verify_downloaded_manifest(args.artifact_dir, source_sha)
            try:
                run_emulator_transitions(args.artifact_dir, manifest)
            except UpgradeSmokeError as error:
                logcat = adb(["logcat", "-d", "-t", "1500"], check=False)
                raise UpgradeSmokeError(f"{error}\nRecent emulator logcat:\n{logcat.stdout[-8000:]}") from error
    except (UpgradeSmokeError, OSError, json.JSONDecodeError) as error:
        print(str(error), file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
