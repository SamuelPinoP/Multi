package com.example.multi

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The theme the person picks (#758): the phone's until then, and kept where the old switch kept it. */
@RunWith(RobolectricTestRunner::class)
class ThemePreferencesTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val settings = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    @After
    fun tearDown() {
        settings.edit().clear().commit()
    }

    @Test
    fun withoutAPick_theThemeFollowsThePhone() {
        assertEquals(ThemeChoice.SYSTEM, ThemePreferences.choice(context))
    }

    @Test
    fun aPick_isKept_untilThePhonesIsPickedAgain() {
        ThemePreferences.setChoice(context, ThemeChoice.DARK)
        assertEquals(ThemeChoice.DARK, ThemePreferences.choice(context))

        ThemePreferences.setChoice(context, ThemeChoice.LIGHT)
        assertEquals(ThemeChoice.LIGHT, ThemePreferences.choice(context))

        ThemePreferences.setChoice(context, ThemeChoice.SYSTEM)
        assertEquals(ThemeChoice.SYSTEM, ThemePreferences.choice(context))
    }

    @Test
    fun theOldSwitchsPick_isKept_afterTheUpdate() {
        settings.edit().putBoolean("dark_theme", true).commit()
        assertEquals(ThemeChoice.DARK, ThemePreferences.choice(context))

        settings.edit().putBoolean("dark_theme", false).commit()
        assertEquals(ThemeChoice.LIGHT, ThemePreferences.choice(context))
    }
}
