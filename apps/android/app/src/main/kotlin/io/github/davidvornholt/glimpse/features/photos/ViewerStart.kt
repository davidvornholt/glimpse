package io.github.davidvornholt.glimpse.features.photos

/** Null waits for the first list. A negative index means the saved photo is gone. */
internal fun viewerStart(
    index: Int,
    loaded: Boolean,
): Int? = index.takeIf { it >= 0 || loaded }

/**
 * Whether the viewer closes on its own: when the photo it should open on is gone ([start] -1)
 * before it has [anchored] its pager, or when its list is [empty] after that. Never while a note
 * is being written, because its draft would go with the viewer; cancelling the note closes it.
 */
internal fun viewerCloses(
    start: Int?,
    anchored: Boolean,
    empty: Boolean,
    writingNote: Boolean,
): Boolean = !writingNote && (if (anchored) empty else start == -1)
