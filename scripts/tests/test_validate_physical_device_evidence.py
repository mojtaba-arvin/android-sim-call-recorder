"""Regression tests for physical-device evidence source validation."""

import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from validate_physical_device_evidence import _audio_source_matches_backend


class AudioSourceBackendTests(unittest.TestCase):
    def test_voice_call_accepts_exact_active_source_token(self):
        self.assertTrue(
            _audio_source_matches_backend(
                "VOICE_CALL (privileged; device-dependent)", "VOICE_CALL"
            )
        )
        self.assertTrue(_audio_source_matches_backend("VOICE_CALL", "VOICE_CALL"))
        self.assertTrue(_audio_source_matches_backend("Shizuku VOICE_CALL", "VOICE_CALL"))
        self.assertFalse(_audio_source_matches_backend("Shizuku NOT_VOICE_CALL", "VOICE_CALL"))

    def test_voice_call_rejects_substring_and_lookalike_tokens(self):
        for value in ("NOT_VOICE_CALL", "VOICE_CALL_FAKE", "MIC + VOICE_CALL label"):
            with self.subTest(value=value):
                self.assertFalse(_audio_source_matches_backend(value, "VOICE_CALL"))

    def test_microphone_strategy_accepts_only_supported_active_source_tokens(self):
        for value in (
            "MIC + speaker route request (acoustic; not digital downlink)",
            "VOICE_COMMUNICATION + speaker route request (acoustic)",
            "VOICE_RECOGNITION + speaker route request (acoustic)",
        ):
            with self.subTest(value=value):
                self.assertTrue(_audio_source_matches_backend(value, "SPEAKERPHONE_MIC"))

    def test_microphone_strategy_rejects_lookalike_and_voice_call_tokens(self):
        for value in ("NOT_MIC", "MICROPHONE_FAKE", "VOICE_CALL (privileged)"):
            with self.subTest(value=value):
                self.assertFalse(_audio_source_matches_backend(value, "SPEAKERPHONE_MIC"))

    def test_unknown_backend_and_empty_values_fail_closed(self):
        for value, backend in ((None, "VOICE_CALL"), ("", "VOICE_CALL"), ("MIC", "UNKNOWN")):
            with self.subTest(value=value, backend=backend):
                self.assertFalse(_audio_source_matches_backend(value, backend))


if __name__ == "__main__":
    unittest.main()
