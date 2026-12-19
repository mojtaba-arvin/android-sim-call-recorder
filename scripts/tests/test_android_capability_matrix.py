#!/usr/bin/env python3
from __future__ import annotations

import json
import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
CATALOG = ROOT / "config/android-capability-matrix.json"


class AndroidCapabilityMatrixTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        cls.catalog = json.loads(CATALOG.read_text(encoding="utf-8"))
        cls.capabilities = {item["id"]: item for item in cls.catalog["capabilities"]}

    def test_catalog_schema_and_required_capabilities_are_complete(self) -> None:
        self.assertEqual(self.catalog["schemaVersion"], "android.capability-catalog/v1")
        self.assertEqual(
            set(self.capabilities),
            {"coreRecording", "shizukuIntegration", "ghifIdentityDevice", "telemetry", "push", "remoteVault"},
        )
        for capability in self.catalog["capabilities"]:
            with self.subTest(capability=capability["id"]):
                for field in ("owner", "module", "profileField", "default", "runtimeGate", "failClosedConditions", "evidence"):
                    self.assertIn(field, capability)
                self.assertTrue(capability["owner"])
                self.assertTrue(capability["runtimeGate"])
                self.assertTrue(capability["failClosedConditions"])
                self.assertTrue(capability["evidence"])

    def test_profile_fields_match_the_android_consumer_validator(self) -> None:
        source = (ROOT / "scripts/build_ghif_from_profile.py").read_text(encoding="utf-8")
        expected = {
            "ghifIdentityDevice": "identityDevice",
            "telemetry": "telemetry",
            "push": "push",
            "remoteVault": "remoteVault",
            "shizukuIntegration": "capabilities.shizuku.packaged",
        }
        for capability_id, field in expected.items():
            with self.subTest(capability=capability_id):
                profile_field = self.capabilities[capability_id]["profileField"]
                if capability_id == "remoteVault":
                    self.assertTrue(profile_field.endswith(".remoteVault.enabled"))
                elif capability_id == "shizukuIntegration":
                    self.assertEqual(profile_field, field)
                    self.assertIn('"shizuku"', source)
                else:
                    self.assertEqual(profile_field.split(".")[-1], field)
                    self.assertIn(f'"{field}"', source)

    def test_core_sdk_does_not_depend_on_ghif_or_shizuku(self) -> None:
        core = (ROOT / "callrecorder-sdk/build.gradle.kts").read_text(encoding="utf-8").lower()
        self.assertNotIn("libs.shizuku.api", core)
        self.assertNotIn("libs.shizuku.provider", core)
        self.assertNotIn("rikka.shizuku", core)
        self.assertNotIn("firebase", core)
        self.assertNotIn("retrofit", core)
        self.assertNotIn("okhttp", core)

    def test_shizuku_is_separate_and_ghif_dependency_is_profile_selected(self) -> None:
        app = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")
        optional = (ROOT / "callrecorder-sdk-shizuku/build.gradle.kts").read_text(encoding="utf-8")
        self.assertIn('add("standaloneImplementation", project(":callrecorder-sdk-shizuku"))', app)
        self.assertIn('add("ghifLocalImplementation", project(":callrecorder-sdk-shizuku"))', app)
        self.assertIn('add("ghifImplementation", project(":callrecorder-sdk-shizuku"))', app)
        self.assertIn("-PghifShizukuPackaged=true", (ROOT / "scripts/tests/verify-ghif-brand-variant.sh").read_text(encoding="utf-8"))
        self.assertIn("ghifShizukuPackaged", app)
        self.assertIn("ghifVariantRequested", app)
        self.assertIn('!taskName.contains("GhifLocal")', app)
        self.assertIn('api(project(":callrecorder-sdk"))', optional)
        self.assertIn("libs.shizuku.api", optional)
        self.assertIn("libs.shizuku.provider", optional)
        self.assertEqual(self.capabilities["shizukuIntegration"]["profileField"], "capabilities.shizuku.packaged")

    def test_ghif_variants_and_local_release_boundary_match_gradle(self) -> None:
        app = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")
        for flavor in ("standalone", "ghif", "ghifLocal"):
            self.assertIn(f'create("{flavor}")', app)
        self.assertIn('variantBuilder.name == "ghifLocalRelease"', app)
        self.assertIn("variantBuilder.enable = false", app)
        self.assertIn("ghifBrandResDir", app)
        self.assertIn("ghifApiBaseUrl", app)

    def test_profile_activation_gates_are_fail_closed(self) -> None:
        source = (ROOT / "scripts/build_ghif_from_profile.py").read_text(encoding="utf-8")
        self.assertIn('if features["telemetry"]:', source)
        self.assertIn('if features["push"]:', source)
        self.assertIn('if remote_vault["enabled"]:', source)
        self.assertIn('if features["identityDevice"] and not runtime_keys:', source)
        self.assertIn("cannot activate", source)

    def test_variant_matrix_has_no_invented_release_variant(self) -> None:
        variants = {row["variant"]: row for row in self.catalog["variantMatrix"]}
        self.assertEqual(set(variants), {"standalone", "ghif", "ghifLocal"})
        self.assertIn("Debug only", variants["ghifLocal"]["releaseAvailability"])
        self.assertIn("unchanged", variants["standalone"]["brandingInputs"])

    def test_profile_packaging_does_not_bypass_runtime_consent(self) -> None:
        policy = self.catalog["profilePolicy"]
        self.assertEqual(policy["unknownFields"], "Reject")
        self.assertEqual(policy["unknownSchemaVersions"], "Reject")
        self.assertIn("participant consent", policy["runtimeConsent"])
        self.assertIn("permissions", policy["runtimeConsent"])
        self.assertIn("foreground-service", policy["runtimeConsent"])


if __name__ == "__main__":
    unittest.main(verbosity=2)
