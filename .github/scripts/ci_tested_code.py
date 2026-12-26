#!/usr/bin/env python3
"""Finds the pull request's run that has already passed with the code of a merge.

Most merges put on master exactly the files that the pull request's own run has
just tested. CI then publishes them without testing them a second time (#973).

The same files have the same git tree: its hash changes with any byte, name or
mode of any file in the repository, CI's own files included. On a pull request,
the run writes down the tree that it tested, as the name of an artifact ("Write
down which code passed" in ci.yml), and this script looks for that name.

    python3 .github/scripts/ci_tested_code.py --repo SamuelPinoP/Multi --commit HEAD

prints the address of that run, or nothing when CI has to run every check. It
also prints nothing when it can't be sure: a check of that run failed or didn't
run, the run came from a fork, or GitHub didn't answer. Testing twice costs a few
minutes, and untested code would reach the owner's phone. Why goes to stderr,
for the log.

Standard library only, so the runner's Python needs nothing installed. GitHub is
asked through its own command, gh, which the runners have.
"""

from __future__ import annotations

import argparse
import json
import os
import subprocess
import sys
from typing import Any, Callable

WORKFLOW = ".github/workflows/ci.yml"
EVENT = "pull_request"
# The names of the jobs in ci.yml that have to pass, the four that the "Protect
# master" ruleset requires. A run counts as passed when it skips one of them, so
# each is looked up by itself.
CHECKS = ("Unit tests", "Android Lint", "Build debug APK", "Emulator tests (Android 15)")

Ask = Callable[[str], Any]


def ask_github(path: str) -> Any:
    """What GitHub's API answers, such as at repos/SamuelPinoP/Multi/actions/runs/1."""
    answer = subprocess.run(["gh", "api", path], check=True, capture_output=True, text=True, encoding="utf-8", timeout=60)
    return json.loads(answer.stdout)


def log(message: str) -> None:
    print(message, file=sys.stderr)


def problem_with(run: dict[str, Any], jobs: list[dict[str, Any]]) -> str | None:
    """Why a run doesn't show that its code passed every check, or None when it does."""
    if run["path"].split("@")[0] != WORKFLOW:
        return f"it's a run of {run['path']}"
    if run["event"] != EVENT:
        return f"it ran on {run['event']}, not on a pull request"
    if run["conclusion"] != "success":
        return f"it ended as {run['conclusion'] or run['status']}"
    results = {job["name"]: job["conclusion"] for job in jobs}
    for check in CHECKS:
        if results.get(check) != "success":
            return f"its check \"{check}\" ended as {results.get(check, 'missing')}"
    return None


def find_passed_run(repo: str, tree: str, ask: Ask) -> str | None:
    """The address of a pull request's run that passed every check with this tree."""
    name = f"tested-{tree}"
    records = ask(f"repos/{repo}/actions/artifacts?name={name}&per_page=100")["artifacts"]
    for record in records:
        source = record["workflow_run"]
        if record["name"] != name or record["expired"]:
            continue
        # Anyone can open a pull request from a fork, with a ci.yml that writes down any tree.
        if source["head_repository_id"] != source["repository_id"]:
            log(f"Run {source['id']} doesn't count: it came from a fork")
            continue
        run = ask(f"repos/{repo}/actions/runs/{source['id']}")
        jobs = ask(f"repos/{repo}/actions/runs/{source['id']}/jobs?filter=latest&per_page=100")["jobs"]
        problem = problem_with(run, jobs)
        if problem is None:
            log(f"{run['html_url']} passed every check with the tree {tree}")
            return run["html_url"]
        log(f"{run['html_url']} doesn't count: {problem}")
    log(f"No pull request's run passed every check with the tree {tree}")
    return None


def main(argv: list[str] | None = None, ask: Ask = ask_github) -> int:
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    parser.add_argument("--repo", default=os.environ.get("GITHUB_REPOSITORY"), help="the repository on GitHub, as owner/name")
    parser.add_argument("--commit", default="HEAD", help="the commit on master")
    args = parser.parse_args(argv)
    if not args.repo:
        parser.error("--repo is needed outside GitHub Actions")

    try:
        tree = subprocess.run(["git", "rev-parse", "--verify", f"{args.commit}^{{tree}}"],
                              check=True, capture_output=True, text=True).stdout.strip()
        run = find_passed_run(args.repo, tree, ask)
    except Exception as problem:  # Whatever went wrong, the answer is to run every check.
        log(f"Couldn't find out, so every check runs: {problem!r}")
        run = None
    if run:
        print(run)
    return 0


if __name__ == "__main__":
    sys.exit(main())
