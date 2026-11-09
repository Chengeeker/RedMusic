package com.red.music

import kotlinx.coroutines.runBlocking
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ProtocolTest {
    @Test
    fun swipeCommitsOnlyPastThresholdInReleaseDirection() {
        assertTrue(shouldCommitSwipe(-49f, -100f, 48f, true))
        assertFalse(shouldCommitSwipe(-49f, 100f, 48f, true))
        assertFalse(shouldCommitSwipe(-47f, -1000f, 48f, true))
        assertFalse(shouldCommitSwipe(60f, 0f, 48f, false))
    }

    private fun song() =
        Song(
            json(
                "id" to 7,
                "name" to "歌",
                "dt" to 123456,
                "ar" to JSONArray(listOf(json("id" to 2, "name" to "歌手"))),
                "al" to
                    json("id" to 3, "name" to "专辑", "picUrl" to "http://p1.music.126.net/art.jpg"),
            )
        )

    private fun api(body: (Request) -> JSONObject): MusicApi {
        val http =
            publicHttp
                .newBuilder()
                .addInterceptor { chain ->
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(
                            body(chain.request())
                                .toString()
                                .toResponseBody("application/json".toMediaType())
                        )
                        .build()
                }
                .build()
        return MusicApi("test-install", http)
    }

    @Test
    fun eapiMatchesRetainedIndependentVector() {
        assertEquals(
            "4DC723619A991588865191FD2F319BAD5BB64BAA5A83779D0B45328804B677C544AE5B104365A6295B761A69CE3E9E6EE4D4FF1C807B4DDD0291EB22045752977DFEF0E7E8756774164F467A7443BA60",
            encryptEapi("/api/test", "{\"id\":\"1\"}"),
        )
    }

    @Test
    fun modernAndLegacyModelsPreserveMetadata() {
        val modern = song()
        val legacy =
            Song(
                json(
                    "id" to 7,
                    "name" to "歌",
                    "duration" to 123456,
                    "artists" to JSONArray(modern.artists),
                    "album" to modern.album,
                )
            )
        for (value in listOf(modern, legacy)) {
            assertTrue(value.valid)
            assertEquals(123456L, value.duration)
            assertEquals("歌手", value.artist)
            assertEquals("https://p1.music.126.net/art.jpg?param=500y500", value.cover)
        }
    }

    @Test
    fun cookieInjectionDuplicatesAndWhitelist() {
        assertEquals(1, parseCookies("Cookie: MUSIC_U=test; unrelated=ignored").length())
        for (raw in
            listOf(
                "MUSIC_U=x\nCookie:y",
                "MUSIC_U=x; MUSIC_U=y",
                "MUSIC_U=white space",
                "NMTID=only",
                "MUSIC_U=bad,token",
            )) assertThrows(MusicError::class.java) { parseCookies(raw) }
        assertTrue(Session(json("userId" to 1, "cookies" to parseCookies("MUSIC_U=valid"))).valid)
        assertFalse(
            Session(json("userId" to 1, "cookies" to json("MUSIC_U" to "valid", "evil" to "x")))
                .valid
        )
    }

    @Test
    fun streamAndLoginHostBoundaries() {
        assertTrue(trustedStream("https://m801.music.126.net/path.mp3"))
        for (url in
            listOf(
                "https://music.126.net.evil.test/a",
                "https://user@music.126.net/a",
                "file:///tmp/a",
                "https://music.126.net:9000/a",
            )) assertFalse(trustedStream(url))
        assertTrue(trustedWeb("https://dl.reg.163.com/login"))
        assertFalse(trustedWeb("http://music.163.com/"))
        assertFalse(trustedWeb("https://music.163.com.evil.test/"))
    }

    @Test
    fun multipleLyricTagsOffsetsAndTranslations() {
        val lines =
            parseLyrics("[offset:-100]\n[00:01.20][00:02.000]一行\n[00:03.00]", "[00:01.10]译文")
        assertEquals(2, lines.size)
        assertEquals(1100L, lines[0].time)
        assertEquals("译文", lines[0].translation)
        assertEquals(1900L, lines[1].time)
    }

    @Test
    fun trialsAndUntrustedStreamsAreRejected() = runBlocking {
        for (row in
            listOf(
                json(
                    "url" to "https://m.music.126.net/a.mp3",
                    "type" to "mp3",
                    "freeTrialInfo" to json("end" to 30),
                ),
                json("url" to "https://evil.test/a.mp3", "type" to "mp3"),
                json("url" to "https://m.music.126.net/a", "type" to "aac"),
            )) {
            val service = api { json("code" to 200, "data" to JSONArray(listOf(row))) }
            try {
                service.stream(song(), "standard")
                fail("Rejected stream accepted")
            } catch (_: MusicError) {}
        }
        val service = api {
            json(
                "code" to 200,
                "data" to
                    JSONArray(
                        listOf(
                            json(
                                "url" to "http://m.music.126.net/a.flac",
                                "type" to "flac",
                                "level" to "lossless",
                            )
                        )
                    ),
            )
        }
        val stream = service.stream(song(), "hires")
        assertEquals("lossless", stream.quality)
        assertTrue(stream.url.startsWith("https://"))
    }

    @Test
    fun rawSearchOffsetSurvivesInvalidRows() = runBlocking {
        val service = api { request ->
            assertEquals("music.163.com", request.url.host)
            assertEquals("30", request.url.queryParameter("offset"))
            json(
                "code" to 200,
                "result" to
                    json(
                        "songs" to JSONArray(listOf(song().raw, json("id" to 0))),
                        "songCount" to 100,
                    ),
            )
        }
        val page = service.search("song", 0, 30)
        assertEquals(32, page.next)
        assertTrue(page.more)
    }

    @Test
    fun playlistMutationChecksOwnershipAndSpecialType() = runBlocking {
        for (special in listOf(0, 5)) {
            var writes = 0
            val service = api { request ->
                if (request.url.host == "interfacepc.music.163.com") writes++
                json(
                    "code" to 200,
                    "playlist" to
                        json(
                            "id" to 4,
                            "specialType" to special,
                            "creator" to json("userId" to if (special == 0) 99 else 1),
                        ),
                )
            }
            service.session = Session(json("userId" to 1, "cookies" to json("MUSIC_U" to "test")))
            try {
                service.delete(4)
                fail("Protected playlist deleted")
            } catch (_: MusicError) {}
            assertEquals(0, writes)
        }
    }

    @Test
    fun backupRejectsCredentialsAndInvalidValues() {
        fun backup(values: JSONObject) =
            json(
                "app" to "redmusic",
                "schema" to 1,
                "backup_mode" to "safe",
                "preferences" to values,
            )
        for (values in
            listOf(
                json("quality" to "unknown"),
                json("appTextScale" to 2),
                json("downloadTree" to "content://x"),
                json("queue" to "[{}]"),
                json("haptics" to "true"),
            )) assertThrows(MusicError::class.java) { Backup.validate(backup(values)) }
        assertThrows(MusicError::class.java) {
            Backup.validate(backup(JSONObject()).put("credentials", JSONObject()))
        }
        assertEquals(
            0,
            Backup.validate(backup(json("saltUi" to true, "appIcon" to "old"))).length(),
        )
    }

    @Test
    fun webdavRejectsRedirectStyleAddressesAndTraversal() {
        for (url in
            listOf(
                "http://remote.test/",
                "https://user:password@remote.test/",
                "https://remote.test/?q=1",
                "https://remote.test/#x",
            )) assertThrows(MusicError::class.java) { Backup.baseUrl(url) }
        for (directory in listOf("..", "../x", "folder/name", "folder\\name")) assertThrows(
            MusicError::class.java
        ) {
            Backup.directoryUrl("https://remote.test/", directory)
        }
        assertEquals(
            "https://remote.test/base/RedMusic/",
            Backup.directoryUrl("https://remote.test/base", "RedMusic").toString(),
        )
    }
}
