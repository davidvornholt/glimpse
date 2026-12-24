package io.github.davidvornholt.glimpse.features.capture

import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateSetOf

/**
 * The photos whose shutter was pressed and that the camera hasn't saved yet.
 * Unbinding the camera aborts them, so it stays bound until this is empty,
 * even when the inbox, a photo or the settings cover the viewfinder.
 */
@Stable
internal class CapturesInFlight {
    private val ids = mutableStateSetOf<String>()

    /** Whether the camera stays bound, given whether it is in front ([inFront]). */
    fun keepCameraOn(inFront: Boolean): Boolean = inFront || ids.isNotEmpty()

    fun begin(id: String) {
        ids += id
    }

    /** Ending a photo twice, as an error after a failed hand-over can, is harmless. */
    fun end(id: String) {
        ids -= id
    }
}
