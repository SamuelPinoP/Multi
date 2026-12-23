package com.example.multi.testutil

import android.app.Activity
import com.example.multi.data.account.GoogleAccounts
import com.example.multi.data.account.GoogleAnswer
import com.example.multi.data.account.GoogleSignInRequest

/** Google's list of accounts for tests of what's around it: nobody opens it, so only forgetting counts. */
class FakeGoogleAccounts : GoogleAccounts {

    var forgotten = 0

    override suspend fun pick(activity: Activity, request: GoogleSignInRequest): GoogleAnswer = error("Nothing opens it here")

    override suspend fun forget() {
        forgotten++
    }
}
