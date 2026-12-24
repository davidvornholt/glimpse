package io.github.davidvornholt.glimpse.features.capture

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry

/**
 * The lifecycle the camera is bound to. It follows [host], the activity's, except that it doesn't
 * stop while [hold] is on: CameraX closes the camera when its lifecycle stops, which aborts the
 * photos still being taken, so leaving the app right after the shutter lost the photo. It stops
 * once the hold ends, and a hold never starts a camera that has already stopped.
 */
internal class CameraLifecycle(
    private val host: Lifecycle,
) : LifecycleOwner {
    private val registry = LifecycleRegistry(this)
    private var held = false
    private var closed = false
    private val observer = LifecycleEventObserver { _, _ -> sync() }

    override val lifecycle: Lifecycle get() = registry

    init {
        host.addObserver(observer)
    }

    fun hold(on: Boolean) {
        held = on
        sync()
    }

    /** Ends this lifecycle for good, as when the camera screen leaves while the activity stays. */
    fun close() {
        closed = true
        sync()
    }

    private fun sync() {
        val target = if (closed) Lifecycle.State.DESTROYED else host.currentState
        val current = registry.currentState
        when {
            target == Lifecycle.State.DESTROYED -> {
                host.removeObserver(observer)
                // A registry that never started can't be destroyed, and has nothing to release.
                if (current != Lifecycle.State.INITIALIZED) registry.currentState = target
            }

            held && current.isAtLeast(Lifecycle.State.STARTED) && !target.isAtLeast(Lifecycle.State.STARTED) -> {
                registry.currentState = Lifecycle.State.STARTED
            }

            else -> {
                registry.currentState = target
            }
        }
    }
}
