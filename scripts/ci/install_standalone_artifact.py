#!/usr/bin/env python3
"""Verify, install, and launch the exact standalone debug APK uploaded by Android CI."""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import subprocess
import sys
import time
from pathlib import Path

APK_NAME = "app-standalone-debug.apk"
MANIFEST_NAME = "provenance.json"
CHECKSUM_NAME = "SHA256SUMS.txt"
SCHEMA_VERSION = "android.debug-apk-provenance/v1"


class ArtifactError(ValueError):
    """Raised when the downloaded artifact is missing or its provenance is invalid."""


def _integer(value: object, field: str) -> int:
    try:
        return int(value)
    except (TypeError, ValueError) as error:
        raise ArtifactError(f"Provenance field {field!r} must be an integer.") from error


def verify_artifact(
    artifact_dir: Path,
    *,
    expected_repository: str,
    expected_source_sha: str,
    expected_run_id: str,
    expected_run_attempt: str,
    expected_run_number: str,
) -> tuple[Path, str]:
    apk_path = artifact_dir / APK_NAME
    manifest_path = artifact_dir / MANIFEST_NAME
    checksum_path = artifact_dir / CHECKSUM_NAME

    for path in (apk_path, manifest_path, checksum_path):
        if not path.is_file() or path.stat().st_size == 0:
            raise ArtifactError(f"Required standalone artifact file is missing or empty: {path.name}")

    checksum_lines = [line.strip() for line in checksum_path.read_text(encoding="utf-8").splitlines() if line.strip()]
    if len(checksum_lines) != 1:
        raise ArtifactError("SHA256SUMS.txt must contain exactly one non-empty APK checksum line.")
    checksum_match = re.fullmatch(r"([0-9a-f]{64})\s+app-standalone-debug\.apk", checksum_lines[0])
    if checksum_match is None:
        raise ArtifactError("SHA256SUMS.txt does not identify the expected standalone APK.")

    actual_digest = hashlib.sha256(apk_path.read_bytes()).hexdigest()
    if checksum_match.group(1) != actual_digest:
        raise ArtifactError("Standalone APK does not match SHA256SUMS.txt.")

    try:
        manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as error:
        raise ArtifactError(f"Unable to read standalone APK provenance JSON: {error}") from error
    if not isinstance(manifest, dict):
        raise ArtifactError("Standalone APK provenance must be a JSON object.")

    expected_values = {
        "repository": expected_repository,
        "sourceCommit": expected_source_sha,
        "runId": str(expected_run_id),
    }
    for field, expected in expected_values.items():
        if manifest.get(field) != expected:
            raise ArtifactError(f"Provenance field {field!r} does not match this workflow run.")

    if _integer(manifest.get("runAttempt"), "runAttempt") != _integer(expected_run_attempt, "expected runAttempt"):
        raise ArtifactError("Provenance runAttempt does not match this workflow attempt.")
    if _integer(manifest.get("runNumber"), "runNumber") != _integer(expected_run_number, "expected runNumber"):
        raise ArtifactError("Provenance runNumber does not match this workflow run.")
    if manifest.get("schemaVersion") != SCHEMA_VERSION:
        raise ArtifactError("Unsupported standalone APK provenance schema.")
    if manifest.get("variant") != "standaloneDebug":
        raise ArtifactError("Provenance does not identify the standaloneDebug variant.")

    application_id = manifest.get("applicationId")
    if not isinstance(application_id, str) or not re.fullmatch(
        r"[A-Za-z][A-Za-z0-9_]*(?:\.[A-Za-z][A-Za-z0-9_]*)+", application_id
    ):
        raise ArtifactError("Provenance applicationId is missing or invalid.")

    if _integer(manifest.get("versionCode"), "versionCode") < 1:
        raise ArtifactError("Provenance versionCode must be positive.")
    version_name = manifest.get("versionName")
    if not isinstance(version_name, str) or not version_name.strip():
        raise ArtifactError("Provenance versionName is missing.")

    apk_metadata = manifest.get("apk")
    if not isinstance(apk_metadata, dict):
        raise ArtifactError("Provenance APK metadata is missing.")
    if apk_metadata.get("fileName") != APK_NAME:
        raise ArtifactError("Provenance APK fileName does not match the downloaded artifact.")
    if apk_metadata.get("sha256") != actual_digest:
        raise ArtifactError("Provenance APK digest does not match the downloaded artifact.")
    if _integer(apk_metadata.get("sizeBytes"), "apk.sizeBytes") != apk_path.stat().st_size:
        raise ArtifactError("Provenance APK size does not match the downloaded artifact.")

    return apk_path, application_id


def install_and_launch(apk_path: Path, application_id: str) -> None:
    try:
        subprocess.run(["adb", "install", "-r", str(apk_path)], check=True, text=True, capture_output=True)
        subprocess.run(
            ["adb", "shell", "monkey", "-p", application_id, "-c", "android.intent.category.LAUNCHER", "1"],
            check=True,
            text=True,
            capture_output=True,
        )
        for _ in range(20):
            processes = subprocess.run(["adb", "shell", "ps"], check=True, text=True, capture_output=True)
            if application_id in processes.stdout:
                activities = subprocess.run(
                    ["adb", "shell", "dumpsys", "activity", "activities"],
                    check=True,
                    text=True,
                    capture_output=True,
                )
                if application_id in activities.stdout:
                    print(f"Installed and launched {application_id} from the exact standalone APK artifact.")
                    return
            time.sleep(1)
        raise ArtifactError(f"Installed package {application_id} did not remain active after launcher startup.")
    except (subprocess.CalledProcessError, ArtifactError) as error:
        logcat = subprocess.run(["adb", "logcat", "-d", "-t", "1500"], text=True, capture_output=True)
        diagnostic = (logcat.stdout or "")[-8000:]
        raise ArtifactError(f"Standalone APK install/launch failed: {error}\nRecent emulator logcat:\n{diagnostic}") from error


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--artifact-dir", type=Path, default=Path("standalone-debug-artifact"))
    parser.add_argument("--verify-only", action="store_true", help="Verify checksum/provenance without using adb.")
    args = parser.parse_args()

    required_env = {
        "EXPECTED_REPOSITORY": os.environ.get("EXPECTED_REPOSITORY"),
        "EXPECTED_SOURCE_SHA": os.environ.get("EXPECTED_SOURCE_SHA"),
        "EXPECTED_RUN_ID": os.environ.get("EXPECTED_RUN_ID"),
        "EXPECTED_RUN_ATTEMPT": os.environ.get("EXPECTED_RUN_ATTEMPT"),
        "EXPECTED_RUN_NUMBER": os.environ.get("EXPECTED_RUN_NUMBER"),
    }
    missing = [key for key, value in required_env.items() if not value]
    if missing:
        parser.error("Missing required environment variables: " + ", ".join(missing))

    try:
        apk_path, application_id = verify_artifact(
            args.artifact_dir,
            expected_repository=required_env["EXPECTED_REPOSITORY"],
            expected_source_sha=required_env["EXPECTED_SOURCE_SHA"],
            expected_run_id=required_env["EXPECTED_RUN_ID"],
            expected_run_attempt=required_env["EXPECTED_RUN_ATTEMPT"],
            expected_run_number=required_env["EXPECTED_RUN_NUMBER"],
        )
        print(f"Verified standaloneDebug APK provenance for {application_id} from {required_env['EXPECTED_SOURCE_SHA']}.")
        if not args.verify_only:
            install_and_launch(apk_path, application_id)
    except ArtifactError as error:
        print(str(error), file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
