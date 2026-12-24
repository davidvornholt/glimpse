package io.github.davidvornholt.glimpse.shared.photos

import io.github.davidvornholt.glimpse.shared.api.GlimpseApi
import io.github.davidvornholt.glimpse.shared.settings.Session
import io.github.davidvornholt.glimpse.shared.settings.SessionState
import io.github.davidvornholt.glimpse.shared.settings.SessionStore
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Interceptor
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.Source
import okio.Timeout
import okio.buffer
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.io.IOException
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

@RunWith(RobolectricTestRunner::class)
// The test application, because Glimpse's own would build the whole app graph.
@Config(sdk = [Config.NEWEST_SDK], application = android.app.Application::class)
class PhotoFeedTest {
    private val server = MockWebServer()
    private val crashes: MutableList<Throwable> = Collections.synchronizedList(mutableListOf())

    // Like the app's scope, where an exception nobody catches ends the process.
    private val appScope =
        CoroutineScope(
            SupervisorJob() + Dispatchers.Default +
                CoroutineExceptionHandler {
                    _,
                    error,
                    ->
                    crashes += error
                },
        )

    @BeforeTest
    fun start() = server.start()

    @AfterTest
    fun stop() {
        appScope.cancel()
        server.close()
    }

    private fun session(server: String) = SessionState.Paired(Session(server, "device-token", "dev_1", "Pixel 6"))

    private fun answerEvery(response: () -> MockResponse): AtomicInteger {
        val requests = AtomicInteger()
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    requests.incrementAndGet()
                    return response()
                }
            }
        return requests
    }

    private fun follow(
        state: SessionState,
        client: OkHttpClient = OkHttpClient(),
        sessions: SessionStore = mock(SessionStore::class.java),
    ): Pair<PhotoFeed, List<Connection>> {
        `when`(sessions.state).thenReturn(MutableStateFlow(state))
        val feed = PhotoFeed(sessions, { GlimpseApi(client, it.server, it.token) }, appScope)
        val seen = Collections.synchronizedList(mutableListOf<Connection>())
        appScope.launch { feed.connection.collect { seen += it } }
        feed.start()
        return feed to seen
    }

    private fun waitFor(
        what: String,
        condition: () -> Boolean,
    ) {
        val deadline = System.currentTimeMillis() + WAIT_MILLIS
        while (!condition()) {
            if (System.currentTimeMillis() > deadline) fail("Timed out waiting for $what; crashes: $crashes")
            Thread.sleep(POLL_MILLIS)
        }
    }

    @Test
    fun `a web page in place of the event stream shows offline and tries again instead of ending the app`() {
        val requests =
            answerEvery {
                MockResponse
                    .Builder()
                    .addHeader("Content-Type", "text/html")
                    .body("<html><body>Sign in</body></html>")
                    .build()
            }

        val (feed, seen) = follow(session(server.url("/").toString()))

        waitFor("a second try") { requests.get() >= 2 }
        assertEquals(emptyList(), crashes)
        assertTrue(Connection.Offline in seen.drop(1), "seen: $seen")
        assertTrue(Connection.Live !in seen, "seen: $seen")
        feed.stop()
    }

    @Test
    fun `an unexpected failure of the stream goes to the log and the stream is tried again`() {
        val requests = AtomicInteger()
        val broken =
            OkHttpClient
                .Builder()
                .addInterceptor(
                    Interceptor { chain ->
                        val events = chain.request().url.encodedPath == "/v1/events"
                        if (events) requests.incrementAndGet()
                        Response
                            .Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(if (events) FailingStream() else """{"photos":[]}""".toResponseBody("application/json".toMediaType()))
                            .build()
                    },
                ).build()

        val (feed, seen) = follow(session("https://glimpse.example.com"), broken)

        waitFor("a second try") { requests.get() >= 2 }
        assertEquals(emptyList(), crashes)
        assertTrue(Connection.Offline in seen.drop(1), "seen: $seen")
        val logged = ShadowLog.getLogsForTag("PhotoFeed")
        assertTrue(logged.any { it.throwable is IllegalStateException }, "logged: ${logged.map { it.msg }}")
        feed.stop()
    }

    @Test
    fun `a refusal it can't save is tried again instead of ending the app`() {
        val requests =
            answerEvery {
                MockResponse
                    .Builder()
                    .code(401)
                    .addHeader("Content-Type", "application/json")
                    .body("""{"error":{"tag":"Unauthorized","message":"No"}}""")
                    .build()
            }

        val sessions = mock(SessionStore::class.java)
        runBlocking { `when`(sessions.markRemoved("device-token")).thenAnswer { throw IOException("No space left on device") } }

        val (feed, _) = follow(session(server.url("/").toString()), sessions = sessions)

        waitFor("a second try") { requests.get() >= 2 }
        assertEquals(emptyList(), crashes)
        feed.stop()
    }
}

/** An event stream whose reading fails the way a bug in the app would. */
private class FailingStream : ResponseBody() {
    override fun contentType(): MediaType = "text/event-stream".toMediaType()

    override fun contentLength(): Long = -1

    override fun source(): BufferedSource =
        object : Source {
            override fun read(
                sink: Buffer,
                byteCount: Long,
            ): Long = throw IllegalStateException("A bug while reading")

            override fun timeout(): Timeout = Timeout.NONE

            override fun close() = Unit
        }.buffer()
}

private const val WAIT_MILLIS = 10_000L

private const val POLL_MILLIS = 20L
