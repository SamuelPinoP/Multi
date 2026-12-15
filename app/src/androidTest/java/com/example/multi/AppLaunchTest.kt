package com.example.multi

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.multi.util.LastVisitedPreferences
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith

/**
 * Smoke test: a fresh install opens on the home screen on a real Android
 * system. CI runs it on an emulator for every pull request, so it catches
 * what the JVM unit tests can't: a crash at start, a broken manifest, or a
 * screen that only fails on a device.
 */
@RunWith(AndroidJUnit4::class)
class AppLaunchTest {

    /** Makes the install fresh again before the app opens: the tests before this one left it on other screens (#756). */
    @get:Rule(order = 0)
    val freshInstall = object : ExternalResource() {
        override fun before() = LastVisitedPreferences.forget(InstrumentationRegistry.getInstrumentation().targetContext)
    }

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun appOpensOnTheHomeScreen() {
        composeRule.onNode(hasText("Good ", substring = true)).assertIsDisplayed()
        composeRule.onNode(hasText("Home") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).assertIsSelected()
    }
}
