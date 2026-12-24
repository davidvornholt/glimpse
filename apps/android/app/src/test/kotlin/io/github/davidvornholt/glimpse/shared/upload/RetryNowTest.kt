package io.github.davidvornholt.glimpse.shared.upload

import android.content.Context
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import io.github.davidvornholt.glimpse.shared.settings.SessionState
import io.github.davidvornholt.glimpse.shared.settings.SessionStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.Duration
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Uploads and deletes that wait out the pause after a failed try, as WorkManager keeps them. */
@RunWith(RobolectricTestRunner::class)
// The test application, because Glimpse's own would build the whole app graph.
@Config(sdk = [Config.NEWEST_SDK], application = android.app.Application::class)
class RetryNowTest {
    private val context = RuntimeEnvironment.getApplication()
    private val server = "https://glimpse.example.com"
    private val runs = AtomicInteger()
    private lateinit var workManager: WorkManager

    @BeforeTest
    fun startWorkManager() {
        // Every try fails the way an unreachable server makes it fail.
        val factory =
            object : WorkerFactory() {
                override fun createWorker(
                    appContext: Context,
                    workerClassName: String,
                    workerParameters: WorkerParameters,
                ): ListenableWorker =
                    object : Worker(appContext, workerParameters) {
                        override fun doWork(): Result {
                            runs.incrementAndGet()
                            return Result.retry()
                        }
                    }
            }
        val configuration =
            Configuration
                .Builder()
                .setExecutor(SynchronousExecutor())
                .setWorkerFactory(factory)
                .build()
        WorkManagerTestInitHelper.initializeTestWorkManager(context, configuration)
        workManager = WorkManager.getInstance(context)
    }

    private fun works(name: String) = workManager.getWorkInfosForUniqueWork(name).get()

    private fun tag(tag: String) = workManager.getWorkInfosByTag(tag).get()

    /** Runs the one waiting work of [name] as if the phone had a network. */
    private fun tryOnce(name: String) {
        val waiting = works(name).single { it.state == WorkInfo.State.ENQUEUED }
        WorkManagerTestInitHelper.getTestDriver(context)!!.setAllConstraintsMet(waiting.id)
    }

    private fun WorkInfo.startsWithin(limit: Duration) = nextScheduleTimeMillis - System.currentTimeMillis() <= limit.toMillis()

    private fun deletes() =
        DeleteScheduler(
            context,
            mock(SessionStore::class.java) { call ->
                if (call.method.name == "getState") MutableStateFlow<SessionState>(SessionState.Unpaired()) else null
            },
        )

    @Test
    fun `an upload that waits after a failed try starts at once when the server answers again`() =
        runTest {
            val uploads = UploadScheduler(context)
            uploads.enqueue("photo")
            tryOnce("upload-photo")
            val waiting = works("upload-photo").single()
            assertEquals(1, waiting.runAttemptCount)
            assertTrue(!waiting.startsWithin(Duration.ofSeconds(5)), "The failed try should pause first")

            uploads.retryNow("photo")

            val fresh = works("upload-photo").single { !it.state.isFinished }
            assertNotEquals(waiting.id, fresh.id)
            assertEquals(WorkInfo.State.ENQUEUED to 0, fresh.state to fresh.runAttemptCount)
            assertTrue(fresh.startsWithin(Duration.ofSeconds(1)))
            tryOnce("upload-photo")
            assertEquals(2, runs.get())
        }

    @Test
    fun `an upload that hasn't failed is left alone`() =
        runTest {
            val uploads = UploadScheduler(context)
            uploads.enqueue("photo")
            val first = works("upload-photo").single()

            uploads.retryNow("photo")
            uploads.retryNow("never-queued")

            assertEquals(listOf(first.id), works("upload-photo").map { it.id })
            assertEquals(emptyList(), works("upload-never-queued"))
        }

    @Test
    fun `a new note doesn't wait behind an upload that waits after a failed try`() =
        runTest {
            val uploads = UploadScheduler(context)
            uploads.enqueue("photo")
            tryOnce("upload-photo")

            uploads.enqueue("photo")

            val open = works("upload-photo").filter { !it.state.isFinished }
            assertEquals(listOf(WorkInfo.State.ENQUEUED to 0), open.map { it.state to it.runAttemptCount })
            assertTrue(open.single().startsWithin(Duration.ofSeconds(1)))
            tryOnce("upload-photo")
            assertEquals(2, runs.get())
        }

    @Test
    fun `a delete that waits after a failed try starts at once when its server answers again`() =
        runTest {
            val deletes = deletes()
            deletes.enqueue("photo", server)
            deletes.enqueue("other", "https://other.example.com")
            tryOnce("delete-$server-photo")
            tryOnce("delete-https://other.example.com-other")
            val waiting = works("delete-$server-photo").single()
            val elsewhere = works("delete-https://other.example.com-other").single()

            deletes.retryNow(server)

            val fresh = works("delete-$server-photo").single { !it.state.isFinished }
            assertNotEquals(waiting.id, fresh.id)
            assertEquals(WorkInfo.State.ENQUEUED to 0, fresh.state to fresh.runAttemptCount)
            assertTrue(fresh.startsWithin(Duration.ofSeconds(1)))
            // It still carries the tags that keep the photo hidden until the server has deleted it.
            assertTrue("delete-photo:photo" in fresh.tags)
            assertEquals(listOf(elsewhere.id), works("delete-https://other.example.com-other").map { it.id })
            assertEquals(2, tag("delete").count { !it.state.isFinished })
            tryOnce("delete-$server-photo")
            assertEquals(3, runs.get())
        }

    @Test
    fun `a delete queued under an older spelling of the server's address is replaced too`() =
        runTest {
            val deletes = deletes()
            deletes.enqueue("photo", "https://glimpse.example.com:443")
            tryOnce("delete-https://glimpse.example.com:443-photo")
            val waiting = works("delete-https://glimpse.example.com:443-photo").single()

            deletes.retryNow(server)

            val open = tag("delete").filter { !it.state.isFinished }
            assertEquals(listOf(WorkInfo.State.ENQUEUED to 0), open.map { it.state to it.runAttemptCount })
            assertNotEquals(waiting.id, open.single().id)
            assertTrue("delete-photo:photo" in open.single().tags)
        }
}
