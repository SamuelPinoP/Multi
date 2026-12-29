package com.example.multi

import androidx.test.platform.app.InstrumentationRegistry
import com.example.multi.util.SignInOfferPreferences
import org.junit.runner.Description
import org.junit.runner.notification.RunListener

/**
 * Has Not now said before every test to the offer to sign in to AI Multi (#850)
 * and to Home's card about it (#902), as on the phone of a person who works
 * without an account: the app opens on its own screens, and Home is the same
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
