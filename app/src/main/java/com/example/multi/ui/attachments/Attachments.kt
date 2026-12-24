package com.example.multi.ui.attachments

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.multi.data.attachments.Attachment
import com.example.multi.data.attachments.FileState
import com.example.multi.data.attachments.FilesOf
import com.example.multi.data.attachments.MAX_FILES
import com.example.multi.ui.components.DeleteForeverDialog
import com.example.multi.ui.theme.MultiTheme

/**
 * The files on a saved task, in its sheet (#865): "ATTACHMENTS" with how many
 * there are and Add files, then the files themselves.
 *
 * @param item the task, which [viewModel] shows the files of from now on.
 */
@Composable
internal fun AttachmentsSection(item: FilesOf, viewModel: AttachmentsViewModel) {
    val colors = MultiTheme.colors
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(item) { viewModel.show(item) }
    val files = state.filesOn(item)
    val pickers = rememberFilePickers { picked -> viewModel.add(picked, to = { item }) }
    Column {
        HorizontalDivider(color = colors.line)
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .weight(1f)
                    .semantics(mergeDescendants = true) { heading() },
            ) {
                Text(
                    text = "ATTACHMENTS",
                    style = MultiTheme.typography.label,
                    color = colors.muted,
                    modifier = Modifier.semantics { contentDescription = "Attachments" },
                )
                if (files.isNotEmpty()) {
                    Text(
                        text = "${files.size}",
                        style = MultiTheme.typography.numbers,
                        color = colors.muted,
                        modifier = Modifier.semantics { contentDescription = filesCount(files.size) },
                    )
                }
            }
            AddFiles(pickers) { onClick ->
                TextButton(onClick = onClick) {
                    Icon(Icons.Outlined.AttachFile, contentDescription = null, modifier = Modifier.padding(end = 6.dp).size(17.dp))
                    Text("Add files")
                }
            }
        }
        AttachmentsStrip(files, viewModel, canEdit = true, margin = 16.dp, modifier = Modifier.padding(bottom = 14.dp))
    }
}

/** The files on [item], or none while the state is still another one's. */
internal fun AttachmentsUiState.filesOn(item: FilesOf?): List<Attachment> = if (item != null && this.item == item) files else emptyList()

/**
 * The [files] on a page, and what they open: a photo or a video over the whole
 * screen, any other file in an app that shows it, and the question before one
 * is deleted.
 *
 * @param canEdit whether the page lets the person change what's on it.
 * @param margin the space beside the first file and the last one.
 */
@Composable
internal fun AttachmentsStrip(
    files: List<Attachment>,
    viewModel: AttachmentsViewModel,
    canEdit: Boolean,
    margin: Dp,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    // The uuid of the photo or the video that's open.
    var viewing by rememberSaveable { mutableStateOf<String?>(null) }
    android.util.Log.i("P816", "strip viewing=" + viewing + " files=" + files.map { it.state.toString() + " preview=" + (it.preview != null) })
    if (files.isNotEmpty()) {
        FilesRow(
            files = files,
            actions = viewModel,
            onOpen = { file ->
                android.util.Log.i("P816", "onOpen " + file.uuid)
                if (file.isPhoto || file.isVideo) {
                    viewing = file.uuid
                } else if (!context.open(file)) {
                    viewModel.say("No app on this phone can open “${file.name}”.")
                }
            },
            canEdit = canEdit,
            margin = margin,
            modifier = modifier,
        )
    }
    viewing?.let { uuid ->
        val shown = files.filter { it.state is FileState.Here && (it.isPhoto || it.isVideo) }
        AttachmentViewer(shown, opened = uuid, onClose = { viewing = null })
    }
    state.question?.let { question ->
        DeleteForeverDialog(
            title = question.title,
            detail = question.detail,
            confirmText = "Delete",
            onConfirm = { viewModel.delete(question.file) },
            onDismiss = { viewModel.keep() },
        )
    }
}

/** Android's own pickers. They let the app read only what the person picks, so it needs no permission. */
internal class FilePickers(val pickPhotos: () -> Unit, val pickFiles: () -> Unit)

/**
 * @param most how many photos and videos the person can pick at once.
 * @param onOpen runs as one of them opens, which takes the person out of the app for a moment.
 * @param onPicked gets the URIs of what the person picked, or none when they went back.
 */
@Composable
internal fun rememberFilePickers(most: Int = MAX_FILES, onOpen: () -> Unit = {}, onPicked: (List<String>) -> Unit): FilePickers {
    val photos = rememberLauncherForActivityResult(PickMultipleVisualMedia(most)) { onPicked(it.map(Uri::toString)) }
    val files = rememberLauncherForActivityResult(OpenMultipleDocuments()) { onPicked(it.map(Uri::toString)) }
    val opening by rememberUpdatedState(onOpen)
    return remember(photos, files) {
        FilePickers(
            pickPhotos = {
                opening()
                photos.launch(PickVisualMediaRequest(PickVisualMedia.ImageAndVideo))
            },
            pickFiles = {
                opening()
                files.launch(arrayOf("*/*"))
            },
        )
    }
}

/** A paperclip that adds files to a page, for one that has no room for the words. */
@Composable
internal fun AddFilesButton(pickers: FilePickers, modifier: Modifier = Modifier) {
    AddFiles(pickers, modifier) { onClick ->
        IconButton(onClick = onClick) {
            Icon(Icons.Outlined.AttachFile, contentDescription = "Add files", tint = MultiTheme.colors.muted, modifier = Modifier.size(20.dp))
        }
    }
}

/** A [button] with a menu that asks where the files are: among the phone's photos, or in its folders and apps. */
@Composable
private fun AddFiles(pickers: FilePickers, modifier: Modifier = Modifier, button: @Composable (onClick: () -> Unit) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    fun pick(open: () -> Unit) {
        expanded = false
        open()
    }
    Box(modifier) {
        button { expanded = true }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text("Photos and videos") },
                leadingIcon = { Icon(Icons.Outlined.PhotoLibrary, contentDescription = null) },
                onClick = { pick(pickers.pickPhotos) },
            )
            DropdownMenuItem(
                text = { Text("Files") },
                leadingIcon = { Icon(Icons.Outlined.Folder, contentDescription = null) },
                onClick = { pick(pickers.pickFiles) },
            )
        }
    }
}

/**
 * Opens [attachment] in the app that the phone opens such a file with, which can only read it.
 *
 * @return false when there's no such app.
 */
internal fun Context.open(attachment: Attachment): Boolean {
    val file = attachment.file ?: return false
    val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file, attachment.name)
    val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, attachment.type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    return try {
        startActivity(view)
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}
