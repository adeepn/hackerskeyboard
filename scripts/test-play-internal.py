# SPDX-License-Identifier: Apache-2.0
"""Exercise the two release gates and recovery from an ambiguous commit."""
import json
import os
import tempfile
from pathlib import Path
import hashlib
import unittest
from unittest.mock import Mock, patch

from play_gate import REPO, authorized, version
from play_internal import deliver, lifecycle, wait_for_visibility, main

DATA = b"verified bundle"
DIGEST = hashlib.sha256(DATA).hexdigest()
SHA = "a" * 40
CODE = 2000008


class DeliveryTests(unittest.TestCase):
    def test_event(self):
        self.assertTrue(authorized("push", REPO, "refs/heads/v2"))
        for event in ("pull_request", "workflow_dispatch", "pull_request_target"):
            self.assertFalse(authorized(event, REPO, "refs/heads/v2"))
        self.assertFalse(authorized("push", "fork/repo", "refs/heads/v2"))
        self.assertFalse(authorized("push", REPO, "refs/heads/topic"))

    def test_version(self):
        self.assertEqual(version(2000007, 1, 2000007), CODE)
        for args in [(2000006, 2, 1), (2000007, 1, CODE), (2100000000, 1, 1)]:
            with self.assertRaises(ValueError):
                version(*args)

    def setUp(self):
        self.bundle = {"sha256": DIGEST, "versionCode": CODE}
        self.release = {"releases": [{"status": "completed", "versionCodes": [str(CODE)], "name": SHA}]}

    def run_calls(self, replies, heads=(True, True)):
        self.call = Mock(side_effect=replies)
        return deliver(self.call, Mock(side_effect=heads), SHA, CODE, DATA)

    def test_commit_and_readback(self):
        result = self.run_calls([{"id": "1"}, {}, {}, self.bundle, {}, {}, {},
                                 {"id": "2"}, self.release, {}])
        self.assertEqual(result["status"], "committed")
        self.assertTrue(self.call.call_args_list[4].args[1].endswith("/tracks/qa"))
        self.assertTrue(self.call.call_args_list[6].args[1].endswith(
            ":commit?changesInReviewBehavior=ERROR_IF_IN_REVIEW"))

    def test_duplicate(self):
        result = self.run_calls([{"id": "2"}, {"bundles": [self.bundle]}, self.release, {}])
        self.assertEqual(result["status"], "already-committed")

    def test_reuse_matching_partial_upload(self):
        result = self.run_calls([{"id": "1"}, {"bundles": [self.bundle]}, {}, {}, {}, {},
                                 {"id": "2"}, self.release, {}])
        self.assertEqual(result["published_sha256"], DIGEST)
        self.assertFalse(any("uploadType" in c.args[1] for c in self.call.call_args_list))

    def test_pending_review(self):
        reply = {"releaseName": SHA, "releaseLifecycleState": "RELEASE_LIFECYCLE_STATE_IN_REVIEW",
                 "activeArtifacts": [{"versionCode": CODE}]}
        call = Mock(return_value={"releases": [reply]})
        self.assertEqual(lifecycle(call, SHA, CODE), reply["releaseLifecycleState"])
        self.assertEqual(lifecycle(call, SHA, CODE + 1), "AWAITING_VISIBILITY")

    def test_visibility_after_commit(self):
        final = {"releaseName": SHA, "activeArtifacts": [{"versionCode": CODE}],
                 "releaseLifecycleState": "RELEASE_LIFECYCLE_STATE_PUBLISHED"}
        call = Mock(side_effect=[{}, {"releases": [final]}])
        sleep = Mock()
        self.assertEqual(wait_for_visibility(call, SHA, CODE, sleep), final["releaseLifecycleState"])
        sleep.assert_called_once_with(15)
        self.assertEqual([c.args[0] for c in call.call_args_list], ["GET", "GET"])

    def test_collision(self):
        with self.assertRaises(ValueError):
            self.run_calls([{"id": "1"}, {"bundles": [dict(self.bundle, sha256="other")]}, {}])

    def test_stale_before_commit(self):
        result = self.run_calls([{"id": "1"}, {}, {}, self.bundle, {}, {}, {}], (True, False))
        self.assertEqual(result["status"], "superseded")
        self.assertEqual(self.call.call_args.args[0], "DELETE")

    def test_unknown_outcome_evidence_on_api_failure(self):
        with tempfile.TemporaryDirectory() as directory:
            previous = os.getcwd()
            os.chdir(directory)
            try:
                Path("signed").mkdir()
                Path("signed/app.aab").write_bytes(DATA)
                Path("signed/bundle-evidence.txt").write_text(
                    f"application_id=com.baodeep.hackerskeyboard\ncommit={SHA}\n"
                    f"version_code={CODE}\naab_sha256={DIGEST}\n")
                with patch.dict(os.environ, GITHUB_SHA=SHA, GITHUB_RUN_ID="123", SIGNED_ARTIFACT_ID="456"), \
                        patch("play_internal.deliver", side_effect=TimeoutError):
                    with self.assertRaises(TimeoutError):
                        main()
                recorded = json.loads(Path("play-result.json").read_text())
                self.assertEqual(recorded["status"], "unknown")
                self.assertEqual(recorded["candidate_sha256"], DIGEST)
            finally:
                os.chdir(previous)

    def test_commit_timeout_then_readback(self):
        with self.assertRaises(TimeoutError):
            self.run_calls([{"id": "1"}, {}, {}, self.bundle, {}, {}, TimeoutError()])
        self.test_duplicate()


if __name__ == "__main__":
    unittest.main()
