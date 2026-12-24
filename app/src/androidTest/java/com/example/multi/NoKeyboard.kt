package com.example.multi

import android.inputmethodservice.InputMethodService

/**
 * A keyboard that never shows. The side-by-side check (#896) has its emulator use it, because the pictures leave out
 * what the system draws, and a page that opens with a field in focus would bring the emulator's own keyboard. Only
 * that check turns it on; it runs in the tests' own process, so it may use nothing but Android's classes.
 */
class NoKeyboard : InputMethodService() {
    override fun onEvaluateInputViewShown() = false
}
