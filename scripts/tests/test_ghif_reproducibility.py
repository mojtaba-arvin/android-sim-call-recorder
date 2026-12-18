#!/usr/bin/env python3
from __future__ import annotations

import sys
import tempfile
import unittest
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from build_ghif_from_profile import ProfileError, verify_reproducible_apk


class GhifReproducibilityTests(unittest.TestCase):
    def test_identical_repeated_apk_builds_pass_and_record_the_digest(self) -> None:
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            apk = root / "app-ghif-debug.apk"
            apk.write_bytes(b"same reproducible APK")
            with patch("build_ghif_from_profile.subprocess.run", return_value=SimpleNamespace(returncode=0)) as run:
                digest = verify_reproducible_apk(["./gradlew", ":app:assembleGhifDebug"], root, apk)
            self.assertEqual(digest, __import__("hashlib").sha256(b"same reproducible APK").hexdigest())
            self.assertIn("--rerun-tasks", run.call_args.args[0])

    def test_different_repeated_apk_bytes_fail_closed(self) -> None:
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            apk = root / "app-ghif-debug.apk"
            apk.write_bytes(b"first build")
            def second_build(*args, **kwargs):
                apk.write_bytes(b"second build")
                return SimpleNamespace(returncode=0)
            with patch("build_ghif_from_profile.subprocess.run", side_effect=second_build):
                with self.assertRaisesRegex(ProfileError, "GHIF_APK_NON_REPRODUCIBLE"):
                    verify_reproducible_apk(["./gradlew", ":app:assembleGhifDebug"], root, apk)

    def test_failed_second_build_is_not_reported_as_reproducible(self) -> None:
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            apk = root / "app-ghif-debug.apk"
            apk.write_bytes(b"first build")
            with patch("build_ghif_from_profile.subprocess.run", return_value=SimpleNamespace(returncode=17)):
                with self.assertRaisesRegex(ProfileError, "repeated Ghif build failed"):
                    verify_reproducible_apk(["./gradlew", ":app:assembleGhifDebug"], root, apk)


if __name__ == "__main__":
    unittest.main(verbosity=2)
