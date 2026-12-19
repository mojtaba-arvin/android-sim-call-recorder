import unittest

from scripts.android_app_release_version import parse_app_debug_tag, validate_monotonic_code


class AndroidAppReleaseVersionTests(unittest.TestCase):
    def test_parses_standalone_debug_version_and_code(self):
        self.assertEqual(parse_app_debug_tag("app-debug-v0.1.0-beta.1-code.3"), ("0.1.0-beta.1", 3))
        self.assertEqual(parse_app_debug_tag("app-debug-v1.2.3-code.214"), ("1.2.3", 214))

    def test_rejects_other_product_namespaces_and_invalid_codes(self):
        for tag in (
            "sdk-v0.1.0",
            "ghif-android-v1.0.0",
            "app-debug-v01.0.0-code.3",
            "app-debug-v1.0.0-code.0",
            "app-debug-v1.0.0-code.2",
            "app-debug-v1.0.0-code.2100000001",
            "app-debug-v1.0.0-code.03",
            "app-debug-v1.0.0-code.3-extra",
            "app-debug-v1.0.0-beta..1-code.3",
            "app-debug-v1.0.0-beta.01-code.3",
            "app-debug-v1.0.0+build..1-code.3",
        ):
            with self.subTest(tag=tag), self.assertRaises(ValueError):
                parse_app_debug_tag(tag)

    def test_rejects_non_monotonic_or_reused_version_code(self):
        existing = ["app-debug-v0.1.0-code.3", "app-debug-v0.1.1-code.4"]
        with self.assertRaisesRegex(ValueError, "greater than"):
            validate_monotonic_code("app-debug-v0.2.0-code.4", existing)
        with self.assertRaisesRegex(ValueError, "greater than"):
            validate_monotonic_code("app-debug-v0.2.0-code.3", existing)

    def test_accepts_next_monotonic_version_code(self):
        existing = ["app-debug-v0.1.0-code.2", "app-debug-v0.1.1-code.4"]
        self.assertEqual(validate_monotonic_code("app-debug-v0.2.0-code.5", existing), ("0.2.0", 5))


if __name__ == "__main__":
    unittest.main()
