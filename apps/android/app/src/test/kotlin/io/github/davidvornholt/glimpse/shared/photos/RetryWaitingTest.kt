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
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.mockito.Mockito.mock
import java.io.File
import java.nio.file.Files
import java.util.Collections
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** Waiting uploads and deletes go as soon as the event stream reaches the server again. */
class RetryWaitingTest {
    private val root = Files.createTempDirectory("retry-waiting").toFile()
    private val server = "https://glimpse.example.com"
    private val session = Session(server, "test", "device", "Phone")
    private val retried = Collections.synchronizedList(mutableListOf<String>())
    private val uploads =
        mock(UploadScheduler::class.java) { call ->
            when (call.method.name) {
                "getProgress" -> {
                    MutableStateFlow(emptyMap<String, UploadProgress>())
                }

                "retryNow" -> {
                    retried.add("upload ${call.arguments[0]}")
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
                    retried.add("delete ${call.arguments[0]}")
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
    private val events = Channel<ServerEvent>(Channel.UNLIMITED)
    private val api =
        mock(GlimpseApi::class.java) { call ->
            when (call.method.name) {
                "events" -> events.receiveAsFlow()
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

    @Test
    fun `the uploads and deletes that wait go once the stream reaches the server`() =
        runTest {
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
            withContext(Dispatchers.IO) { delay(200.milliseconds) }
            assertEquals(emptyList(), retried)

            events.send(ServerEvent.Connected)

            withContext(Dispatchers.IO) { withTimeout(10.seconds) { while (retried.size < 2) delay(10.milliseconds) } }
            assertEquals(listOf("upload $waiting", "delete $server"), retried.toList())
        }
}
