#!/usr/bin/env python3
"""Shares CI's emulator tests out, so that every emulator takes about as long.

CI runs every instrumented test once, and the ones that a pull request adds or
changes six more times (ci_changed_tests.py). It does that on several emulators
at once, and the slowest one sets the wait. So this script deals the tests out by
how long each took in the last runs, and gives a pull request with more to run
more emulators (#999). It decides where a test runs, never whether it does.

Before the emulators start,

    python3 .github/scripts/ci_share_tests.py plan --plan plan.json --repeat-since HEAD^1

writes down what each part runs, and prints the parts, such as [1, 2, 3, 4, 5, 6].
On each emulator,

    python3 .github/scripts/ci_share_tests.py run --plan plan.json --part 1 --ran part-1/ran.json

runs one part, and writes down which tests ran. After the last one,

    python3 .github/scripts/ci_share_tests.py check --plan plan.json --ran . --times times.json

reads every ran.json in the folder and fails when a test ran less often than it
has to. It writes down how long each took, for the runs to come.

Standard library only, so the runner's Python needs nothing installed. GitHub is
asked through its own command, gh, which the runners have.
"""

from __future__ import annotations

import argparse
import io
import json
import math
import os
import subprocess
import sys
import zipfile
from collections import Counter, defaultdict
from dataclasses import dataclass, field
from pathlib import Path
from statistics import mean, median
from typing import Any, Callable, Iterable

from ci_changed_tests import TEST_ROOT, Repeat, changed_classes, what_to_repeat
from ci_report import annotate, read_test_results, write_summary
from ci_tested_code import Ask, ask_github

# The rounds of a part, in the order it runs them. Each round is a start of its
# own: Gradle installs the app, runs the tests in it, and takes it off again.
LATE = "late"
AGAIN = "again"
ALL = "all"
ROUNDS = {
    LATE: "changed tests, with the app's background work late",
    AGAIN: "changed tests, once more",
    ALL: "its share of all the tests",
}

# How often a changed test repeats after the late round. Each time is on another
# part, so there are never fewer parts than this. One of the five comes right
# after the late round, on the same emulator: a test that leaves something behind
# on the phone fails there.
REPEATS = 5

# A part needs 3 to 5 minutes before its first test, for the build and for the
# emulator, so more parts than the work needs would only take machines away. With
# six, the runs of two pull requests at once fit in the 20 jobs that a free
# account can run at a time. One run with twelve does too.
FEWEST_PARTS = 6
MOST_PARTS = 12
# So many seconds of tests for each part, unless that takes more than the most.
GOAL = 330

# Measured on CI with the 79 tests that #996 changed.
ROUND_SECONDS = 10  # from Gradle's start to a round's first test
LATE_FACTOR = 1.9  # how much longer a test takes with the background work late
UNKNOWN_SECONDS = 4.0  # a test, when no run has written down how long any takes

# The artifact in which a run writes down how long its tests took, and how many
# runs count. A test's time is the middle one, so one slow machine changes little.
TIMES_ARTIFACT = "emulator-test-times"
RUNS = 5
LONGEST_SECONDS = 600  # no test takes longer, so a longer time isn't one

RESULTS = "app/build/outputs/androidTest-results/connected"
ARGUMENT = "-Pandroid.testInstrumentationRunnerArguments"
LATE_LISTENER = "com.example.multi.SlowBackgroundWork"


def log(message: str) -> None:
    print(message, file=sys.stderr, flush=True)


def class_of(name: str) -> str:
    return name.partition("#")[0]


# --- How long tests take ----------------------------------------------------


