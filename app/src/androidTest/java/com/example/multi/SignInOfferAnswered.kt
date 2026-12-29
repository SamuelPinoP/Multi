package com.example.multi

import androidx.test.platform.app.InstrumentationRegistry
import com.example.multi.util.SignInOfferPreferences
import org.junit.runner.Description
import org.junit.runner.notification.RunListener

/**
 * Before every test, answers the offer to sign in to AI Multi (#850) with Use it
 * without an account, and puts Home's card about it (#902) away, as on the phone of
 * a person who did both: the app opens on its own screens, and Home is the same
 * whether or not the phone is signed in. [SignInOfferTest] and
 * [WhoIsSignedInTest] take it back.
 *
 * The tests' own `AndroidManifest.xml` gives it to the test runner.
 */
class SignInOfferAnswered : RunListener() {

    override fun testStarted(description: Description) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        SignInOfferPreferences.setAnswered(context)
        SignInOfferPreferences.setCardPutAway(context)
    }
}
