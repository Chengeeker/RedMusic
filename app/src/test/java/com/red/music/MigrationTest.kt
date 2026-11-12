package com.red.music

import android.app.Application
import android.content.Context
import android.os.Looper
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

class MemorySecrets : Secrets {
    val values = mutableMapOf<String, String>()
    var failPassword = false

    override fun read(name: String) = values[name]

    override fun write(name: String, value: String?) {
        if (name == "webdavPassword" && failPassword) {
            failPassword = false
            throw MusicError("simulated write failure")
        }
        if (value == null) values.remove(name) else values[name] = value
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [AtomicRenameShadow::class], application = Application::class)
class MigrationTest {
    private val context
        get() = RuntimeEnvironment.getApplication() as Context

    private fun song(id: Long = 7) = Song(json("id" to id, "name" to "test", "dt" to 60000))

    private fun session(id: Long) =
        Session(
            json("userId" to id, "nickname" to "test", "cookies" to json("MUSIC_U" to "test-only"))
        )

    private fun client(reply: (Request) -> ResponseBody) =
        publicHttp
            .newBuilder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(reply(chain.request()))
                    .build()
            }
            .build()

    private fun api() =
        MusicApi(
            "test",
            client { request ->
                val response =
                    if (request.url.encodedPath.contains("player/url"))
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
                    else json("code" to 200, "profile" to session(1).raw)
                response.toString().toResponseBody("application/json".toMediaType())
            },
        )

    private fun awaitUntil(condition: () -> Boolean) {
        val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(8)
        while (!condition() && System.nanoTime() < until) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        assertTrue("operation timed out", condition())
    }

    @Test fun backupValidationFailureAndNewerLoginCannotOverwriteCurrentSession()=runBlocking {
        val secrets=MemorySecrets();val store=MusicStore(context,api(),secrets)
        try {
            store.commitLogin(session(1),store.beginLogin());store.set("colorIndex",0)
            val data=json("app" to "redmusic","schema" to 1,"backup_mode" to "full","preferences" to json("colorIndex" to 2),"credentials" to json("cloudmusic" to session(2).raw,"webdavPassword" to "synthetic"))
            val message=Backup.restore(store,data){error("synthetic rejection")}
            assertTrue(message.contains("账号登录未恢复"));assertEquals(1L,store.session?.id);assertEquals(2,store.int("colorIndex"))
            store.set("colorIndex",0)
            try{Backup.restore(store,data){store.commitLogin(session(3),store.beginLogin());it};fail("Stale result must be rejected")}
            catch(_:IllegalStateException){}
            assertEquals(3L,store.session?.id);assertEquals(0,store.int("colorIndex"))
            assertTrue(Backup.restore(store,data){it}.contains("通过验证"));assertEquals(2L,store.session?.id)
        }finally{store.scope.cancel()}
    }

    @Test
    fun oldPreferencesImportOnceWithoutChangingFlutterFiles() {
        val old = context.getSharedPreferences("FlutterSharedPreferences", 0)
        old.edit()
            .putString("flutter.appTextScale", "VGhpcyBpcyB0aGUgcHJlZml4IGZvciBEb3VibGUu1.2")
            .putInt("flutter.repeat", 3)
            .putString("flutter.deviceId", "retained-install")
            .putString("flutter.downloadTree", "content://test/tree/music")
            .putInt("flutter.colorIndex", 4)
            .commit()
        val before = old.all.toMap()
        val store = MusicStore(context, secretsOverride = MemorySecrets())
        assertEquals(1.2, store.prefs.optDouble("appTextScale"), .001)
        assertEquals(2, store.int("repeat"))
        assertEquals("retained-install", store.api.deviceId)
        assertEquals("content://test/tree/music", store.string("downloadTree"))
        assertEquals(before, old.all)
        store.set("colorIndex", 2)
        assertTrue(
            "preferences must be committed: " +
                File(context.filesDir, "redmusic_compose_preferences.json").readText(),
            File(context.filesDir, "redmusic_compose_preferences.json")
                .readText()
                .contains("\"colorIndex\":2"),
        )
        store.scope.cancel()
        val second = MusicStore(context, secretsOverride = MemorySecrets())
        assertEquals(2, second.int("colorIndex"))
        second.scope.cancel()
    }

    @Test
    fun cancelledLoginCannotWriteCredentialsAndLogoutIsIsolated() = runBlocking {
        val secrets = MemorySecrets()
        val store = MusicStore(context, api(), secrets)
        val old = store.beginLogin()
        store.cancelLogin(old)
        store.commitLogin(session(1), old)
        assertNull(store.session)
        assertNull(secrets.read("session"))
        store.commitLogin(session(2), store.beginLogin())
        assertEquals(2L, store.session?.id)
        store.logout()
        assertNull(store.session)
        assertNull(store.api.session)
        assertNull(secrets.read("session"))
        store.scope.cancel()
    }

    @Test
    fun invalidBackupDoesNotAlterStateAndFailedCredentialRestoreRollsBack() = runBlocking {
        val secrets = MemorySecrets()
        val store = MusicStore(context, api(), secrets)
        store.commitLogin(session(1), store.beginLogin())
        store.set("colorIndex", 3)
        secrets.write("webdavPassword", "original")
        val before = store.prefs.toString()
        val bad =
            json(
                "app" to "redmusic",
                "schema" to 1,
                "backup_mode" to "safe",
                "preferences" to json("quality" to "invalid"),
            )
        assertThrows(MusicError::class.java) { runBlocking { Backup.restore(store, bad) } }
        assertEquals(before, store.prefs.toString())
        val full =
            json(
                "app" to "redmusic",
                "schema" to 1,
                "backup_mode" to "full",
                "preferences" to json("colorIndex" to 7),
                "credentials" to json("cloudmusic" to session(2).raw, "webdavPassword" to "new"),
            )
        secrets.failPassword = true
        assertThrows(MusicError::class.java) { runBlocking { Backup.restore(store, full) } }
        assertEquals(3, store.int("colorIndex"))
        assertEquals(1L, store.session?.id)
        assertEquals("original", secrets.read("webdavPassword"))
        store.scope.cancel()
    }

