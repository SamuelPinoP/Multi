package com.example.multi.ui.notes

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.multi.R
import com.example.multi.data.RecordedWords
import com.example.multi.data.WordsWriting
import com.example.multi.data.attachments.Attachment
import com.example.multi.data.attachments.FileState
import com.example.multi.data.attachments.MissingReason
import com.example.multi.data.attachments.VOICE_NOTE
import com.example.multi.data.attachments.WordsNews
import com.example.multi.data.attachments.recordingNumbers
import com.example.multi.data.attachments.soundType
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.attachments.WAITS_FOR_ROOM
import com.example.multi.ui.attachments.words
import com.example.multi.ui.components.DeleteForeverDialog
import com.example.multi.ui.components.RecordingMenu
import com.example.multi.ui.components.RecordingMenuItem
import com.example.multi.ui.components.menuGround
import com.example.multi.ui.components.shrinkToFit
import com.example.multi.ui.navigation.LeaveEffect
import com.example.multi.ui.theme.MultiTheme
import com.example.multi.ui.voice.MicrophoneReason
import com.example.multi.ui.voice.rememberMicrophoneAccess
import com.example.multi.util.showModernToast
import com.example.multi.util.timeOfDay
import java.io.File

/** The recordings among a note's [files] (#907), in the order they were made. */
internal fun recordingsAmong(files: List<Attachment>): List<Attachment> =
    files.filter { it.recording != null }.sortedBy { it.recording?.madeAt }

/** The players of the [recordings] that are on the phone, by their uuids. */
@Composable
internal fun playersOf(recordings: List<Attachment>): Map<String, NotePlayerViewModel> = recordings.mapNotNull { recording ->
    recording.file?.let { file ->
        key(recording.uuid) {
            recording.uuid to viewModel<NotePlayerViewModel>(
                key = recording.uuid,
                factory = NotePlayerViewModel.factory(file) { ServiceLocator.provideAudioPlayer() },
            )
        }
    }
}.toMap()

/** What a note's page does with its recordings, besides playing them. */
internal interface RecordingActions {
    /** Gets the sound from another device, or says why it doesn't come. */
    fun get(recording: Attachment)

    /** Deletes the sound for good, for everyone, and leaves the words. */
    fun delete(recording: Attachment)

    /** Lets go of why AI Multi refused it: one that it didn't take goes to it again. */
    fun clearProblem(recording: Attachment)

    /** Has this phone write the words from the sound. */
    fun writeWords(recording: Attachment)
}

/**
 * What a tap on "Write the words" does (#907): once the person allows the microphone, which Android wants of whoever uses its
 * speech recognition, also for a sound that is there already, [words] writes those of the recording.
 */
@Composable
internal fun rememberWriteWords(words: RecordedWords): (Attachment) -> Unit {
    var asked by remember { mutableStateOf<Attachment?>(null) }
    val ask by rememberUpdatedState(
        rememberMicrophoneAccess(WRITE_WORDS_REASON) {
            asked?.let { recording -> recording.file?.let { words.write(recording.uuid, it) } }
        }
    )
    return remember {
        { recording ->
            asked = recording
            ask()
        }
    }
}

private val WRITE_WORDS_REASON = MicrophoneReason(
    title = "Write the words",
    text = "Android turns the recording into text, and it only does that for apps that may use the microphone. " +
        "AI Multi doesn’t turn it on for this.",
    note = "If this phone can't recognize your language by itself, Android's speech service " +
        "may send the audio to Google to turn it into text.",
    settings = "AI Multi isn't allowed to use the microphone, which Android wants before it turns a recording into text. " +
        "Open Settings, then Permissions › Microphone, and allow it while using the app.",
)

