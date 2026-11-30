import unittest
import sys
from datetime import datetime, timezone
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from orchestrator.approval_handoff import approval_binding, validate_handoff, validate_handoffs


SHA = "a" * 40
NOW = datetime(2026, 11, 30, 13, 0, tzinfo=timezone.utc)


def pending_request():
    return {
        "schema_version": "1.0.0",
        "request_id": "approval-001",
        "status": "pending",
        "action": {
            "name": "publish_release",
            "target": "mojtaba-arvin/android-sim-call-recorder",
            "arguments_sha256": "b" * 64,
        },
        "required_permission": "explicit repository owner approval",
        "reason": "A production release is requested after all release gates pass.",
        "expected_impact": "Publish an immutable versioned artifact to users.",
        "risk_class": "release_publication",
        "source_sha": SHA,
        "preconditions": ["Exact source SHA has passing required CI.", "Physical-device and signing gates are satisfied."],
        "rollback_plan": "Disable the release channel and publish a superseding advisory; do not rewrite tags.",
        "safe_resume_state": "Remain pending and do not execute any release action.",
        "requested_at": "2026-11-30T12:00:00Z",
        "expires_at": "2026-12-01T12:00:00Z",
    }


class ApprovalHandoffTests(unittest.TestCase):
    def test_pending_request_is_valid_and_does_not_authorize_execution(self):
        self.assertEqual([], validate_handoff(pending_request(), current_source_sha=SHA, now=NOW))

    def test_approval_is_bound_to_exact_action_and_source_sha(self):
        request = pending_request()
        request["status"] = "approved"
        request["approval"] = {
            "approved_by": "verified-owner-login",
            "approved_at": "2026-11-30T12:30:00Z",
            "source_sha": SHA,
            "binding_sha256": approval_binding(request),
        }
        self.assertEqual([], validate_handoff(request, current_source_sha=SHA, now=NOW))
        request["action"]["target"] = "different-target"
        self.assertTrue(any("scope" in error for error in validate_handoff(request, current_source_sha=SHA, now=NOW)))

    def test_stale_source_sha_is_rejected(self):
        self.assertTrue(any("stale" in error for error in validate_handoff(pending_request(), current_source_sha="c" * 40, now=NOW)))

    def test_expired_pending_request_must_transition_to_expired(self):
        request = pending_request()
        request["expires_at"] = "2026-11-30T12:30:00Z"
        self.assertTrue(any("transition it to expired" in error for error in validate_handoff(request, now=NOW)))
        request["status"] = "expired"
        self.assertEqual([], validate_handoff(request, now=NOW))

    def test_rejection_requires_real_actor_and_reason(self):
        request = pending_request()
        request["status"] = "rejected"
        request["rejection"] = {"rejected_by": "", "rejected_at": "2026-11-30T12:30:00Z", "reason": ""}
        errors = validate_handoff(request, now=NOW)
        self.assertTrue(any("real decision maker" in error for error in errors))
        self.assertTrue(any("reason is required" in error for error in errors))

    def test_execution_requires_matching_approved_source_and_evidence(self):
        request = pending_request()
        request["status"] = "executed"
        request["approval"] = {
            "approved_by": "verified-owner-login",
            "approved_at": "2026-11-30T12:30:00Z",
            "source_sha": SHA,
            "binding_sha256": approval_binding(request),
        }
        request["execution"] = {
            "executed_at": "2026-11-30T12:45:00Z",
            "source_sha": "c" * 40,
            "evidence_uri": "https://github.com/example/run/1",
        }
        self.assertTrue(any("execution source SHA" in error for error in validate_handoff(request, current_source_sha=SHA, now=NOW)))

    def test_sensitive_values_are_rejected(self):
        request = pending_request()
        request["metadata"] = {"apiToken": "redacted"}
        self.assertTrue(any("sensitive fields" in error for error in validate_handoff(request, now=NOW)))

    def test_unsupported_action_and_duplicate_request_ids_are_rejected(self):
        first = pending_request()
        first["action"]["name"] = "arbitrary_shell_command"
        errors = validate_handoffs([first, pending_request()], current_source_sha=SHA, now=NOW)
        self.assertTrue(any("allowlisted" in error for error in errors))
        self.assertTrue(any("IDs must be unique" in error for error in errors))

    def test_missing_rollback_or_resume_state_fails_closed(self):
        request = pending_request()
        request["rollback_plan"] = ""
        request["safe_resume_state"] = ""
        errors = validate_handoff(request, now=NOW)
        self.assertTrue(any("rollback_plan is required" in error for error in errors))
        self.assertTrue(any("safe_resume_state is required" in error for error in errors))


if __name__ == "__main__":
    unittest.main()

    def test_approval_is_also_bound_to_risk_impact_and_rollback_context(self):
        request = pending_request()
        request["status"] = "approved"
        request["approval"] = {
            "approved_by": "verified-owner-login",
            "approved_at": "2026-11-30T12:30:00Z",
            "source_sha": SHA,
            "binding_sha256": approval_binding(request),
        }
        request["rollback_plan"] = "Different rollback plan after approval."
        self.assertTrue(any("scope" in error for error in validate_handoff(request, current_source_sha=SHA, now=NOW)))
