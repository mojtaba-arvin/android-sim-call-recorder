#!/usr/bin/env python3
"""Validate the provider-neutral Remote Vault v1 draft using only Python stdlib."""

from __future__ import annotations

import json
import re
import sys
from datetime import datetime
from pathlib import Path
from typing import Any

REPO_ROOT = Path(__file__).resolve().parents[1]
CONTRACT_DIR = REPO_ROOT / "contracts" / "remote-vault" / "v1"
OPENAPI_PATH = CONTRACT_DIR / "openapi.json"
FORBIDDEN_PROPERTIES = {
    "phone", "phoneNumber", "phone_number", "participantPhone",
    "participantId", "contactName", "iccid", "imsi", "subscriberId",
    "subscriber_id", "simSlot", "sim_slot", "imei", "androidId",
    "android_id", "serialNumber", "serial_number",
}


class ContractValidationError(ValueError):
    pass


def load_json(path: Path) -> Any:
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        raise ContractValidationError(f"Cannot load {path.relative_to(REPO_ROOT)}: {exc}") from exc


def resolve_ref(ref: str, source_path: Path) -> tuple[Any, Path]:
    if ref.startswith("#/"):
        document = load_json(source_path)
        pointer = ref[2:]
        current: Any = document
        for part in pointer.split("/"):
            part = part.replace("~1", "/").replace("~0", "~")
            current = current[part]
        return current, source_path

    file_part, _, pointer = ref.partition("#")
    target = (source_path.parent / file_part).resolve()
    if CONTRACT_DIR.resolve() not in target.parents:
        raise ContractValidationError(f"External reference escapes contract directory: {ref}")
    document = load_json(target)
    current = document
    if pointer.startswith("/"):
        for part in pointer[1:].split("/"):
            part = part.replace("~1", "/").replace("~0", "~")
            current = current[part]
    return current, target


def validate_instance(instance: Any, schema: dict[str, Any], source_path: Path) -> list[str]:
    errors: list[str] = []
    if "$ref" in schema:
        try:
            target_schema, target_path = resolve_ref(schema["$ref"], source_path)
            errors.extend(validate_instance(instance, target_schema, target_path))
        except (ContractValidationError, KeyError, TypeError) as exc:
            errors.append(str(exc))
    if "type" in schema:
        expected = schema["type"]
        matches = {
            "object": isinstance(instance, dict),
            "array": isinstance(instance, list),
            "string": isinstance(instance, str),
            "integer": isinstance(instance, int) and not isinstance(instance, bool),
            "number": isinstance(instance, (int, float)) and not isinstance(instance, bool),
            "boolean": isinstance(instance, bool),
            "null": instance is None,
        }.get(expected, True)
        if not matches:
            return errors + [f"expected {expected}, got {type(instance).__name__}"]

    if "const" in schema and instance != schema["const"]:
        errors.append(f"value must equal {schema['const']!r}")
    if "enum" in schema and instance not in schema["enum"]:
        errors.append(f"value {instance!r} is not in enum {schema['enum']!r}")

    if isinstance(instance, str):
        if len(instance) < schema.get("minLength", 0):
            errors.append("string is shorter than minLength")
        if len(instance) > schema.get("maxLength", float("inf")):
            errors.append("string is longer than maxLength")
        if "pattern" in schema and re.fullmatch(schema["pattern"], instance) is None:
            errors.append(f"string does not match pattern {schema['pattern']!r}")
        if schema.get("format") == "uuid":
            if re.fullmatch(r"[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-8][0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}", instance) is None:
                errors.append("string is not a UUID")
        if schema.get("format") == "date-time":
            try:
                parsed = datetime.fromisoformat(instance.replace("Z", "+00:00"))
                if parsed.tzinfo is None:
                    errors.append("date-time must include a timezone")
            except ValueError:
                errors.append("string is not an RFC 3339 date-time")

    if isinstance(instance, (int, float)) and not isinstance(instance, bool):
        if instance < schema.get("minimum", float("-inf")):
            errors.append("number is below minimum")
        if instance > schema.get("maximum", float("inf")):
            errors.append("number is above maximum")

    if isinstance(instance, dict):
        missing = [key for key in schema.get("required", []) if key not in instance]
        if missing:
            errors.append(f"missing required properties: {', '.join(missing)}")
        properties = schema.get("properties", {})
        if schema.get("additionalProperties") is False:
            unexpected = sorted(set(instance) - set(properties))
            if unexpected:
                errors.append(f"unexpected properties: {', '.join(unexpected)}")
        for key, value in instance.items():
            if key in properties:
                errors.extend(
                    f"{key}: {message}"
                    for message in validate_instance(value, properties[key], source_path)
                )

    if isinstance(instance, list) and "items" in schema:
        for index, value in enumerate(instance):
            errors.extend(
                f"[{index}]: {message}"
                for message in validate_instance(value, schema["items"], source_path)
            )
    return errors


