package com.example.multi

import android.Manifest
import android.os.Build
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.multi.data.sync.AiMultiSync
import com.example.multi.data.sync.SyncStatus
import com.example.multi.di.ServiceLocator
import com.example.multi.util.LastVisitedPreferences
import kotlinx.coroutines.flow.flowOf
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** When the app asks for a sync (#741): each time it is opened and left, and not when the screen turns. */
@RunWith(AndroidJUnit4::class)
class SyncVisitsTest {

    /**
     * Stops the home screen's endless animations. Opening an activity waits until the app has nothing to do,
     * which a slow emulator that draws them one frame after another never has.
     */
    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val asked = mutableListOf<String>()

    private val sync = object : AiMultiSync {
        override val status = flowOf(SyncStatus())
        override val accountId = flowOf(null)
        override fun onOpen() {
            asked += "open"
        }

        override fun onLeave() {
            asked += "leave"
        }

        override fun onConnect() = Unit
        override fun onUpload() = Unit
        override fun onSignOut() = Unit
        override fun onPushAddress(address: String) = Unit
        override suspend fun onChanged(sentAt: Long) = Unit
        override suspend fun sync() = Unit
        override suspend fun sendChanges() = null
    }

    @Before
    fun setUp() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // Its dialog would cover the app, which then isn't the one on screen.
            instrumentation.uiAutomation.grantRuntimePermission(
                instrumentation.targetContext.packageName, Manifest.permission.POST_NOTIFICATIONS,
            )
        }
        LastVisitedPreferences.forget(instrumentation.targetContext)
        ServiceLocator.setAiMultiSync(sync)
    }

    @After
    fun tearDown() = ServiceLocator.setAiMultiSync(null)

    @Test
    fun theAppSyncs_whenItIsOpenedAndLeft_butNotWhenTheScreenTurns() {
        ActivityScenario.launch(MainActivity::class.java).use { app ->
            assertEquals(listOf("open"), asked)

            // The same visit: sync only counts an opening after a leaving.
            app.recreate()
            assertEquals(listOf("open", "open"), asked)

            app.moveToState(Lifecycle.State.CREATED)
            assertEquals(listOf("open", "open", "leave"), asked)

            app.moveToState(Lifecycle.State.RESUMED)
            assertEquals(listOf("open", "open", "leave", "open"), asked)
        }
    }
}
