package io.github.davidvornholt.glimpse.features.capture

import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateSetOf

/**
 * The photos whose shutter was pressed and that the camera hasn't saved yet.
 * Unbinding or stopping the camera aborts them, so it stays bound until this
 * is empty, even when the inbox, a photo or the settings cover the
 * viewfinder. [onBusyChange] hears when the first photo begins and when the
 * last one ends, right away and not on the next frame, because the app may
 * be in the background then, where Compose draws no frames.
 */
@Stable
internal class CapturesInFlight(
    private val onBusyChange: (busy: Boolean) -> Unit = {},
) {
    private val ids = mutableStateSetOf<String>()

    /** Whether the camera stays bound, given whether it is in front ([inFront]). */
    fun keepCameraOn(inFront: Boolean): Boolean = inFront || ids.isNotEmpty()

    fun begin(id: String) {
        val first = ids.isEmpty()
        ids += id
        if (first) onBusyChange(true)
    }

    /** Ending a photo twice, as an error after a failed hand-over can, is harmless. */
    fun end(id: String) {
        if (ids.remove(id) && ids.isEmpty()) onBusyChange(false)
    }
}
