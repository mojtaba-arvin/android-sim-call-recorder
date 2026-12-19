#!/usr/bin/env python3
from __future__ import annotations

import copy
import json
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from android_capability_catalog import CapabilityCatalogError, load_capability_catalog


ROOT = Path(__file__).resolve().parents[2]
CATALOG_PATH = ROOT / "config/android-capability-matrix.json"


def capability_profile_fixture(packaged: bool = True) -> dict:
    return {
        "schemaVersion": "ghif.android-capabilities/v1",
        "capabilityRevision": "2026.12.1",
        "brandProfileRevision": "2026.12.1",
        "brandId": "ghif",
        "capabilities": {"shizuku": {"packaged": packaged, "runtimeOptInRequired": True}},
    }


def profile_fixture() -> dict:
    return {
        "schemaVersion": "ghif.brand-profile/v1",
        "features": {
            "identityDevice": False,
            "telemetry": False,
            "push": False,
            "remoteVault": {"enabled": False},
        },
    }


class AndroidCapabilityCatalogContractTests(unittest.TestCase):
    def setUp(self) -> None:
        self.catalog = json.loads(CATALOG_PATH.read_text(encoding="utf-8"))

    def _validate(self, catalog: dict, profile: dict | None = None) -> None:
        with tempfile.TemporaryDirectory() as temporary:
            path = Path(temporary) / "catalog.json"
            path.write_text(json.dumps(catalog), encoding="utf-8")
            load_capability_catalog(path, profile or profile_fixture(), capability_profile_fixture())

    def test_repository_catalog_matches_the_pinned_profile_contract(self) -> None:
        catalog, raw = load_capability_catalog(CATALOG_PATH, profile_fixture(), capability_profile_fixture())
        self.assertEqual(catalog["schemaVersion"], "android.capability-catalog/v1")
        self.assertEqual(len(raw), CATALOG_PATH.stat().st_size)
        self.assertEqual(len(catalog["capabilities"]), 6)

    def test_unknown_capability_is_rejected(self) -> None:
        catalog = copy.deepcopy(self.catalog)
        catalog["capabilities"][0]["id"] = "unreviewedCapability"
        with self.assertRaisesRegex(CapabilityCatalogError, "IDs do not match"):
            self._validate(catalog)

    def test_missing_build_or_runtime_contract_is_rejected(self) -> None:
        catalog = copy.deepcopy(self.catalog)
        del catalog["capabilities"][0]["runtimeEnablement"]
        with self.assertRaisesRegex(CapabilityCatalogError, "missing fields"):
            self._validate(catalog)

    def test_unsupported_telemetry_and_push_cannot_be_enabled(self) -> None:
        for feature in ("telemetry", "push"):
            profile = profile_fixture()
            profile["features"][feature] = True
            with self.subTest(feature=feature):
                with self.assertRaisesRegex(CapabilityCatalogError, "must fail closed"):
                    self._validate(copy.deepcopy(self.catalog), profile)

    def test_remote_vault_must_remain_disabled(self) -> None:
        profile = profile_fixture()
        profile["features"]["remoteVault"]["enabled"] = True
        with self.assertRaisesRegex(CapabilityCatalogError, "must remain disabled"):
            self._validate(copy.deepcopy(self.catalog), profile)

    def test_shizuku_binds_to_the_android_companion_profile(self) -> None:
        catalog = copy.deepcopy(self.catalog)
        catalog["capabilities"][1]["profileField"] = None
        with self.assertRaisesRegex(CapabilityCatalogError, "Android capability companion"):
            self._validate(catalog)

    def test_shizuku_false_selection_fails_closed_for_current_host(self) -> None:
        with tempfile.TemporaryDirectory() as temporary:
            path = Path(temporary) / "catalog.json"
            path.write_text(json.dumps(self.catalog), encoding="utf-8")
            with self.assertRaisesRegex(CapabilityCatalogError, "unsupported false selection"):
                load_capability_catalog(path, profile_fixture(), capability_profile_fixture(False))

    def test_unknown_profile_schema_policy_is_rejected(self) -> None:
        catalog = copy.deepcopy(self.catalog)
        catalog["schemaCompatibility"]["unknownSchemaVersions"] = "Ignore"
        with self.assertRaisesRegex(CapabilityCatalogError, "Unknown profile schema"):
            self._validate(catalog)


if __name__ == "__main__":
    unittest.main(verbosity=2)
