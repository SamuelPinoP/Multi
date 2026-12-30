"""Tests for ci_share_tests.py: which of CI's emulators runs which test.

    python3 -m unittest discover -s .github/scripts

A test that falls between the parts would stop running without anything going
red. These check that every test runs as often as it has to, also one that the
script knows nothing about, and that the check at the end sees when one didn't.
"""

import contextlib
import io
import json
import random
import re
import tempfile
import unittest
import zipfile
from pathlib import Path

import ci_share_tests as shares
from ci_changed_tests import TEST_ROOT, Repeat
from ci_share_tests import AGAIN, ALL, FEWEST_PARTS, LATE, MOST_PARTS, REPEATS, Times

ROOT = Path(__file__).resolve().parents[2]
CI = ROOT / ".github" / "workflows" / "ci.yml"
REPO = "owner/app"


def test_class(name, tests, unsure=False):
    """A test class as ci_changed_tests.py reads it, or one that it can't be sure of."""
    names = [] if unsure else [f"t{number}" for number in range(tests)]
    return Repeat(f"com.example.{name}", names, "", unsure=tests if unsure else 0)


def tests_in(classes):
    """Every test that these classes really have."""
    return [f"{one.classname}#t{number}" for one in classes for number in range(one.unsure or len(one.tests))]


def chosen_by(filters, tests):
    """The tests that Android's test runner runs with these filters: class and notClass, each a list of classes and tests."""
    only, never = set(filters.get("class", [])), set(filters.get("notClass", []))
    return [test for test in tests if (not only or only & {test, shares.class_of(test)}) and not never & {test, shares.class_of(test)}]


def where(plan, kind, tests):
    """For each test, the parts that run it in a round of this kind."""
    parts = {test: [] for test in tests}
    for number, part in enumerate(plan["parts"], 1):
        for one_round in part["rounds"]:
            for test in chosen_by(one_round, tests) if one_round["kind"] == kind else ():
                parts[test].append(number)
    return parts


def quietly(function, *args, **kwargs):
    with contextlib.redirect_stdout(io.StringIO()) as out, contextlib.redirect_stderr(io.StringIO()) as log:
        return function(*args, **kwargs), out.getvalue() + log.getvalue()


