import re
import unittest
from pathlib import Path


class MavenRepositoryPolicyTests(unittest.TestCase):
    def test_all_maven_central_groups_use_mirror_before_fallback(self):
        root = Path(__file__).resolve().parents[2]
        settings = (root / "settings.gradle.kts").read_text(encoding="utf-8")
        match = re.search(
            r"dependencyResolutionManagement\s*\{(?P<body>.*?)\n\}",
            settings,
            flags=re.DOTALL,
        )
        self.assertIsNotNone(match, "dependencyResolutionManagement block is required")
        body = match.group("body")
        mirror_start = body.index('name = "ReliabilityMavenCentralMirror"')
        mirror_end = body.index(
            "        }",
            body.index(
                'url = uri("https://maven-central.storage-download.googleapis.com/maven2/")',
                mirror_start,
            ),
        )
        mirror = body[mirror_start:mirror_end]
        self.assertNotIn("content {", mirror, "the mirror must not be restricted to a partial set of groups")
        fallback = body.index("mavenCentral()", mirror_end)
        self.assertGreater(fallback, mirror_end, "Maven Central must remain after the mirror as fallback")


if __name__ == "__main__":
    unittest.main()
