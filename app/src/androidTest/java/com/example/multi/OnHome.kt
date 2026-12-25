package com.example.multi

import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import com.example.multi.ui.home.QUICK_ADD_LABEL

/**
 * Home is on screen, known by its quick add line: Home always has it, and no other page does. Every test that only has
 * to know the app is on Home asks this, so that a change to what Home says can't fail the tests of the other pages:
 * most of them knew Home by its greeting, and failed once it was gone (#898).
 */
internal val home: SemanticsMatcher = hasContentDescription(QUICK_ADD_LABEL)