class PlanTest(unittest.TestCase):

    def plan(self, classes, changed=(), times=Times()):
        return shares.make_plan(list(classes), list(changed), times, "1")

    def assertEveryTestRuns(self, plan, tests, changed):
        """Every test once, and the changed ones once with late background work, then five times on different emulators."""
        self.assertEqual({test: len(parts) for test, parts in where(plan, ALL, tests).items()}, dict.fromkeys(tests, 1))
        late, again = where(plan, LATE, tests), where(plan, AGAIN, tests)
        self.assertEqual({test for test in tests if late[test] or again[test]}, set(changed))
        for test in changed:
            self.assertEqual(len(late[test]), 1, test)
            self.assertEqual(len(again[test]), REPEATS, test)
            self.assertEqual(len(set(again[test])), REPEATS, f"{test} repeats on the parts {again[test]}")
            self.assertIn(late[test][0], again[test], f"{test} never runs a second time on the same emulator")

    def test_every_test_runs_as_often_as_it_has_to_whatever_there_is(self):
        chance = random.Random(999)
        for world in range(40):
            classes = [test_class(f"C{number:02}Test", chance.randint(1, 45), unsure=chance.random() < 0.1)
                       for number in range(chance.randint(1, 60))]
            changed = [Repeat(one.classname, [], "", unsure=one.unsure or len(one.tests)) if one.unsure or chance.random() < 0.1
                       else Repeat(one.classname, [name for name in one.tests if chance.random() < 0.5], "")
                       for one in chance.sample(classes, chance.randint(0, min(8, len(classes))))]
            tests = tests_in(classes)
            known = [test for test in tests if chance.random() < 0.8]
            times = Times({test: chance.choice((0.0, 1.0, 3.5, 60.0)) for test in known},
                          {test: 9.0 for test in known if chance.random() < 0.1})
            repeated = [test for one in changed for test in (tests_in([one]) if one.unsure else [f"{one.classname}#{name}" for name in one.tests])]
            with self.subTest(world=world):
                plan = self.plan(classes, changed, times)
                self.assertTrue(FEWEST_PARTS <= len(plan["parts"]) <= MOST_PARTS)
                self.assertEveryTestRuns(plan, tests + ["com.example.NobodyKnowsTest#t"], repeated)

    def test_a_class_whose_old_version_cannot_be_read_repeats_as_a_whole(self):
        classes = [test_class("ATest", 3), test_class("BTest", 3)]
        plan = self.plan(classes, [test_class("ATest", 3, unsure=True)])
        self.assertEveryTestRuns(plan, tests_in(classes), tests_in(classes[:1]))

    def test_a_test_that_the_script_misses_in_a_class_that_it_splits_still_runs(self):
        tests = tests_in([test_class("BigTest", 40)])
        parts = where(self.plan([test_class("BigTest", 40)]), ALL, tests + ["com.example.BigTest#missed"])
        self.assertGreater(len({parts[test][0] for test in tests}), 1)
        self.assertEqual(len(parts["com.example.BigTest#missed"]), 1)

    def test_the_parts_take_about_as_long_as_each_other(self):
        chance = random.Random(1)
        classes = [test_class(f"C{number:02}Test", 8) for number in range(50)]
        times = Times({test: chance.choice((1, 2, 3, 5, 8, 20)) for test in tests_in(classes)})
        for changed in ([], classes[:10]):
            with self.subTest(changed=len(changed)):
                seconds = [part["seconds"] for part in self.plan(classes, changed, times)["parts"]]
                self.assertLess(max(seconds) - min(seconds), 25)

    def test_more_to_run_gets_more_parts_up_to_the_most(self):
        classes = [test_class(f"C{number:02}Test", 8) for number in range(50)]
        times = Times({test: 4.0 for test in tests_in(classes)})
        parts = [len(self.plan(classes, classes[:changed], times)["parts"]) for changed in (0, 1, 4, 8, 50)]
        self.assertEqual(parts[0], FEWEST_PARTS)
        self.assertEqual(parts, sorted(parts))
        self.assertTrue(FEWEST_PARTS < parts[2] < MOST_PARTS, parts)
        self.assertEqual(parts[-1], MOST_PARTS)

    def test_a_class_goes_by_its_own_name_when_one_part_runs_all_of_it(self):
        plan = self.plan([test_class(f"C{number}Test", 1) for number in range(12)])
        self.assertEqual(plan["parts"][0]["rounds"], [{"kind": ALL, "class": ["com.example.C0Test", "com.example.C1Test"]}])

    def test_the_last_part_runs_everything_that_the_others_do_not(self):
        plan = self.plan([test_class(f"C{number}Test", 1) for number in range(12)])
        self.assertEqual([list(part["rounds"][-1]) for part in plan["parts"]], [["kind", "class"]] * 5 + [["kind", "notClass"]])
        self.assertEqual(plan["parts"][-1]["rounds"][-1]["notClass"], [f"com.example.C{number}Test" for number in range(10)])

    def test_a_test_cannot_repeat_on_more_parts_than_there_are(self):
        self.assertGreaterEqual(FEWEST_PARTS, REPEATS)
        with self.assertRaises(ValueError):
            shares.deal([], [], REPEATS - 1)

    def test_it_finds_every_test_in_this_repository(self):
        root = ROOT / TEST_ROOT
        found = shares.entries(shares.every_class(root), Times())
        annotated = sum(len(re.findall(r"^\s*@Test\b", path.read_text(encoding="utf-8"), re.MULTILINE)) for path in root.rglob("*.kt"))
        self.assertGreater(annotated, 300)
        self.assertEqual(len(found), annotated)


class LevelTest(unittest.TestCase):

    def test_it_fills_the_lowest_first(self):
        self.assertEqual(shares.level([0, 0, 0], 30), 10)
        self.assertEqual(shares.level([10, 0, 20], 6), 6)
        self.assertEqual(shares.level([10, 0, 20], 20), 15)
        self.assertEqual(shares.level([10, 0, 20], 60), 30)
        self.assertEqual(shares.level([5], 1), 6)


class TimesTest(unittest.TestCase):

    def test_a_test_that_has_not_run_yet_takes_as_long_as_its_class_or_as_all_the_tests(self):
        times = Times({"a.ATest#one": 2.0, "a.ATest#two": 4.0, "a.BTest#one": 9.0})
        self.assertEqual(times.of("a.ATest#one"), 2.0)
        self.assertEqual(times.of("a.ATest#new"), 3.0)
        self.assertEqual(times.of("a.NewTest#one"), 5.0)
        self.assertEqual(times.of("a.ATest", tests=5), 15.0)
        self.assertEqual(Times().of("a.ATest#one"), shares.UNKNOWN_SECONDS)

    def test_the_late_round_takes_longer_unless_a_run_says_how_long(self):
        times = Times({"a.ATest#one": 2.0}, {"a.ATest#two": 30.0})
        self.assertEqual(times.late_of("a.ATest#one"), 2.0 * shares.LATE_FACTOR)
        self.assertEqual(times.late_of("a.ATest#two"), 30.0)

    def test_one_slow_machine_changes_little(self):
        runs_ = [{"usual": {"a.ATest#one": seconds}} for seconds in (3.0, 3.2, 90.0)]
        self.assertEqual(shares.middle_times(runs_).usual, {"a.ATest#one": 3.2})

    def test_what_is_not_a_time_does_not_count(self):
        runs_ = [{"usual": {"a.ATest#one": bad}} for bad in ("3", None, -1, 1e9, float("nan"))]
        self.assertEqual(shares.middle_times(runs_).usual, {})


