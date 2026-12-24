package io.github.davidvornholt.glimpse.features.photos

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import io.github.davidvornholt.glimpse.shared.api.OriginalType
import io.github.davidvornholt.glimpse.shared.api.PhotoSource
import io.github.davidvornholt.glimpse.shared.photos.GalleryItem
import io.github.davidvornholt.glimpse.shared.photos.UploadState
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals

/** The viewer's note sheet while its photo changes or goes away elsewhere. Debug only, as in CaptureNoteSheetTest. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.NEWEST_SDK])
class ViewerNoteSheetTest {
    @get:Rule
    val compose = createComposeRule()

    private val photo = photo(note = "Earlier note")
    private val saved = mutableListOf<Pair<GalleryItem, String?>>()

    @Test
    fun `keeps the draft and says why when the photo is deleted elsewhere`() {
        var gallery by mutableStateOf(listOf(photo))
        compose.setContent {
            ViewerNoteSheet(photo.id, gallery, onDismiss = {}, onSave = { item, note -> saved += item to note })
        }
        compose.onNode(hasSetTextAction()).performTextInput(" and the date")

        gallery = emptyList()

        compose.onNodeWithText("Earlier note and the date").assertIsDisplayed()
        compose.onNodeWithText("This photo was deleted, so the note can’t be saved.").assertIsDisplayed()
        compose.onNodeWithText("Save").performScrollTo().assertIsNotEnabled()
    }

    @Test
    fun `keeps the draft through a rotation after the photo is gone`() {
        var gallery by mutableStateOf(listOf(photo))
        StateRestorationTester(compose).run {
            setContent {
                ViewerNoteSheet(photo.id, gallery, onDismiss = {}, onSave = { item, note -> saved += item to note })
            }
            compose.onNode(hasSetTextAction()).performTextInput(" and the date")
            gallery = emptyList()

            emulateSavedInstanceStateRestore()
        }

        compose.onNodeWithText("Earlier note and the date").assertIsDisplayed()
        compose.onNodeWithText("This photo was deleted, so the note can’t be saved.").assertIsDisplayed()
        compose.onNodeWithText("Save").performScrollTo().assertIsNotEnabled()
    }

    @Test
    fun `saves to the photo as it is now`() {
        var gallery by mutableStateOf(listOf(photo))
        compose.setContent {
            ViewerNoteSheet(photo.id, gallery, onDismiss = {}, onSave = { item, note -> saved += item to note })
        }
        compose.onNode(hasSetTextAction()).performTextInput(" and the date")
        val viewed = photo.copy(viewedAt = Instant.now())
        gallery = listOf(viewed)

        compose.onNodeWithText("Save").performScrollTo().performClick()
        compose.waitForIdle()

        assertEquals(listOf<Pair<GalleryItem, String?>>(viewed to "Earlier note and the date"), saved)
    }

    private fun photo(note: String?) =
        GalleryItem(
            id = "01KAB3XQ8Z7Y6W5V4T3S2R1Q0P",
            sentAt = Instant.now(),
            takenAt = Instant.now(),
            note = note,
            source = PhotoSource.Camera,
            width = 3,
            height = 4,
            originalType = OriginalType.Jpeg,
            viewedAt = null,
            expiresAt = null,
            deviceName = null,
            batchId = null,
            upload = UploadState.Uploaded,
            thumbnail = null,
            isLocal = false,
        )
}
