# SPDX-License-Identifier: Apache-2.0
"""Check release eligibility against GitHub before using Play credentials."""
import json
import os
import re
import subprocess
import sys
import time
from pathlib import Path

REPO = "adeepn/hackerskeyboard"
BASE = "f662550395f2ca80f231a965aa55bfe0f41b80b8"  # First-parent version baseline, immediately after alpha07.
LANGUAGES = {"Analyze (c-cpp)", "Analyze (python)", "Analyze (java-kotlin)", "Analyze (actions)"}


def authorized(event, repository, ref):
    return event == "push" and repository == REPO and ref == "refs/heads/v2"


def api(path):
    return json.loads(subprocess.check_output(["gh", "api", f"repos/{REPO}/{path}"]))


def current(sha):
    return api("git/ref/heads/v2")["object"]["sha"] == sha


def security_green(sha):
    runs = api(f"actions/runs?head_sha={sha}&branch=v2&event=dynamic&per_page=100")
    matches = [r for r in runs["workflow_runs"] if r["path"] == "dynamic/github-code-scanning/codeql"
               and r["head_sha"] == sha and r["head_repository"]["full_name"] == REPO]
    if not matches:
        return False
    run = max(matches, key=lambda r: r["id"])
    if run["status"] != "completed":
        return False
    if run["conclusion"] != "success":
        raise ValueError("CodeQL did not pass")
    jobs = api(f"actions/runs/{run['id']}/attempts/{run['run_attempt']}/jobs?per_page=100")["jobs"]
    if not LANGUAGES <= {j["name"] for j in jobs if j["conclusion"] == "success"}:
        raise ValueError("Missing successful CodeQL analysis")
    return True


def version(floor, distance, tracked):
    code = floor + distance
    if distance < 1 or floor < 2000007 or not tracked < code <= 2100000000:
        raise ValueError("Check Play version baseline")
    return code


def release_properties(lines, code, tracked):
    properties = dict(line.split("=", 1) for line in lines if "=" in line)
    match = re.fullmatch(r"(2\.\d+\.\d+-alpha)(\d+)", properties["appVersionName"])
    if not match:
        raise ValueError("Automatic delivery requires an alpha version baseline")
    alpha = int(match[2]) + code - tracked
    return [f"appVersionName={match[1]}{alpha:02d}" if line.startswith("appVersionName=")
            else f"appVersionCode={code}" if line.startswith("appVersionCode=")
            else line for line in lines]


if __name__ == "__main__":
    sha = os.environ["GITHUB_SHA"]
    if not authorized(os.environ["GITHUB_EVENT_NAME"], os.environ["GITHUB_REPOSITORY"],
                      os.environ["GITHUB_REF"]):
        sys.exit("Unexpected release event")
    if sys.argv[1] == "gate":
        for attempt in range(40):
            if not current(sha):
                print("Skipping superseded v2 revision")
                break
            if security_green(sha):
                with open(os.environ["GITHUB_OUTPUT"], "a") as out:
                    print("ready=true", file=out)
                break
            time.sleep(15)
        else:
            sys.exit("Timed out waiting for CodeQL")
    elif sys.argv[1] == "version":
        props = Path("gradle.properties")
        lines = props.read_text().splitlines()
        tracked = int(next(s.split("=")[1] for s in lines if s.startswith("appVersionCode=")))
        history = subprocess.check_output(["git", "rev-list", "--first-parent", sha], text=True).splitlines()
        distance = history.index(BASE)
        code = version(int(os.environ["PLAY_VERSION_BASE"]), distance, tracked)
        props.write_text("\n".join(release_properties(lines, code, tracked)) + "\n")
    else:
        sys.exit("Unknown release operation")
