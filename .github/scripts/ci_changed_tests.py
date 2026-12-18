#!/usr/bin/env python3
"""Finds the instrumented tests that a pull request adds or changes.

CI runs them once with the app's background work late and five more times
(ci_emulator_tests.sh), so a test that fails only now and then fails on the
pull request that brings it (#804, #814). Repeating the changed @Test
functions instead of their whole classes keeps that wait short (#832).

    python3 .github/scripts/ci_changed_tests.py --base HEAD^1 --head HEAD --part 1 --parts 4

prints the test runner's class filter for one part of CI's emulator job, such
as com.example.multi.NavigationTest#aTest,com.example.multi.HomeTest, or
nothing when that part has none to repeat. Every part gets its own share, and
the shares together hold every test to repeat. Why each one repeats goes to
stderr, for the log.

A changed @Test function repeats on its own. Everything else in a test class
is shared by its tests (a helper, @Before or @After, a rule, a field, the
class line, a constant), so a change there repeats every test in the class,
and so does a changed import that code outside the changed tests may use.
Blank lines and comments don't count. When the script can't be sure what a
file holds (a parent class, nested or parameterized tests, a name the filter
can't carry, Kotlin it can't read), the whole class repeats under its name.

Standard library only, so the runner's Python needs nothing installed.
"""

from __future__ import annotations

import argparse
import re
import subprocess
import sys
from dataclasses import dataclass, field

TEST_ROOT = "app/src/androidTest/java/"
TEST_FILES = TEST_ROOT + "*Test.kt"

# Words that begin a declaration in a class body, after its annotations.
MODIFIERS = {
    "private", "protected", "public", "internal", "override", "open", "abstract",
    "final", "lateinit", "const", "companion", "inner", "data", "enum", "sealed",
    "annotation", "value", "suspend", "inline", "infix", "operator", "tailrec",
    "external",
}
DECLARATIONS = {"fun", "val", "var", "class", "object", "interface", "init", "constructor", "typealias"}
# After one of these, the next line goes on with the same expression.
CONTINUES = set("=.,:([{+-*/%&|@")
# Functions Kotlin calls without their name in the code (`by`, `+`, `in`,
# `a[i]`, `val (a, b)`), so an import of one may change code that never names it.
OPERATORS = {
    "getValue", "setValue", "provideDelegate", "plus", "minus", "times", "div",
    "rem", "mod", "rangeTo", "rangeUntil", "contains", "get", "set", "invoke",
    "compareTo", "equals", "iterator", "next", "hasNext", "unaryPlus",
    "unaryMinus", "not", "inc", "dec", "plusAssign", "minusAssign",
    "timesAssign", "divAssign", "remAssign", "modAssign",
}
RUNNERS = {"AndroidJUnit4", "AndroidJUnit4ClassRunner", "JUnit4", "BlockJUnit4ClassRunner"}
WORD = re.compile(r"[A-Za-z_][A-Za-z0-9_]*")
NUMBER = re.compile(r"[0-9][0-9A-Za-z_]*(?:\.[0-9][0-9A-Za-z_]*)?")
HUNK = re.compile(r"^@@ -(\d+)(?:,(\d+))? \+(\d+)(?:,(\d+))? @@", re.MULTILINE)


class Unsure(Exception):
    """The file holds something this script doesn't read safely."""


# --- Reading Kotlin ---------------------------------------------------------


@dataclass
class Token:
    text: str
    kind: str  # "word", "string" or "mark"
    line: int
    end_line: int
    depth: int  # brackets open before it


def _skip_char(src: str, i: int) -> int:
    """From an opening ' to just past its closing one."""
    j = i + 3 if src.startswith("\\", i + 1) else i + 2
    end = src.find("'", j)
    if end < 0 or "\n" in src[i:end]:
        raise Unsure("a character literal that doesn't end")
    return end + 1


def _skip_comment(src: str, i: int, line: int) -> tuple[int, int]:
    """From /* to just past its */, which Kotlin lets nest."""
    level = 0
    while i < len(src):
        if src.startswith("/*", i):
            level, i = level + 1, i + 2
        elif src.startswith("*/", i):
            level, i = level - 1, i + 2
            if level == 0:
                return i, line
        else:
            line += src[i] == "\n"
            i += 1
    raise Unsure("a comment that doesn't end")