@dataclass
class Times:
    """How many seconds each test took in the last runs, by name: com.example.multi.HomeTest#aTest."""
    usual: dict[str, float] = field(default_factory=dict)
    late: dict[str, float] = field(default_factory=dict)  # with the background work late

    def __post_init__(self) -> None:
        classes: dict[str, list[float]] = defaultdict(list)
        for name, seconds in self.usual.items():
            classes[class_of(name)].append(seconds)
        self._averages = {classname: mean(seconds) for classname, seconds in classes.items()}
        self._average = mean(self.usual.values()) if self.usual else UNKNOWN_SECONDS

    def of(self, name: str, tests: int = 1) -> float:
        """A test's time, or that of a whole class with so many tests. One that hasn't run yet takes the average."""
        if name in self.usual:
            return self.usual[name]
        return tests * self._averages.get(class_of(name), self._average)

    def late_of(self, name: str, tests: int = 1) -> float:
        return self.late.get(name) or LATE_FACTOR * self.of(name, tests)


def middle_times(runs: Iterable[dict[str, dict[str, float]]]) -> Times:
    """The middle one of each test's times in several runs."""
    seen: dict[str, dict[str, list[float]]] = {"usual": defaultdict(list), "late": defaultdict(list)}
    for run in runs:
        for kind, tests in seen.items():
            for name, seconds in run.get(kind, {}).items():
                if isinstance(seconds, (int, float)) and 0 <= seconds <= LONGEST_SECONDS:
                    tests[name].append(seconds)
    return Times(*({name: median(all_of_them) for name, all_of_them in seen[kind].items()} for kind in ("usual", "late")))


def download(path: str) -> bytes:
    return subprocess.run(["gh", "api", path], check=True, capture_output=True, timeout=60).stdout


def last_times(repo: str, ask: Ask = ask_github, get: Callable[[str], bytes] = download) -> Times:
    """What the last runs wrote down. Without it the parts are less even, and every test still runs, so nothing here may fail."""
    try:
        records = ask(f"repos/{repo}/actions/artifacts?name={TIMES_ARTIFACT}&per_page=50")["artifacts"]
        # Anyone can open a pull request from a fork, with a ci.yml that writes down any time.
        records = [record for record in records if record["name"] == TIMES_ARTIFACT and not record["expired"]
                   and record["workflow_run"]["head_repository_id"] == record["workflow_run"]["repository_id"]]
        records = sorted(records, key=lambda record: record["created_at"], reverse=True)[:RUNS]
    except Exception as problem:
        log(f"GitHub didn't say where the times of the last runs are: {problem!r}")
        records = []
    runs: list[dict[str, dict[str, float]]] = []
    for record in records:
        try:
            with zipfile.ZipFile(io.BytesIO(get(f"repos/{repo}/actions/artifacts/{record['id']}/zip"))) as archive:
                run = json.loads(archive.read(archive.namelist()[0]))
            middle_times([run])  # Fails when it isn't what a run writes down.
            runs.append(run)
        except Exception as problem:
            log(f"The times in the artifact {record['id']} don't count: {problem!r}")
    times = middle_times(runs)
    log(f"Times for {len(times.usual)} tests, from {len(runs)} of the last runs." if runs
        else "No run says how long the tests take, so each counts as long as the others.")
    return times


# --- Sharing the tests out --------------------------------------------------


@dataclass(frozen=True)
class Entry:
    """A test under its name in the test runner's filter, or a whole class that ci_changed_tests.py can't read."""
    name: str
    usual: float
    late: float


@dataclass
class Part:
    rounds: dict[str, list[str]] = field(default_factory=dict)
    seconds: float = 0

    def add(self, kind: str, entry: Entry) -> None:
        if kind not in self.rounds:
            self.seconds += ROUND_SECONDS
        self.rounds.setdefault(kind, []).append(entry.name)
        self.seconds += entry.late if kind == LATE else entry.usual


def entries(classes: Iterable[Repeat], times: Times) -> list[Entry]:
    return [Entry(name, times.of(name, tests), times.late_of(name, tests))
            for one in classes for name, tests in one.entries()]


def how_many_parts(every: list[Entry], repeat: list[Entry]) -> int:
    seconds = sum(entry.usual for entry in every) + sum(entry.late + REPEATS * entry.usual for entry in repeat)
    return min(MOST_PARTS, max(FEWEST_PARTS, math.ceil(seconds / GOAL)))