def walk(value: Any):
    if isinstance(value, dict):
        yield value
        for child in value.values():
            yield from walk(child)
    elif isinstance(value, list):
        for child in value:
            yield from walk(child)


def collect_contract_errors() -> list[str]:
    errors: list[str] = []
    try:
        openapi = load_json(OPENAPI_PATH)
    except ContractValidationError as exc:
        return [str(exc)]

    if openapi.get("openapi") != "3.1.0":
        errors.append("OpenAPI document must declare version 3.1.0")
    bearer = openapi.get("components", {}).get("securitySchemes", {}).get("bearerAuth", {})
    if bearer.get("type") != "http" or bearer.get("scheme") != "bearer":
        errors.append("authentication must use the provider-neutral HTTP bearer scheme")
    if "bearerFormat" in bearer:
        errors.append("bearer token format must not be provider-specific")

    paths = openapi.get("paths", {})
    required_operations = {
        "getSessionIdentity", "listDevices", "registerDevice", "revokeDevice",
        "createUpload", "getUpload", "cancelUpload", "appendUploadChunk",
        "completeUpload", "listRecordings", "getRecording", "deleteRecording",
        "downloadRecordingContent",
    }
    operation_ids = {
        operation.get("operationId")
        for path_item in paths.values()
        for method, operation in path_item.items()
        if method.lower() in {"get", "post", "put", "patch", "delete"} and isinstance(operation, dict)
    }
    missing_operations = sorted(required_operations - operation_ids)
    if missing_operations:
        errors.append("missing operations: " + ", ".join(missing_operations))

    for path, path_item in paths.items():
        path_parameters = path_item.get("parameters", [])
        for method, operation in path_item.items():
            if method.lower() not in {"post", "put", "patch", "delete"} or not isinstance(operation, dict):
                continue
            parameters = path_parameters + operation.get("parameters", [])
            has_idempotency = any(
                parameter.get("$ref") == "#/components/parameters/IdempotencyKey"
                or parameter.get("name") == "Idempotency-Key"
                for parameter in parameters
            )
            if not has_idempotency:
                errors.append(f"{method.upper()} {path} must require Idempotency-Key")

    upload = paths.get("/uploads/{uploadId}/content", {}).get("put", {})
    upload_headers = {
        parameter.get("name"): parameter
        for parameter in upload.get("parameters", [])
        if isinstance(parameter, dict)
    }
    for header in ("Content-Range", "Content-Digest"):
        if header not in upload_headers or upload_headers[header].get("required") is not True:
            errors.append(f"upload chunk operation must require {header}")
    digest_pattern = upload_headers.get("Content-Digest", {}).get("schema", {}).get("pattern", "")
    if "sha-256=:" not in digest_pattern:
        errors.append("Content-Digest must use RFC 9530 Structured Fields byte-sequence syntax")
    download = paths.get("/recordings/{recordingId}/content", {}).get("get", {})
    if not any(p.get("name") == "Range" for p in download.get("parameters", [])):
        errors.append("recording download must support Range requests")
    chunk_response = upload.get("responses", {}).get("204", {})
    if "Upload-Offset" not in chunk_response.get("headers", {}):
        errors.append("accepted upload chunk must return Upload-Offset")

    all_refs = [
        item["$ref"]
        for item in walk(openapi)
        if "$ref" in item and isinstance(item["$ref"], str)
    ]
    for ref in all_refs:
        if ref.startswith("./"):
            try:
                resolve_ref(ref, OPENAPI_PATH)
            except (ContractValidationError, KeyError, TypeError) as exc:
                errors.append(f"invalid external reference {ref}: {exc}")

    schema_dir = CONTRACT_DIR / "schemas"
    schemas = {}
    for path in sorted(schema_dir.glob("*.schema.json")):
        try:
            schema = load_json(path)
            schemas[path.name] = schema
            if schema.get("$schema") != "https://json-schema.org/draft/2020-12/schema":
                errors.append(f"{path.name} must use JSON Schema 2020-12")
            for node in walk(schema):
                for property_name in node.get("properties", {}):
                    if property_name in FORBIDDEN_PROPERTIES:
                        errors.append(f"{path.name} exposes forbidden property {property_name}")
                ref = node.get("$ref")
                if isinstance(ref, str) and not ref.startswith("#"):
                    try:
                        resolve_ref(ref, path)
                    except (ContractValidationError, KeyError, TypeError) as exc:
                        errors.append(f"{path.name} has invalid external reference {ref}: {exc}")
        except ContractValidationError as exc:
            errors.append(str(exc))

    examples = {
        "device-registration.json": "device-registration.schema.json",
        "device.json": "device.schema.json",
        "recording-metadata.json": "recording-metadata.schema.json",
        "upload-session.json": "upload-session.schema.json",
        "recording.json": "recording.schema.json",
        "problem.json": "problem.schema.json",
    }
    for example_name, schema_name in examples.items():
        example_path = CONTRACT_DIR / "examples" / example_name
        schema_path = schema_dir / schema_name
        try:
            instance = load_json(example_path)
            schema = schemas[schema_name]
            errors.extend(
                f"{example_name}: {message}"
                for message in validate_instance(instance, schema, schema_path)
            )
        except (ContractValidationError, KeyError) as exc:
            errors.append(str(exc))

    inline_examples = {
        "upload-create-request.json": "UploadCreateRequest",
        "upload-complete-request.json": "UploadCompleteRequest",
    }
    openapi_schemas = openapi.get("components", {}).get("schemas", {})
    for example_name, schema_name in inline_examples.items():
        try:
            instance = load_json(CONTRACT_DIR / "examples" / example_name)
            schema = openapi_schemas[schema_name]
            errors.extend(
                f"{example_name}: {message}"
                for message in validate_instance(instance, schema, OPENAPI_PATH)
            )
        except (ContractValidationError, KeyError) as exc:
            errors.append(str(exc))

    problem_schema = schemas.get("problem.schema.json", {})
    if not {"code", "retryable", "requestId"}.issubset(set(problem_schema.get("required", []))):
        errors.append("ProblemDetails must require code, retryable and requestId")
    if problem_schema.get("additionalProperties") is not False:
        errors.append("ProblemDetails must reject undeclared extension fields to preserve the privacy boundary")

    complete_schema = openapi.get("components", {}).get("schemas", {}).get("UploadCompleteRequest", {})
    complete_required = set(complete_schema.get("required", []))
    if not {"byteLength", "sha256"}.issubset(complete_required):
        errors.append("upload completion must require whole-object byteLength and sha256")

    readme = CONTRACT_DIR / "README.md"
    if readme.exists():
        text = readme.read_text(encoding="utf-8").lower()
        if "ambiguous response" not in text or "phone numbers" not in text:
            errors.append("README must document ambiguous-commit safety and metadata privacy")

    serialized = json.dumps(openapi, sort_keys=True).lower()
    if "ghif" in serialized:
        errors.append("OpenAPI contract must not contain Ghif-specific identifiers or routes")
    for path in sorted(schema_dir.glob("*.schema.json")):
        if "ghif" in path.read_text(encoding="utf-8").lower():
            errors.append(f"{path.name} must not contain Ghif-specific identifiers or routes")

    return errors


def main() -> int:
    errors = collect_contract_errors()
    if errors:
        print("Remote Vault contract validation failed:", file=sys.stderr)
        for error in errors:
            print(f"- {error}", file=sys.stderr)
        return 1
    print("Remote Vault v1 draft: OpenAPI, external schemas, privacy boundary and examples validated.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