def _skip_template(src: str, i: int, line: int) -> tuple[int, int]:
    """From just inside ${ to just past the brace that closes it."""
    level = 0
    while i < len(src):
        c = src[i]
        if c == "\n":
            line, i = line + 1, i + 1
        elif src.startswith("//", i):
            end = src.find("\n", i)
            i = len(src) if end < 0 else end
        elif src.startswith("/*", i):
            i, line = _skip_comment(src, i, line)
        elif c == '"':
            i, line = _skip_string(src, i, line)
        elif c == "'":
            i = _skip_char(src, i)
        elif c == "{":
            level, i = level + 1, i + 1
        elif c == "}":
            if level == 0:
                return i + 1, line
            level, i = level - 1, i + 1
        else:
            i += 1
    raise Unsure("a string template that doesn't end")


def _skip_string(src: str, i: int, line: int) -> tuple[int, int]:
    """From an opening quote to just past the closing one."""
    raw = src.startswith('"""', i)
    i += 3 if raw else 1
    while i < len(src):
        c = src[i]
        if raw and src.startswith('"""', i):
            i += 3
            while i < len(src) and src[i] == '"':  # """" ends on a quote of the text
                i += 1
            return i, line
        if c == '"' and not raw:
            return i + 1, line
        if c == "\n":
            if not raw:
                break
            line, i = line + 1, i + 1
        elif c == "\\" and not raw:
            i += 2
        elif src.startswith("${", i):
            i, line = _skip_template(src, i + 2, line)
        else:
            i += 1
    raise Unsure("a string that doesn't end")


def tokenize(src: str) -> list[Token]:
    """The words, strings and marks of Kotlin source, without comments."""
    tokens: list[Token] = []
    i, line, depth = 0, 1, 0
    while i < len(src):
        c = src[i]
        if c == "\n":
            line, i = line + 1, i + 1
        elif c.isspace():
            i += 1
        elif src.startswith("//", i):
            end = src.find("\n", i)
            i = len(src) if end < 0 else end
        elif src.startswith("/*", i):
            i, line = _skip_comment(src, i, line)
        elif c == '"':
            start, first = i, line
            i, line = _skip_string(src, i, line)
            tokens.append(Token(src[start:i], "string", first, line, depth))
        elif c == "'":
            start, i = i, _skip_char(src, i)
            tokens.append(Token(src[start:i], "string", line, line, depth))
        elif c == "`":
            end = src.find("`", i + 1)
            if end < 0 or "\n" in src[i:end]:
                raise Unsure("a `name` that doesn't end")
            tokens.append(Token(src[i + 1:end], "word", line, line, depth))
            i = end + 1
        elif WORD.match(src, i) or NUMBER.match(src, i):
            match = WORD.match(src, i) or NUMBER.match(src, i)
            tokens.append(Token(match.group(), "word", line, line, depth))
            i = match.end()
        elif c in "([{":
            tokens.append(Token(c, "mark", line, line, depth))
            depth, i = depth + 1, i + 1
        elif c in ")]}":
            depth, i = depth - 1, i + 1
            if depth < 0:
                raise Unsure(f"a {c} on line {line} that closes nothing")
            tokens.append(Token(c, "mark", line, line, depth))
        else:
            tokens.append(Token(c, "mark", line, line, depth))
            i += 1
    if depth:
        raise Unsure("brackets that don't close")
    return tokens


def annotation_name(tokens: list[Token], at: int) -> str:
    """The simple name of the annotation whose @ is tokens[at]: Test for @org.junit.Test."""
    i = at + 1
    if i + 1 < len(tokens) and tokens[i + 1].text == ":":  # @get:Rule
        i += 2
    name = tokens[i].text if i < len(tokens) else ""
    while i + 2 < len(tokens) and tokens[i + 1].text == "." and tokens[i + 2].kind == "word":
        i += 2
        name = tokens[i].text
    return name


# --- A test class -----------------------------------------------------------


@dataclass
class Member:
    """A declaration in the class body: a @Test function, or something tests share."""
    tokens: list[Token] = field(default_factory=list)
    declared: bool = False  # its fun, val, class… has come, after its annotations
    test: str | None = None


@dataclass
class TestClass:
    tests: list[str]
    # What each line holds: ("test", name), ("import", name) or ("shared", "").
    # Blank and comment lines aren't here.
    lines: dict[int, set[tuple[str, str]]]
    tokens: list[Token]


def _starts_member(previous: Token | None, token: Token, member: Member | None) -> bool:
    if token.text != "@" and token.text not in MODIFIERS and token.text not in DECLARATIONS:
        return False
    if member is None:
        return True
    if not member.declared:  # still the annotations of the same declaration
        return False
    return previous is not None and (
        previous.text == ";" or (token.line > previous.end_line and previous.text not in CONTINUES))


