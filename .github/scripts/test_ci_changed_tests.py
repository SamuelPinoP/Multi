"""Tests for ci_changed_tests.py: which instrumented tests a pull request repeats on CI.

    python3 -m unittest discover -s .github/scripts

A test the script misses doesn't repeat, so it could reach master failing now
and then: these check that a change outside the tests repeats the whole class.
"""

import difflib
import textwrap
import unittest

from ci_changed_tests import changed_lines, share, what_to_repeat

CLASS = "com.example.multi.SampleTest"

BEFORE = textwrap.dedent('''\
    package com.example.multi

    import androidx.compose.ui.test.hasText
    import androidx.compose.ui.test.junit4.createEmptyComposeRule
    import org.junit.Before
    import org.junit.Rule
    import org.junit.Test

    /** Some tests. */
    class SampleTest {

        @get:Rule
        val composeRule = createEmptyComposeRule()

        private lateinit var names: List<String>

        @Before
        fun setUp() {
            names = listOf("a", "b")
        }

        private fun tap(text: String) = composeRule.onNode(hasText(text)).performClick()

        @Test
        fun first() {
            tap("{")  // a brace in a string and a comment: }
            val template = "${names.map { "}" }}"
            val char = '}'
            val raw = """
                } ${'$'}{ }
            """
        }

        private lateinit var others: List<String>

        @SdkSuppress(
            minSdkVersion = 33,
        )
        @Test
        fun second() {
            tap("Second")
        }

        /* A comment that spans lines,
           with a fun in it. */
        @Test fun third() = tap("Third")

        private companion object {
            const val TIMEOUT_MS = 5_000L
        }
    }
''')


def diff(old: str, new: str) -> str:
    return "".join(difflib.unified_diff(old.splitlines(True), new.splitlines(True), n=0))


def repeat(new: str, old: str = BEFORE):
    return what_to_repeat(CLASS, old, new, diff(old, new))