def level(heights: list[float], amount: float) -> float:
    """How high it stands when so much is poured over parts of these heights, and fills the lowest ones first."""
    heights = sorted(heights)
    for lowest in range(len(heights), 1, -1):
        height = (sum(heights[:lowest]) + amount) / lowest
        if height >= heights[lowest - 1]:
            return height
    return heights[0] + amount


def deal(every: list[Entry], repeat: list[Entry], count: int) -> list[Part]:
    """What each part runs, so that all of them take about as long."""
    if count < REPEATS:
        raise ValueError(f"A test repeats on {REPEATS} parts, and there are only {count}")
    parts = [Part() for _ in range(count)]
    # The longest first, each to the parts that have the least so far.
    for entry in sorted(repeat, key=lambda entry: -entry.usual):
        least = sorted(parts, key=lambda part: part.seconds)[:REPEATS]
        least[0].add(LATE, entry)
        for part in least:
            part.add(AGAIN, entry)
    # All the tests fill the parts up to the same height. They stay in the order of
    # their names, so a class is in one part, or in two or three next to each other,
    # and mostly together with the same classes in every run.
    heights = [part.seconds + ROUND_SECONDS for part in parts]
    full = level(heights, sum(entry.usual for entry in every))
    number, room, poured = 0, max(0.0, full - heights[0]), 0.0
    for entry in every:
        while poured + entry.usual / 2 > room and number < count - 1:
            number += 1
            room += max(0.0, full - heights[number])
        parts[number].add(ALL, entry)
        poured += entry.usual
    return parts


def short_names(names: Iterable[str], every: list[Entry]) -> list[str]:
    """The names for the filter, with a class instead of its tests when all of them are there."""
    chosen = set(names)
    classes: dict[str, list[str]] = defaultdict(list)
    for entry in every:
        classes[class_of(entry.name)].append(entry.name)
    short: list[str] = []
    for classname, tests in classes.items():
        here = [name for name in tests if name in chosen]
        # A changed class goes by its own name too when ci_changed_tests.py can't
        # read what it was before, although every test that it has now is known.
        short += [classname] if classname in chosen or len(here) == len(tests) else here
    return short


def as_rounds(parts: list[Part], every: list[Entry]) -> list[list[dict[str, Any]]]:
    """Each part's rounds, with the test runner's filter for each.

    The last part with a share of all the tests names what the parts before it
    run, and runs everything else. So a test that this script doesn't know about,
    or a mistake in the shares, never keeps a test from running.
    """
    shares = [short_names(part.rounds.get(ALL, []), every) for part in parts]
    last = max(number for number, share in enumerate(shares) if share)
    plan = []
    for number, part in enumerate(parts):
        rounds: list[dict[str, Any]] = [{"kind": kind, "class": short_names(part.rounds[kind], every)}
                                        for kind in (LATE, AGAIN) if kind in part.rounds]
        if number == last:
            rounds.append({"kind": ALL, "notClass": [name for share in shares[:last] for name in share]})
        elif shares[number]:
            rounds.append({"kind": ALL, "class": shares[number]})
        plan.append(rounds)
    return plan


def every_class(root: Path = Path(TEST_ROOT)) -> list[Repeat]:
    """Every instrumented test there is, class by class."""
    classes = []
    for path in sorted(root.rglob("*Test.kt")):
        classname = path.relative_to(root).with_suffix("").as_posix().replace("/", ".")
        classes.append(what_to_repeat(classname, None, path.read_text(encoding="utf-8"), ""))
    return classes


def make_plan(classes: list[Repeat], changed: list[Repeat], times: Times, attempt: str) -> dict[str, Any]:
    every, repeat = entries(classes, times), entries(changed, times)
    parts = deal(every, repeat, how_many_parts(every, repeat))
    return {
        "attempt": attempt,
        "every": [entry.name for entry in every],
        "repeat": [entry.name for entry in repeat],
        "parts": [{"seconds": round(part.seconds), "tests": {kind: len(names) for kind, names in part.rounds.items()},
                   "rounds": rounds} for part, rounds in zip(parts, as_rounds(parts, every))],
    }


