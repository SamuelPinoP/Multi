package com.example.multi.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/**
 * Multi's corners, from DESIGN.md, in Material 3's shape slots so Material's
 * components pick them up:
 *
 *  | Slot       | Corner | Used for                                                          |
 *  |------------|--------|-------------------------------------------------------------------|
 *  | extraSmall |   8 dp | Chips, priority badges and the mark                                |
 *  | small      |  12 dp | Buttons, the +, fields, property chips, segmented controls         |
 *  | medium     |  16 dp | Cards and the AI box                                               |
 *  | large      |  24 dp | The menu's right side (Material's drawer uses this slot)           |
 *  | extraLarge |  24 dp | Sheets' top corners                                                |
 *
 * Round things (the AI bar, the ✦ and send buttons, switches and day circles)
 * use `CircleShape`. Material's own text fields default to extraSmall, so give
 * them `MaterialTheme.shapes.small` where they're built. Dialogs and menus have
 * the web's corners (`MultiDialogs.kt`, `MultiMenu.kt`).
 */
val Shapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(24.dp),
)
