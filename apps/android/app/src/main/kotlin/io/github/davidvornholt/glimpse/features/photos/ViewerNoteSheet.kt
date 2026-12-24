package io.github.davidvornholt.glimpse.features.photos

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.davidvornholt.glimpse.R
import io.github.davidvornholt.glimpse.shared.photos.GalleryItem
import io.github.davidvornholt.glimpse.shared.ui.NoteSheet

/**
 * Writes or changes the note of the photo with [photoId]. It looks the photo up in the whole
 * [gallery], so the sheet keeps its photo when the viewer's own list drops it, as the filmstrip's
 * does when the day ends. When the photo is deleted meanwhile, on another device or by an agent, the
 * sheet stays open with the draft and says why it can't be saved, instead of closing and losing it.
 */
@Composable
internal fun ViewerNoteSheet(
    photoId: String,
    gallery: List<GalleryItem>,
    onDismiss: () -> Unit,
    onSave: (GalleryItem, String?) -> Unit,
) {
    val photo = gallery.firstOrNull { it.id == photoId }
    NoteSheet(
        title = stringResource(R.string.viewer_note_title),
        initial = photo?.note,
        onDismiss = onDismiss,
        onSave = { note -> photo?.let { onSave(it, note) } },
        saveEnabled = photo != null,
        header = {
            if (photo == null) {
                Text(
                    stringResource(R.string.viewer_note_photo_gone),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
    )
}
