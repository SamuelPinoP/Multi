package com.example.multi.util

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.multi.ThemeChoice
import com.example.multi.ThemePreferences
import com.example.multi.testutil.FakeDraftStore
import com.example.multi.ui.navigation.MenuPreferences
import com.example.multi.ui.navigation.Screen
import com.example.multi.ui.navigation.Section
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/** What the app keeps of whoever uses it, besides their work, goes when they log out (#909). */
@RunWith(RobolectricTestRunner::class)
class ForgetUseTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val drafts = FakeDraftStore()

    @Test
    fun theAppOpensAsANewOneDoes_butLooksAsItDid() {
        drafts.keep("event:new", mapOf("title" to "Dentist"))
        drafts.keep("goal:new", mapOf("name" to "Run"))
        LastVisitedPreferences.setLastVisited(context, Screen.Notes, Section.NOTES)
        MenuPreferences.setOpenProjects(context, setOf("p1"))
        SignInOfferPreferences.setAnswered(context)
        SignInOfferPreferences.setCardPutAway(context)
        ThemePreferences.setChoice(context, ThemeChoice.DARK)
        val shared = File(context.cacheDir, "${SHARED_NOTE}5.pdf").apply { writeText("Their note") }

        forgetUse(context, drafts)

        assertEquals("Weekly goals are only ever on the phone", setOf("goal:new"), drafts.drafts.keys)
        assertNull(LastVisitedPreferences.getLastRoute(context))
        assertEquals(emptySet<String>(), MenuPreferences.openProjects(context))
        assertFalse(SignInOfferPreferences.isAnswered(context))
        assertFalse(SignInOfferPreferences.isCardPutAway(context))
        assertFalse(shared.exists())
        assertEquals(ThemeChoice.DARK, ThemePreferences.choice(context))
    }
}