def describe(plan: dict[str, Any]) -> str:
    """The plan for the run's summary page."""
    parts = plan["parts"]
    lines = [f"### 📱 {len(parts)} emulators run {len(plan['every'])} tests"
             + (f", and {len(plan['repeat'])} of them six more times" if plan["repeat"] else ""), "",
             "| Part | Changed tests, late | Changed tests, again | Of all the tests | Expected |",
             "|---:|---:|---:|---:|---:|"]
    for number, part in enumerate(parts, 1):
        counts = " | ".join(str(part["tests"].get(kind, 0)) for kind in ROUNDS)
        lines.append(f"| {number} | {counts} | {part['seconds'] // 60} min {part['seconds'] % 60:02} s |")
    return "\n".join(lines + ["", "The build and the start of the emulator come on top. "
                              "The times are from the last runs (`ci_share_tests.py`)."])


# --- Running a part ---------------------------------------------------------


def gradle(arguments: list[str]) -> int:
    return subprocess.run(["./gradlew", "connectedDebugAndroidTest", *arguments]).returncode


def runner_arguments(one_round: dict[str, Any]) -> list[str]:
    arguments = [f"{ARGUMENT}.{kind}={','.join(one_round[kind])}" for kind in ("class", "notClass") if one_round.get(kind)]
    return arguments + ([f"{ARGUMENT}.listener={LATE_LISTENER}"] if one_round["kind"] == LATE else [])


def run_part(plan: dict[str, Any], part: int, ran: Path, start: Callable[[list[str]], int] = gradle, results: str = RESULTS) -> int:
    """Runs a part's rounds, and stops at the first that fails. Its results are the ones that ci_report.py then shows."""
    rounds = plan["parts"][part - 1]["rounds"]
    record: dict[str, Any] = {"attempt": plan["attempt"], "rounds": []}
    for number, one_round in enumerate(rounds, 1):
        rest = " (every test that no part before it runs)" if "notClass" in one_round else ""
        log(f"Part {part}, round {number} of {len(rounds)}: {ROUNDS[one_round['kind']]}{rest}")
        failed = start(runner_arguments(one_round))
        if failed:
            return failed
        tests = {f"{case.classname}#{case.name}": case.seconds for case in read_test_results([results])}
        record["rounds"].append({"kind": one_round["kind"], "tests": tests})
        ran.parent.mkdir(parents=True, exist_ok=True)
        ran.write_text(json.dumps(record), encoding="utf-8")
    return 0


# --- Checking what ran ------------------------------------------------------


def read_records(plan: dict[str, Any], folder: Path) -> list[dict[str, Any]]:
    """What the parts of this attempt ran. When all of a run's jobs start again, those of the one before are still there."""
    records = [json.loads(path.read_text(encoding="utf-8")) for path in sorted(folder.rglob("ran.json"))]
    return [record for record in records if record["attempt"] == plan["attempt"]]


def ran_too_little(plan: dict[str, Any], records: list[dict[str, Any]]) -> list[str]:
    """The tests that ran less often than they have to, with how often they did."""
    often: dict[str, Counter[str]] = {kind: Counter() for kind in ROUNDS}
    for record in records:
        for one_round in record["rounds"]:
            tests = set(one_round["tests"])
            often[one_round["kind"]].update(tests | {class_of(name) for name in tests})
    return [f"{name} ran {often[kind][name]} of {needed} times ({ROUNDS[kind]})"
            for kind, needed, names in ((ALL, 1, plan["every"]), (LATE, 1, plan["repeat"]), (AGAIN, REPEATS, plan["repeat"]))
            for name in names if often[kind][name] < needed]


