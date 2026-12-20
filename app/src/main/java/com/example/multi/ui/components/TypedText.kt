package com.example.multi.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow

/**
 * Collects a ViewModel's state that has the text of a box in it, for
 * [rememberTyped]. `collectAsStateWithLifecycle()` by itself has each letter a
 * moment after it's typed: by then the person may have typed more, and the box
 * would take that for a change from outside and lose it (#766).
 */
@Composable
internal fun <T> StateFlow<T>.collectTyped(): State<T> = collectAsStateWithLifecycle(context = Dispatchers.Main.immediate)

/**
 * What a box shows while a ViewModel keeps its [text], which comes from
 * [collectTyped]: what is typed in it, with the person's cursor. Once something
 * else changes the text, as Send does, it's that, with the cursor at its end.
 */
@Composable
internal fun rememberTyped(text: String): MutableState<TextFieldValue> {
    val typed = remember { mutableStateOf(TextFieldValue(text, TextRange(text.length))) }
    if (typed.value.text != text) typed.value = TextFieldValue(text, TextRange(text.length))
    return typed
}
