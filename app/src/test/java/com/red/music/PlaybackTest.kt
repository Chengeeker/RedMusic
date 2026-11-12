package com.red.music

import android.os.Looper
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.cancel
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = MusicApp::class, shadows = [AtomicRenameShadow::class])
class PlaybackTest {
    private fun song(id: Long) = Song(json("id" to id, "name" to "test $id", "dt" to 90000))

    private fun awaitUntil(condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8)
        while (!condition() && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        assertTrue("operation timed out", condition())
    }

    @Test
    fun queueRestorationAndModeChangesDoNotStartAudio() {
        val app = RuntimeEnvironment.getApplication() as MusicApp
        app.store.scope.cancel()
        val store = MusicStore(app, secretsOverride = MemorySecrets())
        app.store = store
        store.set("queue", JSONArray(listOf(song(1).raw, song(2).raw)).toString())
        store.set("queueIndex", 1)
        store.set("position", 42000L)
        val controller = Robolectric.buildService(PlaybackService::class.java).create()
        val player = controller.get()
        assertEquals(2L, player.current?.id)
        assertEquals(42000L, player.position)
        assertEquals(0, player.engine.mediaItemCount)
        val resumable = player.resumePlayback(false).get()
        assertEquals("2", resumable.mediaItems.single().mediaId)
        assertNull(resumable.mediaItems.single().localConfiguration)
        assertEquals(42000L, resumable.startPositionMs)
        player.updateShuffle(true)
        assertEquals(0, player.targetNext())
        assertEquals(0, player.targetNext())
        player.updateRepeat(2)
        player.remove(0)
        assertEquals(0, player.index)
        assertEquals(2L, player.current?.id)
        assertEquals(0, player.targetNext())
        player.persist()
        assertEquals(0, store.int("queueIndex"))
        assertEquals(2, store.int("repeat"))
        assertTrue(store.bool("shuffle"))
        controller.destroy()
        store.scope.cancel()
    }

    @Test
    fun cancelledSystemResumptionCannotPublishLateStream() {
        val ready = CountDownLatch(1)
        val release = CountDownLatch(1)
        val client =
            publicHttp
                .newBuilder()
                .addInterceptor { chain ->
                    ready.countDown()
                    release.await(5, TimeUnit.SECONDS)
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(
                            json(
                                    "code" to 200,
                                    "data" to
                                        JSONArray(
                                            listOf(
                                                json(
                                                    "url" to "https://m.music.126.net/test.mp3",
                                                    "type" to "mp3",
                                                    "level" to "standard",
                                                )
                                            )
                                        ),
                                )
                                .toString()
                                .toResponseBody("application/json".toMediaType())
                        )
                        .build()
                }
                .build()
        val app = RuntimeEnvironment.getApplication() as MusicApp
        app.store.scope.cancel()
        val store = MusicStore(app, MusicApi("test", client), MemorySecrets())
        app.store = store
        store.set("queue", JSONArray(listOf(song(1).raw)).toString())
        store.set("queueIndex", 0)
        val controller = Robolectric.buildService(PlaybackService::class.java).create()
        val player = controller.get()
        try {
            val future = player.resumePlayback(true)
            awaitUntil { ready.count == 0L }
            player.stopPlayback()
            release.countDown()
            awaitUntil { future.isDone }
            assertTrue(future.isCancelled)
            assertEquals(0, player.engine.mediaItemCount)
            assertFalse(player.playing)
        } finally {
            release.countDown()
            controller.destroy()
            store.scope.cancel()
        }
    }

    @Test
    fun stoppedPendingStreamCannotRestartPlayerOrOverwriteRestoredQueue() {
        val ready = CountDownLatch(1)
        val release = CountDownLatch(1)
        val client =
            publicHttp
                .newBuilder()
                .addInterceptor { chain ->
                    ready.countDown()
                    release.await(5, TimeUnit.SECONDS)
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(
                            json(
                                    "code" to 200,
                                    "data" to
                                        JSONArray(
                                            listOf(
                                                json(
                                                    "url" to "https://m.music.126.net/test.mp3",
                                                    "type" to "mp3",
                                                    "level" to "standard",
                                                )
                                            )
                                        ),
                                )
                                .toString()
                                .toResponseBody("application/json".toMediaType())
                        )
                        .build()
                }
                .build()
        val app = RuntimeEnvironment.getApplication() as MusicApp
        app.store.scope.cancel()
        val store = MusicStore(app, MusicApi("test", client), MemorySecrets())
        app.store = store
        val controller = Robolectric.buildService(PlaybackService::class.java).create()
        val player = controller.get()
        try {
            player.play(listOf(song(1)))
            awaitUntil { ready.count == 0L }
            player.toggle()
            assertFalse(player.requestedPlay)
            kotlinx.coroutines.runBlocking {
            Backup.restore(
                store,
                json(
                    "app" to "redmusic",
                    "schema" to 1,
                    "backup_mode" to "safe",
                    "preferences" to
                        json(
                            "queue" to JSONArray(listOf(song(2).raw)).toString(),
                            "queueIndex" to 0,
                            "position" to 10000,
                        ),
                ),
            )
            }
            release.countDown()
            Thread.sleep(100)
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(2L, player.current?.id)
            assertEquals(10000L, player.position)
            assertEquals(0, player.engine.mediaItemCount)
            assertFalse(player.playing)
            assertFalse(player.loading)
        } finally {
            release.countDown()
            controller.destroy()
            store.scope.cancel()
        }
    }
}