class LastTimesTest(unittest.TestCase):

    def setUp(self):
        self.files = {}
        self.records = []

    def add(self, number, usual, **changes):
        archive = io.BytesIO()
        with zipfile.ZipFile(archive, "w") as out:
            out.writestr("emulator-test-times.json", usual if isinstance(usual, str) else json.dumps({"usual": usual}))
        self.files[f"repos/{REPO}/actions/artifacts/{number}/zip"] = archive.getvalue()
        source = {"repository_id": 7, "head_repository_id": changes.pop("head_repository_id", 7)}
        self.records.append({"id": number, "name": shares.TIMES_ARTIFACT, "expired": False,
                             "created_at": f"2026-12-{number:02}T00:00:00Z", "workflow_run": source, **changes})

    def last(self):
        return quietly(shares.last_times, REPO, lambda path: {"artifacts": self.records}, self.files.__getitem__)[0].usual

    def test_it_takes_the_middle_one_of_the_newest_runs(self):
        for number in range(1, 10):
            self.add(number, {"a.ATest#one": float(number)})
        self.assertEqual(self.last(), {"a.ATest#one": 7.0})  # of 5 to 9

    def test_a_fork_and_what_has_expired_do_not_count(self):
        self.add(1, {"a.ATest#one": 1.0})
        self.add(2, {"a.ATest#one": 2.0}, head_repository_id=8)
        self.add(3, {"a.ATest#one": 3.0}, head_repository_id=None)
        self.add(4, {"a.ATest#one": 4.0}, expired=True)
        self.assertEqual(self.last(), {"a.ATest#one": 1.0})

    def test_one_that_is_broken_does_not_count_and_the_others_do(self):
        self.add(1, {"a.ATest#one": 1.0})
        self.add(2, "not json")
        self.add(3, "[]")
        self.add(4, {"a.ATest#one": 4.0})
        del self.files[f"repos/{REPO}/actions/artifacts/4/zip"]
        self.assertEqual(self.last(), {"a.ATest#one": 1.0})

    def test_without_an_answer_or_any_earlier_run_there_are_no_times(self):
        self.assertEqual(self.last(), {})

        def no_answer(path):
            raise TimeoutError(path)
        self.assertEqual(quietly(shares.last_times, REPO, no_answer)[0], Times())


class Emulator:
    """Stands in for Gradle and the emulator: writes down the tests that Android's test runner would run."""

    def __init__(self, folder, tests):
        self.results, self.tests = folder / "results", tests
        self.started = []
        self.never_runs = set()
        self.fails = None

    def start(self, arguments):
        filters = {}
        for argument in arguments:
            kind, _, value = argument.removeprefix(shares.ARGUMENT + ".").partition("=")
            filters[kind] = value.split(",")
        self.started.append(filters)
        if self.fails is not None and self.fails in filters.get("class", []):
            return 1
        ran = [test for test in chosen_by(filters, self.tests) if test not in self.never_runs]
        self.results.mkdir(exist_ok=True)
        cases = "".join('<testcase classname="{}" name="{}" time="1.5"/>'.format(*test.split("#")) for test in ran)
        (self.results / "TEST-emulator.xml").write_text(f"<testsuite>{cases}</testsuite>", encoding="utf-8")
        return 0