def read_test_class(src: str, simple_name: str) -> TestClass:
    tokens = tokenize(src)
    tests_annotated = sum(1 for i, t in enumerate(tokens) if t.text == "@" and annotation_name(tokens, i) == "Test")

    for i, t in enumerate(tokens):
        if t.text == "@" and annotation_name(tokens, i) == "RunWith":
            runner = next((tokens[j - 1].text for j in range(i, len(tokens) - 1)
                           if tokens[j].text == ":" and tokens[j + 1].text == ":"), "")
            if runner not in RUNNERS:
                raise Unsure(f"it runs with {runner or 'a runner'} that the filter may not reach")

    start = next((i for i, t in enumerate(tokens[:-1])
                  if t.depth == 0 and t.text == "class" and tokens[i + 1].text == simple_name), None)
    if start is None:
        raise Unsure(f"no class {simple_name} in it")
    body = start + 2
    while body < len(tokens) and not (tokens[body].depth == 0 and tokens[body].text == "{"):
        if tokens[body].depth == 0 and tokens[body].text == ":":
            raise Unsure(f"{simple_name} has a parent class, whose tests it may run")
        if tokens[body].depth == 0 and (tokens[body].text == "@" or tokens[body].text in DECLARATIONS):
            raise Unsure(f"no body for class {simple_name}")
        body += 1
    end = next((i for i in range(body + 1, len(tokens)) if tokens[i].depth == 0), None)
    if end is None or tokens[end].text != "}":
        raise Unsure(f"no body for class {simple_name}")

    members: list[Member] = []
    member: Member | None = None
    previous: Token | None = None
    for t in tokens[body + 1:end]:
        if t.depth == 1:
            if _starts_member(previous, t, member):
                member = Member()
                members.append(member)
            if t.text in DECLARATIONS and member is not None and not member.declared:
                member.declared = True
            previous = t
        if member is None:
            raise Unsure(f"a body of class {simple_name} that starts with {t.text}")
        member.tokens.append(t)

    tests: list[str] = []
    for member in members:
        at_level = [t for t in member.tokens if t.depth == 1]
        is_test = any(t.text == "@" and annotation_name(at_level, i) == "Test" for i, t in enumerate(at_level))
        if not is_test:
            continue
        fun = next((i for i, t in enumerate(at_level) if t.text in DECLARATIONS), None)
        if fun is None or at_level[fun].text != "fun" or fun + 2 >= len(at_level) or at_level[fun + 2].text != "(":
            raise Unsure("a @Test that isn't a plain function")
        name = at_level[fun + 1].text
        if not re.fullmatch(r"[A-Za-z_][A-Za-z0-9_]*", name):
            raise Unsure(f"the test name {name!r}, which the filter can't carry")
        member.test = name
        tests.append(name)
    if len(tests) != tests_annotated:
        raise Unsure(f"{tests_annotated} @Test annotations but {len(tests)} tests directly in {simple_name}")

    lines: dict[int, set[tuple[str, str]]] = {}

    def mark(token: Token, what: tuple[str, str]) -> None:
        for line in range(token.line, token.end_line + 1):
            lines.setdefault(line, set()).add(what)

    in_body = {id(t) for t in tokens[body + 1:end]}
    for member in members:
        for t in member.tokens:
            mark(t, ("test", member.test) if member.test else ("shared", ""))
    for i, t in enumerate(tokens):
        if id(t) in in_body:
            continue
        if t.depth == 0 and t.text == "import" and (i == 0 or tokens[i - 1].line < t.line):
            statement = [u for u in tokens[i:] if u.line == t.line]
            words = [u.text for u in statement if u.kind == "word"]
            name = "*" if any(u.text == "*" for u in statement) else words[-1]  # the alias after "as", if any
            for u in statement:
                mark(u, ("import", name))
        elif not any(what[0] == "import" for what in lines.get(t.line, ())):
            mark(t, ("shared", ""))
    return TestClass(tests, lines, tokens)


# --- What a pull request changes --------------------------------------------


@dataclass
class Repeat:
    """What of one test class to repeat."""
    classname: str
    tests: list[str]
    why: str
    unsure: int = 0  # when the script can't be sure: about how many tests the class has

    def entries(self) -> list[tuple[str, int]]:
        """Filter entries, each with about how many tests it runs."""
        if self.unsure:
            return [(self.classname, self.unsure)]
        return [(f"{self.classname}#{name}", 1) for name in self.tests]


