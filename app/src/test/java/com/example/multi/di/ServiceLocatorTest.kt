package com.example.multi.di

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.multi.testutil.FakeAiMultiAccount
import org.junit.After
import org.junit.Assert.assertNotSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** What the app gets once a test has put its own parts in. Tests on an emulator share one process, with what the app made in the ones before. */
@RunWith(RobolectricTestRunner::class)
class ServiceLocatorTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @After
    fun tearDown() = ServiceLocator.reset()

    /** The chats of the test before had its account, so the Chats page never heard that the person had signed in (#902). */
    @Test
    fun anotherAccount_takesAwayWhatWasMadeWithTheOneBefore() {
        ServiceLocator.setAiMultiAccount(FakeAiMultiAccount())
        val before = madeWithTheAccount()

        ServiceLocator.setAiMultiAccount(FakeAiMultiAccount())

        val after = madeWithTheAccount()
        before.forEach { (what, made) -> assertNotSame("$what, made again", made, after[what]) }
    }

    private fun madeWithTheAccount() = mapOf(
        "Sync" to ServiceLocator.provideAiMultiSync(context),
        "The files that AI Multi has" to ServiceLocator.provideAiMultiFiles(context),
        "The files on tasks and notes" to ServiceLocator.provideAttachmentsRepository(context),
        "The assistant" to ServiceLocator.provideAssistant(context),
        "The chats" to ServiceLocator.provideProjectChats(context),
        "Logging out" to ServiceLocator.provideLogOut(context),
    )
}