class WhatToRepeatTest(unittest.TestCase):

    def assertRepeats(self, new, tests, old=BEFORE):
        result = repeat(new, old)
        self.assertEqual(result.unsure, 0, result.why)
        self.assertEqual(result.tests, tests, result.why)

    def assertWholeClass(self, new, old=BEFORE):
        self.assertRepeats(new, ["first", "second", "third"], old)

    def assertUnsure(self, new, old=BEFORE):
        result = repeat(new, old)
        self.assertGreater(result.unsure, 0, result.why)
        self.assertEqual(result.entries(), [(CLASS, result.unsure)])

    def test_a_line_changed_in_a_test_repeats_only_that_test(self):
        self.assertRepeats(BEFORE.replace('tap("Second")', 'tap("2nd")'), ["second"])

    def test_strings_comments_and_characters_with_braces_keep_the_tests_apart(self):
        self.assertRepeats(BEFORE.replace("} ${'$'}{ }", "} ${'$'}{ } more"), ["first"])
        self.assertRepeats(BEFORE.replace('tap("Third")', 'tap("3rd")'), ["third"])

    def test_an_annotation_over_several_lines_belongs_to_its_test(self):
        self.assertRepeats(BEFORE.replace("minSdkVersion = 33", "minSdkVersion = 34"), ["second"])

    def test_a_new_test_repeats_on_its_own(self):
        new = BEFORE.replace("    private companion object",
                             '    @Test\n    fun fourth() {\n        tap("Fourth")\n    }\n\n    private companion object')
        self.assertRepeats(new, ["fourth"])

    def test_a_deleted_test_repeats_nothing(self):
        start, end = BEFORE.index("    /* A comment"), BEFORE.index("    private companion")
        self.assertRepeats(BEFORE[:start] + BEFORE[end:], [])

    def test_a_test_that_becomes_a_helper_repeats_the_whole_class(self):
        self.assertRepeats(BEFORE.replace("    @Test\n    fun first() {", "    fun notATestAnyMore() {"),
                           ["second", "third"])

    def test_blank_lines_and_comments_repeat_nothing(self):
        self.assertRepeats(BEFORE.replace("/** Some tests. */", "/** Some tests, said again. */"), [])
        self.assertRepeats(BEFORE.replace("with a fun in it.", "with a val in it."), [])
        self.assertRepeats(BEFORE.replace("    private fun tap", "\n\n    private fun tap"), [])

    def test_a_changed_helper_rule_field_or_before_repeats_the_whole_class(self):
        self.assertWholeClass(BEFORE.replace("performClick()", "performClick().also { }"))
        self.assertWholeClass(BEFORE.replace('listOf("a", "b")', 'listOf("a")'))
        self.assertWholeClass(BEFORE.replace("@get:Rule", "@get:Rule(order = 1)"))
        self.assertWholeClass(BEFORE.replace("List<String>", "MutableList<String>"))
        self.assertWholeClass(BEFORE.replace("5_000L", "9_000L"))

    def test_the_class_line_and_what_is_outside_the_class_repeat_the_whole_class(self):
        self.assertWholeClass(BEFORE.replace("class SampleTest {", "@Suppress(\"x\")\nclass SampleTest {"))
        self.assertWholeClass(BEFORE + "\nprivate const val OTHER = 1\n")

    def test_an_import_only_the_changed_tests_use_repeats_only_them(self):
        new = BEFORE.replace("import org.junit.Test\n", "import org.junit.Test\nimport kotlin.math.max\n")
        new = new.replace('tap("Second")', 'tap("Second ${max(1, 2)}")')
        self.assertRepeats(new, ["second"])

    def test_an_import_that_other_code_uses_repeats_the_whole_class(self):
        new = BEFORE.replace("import androidx.compose.ui.test.hasText\n", "import com.example.other.hasText\n")
        self.assertWholeClass(new)

    def test_a_star_or_operator_import_repeats_the_whole_class(self):
        self.assertWholeClass(BEFORE.replace("import org.junit.Test\n", "import org.junit.Test\nimport kotlin.math.*\n"))
        self.assertWholeClass(BEFORE.replace("import org.junit.Test\n",
                                             "import org.junit.Test\nimport androidx.compose.runtime.getValue\n"))

    def test_a_new_class_repeats_whole(self):
        result = what_to_repeat(CLASS, None, BEFORE, diff("", BEFORE))
        self.assertEqual(result.tests, ["first", "second", "third"])

    def test_a_file_the_script_cannot_be_sure_of_repeats_the_whole_class_by_name(self):
        self.assertUnsure(BEFORE.replace("class SampleTest {", "class SampleTest : BaseTest() {"))
        self.assertUnsure(BEFORE.replace("class SampleTest {", "@RunWith(Parameterized::class)\nclass SampleTest {"))
        self.assertUnsure(BEFORE.replace("fun second()", "fun `second test`()"))
        self.assertUnsure(BEFORE.replace("    private companion object",
                                         "    class Inner {\n        @Test fun inner() {}\n    }\n\n    private companion object"))
        self.assertUnsure(BEFORE.replace('tap("Second")', 'tap("Second)'))
        self.assertUnsure(BEFORE.replace("class SampleTest", "class OtherTest"))

    def test_android_junit4_is_a_runner_it_reads(self):
        new = BEFORE.replace("class SampleTest {", "@RunWith(AndroidJUnit4::class)\nclass SampleTest {")
        self.assertWholeClass(new)  # the class line changed, not an unknown runner


class ChangedLinesTest(unittest.TestCase):

    def test_it_reads_the_lines_each_hunk_removes_and_adds(self):
        removed, added = changed_lines("@@ -3 +3,2 @@\n-a\n+b\n+c\n@@ -10,2 +11,0 @@\n-d\n-e\n@@ -20,0 +21 @@\n+f\n")
        self.assertEqual(removed, {3, 10, 11})
        self.assertEqual(added, {3, 4, 21})


class ShareTest(unittest.TestCase):

    def test_every_entry_goes_to_one_part_and_the_parts_stay_even(self):
        entries = [("Big", 10)] + [(f"A#t{n}", 1) for n in range(13)]
        shares = share(entries, 4)
        self.assertEqual(sorted(e for part in shares for e in part), sorted(e for e, _ in entries))
        self.assertEqual(shares[0], ["Big"])
        self.assertEqual([len(part) for part in shares[1:]], [5, 4, 4])

    def test_one_entry_goes_to_the_first_part(self):
        self.assertEqual(share([("A#t", 1)], 4), [["A#t"], [], [], []])


if __name__ == "__main__":
    unittest.main()