def times_in(records: list[dict[str, Any]]) -> dict[str, dict[str, float]]:
    """How long each test took in this run, for the ones to come."""
    seen: dict[str, dict[str, list[float]]] = {"usual": defaultdict(list), "late": defaultdict(list)}
    for record in records:
        for one_round in record["rounds"]:
            for name, seconds in one_round["tests"].items():
                seen["late" if one_round["kind"] == LATE else "usual"][name].append(seconds)
    return {kind: {name: round(median(seconds), 2) for name, seconds in sorted(tests.items())} for kind, tests in seen.items()}


def check(plan: dict[str, Any], records: list[dict[str, Any]]) -> bool:
    problems = ran_too_little(plan, records)
    if problems:
        shown = "\n".join(problems[:20]) + (f"\n…and {len(problems) - 20} more" if len(problems) > 20 else "")
        annotate("error", f"{shown}\nThe tests that ran all passed, but these didn't run as often as CI has to run them. "
                 "ci_share_tests.py shared them out: its plan is in the run's emulator-test-plan.", title="Not every test ran")
        return False
    known = set(plan["every"])
    unknown = sorted({name for record in records for one_round in record["rounds"] for name in one_round["tests"]
                      if name not in known and class_of(name) not in known})
    if unknown:
        print(f"{len(unknown)} tests ran that ci_changed_tests.py doesn't find, so they never repeat: {', '.join(unknown)}")
    print(f"Every one of the {len(plan['every'])} tests ran.")
    if plan["repeat"]:
        print(f"The {len(plan['repeat'])} that the pull request adds or changes also ran with the app's background work late, "
              f"and then {REPEATS} more times.")
    return True


# --- Entry point ------------------------------------------------------------


def main(argv: list[str] | None = None) -> int:
    for stream in (sys.stdout, sys.stderr):
        if hasattr(stream, "reconfigure"):
            stream.reconfigure(encoding="utf-8")
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    commands = parser.add_subparsers(dest="command", required=True)
    planning = commands.add_parser("plan", help="share the tests out, and print the parts as a JSON list")
    planning.add_argument("--repeat-since", default="", help="repeat the tests that changed since this commit")
    planning.add_argument("--repo", default=os.environ.get("GITHUB_REPOSITORY"), help="whose last runs say how long the tests take, as owner/name")
    running = commands.add_parser("run", help="run one part on the emulator that's there")
    running.add_argument("--part", type=int, required=True, help="which part, from 1")
    running.add_argument("--ran", type=Path, required=True, help="the file to write down in which tests ran, called ran.json")
    checking = commands.add_parser("check", help="fail when a test ran less often than it has to")
    checking.add_argument("--ran", type=Path, required=True, help="the folder with every part's ran.json")
    checking.add_argument("--times", type=Path, required=True, help="the file to write down in how long the tests took")
    for command in (planning, running, checking):
        command.add_argument("--plan", type=Path, required=True, help="the file with what each part runs")
    args = parser.parse_args(argv)

    if args.command == "plan":
        changed = changed_classes(args.repeat_since, "HEAD") if args.repeat_since else []
        for one in changed:
            log(f"{one.classname} repeats {one.why}" + (f" ({len(one.tests)}: {', '.join(one.tests)})" if one.tests else ""))
        times = last_times(args.repo) if args.repo else Times()
        plan = make_plan(every_class(), changed, times, os.environ.get("GITHUB_RUN_ATTEMPT", "1"))
        args.plan.write_text(json.dumps(plan, indent=1), encoding="utf-8")
        if os.environ.get("GITHUB_STEP_SUMMARY"):
            write_summary(describe(plan))
        else:  # What goes to stdout is the parts, and nothing else.
            log(describe(plan))
        print(json.dumps(list(range(1, len(plan["parts"]) + 1))))
        return 0

    plan = json.loads(args.plan.read_text(encoding="utf-8"))
    if args.command == "run":
        return run_part(plan, args.part, args.ran)
    records = read_records(plan, args.ran)
    if not check(plan, records):
        return 1
    args.times.write_text(json.dumps(times_in(records), indent=1), encoding="utf-8")
    return 0


if __name__ == "__main__":
    sys.exit(main())
