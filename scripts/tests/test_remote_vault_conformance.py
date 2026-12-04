from __future__ import annotations

import base64
import hashlib
import json
import os
import struct
import sys
import unittest
import uuid
from pathlib import Path
from urllib.error import HTTPError
from urllib.request import Request, urlopen

SCRIPTS_DIR = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(SCRIPTS_DIR))

from remote_vault_mock_server import MockRemoteVaultServer  # noqa: E402


def make_wav() -> bytes:
    sample_rate = 48_000
    channels = 1
    bits_per_sample = 16
    pcm = bytes(70_000)
    byte_rate = sample_rate * channels * bits_per_sample // 8
    block_align = channels * bits_per_sample // 8
    header = struct.pack(
        "<4sI4s4sIHHIIHH4sI",
        b"RIFF",
        36 + len(pcm),
        b"WAVE",
        b"fmt ",
        16,
        1,
        channels,
        sample_rate,
        byte_rate,
        block_align,
        bits_per_sample,
        b"data",
        len(pcm),
    )
    return header + pcm


class RemoteVaultConformanceTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        configured_url = os.environ.get("REMOTE_VAULT_CONFORMANCE_BASE_URL")
        configured_token = os.environ.get("REMOTE_VAULT_CONFORMANCE_TOKEN")
        cls.mock_server = None
        if configured_url and configured_token:
            cls.base_url = configured_url.rstrip("/")
            cls.token = configured_token
            cls.external_server = True
        else:
            cls.mock_server = MockRemoteVaultServer().start()
            cls.base_url = cls.mock_server.base_url
            cls.token = "test-token"
            cls.external_server = False

    @classmethod
    def tearDownClass(cls):
        if cls.mock_server is not None:
            cls.mock_server.close()

    def request(self, method, path, body=None, headers=None, token_marker=True):
        request_headers = {"Accept": "application/json"}
        if token_marker and self.token:
            request_headers["Authorization"] = f"Bearer {self.token}"
        request_headers.update(headers or {})
        data = body
        if isinstance(body, dict):
            data = json.dumps(body, separators=(",", ":")).encode("utf-8")
            request_headers.setdefault("Content-Type", "application/json")
        request = Request(self.base_url + path, data=data, headers=request_headers, method=method)
        try:
            with urlopen(request, timeout=10) as response:
                return response.status, dict(response.headers.items()), response.read()
        except HTTPError as error:
            return error.code, dict(error.headers.items()), error.read()

    def json_request(self, method, path, body=None, headers=None, token_marker=True):
        status, response_headers, raw = self.request(method, path, body, headers, token_marker)
        value = json.loads(raw.decode("utf-8")) if raw else None
        return status, response_headers, value

    def register_device(self):
        payload = {
            "clientDeviceId": str(uuid.uuid4()),
            "platform": "ANDROID",
            "appVersion": "1.0.0-test",
            "sdkVersion": "1.0.0-test",
        }
        key = str(uuid.uuid4())
        status, _, device = self.json_request(
            "POST", "/devices", payload, {"Idempotency-Key": key}
        )
        self.assertEqual(201, status)
        return device, payload, key

    def create_upload(self):
        device, _, _ = self.register_device()
        wav = make_wav()
        metadata = {
            "clientRecordingId": str(uuid.uuid4()),
            "deviceId": device["deviceId"],
            "recordedAt": "2026-12-04T03:30:00Z",
            "durationMs": 729,
            "source": "PRIVILEGED_CALL",
            "audioFormat": {
                "container": "WAV",
                "encoding": "PCM_S16LE",
                "sampleRateHz": 48_000,
                "channelCount": 1,
                "byteLength": len(wav),
                "sha256": hashlib.sha256(wav).hexdigest(),
            },
        }
        status, _, session = self.json_request(
            "POST",
            "/uploads",
            {"recording": metadata},
            {"Idempotency-Key": str(uuid.uuid4())},
        )
        self.assertEqual(201, status)
        return session, wav, metadata

    def upload_chunks(self, session, wav):
        first = wav[:65_536]
        first_digest = base64.b64encode(hashlib.sha256(first).digest()).decode("ascii")
        first_headers = {
            "Content-Range": f"bytes 0-{len(first) - 1}/{len(wav)}",
            "Content-Digest": f"sha-256=:{first_digest}:",
            "Idempotency-Key": str(uuid.uuid4()),
            "Content-Type": "application/octet-stream",
        }
        status, headers, _ = self.request(
            "PUT", f"/uploads/{session['uploadId']}/content", first, first_headers
        )
        self.assertEqual(204, status)
        self.assertEqual(str(len(first)), headers.get("Upload-Offset"))

        # A retry with the same key/body must not append the same bytes twice.
        status, headers, _ = self.request(
            "PUT", f"/uploads/{session['uploadId']}/content", first, first_headers
        )
        self.assertEqual(204, status)
        self.assertEqual(str(len(first)), headers.get("Upload-Offset"))

        remainder = wav[len(first):]
        remainder_digest = base64.b64encode(hashlib.sha256(remainder).digest()).decode("ascii")
        remainder_headers = {
            "Content-Range": f"bytes {len(first)}-{len(wav) - 1}/{len(wav)}",
            "Content-Digest": f"sha-256=:{remainder_digest}:",
            "Idempotency-Key": str(uuid.uuid4()),
            "Content-Type": "application/octet-stream",
        }
        status, headers, _ = self.request(
            "PUT", f"/uploads/{session['uploadId']}/content", remainder, remainder_headers
        )
        self.assertEqual(204, status)
        self.assertEqual(str(len(wav)), headers.get("Upload-Offset"))

    def test_authentication_and_device_registration_idempotency(self):
        status, _, _ = self.json_request("GET", "/whoami", token_marker=False)
        self.assertEqual(401, status)

        status, _, identity = self.json_request("GET", "/whoami")
        self.assertEqual(200, status)
        self.assertIn("vault:write", identity["scopes"])

        payload = {
            "clientDeviceId": str(uuid.uuid4()),
            "platform": "ANDROID",
            "appVersion": "1.0.0-test",
            "sdkVersion": "1.0.0-test",
        }
        key = str(uuid.uuid4())
        status, _, first = self.json_request("POST", "/devices", payload, {"Idempotency-Key": key})
        self.assertEqual(201, status)
        status, _, replay = self.json_request("POST", "/devices", payload, {"Idempotency-Key": key})
        self.assertEqual(200, status)
        self.assertEqual(first["deviceId"], replay["deviceId"])

        conflicting = dict(payload)
        conflicting["clientDeviceId"] = str(uuid.uuid4())
        status, _, problem = self.json_request(
            "POST", "/devices", conflicting, {"Idempotency-Key": key}
        )
        self.assertEqual(409, status)
        self.assertEqual("IDEMPOTENCY_CONFLICT", problem["code"])

        delete_key = str(uuid.uuid4())
        status, _, _ = self.json_request(
            "DELETE", f"/devices/{first['deviceId']}", headers={"Idempotency-Key": delete_key}
        )
        self.assertEqual(204, status)
        status, _, _ = self.json_request(
            "DELETE", f"/devices/{first['deviceId']}", headers={"Idempotency-Key": str(uuid.uuid4())}
        )
        self.assertEqual(204, status)

        wav = make_wav()
        metadata = {
            "clientRecordingId": str(uuid.uuid4()),
            "deviceId": first["deviceId"],
            "recordedAt": "2026-12-04T03:30:00Z",
            "durationMs": 729,
            "source": "MICROPHONE",
            "audioFormat": {
                "container": "WAV",
                "encoding": "PCM_S16LE",
                "sampleRateHz": 48_000,
                "channelCount": 1,
                "byteLength": len(wav),
                "sha256": hashlib.sha256(wav).hexdigest(),
            },
        }
        status, _, problem = self.json_request(
            "POST", "/uploads", {"recording": metadata},
            {"Idempotency-Key": str(uuid.uuid4())},
        )
        self.assertEqual(403, status)
        self.assertEqual("DEVICE_NOT_ACTIVE", problem["code"])

    def test_upload_creation_is_idempotent(self):
        device, _, _ = self.register_device()
        wav = make_wav()
        metadata = {
            "clientRecordingId": str(uuid.uuid4()),
            "deviceId": device["deviceId"],
            "recordedAt": "2026-12-04T03:30:00Z",
            "durationMs": 729,
            "source": "MICROPHONE",
            "audioFormat": {
                "container": "WAV",
                "encoding": "PCM_S16LE",
                "sampleRateHz": 48_000,
                "channelCount": 1,
                "byteLength": len(wav),
                "sha256": hashlib.sha256(wav).hexdigest(),
            },
        }
        payload = {"recording": metadata}
        key = str(uuid.uuid4())
        status, _, first = self.json_request(
            "POST", "/uploads", payload, {"Idempotency-Key": key}
        )
        self.assertEqual(201, status)
        status, _, replay = self.json_request(
            "POST", "/uploads", payload, {"Idempotency-Key": key}
        )
        self.assertEqual(200, status)
        self.assertEqual(first["uploadId"], replay["uploadId"])

        conflict = {"recording": dict(metadata)}
        conflict["recording"]["clientRecordingId"] = str(uuid.uuid4())
        status, _, problem = self.json_request(
            "POST", "/uploads", conflict, {"Idempotency-Key": key}
        )
        self.assertEqual(409, status)
        self.assertEqual("IDEMPOTENCY_CONFLICT", problem["code"])

        self.request(
            "DELETE", f"/uploads/{first['uploadId']}",
            headers={"Idempotency-Key": str(uuid.uuid4())},
        )
        self.request(
            "DELETE", f"/devices/{device['deviceId']}",
            headers={"Idempotency-Key": str(uuid.uuid4())},
        )

    def test_resumable_upload_integrity_range_download_and_idempotent_delete(self):
        session, wav, metadata = self.create_upload()
        self.upload_chunks(session, wav)

        digest = hashlib.sha256(wav).hexdigest()
        complete_key = str(uuid.uuid4())
        complete_body = {"byteLength": len(wav), "sha256": digest}
        status, _, recording = self.json_request(
            "POST",
            f"/uploads/{session['uploadId']}/complete",
            complete_body,
            {"Idempotency-Key": complete_key},
        )
        self.assertEqual(200, status)
        self.assertEqual("AVAILABLE", recording["state"])
        replay_status, _, replay = self.json_request(
            "POST",
            f"/uploads/{session['uploadId']}/complete",
            complete_body,
            {"Idempotency-Key": complete_key},
        )
        self.assertEqual(200, replay_status)
        self.assertEqual(recording["recordingId"], replay["recordingId"])
        self.assertEqual(metadata["audioFormat"]["sha256"], recording["audioFormat"]["sha256"])

        status, _, stored = self.json_request("GET", f"/recordings/{recording['recordingId']}")
        self.assertEqual(200, status)
        self.assertEqual(recording["recordingId"], stored["recordingId"])
        list_status, _, page = self.json_request("GET", "/recordings")
        self.assertEqual(200, list_status)
        self.assertTrue(any(item["recordingId"] == recording["recordingId"] for item in page["items"]))

        status, headers, content = self.request(
            "GET",
            f"/recordings/{recording['recordingId']}/content",
            headers={"Range": "bytes=0-127"},
        )
        self.assertEqual(206, status)
        self.assertEqual(wav[:128], content)
        self.assertEqual(f"bytes 0-127/{len(wav)}", headers.get("Content-Range"))
        self.assertEqual(f'"{digest}"', headers.get("ETag"))

        suffix_status, _, suffix_content = self.request(
            "GET",
            f"/recordings/{recording['recordingId']}/content",
            headers={"Range": "bytes=-128"},
        )
        self.assertEqual(206, suffix_status)
        self.assertEqual(wav[-128:], suffix_content)

        if_range_status, _, full_content = self.request(
            "GET",
            f"/recordings/{recording['recordingId']}/content",
            headers={"Range": "bytes=0-127", "If-Range": '"different-etag"'},
        )
        self.assertEqual(200, if_range_status)
        self.assertEqual(wav, full_content)

        status, _, _ = self.request(
            "DELETE", f"/recordings/{recording['recordingId']}",
            headers={"Idempotency-Key": str(uuid.uuid4())},
        )
        self.assertIn(status, (202, 204))
        status, _, _ = self.request(
            "DELETE", f"/recordings/{recording['recordingId']}",
            headers={"Idempotency-Key": str(uuid.uuid4())},
        )
        self.assertIn(status, (202, 204))
        status, _, after_delete = self.json_request("GET", f"/recordings/{recording['recordingId']}")
        self.assertIn(status, (200, 404))
        if status == 200:
            self.assertIn(after_delete["state"], ("DELETION_PENDING", "DELETED"))
        self.request(
            "DELETE", f"/devices/{metadata['deviceId']}",
            headers={"Idempotency-Key": str(uuid.uuid4())},
        )

    def test_upload_rejects_offset_gap_and_chunk_digest_mismatch(self):
        session, wav, metadata = self.create_upload()
        first = wav[:65_536]
        digest = base64.b64encode(hashlib.sha256(first).digest()).decode("ascii")

        status, _, problem = self.request(
            "PUT",
            f"/uploads/{session['uploadId']}/content",
            first,
            {
                "Content-Range": f"bytes 1-{len(first)}/{len(wav)}",
                "Content-Digest": f"sha-256=:{digest}:",
                "Idempotency-Key": str(uuid.uuid4()),
                "Content-Type": "application/octet-stream",
            },
        )
        self.assertEqual(409, status)
        self.assertEqual("UPLOAD_OFFSET_CONFLICT", json.loads(problem)["code"])

        status, _, problem = self.request(
            "PUT",
            f"/uploads/{session['uploadId']}/content",
            first,
            {
                "Content-Range": f"bytes 0-{len(first) - 1}/{len(wav)}",
                "Content-Digest": "sha-256=:AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=:",
                "Idempotency-Key": str(uuid.uuid4()),
                "Content-Type": "application/octet-stream",
            },
        )
        self.assertEqual(422, status)
        self.assertEqual("CHUNK_DIGEST_MISMATCH", json.loads(problem)["code"])

        status, _, _ = self.request(
            "DELETE", f"/uploads/{session['uploadId']}",
            headers={"Idempotency-Key": str(uuid.uuid4())},
        )
        self.assertEqual(204, status)
        self.request(
            "DELETE", f"/devices/{metadata['deviceId']}",
            headers={"Idempotency-Key": str(uuid.uuid4())},
        )

    def test_completion_rejects_whole_object_hash_mismatch(self):
        session, wav, metadata = self.create_upload()
        self.upload_chunks(session, wav)
        status, _, problem = self.json_request(
            "POST",
            f"/uploads/{session['uploadId']}/complete",
            {"byteLength": len(wav), "sha256": "0" * 64},
            {"Idempotency-Key": str(uuid.uuid4())},
        )
        self.assertEqual(422, status)
        self.assertEqual("CONTENT_DIGEST_MISMATCH", problem["code"])

        status, _, upload = self.json_request("GET", f"/uploads/{session['uploadId']}")
        self.assertEqual(200, status)
        self.assertEqual("OPEN", upload["state"])
        cancel_status, _, _ = self.request(
            "DELETE", f"/uploads/{session['uploadId']}",
            headers={"Idempotency-Key": str(uuid.uuid4())},
        )
        self.assertEqual(204, cancel_status)
        self.request(
            "DELETE", f"/devices/{metadata['deviceId']}",
            headers={"Idempotency-Key": str(uuid.uuid4())},
        )


if __name__ == "__main__":
    unittest.main()
