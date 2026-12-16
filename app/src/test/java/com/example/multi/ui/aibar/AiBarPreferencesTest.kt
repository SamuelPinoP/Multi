package com.example.multi.ui.aibar

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.multi.ThemeChoice
import com.example.multi.ThemePreferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Where the AI bar waits on the pages (#759): a bar until the person picks, then their pick, kept on the phone. */
@RunWith(RobolectricTestRunner::class)
class AiBarPreferencesTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val settings = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    @After
    fun tearDown() {
        settings.edit().clear().commit()
    }

    @Test
    fun withoutAPick_theBarShows() {
        assertEquals(AiBarPlace.BAR, AiBarPreferences.place(context))
    }

    @Test
    fun aPick_isKept_untilAnotherIs() {
        AiBarPreferences.setPlace(context, AiBarPlace.BUTTON)
        assertEquals(AiBarPlace.BUTTON, AiBarPreferences.place(context))

        AiBarPreferences.setPlace(context, AiBarPlace.HIDDEN)
        assertEquals(AiBarPlace.HIDDEN, AiBarPreferences.place(context))

        AiBarPreferences.setPlace(context, AiBarPlace.BAR)
        assertEquals(AiBarPlace.BAR, AiBarPreferences.place(context))
    }

    @Test
    fun aPickThatCannotBeRead_showsTheBar() {
        settings.edit().putString("ai_bar", "SIDEBAR").commit()

        assertEquals(AiBarPlace.BAR, AiBarPreferences.place(context))
    }

    @Test
    fun thePick_leavesTheTheme() {
        ThemePreferences.setChoice(context, ThemeChoice.DARK)

        AiBarPreferences.setPlace(context, AiBarPlace.HIDDEN)

        assertEquals(ThemeChoice.DARK, ThemePreferences.choice(context))
    }
}
