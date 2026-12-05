import unittest
import xml.etree.ElementTree as ET
from pathlib import Path


ROOT = Path(__file__).resolve().parents[2]
ANDROID_NS = "{http://schemas.android.com/apk/res/android}"
PRODUCTION_MANIFESTS = (
    "app/src/main/AndroidManifest.xml",
    "callrecorder-sdk/src/main/AndroidManifest.xml",
    "callrecorder-sdk-shizuku/src/main/AndroidManifest.xml",
)
RUNTIME_BUILD_FILES = (
    "app/build.gradle.kts",
    "callrecorder-sdk/build.gradle.kts",
    "callrecorder-sdk-shizuku/build.gradle.kts",
    "gradle/libs.versions.toml",
)
REMOTE_CLIENT_MARKERS = (
    "okhttp",
    "retrofit",
    "ktor-client",
    "aws-sdk",
    "firebase",
    "supabase",
    "volley",
    "graphql",
)


class LocalOnlyDeploymentTests(unittest.TestCase):
    def test_production_manifests_do_not_request_internet_permission(self):
        for relative_path in PRODUCTION_MANIFESTS:
            path = ROOT / relative_path
            self.assertTrue(path.is_file(), f"missing manifest: {relative_path}")
            manifest = ET.parse(path).getroot()
            permissions = {
                element.get(ANDROID_NS + "name")
                for element in manifest.iter()
                if element.tag in {
                    "uses-permission",
                    "uses-permission-sdk-23",
                    "uses-permission-sdk-m",
                }
            }
            self.assertNotIn(
                "android.permission.INTERNET",
                permissions,
                f"{relative_path} must remain independent of runtime network access",
            )

    def test_runtime_modules_do_not_declare_remote_service_clients(self):
        for relative_path in RUNTIME_BUILD_FILES:
            path = ROOT / relative_path
            self.assertTrue(path.is_file(), f"missing build file: {relative_path}")
            content = path.read_text(encoding="utf-8").lower()
            for marker in REMOTE_CLIENT_MARKERS:
                self.assertNotIn(
                    marker,
                    content,
                    f"{relative_path} must not add remote-service client {marker!r} to the local-only runtime",
                )


if __name__ == "__main__":
    unittest.main()