/**
 * A note's [recordings] (#905, #907), in the order they were made. Each has
 * its player, with ⋯ to share, save or delete the sound, and under it what
 * there is to say about its words. In a note with several, each says which
 * one it is and when it was made.
 *
 * @param players those of the recordings that are on the phone, by their uuids ([playersOf]).
 * @param title what the note is called, and so what its sound is called outside the app.
 * @param hasText whether the note has any text.
 * @param words how far this phone is with the words that it was asked to write, by the recordings' uuids.
 * @param canWriteWords whether this phone can write them at all.
 * @param actions what the person can change, or null in the trash, where nothing changes.
 */
@Composable
internal fun NoteRecordings(
    recordings: List<Attachment>,
    players: Map<String, NotePlayerViewModel>,
    title: String,
    hasText: Boolean,
    words: Map<String, WordsWriting>,
    canWriteWords: Boolean,
    actions: RecordingActions?,
    modifier: Modifier = Modifier,
) {
    if (recordings.isEmpty()) return
    val is24Hour = DateFormat.is24HourFormat(LocalContext.current)
    val numbers = recordingNumbers(recordings.map { it.name })
    // The uuid of the recording that the person is asked about.
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        recordings.forEachIndexed { index, recording ->
            key(recording.uuid) {
                val time = timeOfDay(recording.recording?.madeAt ?: 0, is24Hour)
                Column {
                    RecordingPlayer(
                        recording = recording,
                        player = players[recording.uuid],
                        name = if (recordings.size > 1) "Recording ${numbers[index]} · $time" else null,
                        soundName = soundName(title),
                        actions = actions,
                        onDelete = { deleting = recording.uuid },
                    )
                    UnderPlayer(recording, words[recording.uuid], hasText, canWriteWords, actions)
                }
            }
        }
    }
    val asked = recordings.find { it.uuid == deleting }
    if (asked != null && actions != null) {
        DeleteForeverDialog(
            title = "Delete the sound?",
            detail = "The words stay in the note. This can’t be undone.",
            confirmText = "Delete the sound",
            onConfirm = { actions.delete(asked) },
            onDismiss = { deleting = null },
        )
    }
}

/** The card of one [recording]: its [player], or why its sound isn't here. */
@Composable
private fun RecordingPlayer(
    recording: Attachment,
    player: NotePlayerViewModel?,
    name: String?,
    soundName: String,
    actions: RecordingActions?,
    onDelete: () -> Unit,
) {
    val file = recording.file
    val menu: (@Composable (share: (() -> Unit)?, save: (() -> Unit)?) -> Unit)? = if (file == null && actions == null) {
        null
    } else {
        { share, save ->
            SoundMenu(
                onShare = share,
                onSave = save,
                onDelete = if (actions != null) onDelete else null,
                problem = recording.problem.takeIf { actions != null },
                // One that AI Multi has only wasn't deleted, and Delete tries that again.
                onProblem = if (recording.isShared) "Hide this message" else "Try again",
                onClearProblem = { actions?.clearProblem(recording) },
            )
        }
    }
    if (player != null && file != null) {
        PlayedRecording(player, file, name, soundName + "." + recording.name.substringAfterLast('.', "m4a"), menu)
    } else {
        val state = recording.state
        val canGet = actions != null && (state == FileState.Removed || state is FileState.Missing && state.reason != MissingReason.NotConnected)
        AwayPlayerCard(
            text = when (state) {
                is FileState.Coming -> "Getting the recording…" + state.progress?.let { " ${(it * 100).toInt()}%" }.orEmpty()
                is FileState.Missing -> state.reason.words()
                FileState.Removed -> "Removed from this phone. Tap to get it again"
                else -> "Opening the recording…"
            },
            onGet = if (canGet) ({ actions?.get(recording) }) else null,
            name = name,
            more = menu?.let { { it(null, null) } },
        )
    }
}