def changed_lines(diff: str) -> tuple[set[int], set[int]]:
    """The lines a diff (-U0) removes from the old file and adds to the new one."""
    removed: set[int] = set()
    added: set[int] = set()
    for match in HUNK.finditer(diff):
        old, old_count, new, new_count = (int(match.group(n) or 1) for n in range(1, 5))
        removed.update(range(old, old + old_count))
        added.update(range(new, new + new_count))
    return removed, added


def what_to_repeat(classname: str, old_src: str | None, new_src: str, diff: str) -> Repeat:
    simple_name = classname.rsplit(".", 1)[-1]
    try:
        new = read_test_class(new_src, simple_name)
        old = read_test_class(old_src, simple_name) if old_src is not None else None
    except Unsure as why:
        tests = len(re.findall(r"@(?:org\.junit\.)?Test\b", new_src))
        return Repeat(classname, [], f"the whole class, as the script can't be sure: {why}", unsure=max(tests, 1))
    if old is None:
        return Repeat(classname, new.tests, "the whole class, which is new")

    removed, added = changed_lines(diff)
    tests: set[str] = set()
    imports: set[str] = set()
    shared: list[int] = []
    for side, lines in ((old, removed), (new, added)):
        for line in sorted(lines):
            for kind, name in side.lines.get(line, ()):
                if kind == "test" and name in new.tests:  # not a test that is gone
                    tests.add(name)
                elif kind == "import":
                    imports.add(name)
                elif kind == "shared":
                    shared.append(line)
    if shared:
        side = "new" if shared[-1] in added else "old"
        return Repeat(classname, new.tests, f"the whole class, as line {shared[-1]} of the {side} file is shared by its tests")

    for name in sorted(imports):
        if name == "*" or name in OPERATORS or re.fullmatch(r"component\d+", name):
            return Repeat(classname, new.tests, f"the whole class, as the import of {name} may reach any test")
        for t in new.tokens:
            whats = new.lines.get(t.line, set())
            if any(kind == "import" for kind, _ in whats) or whats <= {("test", n) for n in tests}:
                continue
            if t.text == name or (t.kind == "string" and re.search(rf"\b{re.escape(name)}\b", t.text)):
                return Repeat(classname, new.tests, f"the whole class, as a changed import, {name}, is used on line {t.line}")

    ordered = [name for name in new.tests if name in tests]
    return Repeat(classname, ordered, "the changed tests" if ordered else "nothing: no test changed")


def git(*args: str) -> str:
    return subprocess.run(["git", *args], check=True, capture_output=True, text=True, encoding="utf-8").stdout


def changed_classes(base: str, head: str) -> list[Repeat]:
    paths = git("diff", "--name-only", "--no-renames", "--diff-filter=d", base, head, "--", TEST_FILES).split()
    repeats = []
    for path in sorted(paths):
        classname = path[len(TEST_ROOT):-len(".kt")].replace("/", ".")
        try:
            old_src = git("show", f"{base}:{path}")
        except subprocess.CalledProcessError:
            old_src = None
        new_src = git("show", f"{head}:{path}")
        diff = git("diff", "-U0", "--no-renames", base, head, "--", path)
        repeats.append(what_to_repeat(classname, old_src, new_src, diff))
    return repeats


def share(entries: list[tuple[str, int]], parts: int) -> list[list[str]]:
    """Deals the entries to the parts, the biggest first, each to the part with the least so far."""
    shares: list[list[str]] = [[] for _ in range(parts)]
    loads = [0] * parts
    for entry, weight in sorted(entries, key=lambda e: -e[1]):  # sorted() keeps the order of equals
        part = loads.index(min(loads))
        shares[part].append(entry)
        loads[part] += weight
    return shares


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    parser.add_argument("--base", default="HEAD^1", help="the commit the pull request goes into")
    parser.add_argument("--head", default="HEAD", help="the pull request merged into it")
    parser.add_argument("--part", type=int, default=1, help="which part of the job, from 1")
    parser.add_argument("--parts", type=int, default=1, help="how many parts the job has")
    args = parser.parse_args()
    if not 1 <= args.part <= args.parts:
        parser.error("--part must be from 1 to --parts")

    entries: list[tuple[str, int]] = []
    for repeat in changed_classes(args.base, args.head):
        tests = f" ({len(repeat.tests)}: {', '.join(repeat.tests)})" if repeat.tests else ""
        print(f"{repeat.classname} repeats {repeat.why}{tests}", file=sys.stderr)
        entries += repeat.entries()
    mine = share(entries, args.parts)[args.part - 1]
    print(f"Part {args.part} of {args.parts} repeats {len(mine)} of the {len(entries)} entries.", file=sys.stderr)
    print(",".join(mine))
    return 0


if __name__ == "__main__":
    sys.exit(main())
