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
        receiver = (ROOT / "app/src/debug/java/com/mojtaba/simcallrecorder/ProcessDeathHarnessReceiver.kt").read_text(encoding="utf-8")
        self.assertIn('if [[ "$API_LEVEL" -ge 33 ]]', harness)
        self.assertIn('if [[ "$API_LEVEL" -ge 31 ]]', harness)
        self.assertIn("testNotificationPermissionGate", activity)
        self.assertIn('am broadcast -n "$PACKAGE/.ProcessDeathHarnessReceiver"', harness)
        self.assertIn("wait_for_fgs_denial", harness)
        self.assertIn("FGS_START_DENIED_BY_PLATFORM", receiver)
        self.assertIn("catch (denied: SecurityException)", receiver)
        self.assertIn("catch (denied: IllegalStateException)", receiver)

    def test_background_fgs_probe_fails_on_unexpected_allowance_or_side_effects(self) -> None:
        receiver = (ROOT / "app/src/debug/java/com/mojtaba/simcallrecorder/ProcessDeathHarnessReceiver.kt").read_text(encoding="utf-8")
        harness = (ROOT / "scripts/run-process-death-emulator-tests.sh").read_text(encoding="utf-8")
        self.assertIn("FGS_START_ALLOWED_UNEXPECTEDLY", receiver)
        self.assertIn("FGS_START_DENIAL_SIDE_EFFECT", receiver)
        self.assertIn("filesChanged=", receiver)
        self.assertIn("armed=", receiver)
        self.assertIn('grep -Eq "FGS_START_ALLOWED_UNEXPECTEDLY|FGS_START_DENIAL_SIDE_EFFECT"', harness)
        self.assertNotIn("TimeoutCancellationException", receiver)
if __name__ == "__main__":
    unittest.main(verbosity=2)
