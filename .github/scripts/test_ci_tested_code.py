"""Tests for ci_tested_code.py: when CI may publish a merge without testing it again.

    python3 -m unittest discover -s .github/scripts

A run that this script takes by mistake would put untested code on the owner's
phone: these check that everything but a full pass of the same code makes CI run
every check.
"""

import contextlib
import copy
import io
import re
import subprocess
import unittest
from pathlib import Path

from ci_tested_code import CHECKS, find_passed_run, main

REPO = "owner/app"
TREE = "a" * 40
CI = Path(__file__).parent.parent / "workflows" / "ci.yml"


class GitHub:
    """Stands in for GitHub's API, with one run that passed every check with TREE."""

    def __init__(self):
        self.records = [self.record(run=1)]
        self.runs = {1: self.run(1)}
        self.jobs = {1: self.passed_jobs()}

    @staticmethod
    def record(run, tree=TREE):
        return {"name": f"tested-{tree}", "expired": False,
                "workflow_run": {"id": run, "repository_id": 7, "head_repository_id": 7}}

    @staticmethod
    def run(number):
        return {"path": ".github/workflows/ci.yml", "event": "pull_request", "status": "completed",
                "conclusion": "success", "html_url": f"https://github.com/{REPO}/actions/runs/{number}"}

    @staticmethod
    def passed_jobs():
        parts = [{"name": f"Emulator tests (Android 15), part {n} of 6", "conclusion": "success"} for n in range(1, 7)]
        skipped = [{"name": name, "conclusion": "skipped"} for name in ("Already tested?", "Publish to the owner's phone")]
        return [{"name": name, "conclusion": "success"} for name in CHECKS] + parts + skipped

    def ask(self, path):
        path, _, query = path.partition("?")
        if path == f"repos/{REPO}/actions/artifacts":
            name = re.search(r"name=([^&]+)", query).group(1)
            return {"artifacts": [r for r in copy.deepcopy(self.records) if r["name"] == name]}
        match = re.fullmatch(rf"repos/{REPO}/actions/runs/(\d+)(/jobs)?", path)
        number = int(match.group(1))
        return {"jobs": self.jobs[number]} if match.group(2) else self.runs[number]


class FindPassedRunTest(unittest.TestCase):

    def setUp(self):
        self.github = GitHub()

    def find(self, tree=TREE):
        with contextlib.redirect_stderr(io.StringIO()) as self.log:
            return find_passed_run(REPO, tree, self.github.ask)

    def test_a_pull_requests_run_that_passed_with_the_same_code_counts(self):
        self.assertEqual(self.find(), f"https://github.com/{REPO}/actions/runs/1")

    def test_other_code_was_not_tested(self):
        self.assertIsNone(self.find(tree="b" * 40))

    def test_a_run_that_did_not_pass_does_not_count(self):
        for conclusion in ("failure", "cancelled", "timed_out", None):
            with self.subTest(conclusion):
                self.github.runs[1]["conclusion"] = conclusion
                self.assertIsNone(self.find())

    def test_every_check_has_to_pass_even_when_the_run_did(self):
        for check in CHECKS:
            for conclusion in ("skipped", "failure", "cancelled", None):
                with self.subTest(f"{check}: {conclusion}"):
                    self.github.jobs[1] = [dict(job, conclusion=conclusion) if job["name"] == check else job
                                           for job in GitHub.passed_jobs()]
                    self.assertIsNone(self.find())
                    self.assertIn(check, self.log.getvalue())
            with self.subTest(f"{check}: missing"):
                self.github.jobs[1] = [job for job in GitHub.passed_jobs() if job["name"] != check]
                self.assertIsNone(self.find())

    def test_a_run_from_a_fork_does_not_count(self):
        self.github.records[0]["workflow_run"]["head_repository_id"] = 8
        self.assertIsNone(self.find())
        self.github.records[0]["workflow_run"]["head_repository_id"] = None  # the fork is gone
        self.assertIsNone(self.find())

    def test_only_a_pull_requests_run_of_ci_counts(self):
        self.github.runs[1]["event"] = "workflow_dispatch"
        self.assertIsNone(self.find())
        self.github.runs[1] = dict(GitHub.run(1), path=".github/workflows/side-by-side.yml")
        self.assertIsNone(self.find())

    def test_an_expired_record_does_not_count(self):
        self.github.records[0]["expired"] = True
        self.assertIsNone(self.find())

    def test_a_later_run_that_passed_counts_after_one_that_failed(self):
        self.github.records.append(GitHub.record(run=2))
        self.github.runs[2] = GitHub.run(2)
        self.github.jobs[2] = GitHub.passed_jobs()
        self.github.runs[1]["conclusion"] = "failure"
        self.assertEqual(self.find(), f"https://github.com/{REPO}/actions/runs/2")


class MainTest(unittest.TestCase):

    def run_main(self, ask, *args):
        with contextlib.redirect_stdout(io.StringIO()) as out, contextlib.redirect_stderr(io.StringIO()):
            self.assertEqual(main(["--repo", REPO, *args], ask), 0)
        return out.getvalue()

    def test_it_looks_for_the_tree_of_the_commit_and_prints_the_run(self):
        tree = subprocess.run(["git", "rev-parse", "HEAD^{tree}"], check=True, capture_output=True, text=True,
                              cwd=Path(__file__).parent).stdout.strip()
        github = GitHub()
        github.records = [GitHub.record(run=1, tree=tree)]
        self.assertEqual(self.run_main(github.ask), f"https://github.com/{REPO}/actions/runs/1\n")

    def test_it_prints_nothing_when_no_run_passed(self):
        self.assertEqual(self.run_main(GitHub().ask), "")

    def test_it_prints_nothing_when_something_goes_wrong(self):
        def no_answer(path):
            raise subprocess.CalledProcessError(1, ["gh", "api", path])
        self.assertEqual(self.run_main(no_answer), "")
        self.assertEqual(self.run_main(lambda path: {}), "")
        self.assertEqual(self.run_main(GitHub().ask, "--commit", "no-such-commit"), "")


class WorkflowTest(unittest.TestCase):
    """ci.yml and the script have to use the same names, or no run ever counts."""

    def test_the_checks_are_jobs_in_ci_yml(self):
        jobs = re.findall(r"^    name: (.+)$", CI.read_text(encoding="utf-8"), re.MULTILINE)
        for check in CHECKS:
            self.assertIn(check, jobs)

    def test_ci_yml_writes_the_tree_down_under_the_name_that_the_script_looks_for(self):
        names = re.findall(r"^          name: (tested-.+)$", CI.read_text(encoding="utf-8"), re.MULTILINE)
        self.assertEqual(names, ["tested-${{ steps.code.outputs.tree }}"])


if __name__ == "__main__":
    unittest.main()
