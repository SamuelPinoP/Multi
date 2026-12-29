package com.example.multi.testutil

import com.example.multi.data.account.LogOut
import com.example.multi.data.account.LogOutStep
import kotlinx.coroutines.flow.MutableStateFlow

/** A [LogOut] that is as far as the test says. */
class FakeLogOut : LogOut {

    override val step = MutableStateFlow<LogOutStep>(LogOutStep.None)
    override val times = MutableStateFlow(0)

    /** What the person did, in order: "start", "go on" or "stay". */
    val asked = mutableListOf<String>()

    /** Whether AI Multi couldn't be told. */
    var isStillListed = false

    override fun start() {
        asked += "start"
    }

    override fun goOn() {
        asked += "go on"
    }

    override fun stay() {
        asked += "stay"
    }

    override fun takeIsStillListed(): Boolean = isStillListed.also { isStillListed = false }
}
