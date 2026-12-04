from __future__ import annotations

import sys
import unittest
from pathlib import Path

SCRIPTS_DIR = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(SCRIPTS_DIR))

import validate_remote_vault_contract as contract  # noqa: E402


class RemoteVaultContractTests(unittest.TestCase):
    def test_contract_and_examples_validate(self):
        self.assertEqual([], contract.collect_contract_errors())

    def test_recording_metadata_rejects_sensitive_or_unknown_fields(self):
        schema_path = contract.CONTRACT_DIR / "schemas" / "recording-metadata.schema.json"
        schema = contract.load_json(schema_path)
        example = contract.load_json(contract.CONTRACT_DIR / "examples" / "recording-metadata.json")
        example["phoneNumber"] = "+15555550123"
        errors = contract.validate_instance(example, schema, schema_path)
        self.assertTrue(any("unexpected properties" in error for error in errors))

    def test_mutating_operations_require_idempotency(self):
        openapi = contract.load_json(contract.OPENAPI_PATH)
        for path, path_item in openapi["paths"].items():
            for method, operation in path_item.items():
                if method.lower() not in {"post", "put", "patch", "delete"}:
                    continue
                parameters = path_item.get("parameters", []) + operation.get("parameters", [])
                self.assertTrue(
                    any(
                        parameter.get("$ref") == "#/components/parameters/IdempotencyKey"
                        or parameter.get("name") == "Idempotency-Key"
                        for parameter in parameters
                    ),
                    f"{method.upper()} {path} is missing Idempotency-Key",
                )

    def test_upload_chunks_require_range_digest_and_offset(self):
        openapi = contract.load_json(contract.OPENAPI_PATH)
        operation = openapi["paths"]["/uploads/{uploadId}/content"]["put"]
        headers = {
            parameter.get("name"): parameter
            for parameter in operation["parameters"]
            if "name" in parameter
        }
        self.assertTrue(headers["Content-Range"]["required"])
        self.assertTrue(headers["Content-Digest"]["required"])
        self.assertIn("sha-256=:", headers["Content-Digest"]["schema"]["pattern"])
        self.assertIn("Upload-Offset", operation["responses"]["204"]["headers"])

    def test_bearer_auth_does_not_assume_token_format(self):
        openapi = contract.load_json(contract.OPENAPI_PATH)
        bearer = openapi["components"]["securitySchemes"]["bearerAuth"]
        self.assertEqual("http", bearer["type"])
        self.assertEqual("bearer", bearer["scheme"])
        self.assertNotIn("bearerFormat", bearer)

    def test_recording_source_is_a_coarse_category(self):
        schema = contract.load_json(
            contract.CONTRACT_DIR / "schemas" / "recording-metadata.schema.json"
        )
        self.assertEqual(
            ["MICROPHONE", "PRIVILEGED_CALL", "IMPORT"],
            schema["properties"]["source"]["enum"],
        )


if __name__ == "__main__":
    unittest.main()
