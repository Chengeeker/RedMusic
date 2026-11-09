package com.red.music

import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class GreenSyncTest {
    @Test
    fun reliableRangesMergeAndChangedVersionFallsBack() = runBlocking {
        val payload = ByteArray(3 * 1024 * 1024) { (it % 251).toByte() }
        val ranges = AtomicInteger()
        val complete = AtomicInteger()
        var changeVersion = false
        val http =
            OkHttpClient.Builder()
                .addInterceptor { chain ->
                    val request = chain.request()
                    assertNull(request.header("Cookie"))
                    val response =
                        Response.Builder()
                            .request(request)
                            .protocol(Protocol.HTTP_1_1)
                            .message("fixture")
                    val range = request.header("Range")
                    if (range == null) {
                        complete.incrementAndGet()
                        response.code(200).body(payload.toResponseBody()).build()
                    } else {
                        val match = Regex("bytes=(\\d+)-(\\d+)").matchEntire(range)!!
                        val start = match.groupValues[1].toInt()
                        val end = match.groupValues[2].toInt()
                        if (end > 0) {
                            ranges.incrementAndGet()
                            assertEquals("\"v1\"", request.header("If-Match"))
                        }
                        response
                            .code(206)
                            .header("Content-Range", "bytes $start-$end/${payload.size}")
                            .header("ETag", if (changeVersion && start > 0) "\"v2\"" else "\"v1\"")
                            .body(payload.copyOfRange(start, end + 1).toResponseBody())
                            .build()
                    }
                }
                .build()
        val directory = Files.createTempDirectory("redmusic-range").toFile()
        try {
            val file = File(directory, "song.part")
            val transfer = DownloadTransfer(http, DownloadLimiter(0))
            transfer.download("https://example.test/track", file, 2, { _, _, _ -> }, {})
            assertEquals(2, ranges.get())
            assertEquals(0, complete.get())
            assertArrayEquals(payload, file.readBytes())
            changeVersion = true
            transfer.download("https://example.test/track", file, 2, { _, _, _ -> }, {})
            assertEquals(1, complete.get())
            assertArrayEquals(payload, file.readBytes())
            assertEquals(listOf("song.part"), directory.list()!!.toList())
        } finally {
            directory.listFiles()?.forEach { it.delete() }
            directory.delete()
        }
    }

    @Test
    fun tagsKeepOriginalMp3AndFlacAudioPayload() = runBlocking {
        val directory = Files.createTempDirectory("redmusic-tags").toFile()
        try {
            val payload = byteArrayOf(255.toByte(), 251.toByte(), 144.toByte(), 0) + ByteArray(2048)
            val tags = AudioTags("中文🎵", "歌手", "专辑", "2026", "歌词")
            val mp3 = File(directory, "song.mp3.part").apply { writeBytes(payload) }
            val tagged = writeAudioTags(mp3, "mp3", tags).readBytes()
            assertEquals("ID3", String(tagged, 0, 3))
            val tagSize =
                tagged.copyOfRange(6, 10).fold(0) { size, byte -> (size shl 7) or byte.toInt() }
            assertArrayEquals(payload, tagged.copyOfRange(10 + tagSize, tagged.size))
            val flac =
                File(directory, "song.flac.part").apply {
                    writeBytes(
                        "fLaC".toByteArray() +
                            byteArrayOf(128.toByte(), 0, 0, 34) +
                            ByteArray(34) +
                            payload
                    )
                }
            val result = writeAudioTags(flac, "flac", tags).readBytes()
            assertTrue(String(result, Charsets.UTF_8).contains("TITLE=中文🎵"))
            assertArrayEquals(payload, result.takeLast(payload.size).toByteArray())
        } finally {
            directory.listFiles()?.forEach { it.delete() }
            directory.delete()
        }
    }

    @Test
    fun timedAndEstimatedLyricsPreserveTranslationAndOriginalTime() {
        val lines =
            parseLyrics(
                "[00:01.123]<00:01.123>你<00:01.900>好\n[00:04.000]👩‍🎤唱",
                "[00:01.123]Hello",
            )
        assertEquals("你好", lines.first().text)
        assertEquals("Hello", lines.first().translation)
        assertEquals(listOf(1123L, 1900L), lines.first().words.map(LyricWord::timeMs))
        assertTrue(karaokeWords(lines, 1, 5000, KaraokeMode.Timed).isEmpty())
        val estimated = karaokeWords(lines, 1, 4500, KaraokeMode.Song)
        assertEquals(listOf("👩‍🎤", "唱"), estimated.map(LyricWord::text))
        assertEquals(4500L, estimated.last().endMs)
        assertTrue(encodeLrc(lines).startsWith("[00:01.123]你好\n[00:01.123]Hello"))
    }
}
