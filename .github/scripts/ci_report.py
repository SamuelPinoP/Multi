#!/usr/bin/env python3
"""Puts Gradle's test and lint results on the GitHub Actions run page.

A red check should say what failed without anyone downloading a report, and a
green one should show what ran. This script writes a Markdown summary to
$GITHUB_STEP_SUMMARY (to stdout when that isn't set, so it also runs locally)
and prints ::error annotations, which GitHub shows on the run page and next to
the failing line in the pull request.

    python3 .github/scripts/ci_report.py tests --title "Unit tests" app/build/test-results/testDebugUnitTest
    python3 .github/scripts/ci_report.py lint app/build/reports/lint-results-debug.xml

It only reports: the Gradle step before it passes or fails the check, so this
exits 0 whatever the results say. Standard library only, so the runner's
Python needs nothing installed.
"""

from __future__ import annotations

import argparse
import os
import re
import sys
import xml.etree.ElementTree as ET
from dataclasses import dataclass
from pathlib import Path

ROOT = Path.cwd().resolve()
TEST_SOURCE_DIRS = (
    "app/src/test/java",
    "app/src/test/kotlin",
    "app/src/androidTest/java",
    "app/src/androidTest/kotlin",
)
# GitHub shows at most 10 error annotations per step; the summary lists the rest.
MAX_ANNOTATIONS = 10
MAX_ROWS = 50
TRACE_LINES = 25


# --- Output -----------------------------------------------------------------


def _escape(value: str, prop: bool = False) -> str:
    value = value.replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A")
    if prop:
        value = value.replace(":", "%3A").replace(",", "%2C")
    return value


def annotate(level: str, message: str, title: str = "", file: str = "", line: str = "") -> None:
    """Prints a workflow command that GitHub turns into an annotation."""
    props = [f"{key}={_escape(value, prop=True)}"
             for key, value in (("file", file), ("line", line), ("title", title)) if value]
    print(f"::{level}{' ' + ','.join(props) if props else ''}::{_escape(message)}")


def write_summary(markdown: str) -> None:
    path = os.environ.get("GITHUB_STEP_SUMMARY")
    if path:
        with open(path, "a", encoding="utf-8") as out:
            out.write(markdown.rstrip() + "\n\n")
    else:
        print(markdown)


def cell(text: str, limit: int = 300) -> str:
    """One line of text, safe inside a Markdown table cell."""
    text = " ".join(text.split())
    if len(text) > limit:
        text = text[: limit - 1] + "…"
    return (text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            .replace("|", "\\|"))


def relative(path: str) -> str:
    """A path from the repository root, as GitHub wants it for annotations."""
    if not path:
        return ""
    candidates = [Path(path)] if Path(path).is_absolute() else [ROOT / "app" / path, ROOT / path]
    for candidate in [c for c in candidates if c.exists()] or candidates:
        try:
            return candidate.resolve().relative_to(ROOT).as_posix()
        except ValueError:
            continue
    return Path(path).as_posix()


# --- Tests ------------------------------------------------------------------


@dataclass
class TestCase:
    classname: str
    name: str
    seconds: float
    status: str  # "passed", "failed" or "skipped"
    message: str = ""
    trace: str = ""


def read_test_results(dirs: list[str]) -> list[TestCase]:
    """Every test case in the JUnit XML files (TEST-*.xml) under the folders."""
    cases: list[TestCase] = []
    for folder in dirs:
        for xml_file in sorted(Path(folder).rglob("TEST-*.xml")):
            try:
                root = ET.parse(xml_file).getroot()
            except ET.ParseError as error:
                annotate("warning", f"Couldn't read {xml_file}: {error}")
                continue
            for case in root.iter("testcase"):
                problem = case.find("failure")
                if problem is None:
                    problem = case.find("error")
                if problem is not None:
                    status = "failed"
                elif case.find("skipped") is not None:
                    status = "skipped"
                else:
                    status = "passed"
                try:
                    seconds = float(case.get("time") or 0)
                except ValueError:
                    seconds = 0.0
                cases.append(TestCase(
                    classname=case.get("classname") or "(unknown class)",
                    name=case.get("name") or "(unnamed test)",
                    seconds=seconds,
                    status=status,
                    message=(problem.get("message") or "") if problem is not None else "",
                    trace=(problem.text or "") if problem is not None else "",
                ))
    return cases


