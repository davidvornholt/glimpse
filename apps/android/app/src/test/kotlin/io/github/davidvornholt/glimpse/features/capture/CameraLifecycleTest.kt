package io.github.davidvornholt.glimpse.features.capture

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals

/** Under Robolectric, because a lifecycle may only change on the main thread. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.NEWEST_SDK])
class CameraLifecycleTest {
    private val activity =
        object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry(this)
        }
    private val camera = CameraLifecycle(activity.lifecycle)

    @Test
    fun `follows the activity`() {
        activity.lifecycle.currentState = Lifecycle.State.RESUMED
        assertEquals(Lifecycle.State.RESUMED, camera.lifecycle.currentState)
        activity.lifecycle.currentState = Lifecycle.State.CREATED
        assertEquals(Lifecycle.State.CREATED, camera.lifecycle.currentState)
        activity.lifecycle.currentState = Lifecycle.State.DESTROYED
        assertEquals(Lifecycle.State.DESTROYED, camera.lifecycle.currentState)
    }

    @Test
    fun `stays started while held, and stops once the hold ends`() {
        activity.lifecycle.currentState = Lifecycle.State.RESUMED
        camera.hold(true)
        activity.lifecycle.currentState = Lifecycle.State.CREATED
        assertEquals(Lifecycle.State.STARTED, camera.lifecycle.currentState)
        camera.hold(false)
        assertEquals(Lifecycle.State.CREATED, camera.lifecycle.currentState)
    }

    @Test
    fun `a hold doesn't start a stopped camera`() {
        activity.lifecycle.currentState = Lifecycle.State.CREATED
        camera.hold(true)
        assertEquals(Lifecycle.State.CREATED, camera.lifecycle.currentState)
    }

    @Test
    fun `is destroyed with the activity even while held`() {
        activity.lifecycle.currentState = Lifecycle.State.RESUMED
        camera.hold(true)
        activity.lifecycle.currentState = Lifecycle.State.DESTROYED
        assertEquals(Lifecycle.State.DESTROYED, camera.lifecycle.currentState)
    }

    @Test
    fun `stays destroyed once closed, while the activity goes on`() {
        activity.lifecycle.currentState = Lifecycle.State.RESUMED
        camera.close()
        assertEquals(Lifecycle.State.DESTROYED, camera.lifecycle.currentState)
        activity.lifecycle.currentState = Lifecycle.State.CREATED
        activity.lifecycle.currentState = Lifecycle.State.RESUMED
        assertEquals(Lifecycle.State.DESTROYED, camera.lifecycle.currentState)
    }
}
