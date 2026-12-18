#!/usr/bin/env python3
from __future__ import annotations

import json
import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
MATRIX = ROOT / "config/host-integration-test-matrix.json"


class HostIntegrationMatrixTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        cls.matrix = json.loads(MATRIX.read_text(encoding="utf-8"))

    def test_matrix_schema_and_all_required_scenarios_are_covered(self) -> None:
        self.assertEqual(self.matrix["schemaVersion"], "android.host-integration-matrix/v1")
        self.assertEqual({row["status"] for row in self.matrix["scenarios"]}, {"covered"})
        self.assertTrue(self.matrix["nonGoals"])

    def test_every_covered_test_symbol_exists_in_the_repository(self) -> None:
        for scenario in self.matrix["scenarios"]:
            self.assertEqual(scenario["status"], "covered")
            for evidence in scenario["evidence"]:
                with self.subTest(scenario=scenario["id"], file=evidence["file"], test=evidence["test"]):
                    path = ROOT / evidence["file"]
                    self.assertTrue(path.is_file(), f"Missing evidence file: {evidence['file']}")
                    source = path.read_text(encoding="utf-8")
                    symbol = evidence["test"]
                    if symbol in {
                        "test class",
                        "test module",
                        "core SDK public dependency boundary",
                        "standalone flavor source/dependency declaration",
                    }:
                        self.assertTrue(source.strip())
                    elif symbol.endswith(" marker"):
                        self.assertIn(symbol.removesuffix(" marker"), source)
                    else:
                        self.assertRegex(source, rf"\bfun\s+{re.escape(symbol)}\s*\(")

    def test_platform_denial_harness_is_explicitly_api_gated(self) -> None:
        harness = (ROOT / "scripts/run-process-death-emulator-tests.sh").read_text(encoding="utf-8")
        activity = (ROOT / "app/src/debug/java/com/mojtaba/simcallrecorder/ProcessDeathHarnessActivity.kt").read_text(encoding="utf-8")
        self.assertIn('if [[ "$API_LEVEL" -ge 33 ]]', harness)
        self.assertIn('if [[ "$API_LEVEL" -ge 31 ]]', harness)
        self.assertIn("testNotificationPermissionGate", activity)
        self.assertIn("testBackgroundForegroundServiceDenial", activity)


    def test_background_fgs_timeout_is_not_accepted_as_platform_denial(self) -> None:
        activity = (ROOT / "app/src/debug/java/com/mojtaba/simcallrecorder/ProcessDeathHarnessActivity.kt").read_text(encoding="utf-8")
        timeout_catch = activity.index("catch (timeout: TimeoutCancellationException)")
        illegal_state_catch = activity.index("catch (denied: IllegalStateException)", timeout_catch)
        self.assertLess(timeout_catch, illegal_state_catch)
        self.assertIn("Background FGS denial was not surfaced", activity[timeout_catch:illegal_state_catch])
        self.assertIn("Automatic monitoring unexpectedly remained armed", activity)
        self.assertIn("A recording row was created despite background FGS denial", activity)
        self.assertIn("A recording WAV, part file, or digest sidecar was created despite background FGS denial", activity)
if __name__ == "__main__":
    unittest.main(verbosity=2)