def short_names(classnames: set[str]) -> dict[str, str]:
    """Class names without the package they all share, e.g. data.EventDatabaseMigrationTest."""
    packages = [name.split(".")[:-1] for name in classnames]
    common = packages[0] if packages else []
    for package in packages[1:]:
        shared = 0
        while shared < min(len(common), len(package)) and common[shared] == package[shared]:
            shared += 1
        common = common[:shared]
    return {name: ".".join(name.split(".")[len(common):]) for name in classnames}


def source_location(classname: str, trace: str) -> tuple[str, str]:
    """The test's source file and, from the stack trace, the line that failed."""
    path = classname.split("$")[0].replace(".", "/")
    for folder in TEST_SOURCE_DIRS:
        for suffix in (".kt", ".java"):
            candidate = ROOT / folder / (path + suffix)
            if candidate.is_file():
                match = re.search(r"\(" + re.escape(candidate.name) + r":(\d+)\)", trace)
                return candidate.relative_to(ROOT).as_posix(), match.group(1) if match else ""
    return "", ""


def report_tests(title: str, dirs: list[str]) -> None:
    cases = read_test_results(dirs)
    if not cases:
        annotate("warning", f"No test results in {', '.join(dirs)}. If the step before failed, its log says why.",
                 title=f"{title}: no results")
        write_summary(f"### ⚠️ {title}: no results\n\n"
                      f"No `TEST-*.xml` files in `{'`, `'.join(dirs)}`. If the step before failed, its log says why.")
        return

    failed = [case for case in cases if case.status == "failed"]
    skipped = sum(case.status == "skipped" for case in cases)
    passed = len(cases) - len(failed) - skipped
    names = short_names({case.classname for case in cases})

    heading = (f"### ❌ {title}: {len(failed)} of {len(cases)} failed" if failed
               else f"### ✅ {title}: {passed} passed")
    if skipped:
        heading += f", {skipped} skipped"
    lines = [heading, "", f"{len(cases)} tests in {len(names)} classes, "
             f"{sum(case.seconds for case in cases):.1f} s of test time.", "",
             "| | Test class | Tests | Failed | Skipped | Time |",
             "|---|---|---:|---:|---:|---:|"]

    by_class: dict[str, list[TestCase]] = {}
    for case in cases:
        by_class.setdefault(case.classname, []).append(case)
    # Classes with failures first, then by name.
    for classname in sorted(by_class, key=lambda name: (not any(c.status == "failed" for c in by_class[name]),
                                                          names[name])):
        group = by_class[classname]
        class_failed = sum(case.status == "failed" for case in group)
        class_skipped = sum(case.status == "skipped" for case in group)
        mark = "❌" if class_failed else ("⏭️" if class_skipped == len(group) else "✅")
        lines.append(f"| {mark} | {cell(names[classname])} | {len(group)} | {class_failed} | {class_skipped} "
                     f"| {sum(case.seconds for case in group):.1f} s |")

    if failed:
        lines += ["", "#### Failures", ""]
    for number, case in enumerate(failed):
        name = f"{names[case.classname]} › {case.name}"
        file, line = source_location(case.classname, case.trace)
        first_line = case.message or next((text for text in case.trace.splitlines() if text.strip()), "Test failed")
        if number < MAX_ANNOTATIONS:
            annotate("error", first_line, title=name, file=file, line=line)
        if number < MAX_ROWS:
            where = f" (`{file}:{line}`)" if file and line else (f" (`{file}`)" if file else "")
            trace = "\n".join(case.trace.strip().splitlines()[:TRACE_LINES]).replace("```", "'''")
            lines += [f"**{cell(name)}**{where}: {cell(first_line)}", "",
                      "<details><summary>Stack trace</summary>", "", "```text", trace, "```", "", "</details>", ""]
    if len(failed) > MAX_ROWS:
        lines.append(f"…and {len(failed) - MAX_ROWS} more. The test report artifact has them all.")
    write_summary("\n".join(lines))


