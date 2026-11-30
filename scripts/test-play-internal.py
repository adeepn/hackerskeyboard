# SPDX-License-Identifier: Apache-2.0
"""Exercise the two release gates and recovery from an ambiguous commit."""
import json
import os
import tempfile
from pathlib import Path
import hashlib
import unittest
from unittest.mock import Mock, patch

import yaml

from play_gate import REPO, authorized, release_properties, security_green, version
from play_internal import deliver, lifecycle, wait_for_visibility, main

DATA = b"verified bundle"
DIGEST = hashlib.sha256(DATA).hexdigest()
SHA = "a" * 40
CODE = 2000008


class ReleaseVersionTests(unittest.TestCase):
    def test_alpha_name_advances_with_allocated_code(self):
        baseline = ["appVersionCode=2000007", "appVersionName=2.0.0-alpha07", "other=value"]
        self.assertEqual(release_properties(baseline, 2000012, 2000007),
                         ["appVersionCode=2000012", "appVersionName=2.0.0-alpha12", "other=value"])

    def test_other_release_names_are_preserved(self):
        for name in ("2.0.0-beta01", "2.0.0-rc01", "2.0.0"):
            with self.subTest(name=name):
                lines = ["appVersionCode=2000007", f"appVersionName={name}"]
                self.assertEqual(release_properties(lines, 2000012, 2000007),
                                 ["appVersionCode=2000012", f"appVersionName={name}"])


class SigningWorkflowTests(unittest.TestCase):
    def test_sign_in_release_environment_before_calling_publisher(self):
        workflows = Path(__file__).resolve().parents[1] / ".github/workflows"
        quality = yaml.load((workflows / "quality.yml").read_text(), Loader=yaml.BaseLoader)
        release = yaml.load((workflows / "release.yml").read_text(), Loader=yaml.BaseLoader)
        jobs = quality["jobs"]
        self.assertEqual(jobs["sign-release"]["environment"], "release")
        self.assertEqual(jobs["sign-release"]["needs"], "build-release")
        self.assertEqual(jobs["internal-release"]["needs"], "sign-release")
        self.assertEqual(jobs["internal-release"]["with"],
                         {"artifact": "${{ needs.sign-release.outputs.artifact }}"})
        self.assertEqual(set(release["on"]["workflow_call"]), {"inputs"})
        self.assertEqual(release["jobs"]["publish-internal"]["environment"], "play-internal")


class CodeQLGateTests(unittest.TestCase):
    def setUp(self):
        self.run = {"id": 30, "path": "dynamic/github-code-scanning/codeql", "head_sha": SHA,
                    "head_repository": {"full_name": REPO}, "status": "completed",
                    "conclusion": "success", "run_attempt": 2}
        self.jobs = [{"name": f"Analyze ({language})", "conclusion": "success"}
                     for language in ("actions", "java-kotlin", "c-cpp", "python")]

    def test_absent_and_unrelated_runs(self):
        for runs in ([], [dict(self.run, head_sha="other")], [dict(self.run, path="unrelated")],
                     [dict(self.run, head_repository={"full_name": "other/repo"})]):
            with self.subTest(runs=runs), patch("play_gate.api", return_value={"workflow_runs": runs}) as api:
                self.assertFalse(security_green(SHA))
                api.assert_called_once_with(f"actions/runs?head_sha={SHA}&branch=v2&event=dynamic&per_page=100")

    def test_newer_run_takes_precedence(self):
        pending = dict(self.run, id=31, status="in_progress")
        with patch("play_gate.api", return_value={"workflow_runs": [pending, self.run]}):
            self.assertFalse(security_green(SHA))
        failed = dict(self.run, id=32, conclusion="failure")
        with patch("play_gate.api", return_value={"workflow_runs": [failed, self.run]}):
            with self.assertRaisesRegex(ValueError, "CodeQL did not pass"):
                security_green(SHA)

    def test_missing_or_failed_language(self):
        for jobs in (self.jobs[:-1], self.jobs[:-1] + [dict(self.jobs[-1], conclusion="failure")]):
            with self.subTest(jobs=jobs), patch("play_gate.api", side_effect=[
                    {"workflow_runs": [self.run]}, {"jobs": jobs}]):
                with self.assertRaisesRegex(ValueError, "Missing successful CodeQL"):
                    security_green(SHA)

    def test_success_requires_current_attempt(self):
        with patch("play_gate.api", side_effect=[{"workflow_runs": [self.run]}, {"jobs": self.jobs}]) as api:
            self.assertTrue(security_green(SHA))
            self.assertEqual(api.call_args.args, ("actions/runs/30/attempts/2/jobs?per_page=100",))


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
        for index in (2, 4, 8):
            self.assertTrue(self.call.call_args_list[index].args[1].endswith("/tracks/internal"))
        self.assertEqual(self.call.call_args_list[4].args[2]["track"], "internal")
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
