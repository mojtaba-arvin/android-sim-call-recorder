import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from verify_sdk_public_api import verify_api_text


class VerifySdkPublicApiTests(unittest.TestCase):
    def setUp(self):
        self.core = (
            "public final class com/mojtaba/simcallrecorder/sdk/SimCallRecorderSdk {\\n}\\n\\n"
            "public final class com/mojtaba/simcallrecorder/sdk/SimCallRecorderSdkEntryPoint {\\n}"
        )
        self.shizuku = (
            "public abstract interface class com/mojtaba/simcallrecorder/sdk/shizuku/ShizukuProviderControl {\\n}"
        )
        self.inventory = "`SimCallRecorderSdk` `SimCallRecorderSdkEntryPoint` `ShizukuProviderControl`"

    def test_accepts_provider_neutral_core_and_optional_shizuku_contracts(self):
        self.assertEqual([], verify_api_text(self.core, self.shizuku, self.inventory))

    def test_rejects_app_domain_models_in_core_abi(self):
        core = self.core + "\\n\\npublic final class com/mojtaba/simcallrecorder/domain/model/CallRecord {\\n}"
        self.assertTrue(any("domain/model" in error for error in verify_api_text(core, self.shizuku, self.inventory)))

    def test_rejects_shizuku_control_leaking_into_core(self):
        core = self.core + "\\n\\npublic final class com/mojtaba/simcallrecorder/sdk/shizuku/ShizukuProviderControl {\\n}"
        self.assertTrue(any("Shizuku" in error for error in verify_api_text(core, self.shizuku, self.inventory)))

    def test_rejects_optional_implementation_types(self):
        shizuku = self.shizuku + "\\n\\npublic final class com/mojtaba/simcallrecorder/shizuku/ShizukuService {\\n}"
        self.assertTrue(any("outside its owner package" in error for error in verify_api_text(self.core, shizuku, self.inventory)))

    def test_requires_inventory_entry_for_every_exported_type(self):
        inventory = "`SimCallRecorderSdk` `ShizukuProviderControl`"
        self.assertTrue(any("missing from SDK_PUBLIC_API_INVENTORY" in error for error in verify_api_text(self.core, self.shizuku, inventory)))


if __name__ == "__main__":
    unittest.main()
