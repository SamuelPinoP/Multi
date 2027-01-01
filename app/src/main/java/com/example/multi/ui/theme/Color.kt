package com.example.multi.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import com.example.multi.LabelColor

/**
 * Multi's colors: AI Multi's teal tokens from its `globals.css`, unchanged, as
 * the Color table in DESIGN.md lists them.
 *
 * Screens read them by name, `MultiTheme.colors.accent`, or through the
 * Material 3 roles that [MultiTheme] sets from them, so
 * `MaterialTheme.colorScheme.primary` is `accent`. No screen hard-codes a hex
 * value. `DesignTokensTest` checks these values and every pair in DESIGN.md's
 * contrast table.
 */
@Immutable
data class MultiColors(
    /** The page behind everything. */
    val canvas: Color,
    /** Cards, lists, the tab bar and the menu's selected row. */
    val surface: Color,
    /** Sheets, the AI bar and the ✦ button. */
    val raised: Color,
    /** The menu, segmented tracks, empty day chips and your chat bubbles. */
    val sunken: Color,
    /** Pressed rows and buttons. */
    val hover: Color,
    /** Text and icons. */
    val ink: Color,
    /** Secondary text and icons, placeholders, unselected tabs and check rings. */
    val muted: Color,
    /** Hairlines and card borders, never the only edge of a control. */
    val line: Color,
    /** Links, the selected tab and view, primary buttons, the + and toggles. */
    val accent: Color,
    /** Text and icons on [accent]. */
    val accentInk: Color,
    /** The AI's tile in the menu, Sign in and the linked-event chip. */
    val accentSoft: Color,
    /** Where the send button's gradient starts, once there's text. */
    val aiFrom: Color,
    /** Where the send button's gradient ends. */
    val aiTo: Color,
    /** The spark's small star. The big one is [accent]. */
    val aiSpark: Color,
    /** Overdue, High, a missed day, Empty trash, and the button that stops listening. */
    val danger: Color,
    /** Behind [danger] text, such as a missed day. */
    val dangerSoft: Color,
    /** Icons on [danger]. */
    val dangerInk: Color,
    /** Why signing in didn't work, on [alertSoft]. */
    val alert: Color,
    /** The box behind [alert]. */
    val alertSoft: Color,
    /** The line around [alertSoft]. */
    val alertLine: Color,
    /** Due soon, Medium, items about to leave the trash. */
    val warning: Color,
    /** Behind [warning] text, such as the warning chip. */
    val warningSoft: Color,
    /** Due today, Saved, a day or goal done. */
    val success: Color,
    /** Behind [success] text. */
    val successSoft: Color,
    /** Text on [success]. */
    val successInk: Color,
    /** The track of a switch that's off. */
    val switchOff: Color,
    /** Behind sheets and the menu. */
    val scrim: Color,
    /**
     * How each label and project color shows, as DESIGN.md's Label colors table
     * lists them: AI Multi's own color in light, and a lighter shade of it in
     * dark, so a dot meets 3:1 on [surface] and [raised] in both.
     */
    val labelTones: Map<LabelColor, Color>,
)

/**
 * The colors behind the initial in a person's picture, with white on them, in light and dark: AI Multi's
 * `AVATAR_COLORS`. Their order counts, since an account's ID picks one by its place.
 */
internal val PictureColors = listOf(
    Color(0xFF0A6F68),
    Color(0xFF9C5300),
    Color(0xFFB3361F),
    Color(0xFF475569),
    Color(0xFF1D4ED8),
    Color(0xFF6D28D9),
    Color(0xFFBE185D),
    Color(0xFF15803D),
)

internal val LightMultiColors = MultiColors(
    canvas = Color(0xFFF6F8F7),
    surface = Color(0xFFFFFFFF),
    raised = Color(0xFFFFFFFF),
    sunken = Color(0xFFEDF1F0),
    hover = Color(0xFFE4EBE9),
    ink = Color(0xFF101A19),
    muted = Color(0xFF5D6B67),
    line = Color(0xFFDEE5E2),
    accent = Color(0xFF0A6F68),
    accentInk = Color(0xFFFFFFFF),
    accentSoft = Color(0xFFDCEFEB),
    aiFrom = Color(0xFF26A198),
    aiTo = Color(0xFF027E76),
    aiSpark = Color(0xFF3FC2B4),
    danger = Color(0xFFB3361F),
    dangerSoft = Color(0xFFF7E0D9),
    dangerInk = Color(0xFFFFFFFF),
    alert = Color(0xFFC10007),
    alertSoft = Color(0xFFFEF2F2),
    alertLine = Color(0xFFFFC9C9),
    warning = Color(0xFF9C5300),
    warningSoft = Color(0xFFF8E7CF),
    success = Color(0xFF26733F),
    successSoft = Color(0xFFD9EDDF),
    successInk = Color(0xFFFFFFFF),
    switchOff = Color(0xFFC7D1CE),
    scrim = Color(0xFF0E1413).copy(alpha = 0.45f),
    labelTones = mapOf(
        LabelColor.TEAL to Color(0xFF0F9488),
        LabelColor.BLUE to Color(0xFF2563EB),
        LabelColor.VIOLET to Color(0xFF7C3AED),
        LabelColor.PINK to Color(0xFFDB2777),
        LabelColor.RED to Color(0xFFE11D48),
        LabelColor.AMBER to Color(0xFFD97706),
        LabelColor.GREEN to Color(0xFF65A30D),
        LabelColor.SLATE to Color(0xFF64748B),
    ),
)

internal val DarkMultiColors = MultiColors(
    canvas = Color(0xFF0A0F0E),
    surface = Color(0xFF182221),
    raised = Color(0xFF202B2A),
    sunken = Color(0xFF111918),
    hover = Color(0xFF243130),
    ink = Color(0xFFE3EBE9),
    muted = Color(0xFF8FA09B),
    line = Color(0xFF2A3634),
    accent = Color(0xFF3FC2B4),
    accentInk = Color(0xFF06201D),
    accentSoft = Color(0xFF143532),
    aiFrom = Color(0xFF5FD3C6),
    aiTo = Color(0xFF3FC2B4),
    aiSpark = Color(0xFF5FD3C6),
    danger = Color(0xFFF08B75),
    dangerSoft = Color(0xFF3B1F19),
    dangerInk = Color(0xFF2B0F09),
    alert = Color(0xFFFFA2A2),
    alertSoft = Color(0xFF2A1817),
    alertLine = Color(0xFF82181A),
    warning = Color(0xFFF0AB5B),
    warningSoft = Color(0xFF3A2A15),
    success = Color(0xFF74CF90),
    successSoft = Color(0xFF163020),
    successInk = Color(0xFF0B2414),
    switchOff = Color(0xFF4E5C58),
    scrim = Color(0xFF000000).copy(alpha = 0.60f),
    labelTones = mapOf(
        LabelColor.TEAL to Color(0xFF2DD4BF),
        LabelColor.BLUE to Color(0xFF60A5FA),
        LabelColor.VIOLET to Color(0xFFA78BFA),
        LabelColor.PINK to Color(0xFFF472B6),
        LabelColor.RED to Color(0xFFFB7185),
        LabelColor.AMBER to Color(0xFFFBBF24),
        LabelColor.GREEN to Color(0xFFA3E635),
        LabelColor.SLATE to Color(0xFF94A3B8),
    ),
)
