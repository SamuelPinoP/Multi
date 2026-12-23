package com.example.multi

import androidx.test.platform.app.InstrumentationRegistry
import com.example.multi.util.SignInOfferPreferences
import org.junit.runner.Description
import org.junit.runner.notification.RunListener

/**
 * Has the offer to sign in to AI Multi (#850) answered before every test, so
 * the app opens on its own screens, as on the phone of a person who tapped Not
 * now. [SignInOfferTest] takes the answer back.
 *
 * The tests' own `AndroidManifest.xml` gives it to the test runner.
 */
class SignInOfferAnswered : RunListener() {

    override fun testStarted(description: Description) =
        SignInOfferPreferences.setAnswered(InstrumentationRegistry.getInstrumentation().targetContext)
}