/** The player of a recording that is on the phone, in [file], which is called [fileName] outside the app. */
@Composable
private fun PlayedRecording(
    player: NotePlayerViewModel,
    file: File,
    name: String?,
    fileName: String,
    menu: (@Composable (share: (() -> Unit)?, save: (() -> Unit)?) -> Unit)?,
) {
    val context = LocalContext.current
    val state by player.state.collectAsStateWithLifecycle()
    val message by player.message.collectAsStateWithLifecycle()
    val type = soundType(fileName)
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(type)) { uri ->
        val resolver = context.applicationContext.contentResolver
        if (uri != null) player.saveCopy(file) { resolver.openOutputStream(uri) }
    }
    // Also when only its recording goes, as when another device deletes it.
    LeaveEffect { player.pause() }
    message?.let { text ->
        LaunchedEffect(text) {
            context.showModernToast(text)
            player.consumeMessage()
        }
    }
    AudioPlayerCard(
        state = state,
        onToggle = { player.toggle() },
        onSeek = { player.seekTo(it) },
        name = name,
        onSpeed = { player.changeSpeed() },
        more = menu?.let { { it({ context.shareSound(file, fileName, type) }, { save.launch(fileName) }) } },
    )
}

/** What there is to say about a [recording] under its player: why AI Multi doesn't take it, and how far its words are. */
@Composable
private fun UnderPlayer(
    recording: Attachment,
    writing: WordsWriting?,
    hasText: Boolean,
    canWriteWords: Boolean,
    actions: RecordingActions?,
) {
    val colors = MultiTheme.colors
    val news = recording.recording?.news
    if (news == WordsNews.WRITING || writing == WordsWriting.WRITING) return WritingWords(showsLines = !hasText)
    val state = recording.state
    when {
        recording.problem != null -> PlayerNote(recording.problem, colors.warning)
        state is FileState.Here && state.waitsForRoom -> PlayerNote(WAITS_FOR_ROOM, colors.muted)
    }
    if (writing == WordsWriting.NONE_HEARD) return PlayerNote("No words heard.", colors.muted)
    val text = when {
        news == null -> return
        writing == WordsWriting.FAILED || news == WordsNews.MISSING -> "Its words couldn’t be written."
        news == WordsNews.SOME_MISSING -> "Some of its words couldn’t be written."
        else -> "Its words aren’t written."
    }
    when {
        actions == null || canWriteWords && recording.file == null -> PlayerNote(text, colors.muted)
        !canWriteWords -> PlayerNote("$text They can be written on the web or on a newer phone.", colors.muted)
        else -> WriteWords(text) { actions.writeWords(recording) }
    }
}

@Composable
private fun PlayerNote(text: String, color: Color) =
    Text(text = text, style = MultiTheme.typography.secondary, color = color, modifier = Modifier.padding(top = 10.dp))

/** That a recording has no words, [text], and the button that has the phone write them. It goes under the text where both don't fit. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WriteWords(text: String, onClick: () -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
    ) {
        Text(
            text = text,
            style = MultiTheme.typography.secondary,
            color = MultiTheme.colors.muted,
            modifier = Modifier
                .align(Alignment.CenterVertically)
                .padding(end = 12.dp),
        )
        SoftButton("Write the words", R.drawable.ic_align_left, onClick)
    }
}

/**
 * ⋯ beside the player, with what the phone can do with its sound: each only when there's something for it to do.
 *
 * @param problem why AI Multi refused the sound, which [onProblem] is the way out of.
 */
@Composable
private fun SoundMenu(
    onShare: (() -> Unit)?,
    onSave: (() -> Unit)?,
    onDelete: (() -> Unit)?,
    problem: String?,
    onProblem: String,
    onClearProblem: () -> Unit,
) {
    val colors = MultiTheme.colors
    var expanded by remember { mutableStateOf(false) }
    fun choose(action: () -> Unit) {
        expanded = false
        action()
    }
    Box {
        IconButton(onClick = { expanded = true }, modifier = Modifier.width(40.dp).menuGround(expanded, DpSize(40.dp, 44.dp))) {
            Icon(painterResource(R.drawable.ic_ellipsis), contentDescription = "More for the sound", tint = colors.muted, modifier = Modifier.size(20.dp))
        }
        RecordingMenu(expanded = expanded, onDismiss = { expanded = false }) {
            if (problem != null) RecordingMenuItem(onProblem, R.drawable.ic_refresh_cw, onClick = { choose(onClearProblem) })
            if (onShare != null) RecordingMenuItem("Share the sound", R.drawable.ic_share_2, onClick = { choose(onShare) })
            if (onSave != null) RecordingMenuItem("Save the sound", R.drawable.ic_download, onClick = { choose(onSave) })
            if (onDelete != null) {
                RecordingMenuItem(
                    text = "Delete the sound",
                    icon = R.drawable.ic_trash_2,
                    color = colors.danger,
                    detail = "The words stay in the note",
                    onClick = { choose(onDelete) },
                )
            }
        }
    }
}

