package io.github.davidvornholt.glimpse.features.capture

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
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

/** The camera's note sheet, through a rotation and in a landscape window too short for it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.NEWEST_SDK], qualifiers = "w640dp-h280dp-land")
class CaptureNoteSheetTest {
    @get:Rule
    val compose = createComposeRule()

    private val saved = mutableListOf<Triple<NoteTarget, String?, String?>>()

    @Test
    fun `keeps the text, the choice and the photo through a rotation`() {
        val older = photo("01KAB3XQ8Z7Y6W5V4T3S2R1Q0P", note = "Earlier note")
        var todays by mutableStateOf(listOf(older))
        StateRestorationTester(compose).run {
            setContent {
                CaptureNoteSheet(
                    pendingNote = null,
                    todays = todays,
                    onDismiss = {},
                    onSave = { target, last, note -> saved += Triple(target, last?.id, note) },
                )
            }
            compose.onNodeWithText("Last photo").performClick()
            compose.onNode(hasSetTextAction()).performTextInput(" and the date")
            // A photo taken while the sheet was open isn't the one it is for.
            todays = listOf(photo("01KAB3XQ8Z7Y6W5V4T3S2R1Q0Q", note = null), older)

            emulateSavedInstanceStateRestore()
        }

        compose.onNodeWithText("Last photo").assertIsSelected()
        compose.onNodeWithText("Earlier note and the date").assertIsDisplayed()
        compose
            .onNodeWithText("Save")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        compose.waitForIdle()
        assertEquals(listOf(Triple<NoteTarget, String?, String?>(NoteTarget.Last, older.id, "Earlier note and the date")), saved)
    }

    private fun photo(
        id: String,
        note: String?,
    ) = GalleryItem(
        id = id,
        sentAt = Instant.now(),
        // Taken long enough ago that the sheet starts on the next photo.
        takenAt = Instant.now().minusSeconds(3600),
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
