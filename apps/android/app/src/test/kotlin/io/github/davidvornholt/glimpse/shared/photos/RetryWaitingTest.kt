package io.github.davidvornholt.glimpse.shared.photos

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import io.github.davidvornholt.glimpse.shared.api.GlimpseApi
import io.github.davidvornholt.glimpse.shared.api.OriginalType
import io.github.davidvornholt.glimpse.shared.api.PhotoPage
import io.github.davidvornholt.glimpse.shared.api.PhotoSource
import io.github.davidvornholt.glimpse.shared.api.ServerEvent
import io.github.davidvornholt.glimpse.shared.api.TEST_TIME
import io.github.davidvornholt.glimpse.shared.settings.Session
import io.github.davidvornholt.glimpse.shared.settings.SessionState
import io.github.davidvornholt.glimpse.shared.settings.SessionStore
import io.github.davidvornholt.glimpse.shared.ulid.UlidGenerator
import io.github.davidvornholt.glimpse.shared.upload.CaptureRecord
import io.github.davidvornholt.glimpse.shared.upload.CaptureStore
import io.github.davidvornholt.glimpse.shared.upload.DeleteScheduler
import io.github.davidvornholt.glimpse.shared.upload.UploadFailure
import io.github.davidvornholt.glimpse.shared.upload.UploadProgress
import io.github.davidvornholt.glimpse.shared.upload.UploadScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.Collections
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** Waiting uploads and deletes go as soon as the event stream reaches the server again. */
@RunWith(RobolectricTestRunner::class)
// The test application, because Glimpse's own would build the whole app graph.
@Config(sdk = [Config.NEWEST_SDK], application = android.app.Application::class)
class RetryWaitingTest {
    private val root = Files.createTempDirectory("retry-waiting").toFile()
    private val server = "https://glimpse.example.com"
    private val session = Session(server, "test", "device", "Phone")
    private val retried = Collections.synchronizedList(mutableListOf<Pair<String, Long>>())
    private var clock: () -> Long = { 0 }
    private var failNextUpload = false
    private val uploads =
        mock(UploadScheduler::class.java) { call ->
            when (call.method.name) {
                "getProgress" -> {
                    MutableStateFlow(emptyMap<String, UploadProgress>())
                }

                "retryNow" -> {
                    if (failNextUpload) {
                        failNextUpload = false
                        throw IllegalStateException("The database is full")
                    }
                    retried.add("upload ${call.arguments[0]}" to clock())
                    null
                }

                else -> {
                    null
                }
            }
        }
    private val deletes =
        mock(DeleteScheduler::class.java) { call ->
            when (call.method.name) {
                "getPending" -> {
                    flowOf(emptySet<String>())
                }

                "retryNow" -> {
                    retried.add("delete ${call.arguments[0]}" to clock())
                    null
                }

                else -> {
                    null
                }
            }
        }
    private val sessions =
        mock(SessionStore::class.java) { call ->
            when (call.method.name) {
                "getState" -> MutableStateFlow<SessionState>(SessionState.Paired(session))
                "currentSession" -> session
                else -> null
            }
        }

    /** Each opening of the event stream takes the next of these. */
    private val streams = Channel<Channel<ServerEvent>>(Channel.UNLIMITED)
    private val api =
        mock(GlimpseApi::class.java) { call ->
            when (call.method.name) {
                "events" -> flow { emitAll(streams.receive().receiveAsFlow()) }
                "photos" -> PhotoPage(emptyList())
                else -> null
            }
        }

    @AfterTest
    fun cleanUp() {
        root.deleteRecursively()
    }

    private fun record(
        id: String,
        failure: UploadFailure? = null,
    ) = CaptureRecord(id, TEST_TIME, PhotoSource.Camera, 1, 1, OriginalType.Jpeg, failure = failure)

    /** Starts the library and the feed with one upload that waits and one that failed for good; returns the waiting one's id. */
    private suspend fun TestScope.start(): String {
        clock = { testScheduler.currentTime }
        val captures = CaptureStore(File(root, "captures"))
        val ids = UlidGenerator()
        val waiting = ids.next()
        for (record in listOf(record(waiting), record(ids.next(), UploadFailure.Rejected))) {
            captures.prepare(record.id)
            captures.add(record)
        }
        val feed = PhotoFeed(sessions, { api }, backgroundScope)
        PhotoLibrary(
            captures,
            PreferenceDataStoreFactory.create(scope = backgroundScope) { File(root, "undo.preferences_pb") },
            mock(),
            uploads,
            deletes,
            feed,
            sessions,
            mock(),
            mock(),
            mock(),
            UlidGenerator(),
            { api },
            root,
            {},
            backgroundScope,
        )
        feed.start()
        return waiting
    }

    private suspend fun connect(): Channel<ServerEvent> {
        val stream = Channel<ServerEvent>(Channel.UNLIMITED)
        streams.send(stream)
        stream.send(ServerEvent.Connected)
        return stream
    }

    private suspend fun waitForRetries(count: Int) =
        withContext(Dispatchers.IO) { withTimeout(10.seconds) { while (retried.size < count) delay(10.milliseconds) } }

    @Test
    fun `the uploads and deletes that wait go once the stream reaches the server`() =
        runTest {
            val waiting = start()
            withContext(Dispatchers.IO) { delay(200.milliseconds) }
            assertEquals(emptyList(), retried)

            connect()

            waitForRetries(2)
            assertEquals(listOf("upload $waiting", "delete $server"), retried.map { it.first })
        }

    @Test
    fun `a stream that reconnects at once retries again only after a pause`() =
        runTest {
            val waiting = start()
            connect().close(IOException("The server dropped the stream"))
            waitForRetries(2)

            connect()

            waitForRetries(4)
            assertEquals(listOf("upload $waiting", "delete $server").let { it + it }, retried.map { it.first })
            assertTrue(retried[2].second - retried[0].second >= 30_000, "retried at ${retried.map { it.second }}")
        }

    @Test
    fun `a retry that fails goes to the log and the next connection retries again`() =
        runTest {
            val waiting = start()
            failNextUpload = true
            connect().close(IOException("The server dropped the stream"))
            withContext(Dispatchers.IO) { withTimeout(10.seconds) { while (failNextUpload) delay(10.milliseconds) } }

            connect()

            waitForRetries(2)
            assertEquals(listOf("upload $waiting", "delete $server"), retried.map { it.first })
            assertTrue(ShadowLog.getLogsForTag("PhotoLibrary").any { it.throwable is IllegalStateException })
        }
}
