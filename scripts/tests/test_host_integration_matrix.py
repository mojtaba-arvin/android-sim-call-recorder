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

    def test_matrix_schema_and_statuses_are_explicit(self) -> None:
        self.assertEqual(self.matrix["schemaVersion"], "android.host-integration-matrix/v1")
        statuses = {row["status"] for row in self.matrix["scenarios"]}
        self.assertEqual(statuses, {"covered", "gap"})
        self.assertTrue(self.matrix["nonGoals"])

    def test_every_covered_test_symbol_exists_in_the_repository(self) -> None:
        for scenario in self.matrix["scenarios"]:
            if scenario["status"] != "covered":
                continue
            for evidence in scenario["evidence"]:
                with self.subTest(scenario=scenario["id"], file=evidence["file"], test=evidence["test"]):
                    path = ROOT / evidence["file"]
                    self.assertTrue(path.is_file(), f"Missing evidence file: {evidence['file']}")
                    source = path.read_text(encoding="utf-8")
                    symbol = evidence["test"]
                    if symbol == "test class" or symbol == "test module" or symbol == "core SDK public dependency boundary" or symbol == "standalone flavor source/dependency declaration":
                        self.assertTrue(source.strip())
                    elif symbol == "PROCESS_DEATH_SUITE_PASSED marker":
                        self.assertIn("PROCESS_DEATH_SUITE_PASSED", source)
                    else:
                        self.assertRegex(source, rf"\bfun\s+{re.escape(symbol)}\s*\(")

    def test_uncovered_platform_scenarios_have_actionable_evidence_requirements(self) -> None:
        gaps = [row for row in self.matrix["scenarios"] if row["status"] == "gap"]
        self.assertEqual(
            {row["id"] for row in gaps},
            {"background-foreground-service-start-denial", "notification-permission-denial-during-real-service-start"},
        )
        for gap in gaps:
            self.assertTrue(gap["requiredEvidence"])


if __name__ == "__main__":
    unittest.main(verbosity=2)
