#!/usr/bin/env python3
from __future__ import annotations

import io
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from build_ghif_from_profile import ProfileError, apk_difference_summary, verify_reproducible_apk


class GhifReproducibilityTests(unittest.TestCase):
    def write_fake_gradle_wrapper(self, root: Path) -> None:
        wrapper = root / "gradlew"
        wrapper.write_text("#!/bin/sh\\nexit 0\\n", encoding="utf-8")
        wrapper.chmod(0o755)

    def test_identical_repeated_apk_builds_pass_and_record_the_digest(self) -> None:
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            self.write_fake_gradle_wrapper(root)
            apk = root / "app-ghif-debug.apk"
            apk.write_bytes(b"same reproducible APK")
            with patch("build_ghif_from_profile.subprocess.run", return_value=SimpleNamespace(returncode=0)) as run:
                digest = verify_reproducible_apk(["./gradlew", ":app:assembleGhifDebug"], root, apk)
            self.assertEqual(digest, __import__("hashlib").sha256(b"same reproducible APK").hexdigest())
            self.assertEqual(run.call_count, 2)
            self.assertIn("clean", run.call_args_list[0].args[0])
            self.assertIn("--no-build-cache", run.call_args_list[1].args[0])
            self.assertIn("--rerun-tasks", run.call_args_list[1].args[0])

    def test_different_repeated_apk_bytes_fail_closed(self) -> None:
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            self.write_fake_gradle_wrapper(root)
            apk = root / "app-ghif-debug.apk"
            apk.write_bytes(b"first build")
            calls = 0
            def second_build(*args, **kwargs):
                nonlocal calls
                calls += 1
                if calls == 2:
                    apk.write_bytes(b"second build")
                return SimpleNamespace(returncode=0)
            with patch("build_ghif_from_profile.subprocess.run", side_effect=second_build):
                with self.assertRaisesRegex(ProfileError, "GHIF_APK_NON_REPRODUCIBLE"):
                    verify_reproducible_apk(["./gradlew", ":app:assembleGhifDebug"], root, apk)

    def test_failed_second_build_is_not_reported_as_reproducible(self) -> None:
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            self.write_fake_gradle_wrapper(root)
            apk = root / "app-ghif-debug.apk"
            apk.write_bytes(b"first build")
            calls = 0
            def fail_second_build(*args, **kwargs):
                nonlocal calls
                calls += 1
                return SimpleNamespace(returncode=0 if calls == 1 else 17)
            with patch("build_ghif_from_profile.subprocess.run", side_effect=fail_second_build):
                with self.assertRaisesRegex(ProfileError, "repeated Ghif build failed"):
                    verify_reproducible_apk(["./gradlew", ":app:assembleGhifDebug"], root, apk)

    def test_zip_difference_summary_separates_payload_and_metadata_changes(self) -> None:
        def make_apk(payload: bytes, timestamp: tuple[int, int, int, int, int, int]) -> bytes:
            output = io.BytesIO()
            with zipfile.ZipFile(output, "w", compression=zipfile.ZIP_DEFLATED) as archive:
                info = zipfile.ZipInfo("classes.dex", date_time=timestamp)
                archive.writestr(info, payload)
            return output.getvalue()

        timestamp_a = (2026, 12, 19, 0, 0, 0)
        timestamp_b = (2026, 12, 19, 0, 0, 2)
        metadata_only = apk_difference_summary(make_apk(b"same dex", timestamp_a), make_apk(b"same dex", timestamp_b))
        self.assertIn("ZIP metadata differs for classes.dex: date_time", metadata_only)
        self.assertNotIn("entry payload differs", metadata_only)

        payload_change = apk_difference_summary(make_apk(b"first dex", timestamp_a), make_apk(b"second dex", timestamp_a))
        self.assertIn("entry payload differs: classes.dex", payload_change)


if __name__ == "__main__":
    unittest.main(verbosity=2)