# --- Lint -------------------------------------------------------------------

# Hints and informational findings are left out. Only errors fail the build
# (warningsAsErrors is off), so only errors become annotations; warnings, such
# as "a newer version of X is available", are listed in the summary.
SEVERITY_ORDER = {"Fatal": 0, "Error": 1, "Warning": 2}


def report_lint(report: str) -> None:
    path = Path(report)
    if not path.is_file():
        annotate("warning", f"No lint report at {report}. If the step before failed, its log says why.",
                 title="Android Lint: no report")
        write_summary(f"### ⚠️ Android Lint: no report\n\n"
                      f"`{report}` wasn't written. If the step before failed, its log says why.")
        return

    try:
        issues = list(ET.parse(path).getroot().iter("issue"))
    except ET.ParseError as error:
        annotate("warning", f"Couldn't read {report}: {error}", title="Android Lint: unreadable report")
        write_summary(f"### ⚠️ Android Lint: unreadable report\n\n`{report}`: {cell(str(error))}")
        return

    findings = []
    baseline_note = ""
    for issue in issues:
        severity = issue.get("severity") or ""
        if issue.get("id") == "LintBaseline":
            baseline_note = issue.get("message") or ""
        if severity not in SEVERITY_ORDER:
            continue
        location = issue.find("location")
        file = relative(location.get("file") or "") if location is not None else ""
        line = (location.get("line") or "") if location is not None else ""
        findings.append((severity, issue.get("id") or "", issue.get("message") or "", file, line))
    findings.sort(key=lambda finding: (SEVERITY_ORDER[finding[0]], finding[3],
                                       int(finding[4]) if finding[4].isdigit() else 0))

    errors = [finding for finding in findings if finding[0] != "Warning"]
    warnings = len(findings) - len(errors)
    if errors:
        heading = f"### ❌ Android Lint: {len(errors)} new error{'s' if len(errors) != 1 else ''}"
    else:
        heading = "### ✅ Android Lint: no new errors"
    if warnings:
        heading += f", {warnings} warning{'s' if warnings != 1 else ''}"
    lines = [heading, ""]
    if baseline_note:
        lines += [f"Known findings in `app/lint-baseline.xml` don't count: {cell(baseline_note)}", ""]
    if findings:
        lines += ["| Severity | Check | Where | Message |", "|---|---|---|---|"]
        for severity, issue_id, message, file, line in findings[:MAX_ROWS]:
            where = f"`{file}:{line}`" if file and line else (f"`{file}`" if file else "")
            lines.append(f"| {severity} | {cell(issue_id)} | {where} | {cell(message)} |")
        if len(findings) > MAX_ROWS:
            lines.append(f"\n…and {len(findings) - MAX_ROWS} more in the lint report artifact.")

    for severity, issue_id, message, file, line in errors[:MAX_ANNOTATIONS]:
        annotate("error", message, title=f"Lint: {issue_id}", file=file, line=line)
    write_summary("\n".join(lines))


# --- Entry point ------------------------------------------------------------


def main(argv: list[str] | None = None) -> int:
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    parser = argparse.ArgumentParser(description="Puts Gradle's test and lint results on the GitHub Actions run page.")
    commands = parser.add_subparsers(dest="command", required=True)
    tests = commands.add_parser("tests", help="summarize JUnit XML results (TEST-*.xml) found under folders")
    tests.add_argument("--title", default="Tests", help="what the tests are, for the summary heading")
    tests.add_argument("dirs", nargs="+", help="folders to search for TEST-*.xml")
    lint = commands.add_parser("lint", help="summarize an Android Lint XML report")
    lint.add_argument("report", help="path to lint-results-<variant>.xml")
    args = parser.parse_args(argv)

    if args.command == "tests":
        report_tests(args.title, args.dirs)
    else:
        report_lint(args.report)
    return 0


if __name__ == "__main__":
    sys.exit(main())