    @Test
    fun safeBackupKeepsLoginButDropsPasswordWhenServerChanges() = runBlocking {
        val secrets = MemorySecrets()
        val store = MusicStore(context, api(), secrets)
        store.commitLogin(session(1), store.beginLogin())
        store.set("webdavUrl", "https://old.test/")
        secrets.write("webdavPassword", "test-only")
        val exported = Backup.export(store, false)
        assertFalse(exported.has("credentials"))
        assertFalse(exported.toString().contains("test-only"))
        Backup.restore(
            store,
            json(
                "app" to "redmusic",
                "schema" to 1,
                "backup_mode" to "safe",
                "preferences" to json("webdavUrl" to "https://new.test/", "repeat" to 3),
            ),
        )
        assertEquals(1L, store.session?.id)
        assertNull(secrets.read("webdavPassword"))
        assertEquals(2, store.int("repeat"))
        store.scope.cancel()
    }

    @Test
    fun downloadPublishesCompleteAudioAndKeepsAccountsSeparate() {
        val http = client { request ->
            assertNull(request.header("Cookie"))
            assertNull(request.header("Authorization"))
            ByteArray(1200) { 4 }.toResponseBody("audio/mpeg".toMediaType())
        }
        val store = MusicStore(context, api(), MemorySecrets(), http)
        store.downloads.save(song(), "standard")
        awaitUntil { store.downloads.revision == 1 }
        val entry = store.downloads.entries("anonymous").single()
        assertEquals(1200L, entry.bytes)
        assertTrue(store.downloads.entries("42").isEmpty())
        assertFalse(entry.metadata.readText().contains("https://"))
        assertEquals(1200L, store.downloads.totalBytes())
        var removed = false
        store.launch {
            store.downloads.remove("anonymous", entry)
            removed = true
        }
        awaitUntil { removed }
        assertTrue(store.downloads.entries("anonymous").isEmpty())
        store.scope.cancel()
    }

    @Test
    fun batchHonorsConcurrencyAndSkipsExistingSongs() {
        val entered = CountDownLatch(2)
        val release = CountDownLatch(1)
        val calls = java.util.concurrent.atomic.AtomicInteger()
        val http = client {
            calls.incrementAndGet()
            entered.countDown()
            release.await(5, TimeUnit.SECONDS)
            ByteArray(1024).toResponseBody("audio/mpeg".toMediaType())
        }
        val store = MusicStore(context, api(), MemorySecrets(), http)
        try {
            store.set("downloadConcurrent", 2)
            assertTrue(store.downloads.save((1L..3L).map(::song), "standard"))
            awaitUntil { entered.count == 0L }
            assertEquals(2, calls.get())
            release.countDown()
            awaitUntil { !store.downloads.running }
            assertEquals(3, store.downloads.entries("anonymous").size)
            assertTrue(store.downloads.save(listOf(song(2), song(2)), "standard"))
            awaitUntil { !store.downloads.running }
            assertEquals(DownloadResult.Skipped, store.downloads.task(2)?.result)
            assertEquals(3, calls.get())
        } finally {
            release.countDown()
            store.scope.cancel()
        }
    }

    @Test
    fun failedOrCancelledDownloadLeavesNoPartialPublication() {
        val ready = CountDownLatch(1)
        val release = CountDownLatch(1)
        val http = client {
            ready.countDown()
            release.await(5, TimeUnit.SECONDS)
            "not audio".toResponseBody("text/html".toMediaType())
        }
        val store = MusicStore(context, api(), MemorySecrets(), http)
        store.downloads.save(song(), "standard")
        awaitUntil { ready.count == 0L }
        val removeError = runBlocking {
            runCatching {
                    store.downloads.remove(
                        "anonymous",
                        Download(
                            song(),
                            "standard",
                            "file:///unused",
                            1,
                            File(context.filesDir, "unused.json"),
                        ),
                    )
                }
                .exceptionOrNull()
        }
        assertEquals("请先等待下载结束或取消下载", removeError?.message)
        store.downloads.cancel()
        release.countDown()
        awaitUntil { store.downloads.activeSong == null }
        assertTrue(store.downloads.entries("anonymous").isEmpty())
        assertEquals(0, store.downloads.revision)
        assertTrue(
            File(context.filesDir, "music_downloads").listFiles().orEmpty().none {
                it.name.endsWith(".part")
            }
        )
        store.scope.cancel()
    }

    @Test
    fun lyricIndexAndImagePaletteMatchKnownBoundaryValues() {
        val lyrics = listOf(Lyric(1000, "one"), Lyric(2000, "two"))
        assertEquals(-1, lyricIndexAt(lyrics, 0))
        assertEquals(0, lyricIndexAt(lyrics, 1999))
        assertEquals(1, lyricIndexAt(lyrics, 2000))
        for (dark in listOf(false, true)) {
            val expected = originalColors(context, 0, dark)
            val actual = artworkScheme(0xFFFA2F3A.toInt(), dark)
            assertEquals(expected.primary, actual.primary)
            assertEquals(expected.secondaryContainer, actual.secondaryContainer)
        }
    }
}
