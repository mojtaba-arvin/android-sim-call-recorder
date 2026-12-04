"""Small in-memory HTTP reference server used only by Remote Vault conformance tests."""

from __future__ import annotations

import base64
import hashlib
import json
import re
import threading
import uuid
from datetime import datetime, timedelta, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from typing import Any
from urllib.parse import urlsplit

from validate_remote_vault_contract import CONTRACT_DIR, load_json, validate_instance


def utc_now() -> str:
    return datetime.now(timezone.utc).isoformat(timespec="seconds").replace("+00:00", "Z")


def utc_after(days: int) -> str:
    return (datetime.now(timezone.utc) + timedelta(days=days)).isoformat(timespec="seconds").replace("+00:00", "Z")


class MockState:
    def __init__(self) -> None:
        self.lock = threading.RLock()
        self.devices: dict[str, dict[str, Any]] = {}
        self.uploads: dict[str, dict[str, Any]] = {}
        self.recordings: dict[str, dict[str, Any]] = {}
        self.idempotency: dict[tuple[str, str, str], dict[str, Any]] = {}


def make_handler(state: MockState):
    class Handler(BaseHTTPRequestHandler):
        server_version = "RemoteVaultMock/1"

        def log_message(self, _format: str, *args: Any) -> None:
            return

        def _send(self, status: int, body: bytes = b"", content_type: str | None = None,
                  headers: dict[str, str] | None = None) -> None:
            self.send_response(status)
            if content_type:
                self.send_header("Content-Type", content_type)
            self.send_header("Remote-Vault-Version", "1")
            self.send_header("Content-Length", str(len(body)))
            for key, value in (headers or {}).items():
                self.send_header(key, value)
            self.end_headers()
            if body:
                self.wfile.write(body)

        def _json(self, status: int, value: Any, headers: dict[str, str] | None = None,
                  content_type: str = "application/json") -> None:
            self._send(status, json.dumps(value, separators=(",", ":")).encode("utf-8"), content_type, headers)

        def _empty(self, status: int = 204, headers: dict[str, str] | None = None) -> None:
            self._send(status, b"", None, headers)

        def _problem_value(self, status: int, code: str, title: str, retryable: bool = False) -> dict[str, Any]:
            return {
                "type": f"https://errors.example.invalid/remote-vault/{code.lower().replace('_', '-')}",
                "title": title,
                "status": status,
                "code": code,
                "retryable": retryable,
                "requestId": "req_" + uuid.uuid4().hex[:16],
            }

        def _problem(self, status: int, code: str, title: str, retryable: bool = False) -> None:
            self._json(status, self._problem_value(status, code, title, retryable),
                       content_type="application/problem+json")

        @staticmethod
        def _public_recording(recording: dict[str, Any]) -> dict[str, Any]:
            return {key: value for key, value in recording.items() if key != "content"}

        def _authorized(self) -> bool:
            if self.headers.get("Authorization") == "Bearer test-token":
                return True
            self._problem(401, "UNAUTHENTICATED", "A valid bearer access token is required.")
            return False

        def _body(self) -> bytes:
            length = int(self.headers.get("Content-Length", "0"))
            return self.rfile.read(length) if length else b""

        def _json_body(self) -> tuple[dict[str, Any] | None, bytes]:
            raw = self._body()
            try:
                value = json.loads(raw.decode("utf-8"))
            except (UnicodeDecodeError, json.JSONDecodeError):
                self._problem(400, "INVALID_JSON", "Request body must be valid JSON.")
                return None, raw
            if not isinstance(value, dict):
                self._problem(400, "INVALID_JSON", "Request body must be a JSON object.")
                return None, raw
            return value, raw

        def _mutate(self, method: str, path: str, raw: bytes, action,
                    extra_fingerprint: bytes = b"") -> None:
            key = self.headers.get("Idempotency-Key", "")
            if not 16 <= len(key) <= 128:
                self._problem(400, "IDEMPOTENCY_KEY_REQUIRED", "A valid Idempotency-Key is required.")
                return
            fingerprint = hashlib.sha256(
                method.encode() + b"\n" + path.encode() + b"\n" + raw + b"\n" + extra_fingerprint
            ).hexdigest()
            identity = ("test-subject", method, path + "|" + key)
            with state.lock:
                previous = state.idempotency.get(identity)
                if previous:
                    if previous["fingerprint"] != fingerprint:
                        self._problem(409, "IDEMPOTENCY_CONFLICT", "The key was already used for a different request.")
                        return
                    replay_status = 200 if previous["status"] == 201 else previous["status"]
                    self._send(replay_status, previous["body"], previous["content_type"], previous["headers"])
                    return
                status, response, headers, content_type = action()
                body = response if isinstance(response, bytes) else json.dumps(
                    response, separators=(",", ":")
                ).encode("utf-8") if response is not None else b""
                if 200 <= status < 300:
                    state.idempotency[identity] = {
                        "fingerprint": fingerprint,
                        "status": status,
                        "body": body,
                        "content_type": content_type,
                        "headers": headers,
                    }
                self._send(status, body, content_type, headers)

        def _schema_errors(self, value: dict[str, Any], schema_name: str) -> list[str]:
            schema_path = CONTRACT_DIR / "schemas" / schema_name
            schema = load_json(schema_path)
            return validate_instance(value, schema, schema_path)

        def _openapi_schema_errors(self, value: dict[str, Any], schema_name: str) -> list[str]:
            openapi_path = CONTRACT_DIR / "openapi.json"
            openapi = load_json(openapi_path)
            schema = openapi["components"]["schemas"][schema_name]
            return validate_instance(value, schema, openapi_path)

        def do_GET(self) -> None:
            if not self._authorized():
                return
            path = urlsplit(self.path).path
            parts = [part for part in path.split("/") if part]
            if parts == ["v1", "whoami"]:
                self._json(200, {
                    "subjectId": "test-subject",
                    "scopes": ["vault:read", "vault:write", "devices:manage"],
                    "expiresAt": utc_after(1),
                })
                return
            if parts == ["v1", "devices"]:
                self._json(200, {"items": list(state.devices.values())})
                return
            if len(parts) == 3 and parts[:2] == ["v1", "uploads"]:
                upload = state.uploads.get(parts[2])
                if upload is None:
                    self._problem(404, "UPLOAD_NOT_FOUND", "Upload was not found.")
                else:
                    self._json(200, upload["session"])
                return
            if parts == ["v1", "recordings"]:
                self._json(200, {"items": [
                    self._public_recording(recording) for recording in state.recordings.values()
                    if recording["state"] == "AVAILABLE"
                ]})
                return
            if len(parts) == 3 and parts[:2] == ["v1", "recordings"]:
                recording = state.recordings.get(parts[2])
                if recording is None or recording["state"] != "AVAILABLE":
                    self._problem(404, "RECORDING_NOT_FOUND", "Recording was not found.")
                else:
                    self._json(200, self._public_recording(recording))
                return
            if len(parts) == 4 and parts[:2] == ["v1", "recordings"] and parts[3] == "content":
                recording = state.recordings.get(parts[2])
                if recording is None or recording["state"] != "AVAILABLE":
                    self._problem(404, "RECORDING_NOT_FOUND", "Recording content was not found.")
                    return
                content = recording["content"]
                etag = '"' + recording["audioFormat"]["sha256"] + '"'
                range_header = self.headers.get("Range")
                headers = {"ETag": etag, "Accept-Ranges": "bytes"}
                if not range_header or (
                    self.headers.get("If-Range") and self.headers.get("If-Range") != etag
                ):
                    self._send(200, content, "audio/wav", headers)
                    return
                match = re.fullmatch(r"bytes=(\d*)-(\d*)", range_header)
                if match is None or (not match.group(1) and not match.group(2)):
                    self._problem(416, "RANGE_NOT_SATISFIABLE", "The requested byte range is invalid.")
                    return
                if not match.group(1):
                    suffix_length = int(match.group(2))
                    if suffix_length <= 0:
                        self._problem(416, "RANGE_NOT_SATISFIABLE", "The requested suffix range is invalid.")
                        return
                    start = max(0, len(content) - suffix_length)
                    end = len(content) - 1
                else:
                    start = int(match.group(1))
                    end = int(match.group(2)) if match.group(2) else len(content) - 1
                if start >= len(content) or end < start:
                    self._problem(416, "RANGE_NOT_SATISFIABLE", "The requested byte range is outside the object.")
                    return
                end = min(end, len(content) - 1)
                headers["Content-Range"] = f"bytes {start}-{end}/{len(content)}"
                self._send(206, content[start:end + 1], "audio/wav", headers)
                return
            self._problem(404, "RESOURCE_NOT_FOUND", "Resource was not found.")

        def do_POST(self) -> None:
            if not self._authorized():
                return
            path = urlsplit(self.path).path
            value, raw = self._json_body()
            if value is None:
                return

            if path == "/v1/devices":
                errors = self._schema_errors(value, "device-registration.schema.json")
                if errors:
                    self._problem(422, "INVALID_DEVICE_REGISTRATION", "Device registration is invalid.")
                    return

                def register():
                    device_id = str(uuid.uuid4())
                    device = {
                        "deviceId": device_id,
                        "clientDeviceId": value["clientDeviceId"],
                        "platform": "ANDROID",
                        "state": "ACTIVE",
                        "createdAt": utc_now(),
                    }
                    if value.get("displayName"):
                        device["displayName"] = value["displayName"]
                    state.devices[device_id] = device
                    return 201, device, {}, "application/json"

                self._mutate("POST", path, raw, register)
                return

            if path == "/v1/uploads":
                request_errors = self._openapi_schema_errors(value, "UploadCreateRequest")
                if request_errors:
                    self._problem(422, "INVALID_UPLOAD_REQUEST", "Upload request is invalid.")
                    return
                recording = value.get("recording")
                if not isinstance(recording, dict):
                    self._problem(422, "INVALID_RECORDING_METADATA", "The recording metadata is required.")
                    return
                errors = self._schema_errors(recording, "recording-metadata.schema.json")
                if errors:
                    self._problem(422, "INVALID_RECORDING_METADATA", "The recording metadata is invalid.")
                    return
                device = state.devices.get(recording["deviceId"])
                if device is None or device["state"] != "ACTIVE":
                    self._problem(403, "DEVICE_NOT_ACTIVE", "The registered device is not active.")
                    return

                def create_upload():
                    upload_id = str(uuid.uuid4())
                    recording_id = str(uuid.uuid4())
                    session = {
                        "uploadId": upload_id,
                        "recordingId": recording_id,
                        "state": "OPEN",
                        "nextOffset": 0,
                        "totalBytes": recording["audioFormat"]["byteLength"],
                        "chunkSizeBytes": 65536,
                        "expiresAt": utc_after(1),
                    }
                    state.uploads[upload_id] = {
                        "session": session,
                        "metadata": recording,
                        "content": bytearray(),
                    }
                    return 201, session, {}, "application/json"

                self._mutate("POST", path, raw, create_upload)
                return

            if len(path.split("/")) == 5 and path.startswith("/v1/uploads/") and path.endswith("/complete"):
                upload_id = path.split("/")[3]
                upload = state.uploads.get(upload_id)
                if upload is None:
                    self._problem(404, "UPLOAD_NOT_FOUND", "Upload was not found.")
                    return
                request_errors = self._openapi_schema_errors(value, "UploadCompleteRequest")
                if request_errors:
                    self._problem(422, "INVALID_UPLOAD_COMPLETION", "Upload completion request is invalid.")
                    return

                def complete():
                    session = upload["session"]
                    content = bytes(upload["content"])
                    expected_length = value.get("byteLength")
                    expected_hash = value.get("sha256")
                    actual_hash = hashlib.sha256(content).hexdigest()
                    metadata = upload["metadata"]["audioFormat"]
                    if session["state"] != "OPEN":
                        if session["state"] == "COMMITTED":
                            return 200, self._public_recording(state.recordings[session["recordingId"]]), {}, "application/json"
                        return 409, self._problem_value(409, "UPLOAD_NOT_OPEN", "Upload is not open."), {}, "application/problem+json"
                    if (
                        expected_length != session["totalBytes"]
                        or len(content) != session["totalBytes"]
                        or expected_hash != actual_hash
                        or expected_hash != metadata["sha256"]
                    ):
                        return 422, self._problem_value(
                            422, "CONTENT_DIGEST_MISMATCH", "Whole-object integrity verification failed."
                        ), {}, "application/problem+json"
                    recording = dict(upload["metadata"])
                    recording.update({
                        "recordingId": session["recordingId"],
                        "state": "AVAILABLE",
                        "createdAt": utc_now(),
                        "content": content,
                    })
                    recording["audioFormat"] = dict(recording["audioFormat"])
                    state.recordings[session["recordingId"]] = recording
                    session["state"] = "COMMITTED"
                    response = {key: item for key, item in recording.items() if key != "content"}
                    return 200, response, {}, "application/json"

                self._mutate("POST", path, raw, complete)
                return

            self._problem(404, "RESOURCE_NOT_FOUND", "Resource was not found.")

        def do_PUT(self) -> None:
            if not self._authorized():
                return
            path = urlsplit(self.path).path
            match_path = re.fullmatch(r"/v1/uploads/([0-9a-fA-F-]+)/content", path)
            if match_path is None:
                self._problem(404, "RESOURCE_NOT_FOUND", "Resource was not found.")
                return
            upload_id = match_path.group(1)
            raw = self._body()
            content_range = self.headers.get("Content-Range", "")
            digest = self.headers.get("Content-Digest", "")
            extra = (content_range + "\n" + digest).encode()
            upload = state.uploads.get(upload_id)
            if upload is None:
                self._problem(404, "UPLOAD_NOT_FOUND", "Upload was not found.")
                return

            def append_chunk():
                session = upload["session"]
                range_match = re.fullmatch(r"bytes (\d+)-(\d+)/(\d+)", content_range)
                if range_match is None:
                    return 400, self._problem_value(400, "INVALID_CONTENT_RANGE", "Content-Range is invalid."), {}, "application/problem+json"
                start, end, total = map(int, range_match.groups())
                if (
                    session["state"] != "OPEN"
                    or total != session["totalBytes"]
                    or end < start
                    or end >= total
                    or len(raw) != end - start + 1
                    or start != session["nextOffset"]
                ):
                    return 409, self._problem_value(409, "UPLOAD_OFFSET_CONFLICT", "Chunk does not begin at the expected upload offset."), {}, "application/problem+json"
                digest_match = re.fullmatch(r"sha-256=:([A-Za-z0-9+/]+={0,2}):", digest)
                if digest_match is None:
                    return 400, self._problem_value(400, "INVALID_CHUNK_DIGEST", "Content-Digest header is invalid."), {}, "application/problem+json"
                expected = base64.b64encode(hashlib.sha256(raw).digest()).decode("ascii")
                if digest_match.group(1) != expected:
                    return 422, self._problem_value(422, "CHUNK_DIGEST_MISMATCH", "Chunk digest verification failed."), {}, "application/problem+json"
                upload["content"].extend(raw)
                session["nextOffset"] = len(upload["content"])
                return 204, None, {"Upload-Offset": str(session["nextOffset"])}, None

            self._mutate("PUT", path, raw, append_chunk, extra)

        def do_DELETE(self) -> None:
            if not self._authorized():
                return
            path = urlsplit(self.path).path
            parts = [part for part in path.split("/") if part]
            raw = b""

            if len(parts) == 3 and parts[:2] == ["v1", "devices"]:
                device_id = parts[2]

                def revoke():
                    device = state.devices.get(device_id)
                    if device is not None:
                        device["state"] = "REVOKED"
                    return 204, None, {}, None

                self._mutate("DELETE", path, raw, revoke)
                return

            if len(parts) == 3 and parts[:2] == ["v1", "uploads"]:
                upload_id = parts[2]

                def cancel():
                    upload = state.uploads.get(upload_id)
                    if upload is not None and upload["session"]["state"] == "OPEN":
                        upload["session"]["state"] = "CANCELLED"
                        upload["content"].clear()
                    return 204, None, {}, None

                self._mutate("DELETE", path, raw, cancel)
                return

            if len(parts) == 3 and parts[:2] == ["v1", "recordings"]:
                recording_id = parts[2]

                def delete_recording():
                    recording = state.recordings.get(recording_id)
                    if recording is not None:
                        recording["state"] = "DELETED"
                        recording.pop("content", None)
                    return 204, None, {}, None

                self._mutate("DELETE", path, raw, delete_recording)
                return

            self._problem(404, "RESOURCE_NOT_FOUND", "Resource was not found.")

    return Handler


class MockRemoteVaultServer:
    def __init__(self) -> None:
        self.state = MockState()
        self.server = ThreadingHTTPServer(("127.0.0.1", 0), make_handler(self.state))
        self.thread = threading.Thread(target=self.server.serve_forever, daemon=True)
        self.base_url = f"http://127.0.0.1:{self.server.server_address[1]}/v1"

    def start(self) -> "MockRemoteVaultServer":
        self.thread.start()
        return self

    def close(self) -> None:
        self.server.shutdown()
        self.server.server_close()
        self.thread.join(timeout=2)

    def __enter__(self) -> "MockRemoteVaultServer":
        return self.start()

    def __exit__(self, _exc_type, _exc, _traceback) -> None:
        self.close()
