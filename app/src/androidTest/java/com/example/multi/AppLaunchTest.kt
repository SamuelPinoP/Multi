package com.example.multi

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Smoke test: a fresh install opens on the home screen on a real Android
 * system. CI runs it on an emulator for every pull request, so it catches
 * what the JVM unit tests can't: a crash at start, a broken manifest, or a
 * screen that only fails on a device.
 */
@RunWith(AndroidJUnit4::class)
class AppLaunchTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun appOpensOnTheHomeScreen() {
        composeRule.onNodeWithContentDescription("Multi wheel").assertIsDisplayed()
    }
}