class RunAndCheckTest(unittest.TestCase):

    def setUp(self):
        self.folder = Path(self.enterContext(tempfile.TemporaryDirectory()))
        self.classes = [test_class(f"C{number:02}Test", 7) for number in range(20)] + [test_class("OddTest", 3, unsure=True)]
        self.changed = [test_class("C03Test", 7), Repeat("com.example.C05Test", ["t2"], ""), self.classes[-1]]
        self.plan = shares.make_plan(self.classes, self.changed, Times(), "1")
        self.emulator = Emulator(self.folder, tests_in(self.classes))

    def run_part(self, part, plan=None):
        ran = self.folder / "parts" / f"part-{part}" / "emulator-tests" / "ran.json"
        return quietly(shares.run_part, plan or self.plan, part, ran, self.emulator.start, str(self.emulator.results))[0]

    def run_every_part(self):
        for part in range(1, len(self.plan["parts"]) + 1):
            self.assertEqual(self.run_part(part), 0)

    def records(self):
        return shares.read_records(self.plan, self.folder / "parts")

    def check(self):
        return quietly(shares.check, self.plan, self.records())

    def test_when_every_part_has_run_every_test_ran_as_often_as_it_has_to(self):
        self.run_every_part()
        passed, said = self.check()
        self.assertTrue(passed, said)
        self.assertIn("Every one of the 141 tests ran.", said)

    def test_the_rounds_with_late_background_work_and_only_they_have_its_listener(self):
        self.run_every_part()
        late = [filters for filters in self.emulator.started if filters.get("listener") == [shares.LATE_LISTENER]]
        self.assertEqual(len(late), sum(one_round["kind"] == LATE for part in self.plan["parts"] for one_round in part["rounds"]))
        self.assertGreater(len(late), 0)
        self.assertTrue((ROOT / TEST_ROOT / (shares.LATE_LISTENER.replace(".", "/") + ".kt")).is_file())

    def test_a_test_that_never_ran_fails_the_check(self):
        self.emulator.never_runs = {"com.example.C10Test#t4"}
        self.run_every_part()
        passed, said = self.check()
        self.assertFalse(passed)
        self.assertIn("::error", said)
        self.assertIn("com.example.C10Test#t4 ran 0 of 1 times", said)
        self.assertNotIn("C10Test#t5", said)

    def test_a_changed_test_that_ran_too_little_fails_the_check(self):
        self.run_every_part()
        for kind, often in ((LATE, "0 of 1"), (AGAIN, f"{REPEATS - 1} of {REPEATS}")):
            for test in ("com.example.C05Test#t2", "com.example.OddTest#t0"):
                with self.subTest(kind=kind, test=test):
                    records = self.records()
                    taken = next(one_round for record in records for one_round in record["rounds"]
                                 if one_round["kind"] == kind and test in one_round["tests"])
                    taken["tests"] = {name: seconds for name, seconds in taken["tests"].items()
                                      if name != test and shares.class_of(name) != "com.example.OddTest"}
                    self.assertTrue(any(f" ran {often} times" in problem for problem in shares.ran_too_little(self.plan, records)))

    def test_a_part_that_left_nothing_fails_the_check(self):
        self.run_every_part()
        (self.folder / "parts" / "part-2" / "emulator-tests" / "ran.json").unlink()
        self.assertFalse(self.check()[0])

    def test_what_an_attempt_before_this_one_ran_does_not_count(self):
        self.run_every_part()
        self.plan["attempt"] = "2"
        self.assertEqual(self.records(), [])
        self.assertFalse(self.check()[0])

    def test_a_part_stops_at_the_first_round_that_fails(self):
        part = where(self.plan, LATE, ["com.example.C05Test#t2"])["com.example.C05Test#t2"][0]
        self.emulator.fails = "com.example.C05Test#t2"
        self.assertEqual(self.run_part(part), 1)
        self.assertEqual(len(self.emulator.started), 1)
        self.assertEqual(self.records(), [])

    def test_a_test_that_the_script_does_not_know_runs_and_is_named(self):
        self.emulator.tests.append("com.example.Tests#elsewhere")
        self.run_every_part()
        passed, said = self.check()
        self.assertTrue(passed, said)
        self.assertIn("1 tests ran that ci_changed_tests.py doesn't find, so they never repeat: com.example.Tests#elsewhere", said)

    def test_it_writes_down_how_long_each_test_took_for_the_next_runs(self):
        self.run_every_part()
        times = shares.times_in(self.records())
        self.assertEqual(times["usual"], {test: 1.5 for test in tests_in(self.classes)})
        self.assertEqual(set(times["late"]), {"com.example.C05Test#t2"} | set(tests_in([self.changed[0], self.changed[2]])))
        self.assertEqual(shares.middle_times([times]).usual, times["usual"])


class WorkflowTest(unittest.TestCase):
    """ci.yml and the script have to agree, or the times of the last runs are never found."""

    def setUp(self):
        self.ci = CI.read_text(encoding="utf-8")

    def test_ci_yml_keeps_the_times_under_the_name_that_the_script_looks_for(self):
        self.assertEqual(len(re.findall(rf"^          name: {shares.TIMES_ARTIFACT}$", self.ci, re.MULTILINE)), 1)

    def test_the_check_reads_what_the_parts_upload(self):
        self.assertIn("          name: emulator-test-report-part-${{ matrix.part }}\n", self.ci)
        self.assertIn("          pattern: emulator-test-report-part-*\n", self.ci)
        self.assertIn("            app/build/emulator-tests/ran.json\n", self.ci)
        self.assertIn("          RAN: app/build/emulator-tests/ran.json\n", self.ci)


if __name__ == "__main__":
    unittest.main()
