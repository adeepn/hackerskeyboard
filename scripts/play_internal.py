# SPDX-License-Identifier: Apache-2.0
"""Publish a verified signed bundle to the internal Google Play track."""
import hashlib
import json
import os
import re
import time
from pathlib import Path
from urllib.request import Request, urlopen

from play_gate import current

PACKAGE = "com.baodeep.hackerskeyboard"
ROOT = f"https://androidpublisher.googleapis.com/androidpublisher/v3/applications/{PACKAGE}/edits"
TRACK = "internal"  # Google Play phone Internal testing track.
UPLOAD = ROOT.replace(".com/", ".com/upload/", 1)


def request(method, url, body=None):
    headers = {"Authorization": "Bearer " + os.environ["PLAY_TOKEN"]}
    if isinstance(body, bytes):
        headers["Content-Type"] = "application/octet-stream"
    elif body is not None:
        body = json.dumps(body).encode()
        headers["Content-Type"] = "application/json"
    with urlopen(Request(url, data=body, method=method, headers=headers), timeout=150) as response:
        return json.loads(response.read() or b"{}")


def assigned(track, code, sha):
    return any(r.get("status") == "completed" and r.get("name") == sha
               and r.get("versionCodes") == [str(code)] for r in track.get("releases", []))


def deliver(call, fresh, sha, code, payload):
    digest = hashlib.sha256(payload).hexdigest()
    if not fresh(sha):
        return {"status": "superseded"}
    edit = call("POST", ROOT, {})["id"]
    base = f"{ROOT}/{edit}"
    bundles = {b["versionCode"]: b["sha256"] for b in call("GET", base + "/bundles").get("bundles", [])}
    track = call("GET", base + f"/tracks/{TRACK}")
    versions = [int(v) for r in track.get("releases", []) for v in r.get("versionCodes", [])]
    if max(versions, default=0) > code:
        raise ValueError("A later internal version exists")
    if assigned(track, code, sha):
        # A full workflow rerun may sign again. Keep the bytes already published.
        prior = bundles[code]
        call("DELETE", base)
        return {"status": "already-committed", "published_sha256": prior}
    if max(bundles, default=0) > code or code in versions or bundles.get(code, digest) != digest:
        raise ValueError("Play versionCode already allocated or below Play version")
    if code not in bundles:
        bundle = call("POST", f"{UPLOAD}/{edit}/bundles?uploadType=media", payload)
        if bundle["versionCode"] != code or bundle["sha256"] != digest:
            raise ValueError("Uploaded bundle identity mismatch")
    release = {"status": "completed", "name": sha, "versionCodes": [str(code)]}
    call("PUT", base + f"/tracks/{TRACK}", {"track": TRACK, "releases": [release]})
    call("POST", base + ":validate")
    if not fresh(sha):
        call("DELETE", base)
        return {"status": "superseded"}
    call("POST", base + ":commit?changesInReviewBehavior=ERROR_IF_IN_REVIEW")
    check = ROOT + "/" + call("POST", ROOT, {})["id"]
    if not assigned(call("GET", check + f"/tracks/{TRACK}"), code, sha):
        raise ValueError("Committed internal release missing on readback")
    call("DELETE", check)
    return {"status": "committed", "published_sha256": digest}


def lifecycle(call, sha, code):
    url = ROOT.rsplit("/", 1)[0] + f"/tracks/{TRACK}/releases"
    for release in call("GET", url).get("releases", []):
        if release["releaseName"] == sha and any(
            artifact["versionCode"] == code for artifact in release.get("activeArtifacts", [])
        ):
            return release["releaseLifecycleState"]
    return "AWAITING_VISIBILITY"


def wait_for_visibility(call, sha, code, sleep=time.sleep):
    for attempt in range(21):
        state = lifecycle(call, sha, code)
        if state not in {"AWAITING_VISIBILITY", "RELEASE_LIFECYCLE_STATE_IN_REVIEW"} or attempt == 20:
            return state
        sleep(15)


def main():
    sha = os.environ["GITHUB_SHA"]
    evidence = dict(line.split("=", 1) for line in Path("signed/bundle-evidence.txt").read_text().splitlines())
    bundle, = Path("signed").glob("*.aab")
    payload = bundle.read_bytes()
    digest = hashlib.sha256(payload).hexdigest()
    if (evidence["application_id"] != PACKAGE or evidence["commit"] != sha
            or not re.fullmatch("[0-9a-f]{40}", sha) or evidence["aab_sha256"] != digest):
        raise ValueError("Signing evidence does not match source and bundle")
    code = int(evidence["version_code"])
    result = dict(status="unknown", commit=sha, ci_run=os.environ["GITHUB_RUN_ID"],
                  track=TRACK, version_code=code, candidate_artifact_id=os.environ["SIGNED_ARTIFACT_ID"],
                  candidate_sha256=digest)
    try:
        result.update(deliver(request, current, sha, code, payload))
        if result["status"] == "superseded":
            return
        result["play_state"] = wait_for_visibility(request, sha, code)
        if result["play_state"] != "RELEASE_LIFECYCLE_STATE_PUBLISHED":
            raise SystemExit(f"Play release visibility: {result['play_state']}. Retry failed jobs after Play updates.")
    finally:
        Path("play-result.json").write_text(json.dumps(result, indent=2) + "\n")


if __name__ == "__main__":
    main()