/** "Writing the words…" under a new voice note's player and, when there are none yet, [lines][showsLines] where they come. */
@Composable
private fun WritingWords(showsLines: Boolean) {
    val colors = MultiTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
        modifier = Modifier
            .padding(top = 18.dp, bottom = if (showsLines) 14.dp else 0.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
    ) {
        CircularProgressIndicator(
            color = colors.accent,
            trackColor = colors.accent.copy(alpha = 0.25f),
            strokeWidth = 2.dp,
            modifier = Modifier.size(15.dp),
        )
        Text(
            text = "Writing the words…",
            style = MultiTheme.typography.body.copy(fontSize = 14.5.sp, fontWeight = FontWeight(550)),
            color = colors.accent,
        )
    }
    if (showsLines) {
        Column(verticalArrangement = Arrangement.spacedBy(13.dp)) {
            LINES.forEach { width ->
                Box(
                    Modifier
                        .fillMaxWidth(width)
                        .height(13.dp)
                        .background(colors.sunken, RoundedCornerShape(7.dp)),
                )
            }
        }
    }
}

/** How wide the lines are that stand for the words to come. */
private val LINES = listOf(0.96f, 0.88f, 0.93f, 0.41f)

/** Adds a recording to a note (#905). */
@Composable
internal fun VoiceNoteButton(onClick: () -> Unit, modifier: Modifier = Modifier) =
    SoftButton(VOICE_NOTE, R.drawable.ic_audio_lines, onClick, modifier)

/** What a note's page does with sound: [text] in `accent` on `accentSoft`, 38 dp high in its 48 dp target. */
@Composable
private fun SoftButton(text: String, @DrawableRes icon: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MultiTheme.colors
    val shape = RoundedCornerShape(19.dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(shape)
            .clickable(role = Role.Button, onClick = onClick)
            .background(colors.accentSoft, shape)
            .heightIn(min = 38.dp)
            .padding(start = 11.dp, end = 14.dp),
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = colors.accent, modifier = Modifier.size(18.dp))
        Text(
            text = text,
            style = MultiTheme.typography.cardTitle.copy(fontSize = 14.sp, lineHeight = 20.sp),
            color = colors.accent,
            maxLines = 1,
            // With a big font on a narrow screen the words get smaller, rather than be cut.
            modifier = Modifier
                .weight(1f, fill = false)
                .shrinkToFit(),
        )
    }
}

/** Shows the apps that [sound], of this [type], can go to, where it's called [name]. */
private fun Context.shareSound(sound: File, name: String, type: String) {
    val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", sound, name)
    val send = Intent(Intent.ACTION_SEND)
        .setType(type)
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    // Lets Android's list of apps read the name too: without it, the list shows the file's own.
    send.clipData = ClipData.newRawUri(name, uri)
    startActivity(Intent.createChooser(send, "Share the sound"))
}

/**
 * What a recording is called outside the app: its note's [title], without what
 * a file's name can't have, or "Voice note".
 */
internal fun soundName(title: String): String =
    title.replace(Regex("""[\\/:*?"<>|\p{Cntrl}]+"""), " ")
        .replace(Regex("""\s+"""), " ")
        .trim(' ', '.')
        .take(60)
        .trim(' ', '.')
        .ifEmpty { VOICE_NOTE }
