package com.red.music

import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

object Backup {
    const val MAX_BYTES = 8 * 1024 * 1024
    val boolKeys =
        setOf(
            "dynamicColor",
            "pureBlack",
            "haptics",
            "floatingNav",
            "liquidGlass",
            "translucentNavigationGlass",
            "customFontWeight",
            "shuffle",
            "downloadLyrics",
            "downloadTags",
            "lyricsCenter",
            "lyricsBlur",
            "lyricsStagger",
        )
    val ranges =
        mapOf(
            "themeMode" to 0..2,
            "colorIndex" to 0..7,
            "fontWeightDelta" to -300..300,
            "screenRefreshRateMode" to 0..8,
            "queueIndex" to -1..100000,
            "position" to 0..86400000,
            "repeat" to 0..3,
            "cacheLimitMb" to 128..16384,
            "downloadConcurrent" to 1..5,
            "downloadConnections" to 1..4,
            "downloadSpeedKiB" to 0..10240,
            "downloadRetries" to 0..3,
            "lyricsFontSize" to 16..40,
            "lyricsWeight" to 100..900,
            "lyricsKaraoke" to 0..3,
        )
    val strings =
        setOf(
            "quality",
            "downloadQuality",
            "queue",
            "history",
            "webdavUrl",
            "webdavUsername",
            "webdavDirectory",
        )
    val keys = boolKeys + ranges.keys + strings + "appTextScale"

    fun validate(backup: JSONObject): JSONObject {
        if (
            backup.str("app") != "redmusic" ||
                backup.optInt("schema") != 1 ||
                backup.str("backup_mode") !in listOf("safe", "full") ||
                backup.opt("preferences") !is JSONObject
        )
            throw MusicError("不是受支持的 RedMusic 备份")
        val values =
            JSONObject(backup.getJSONObject("preferences").toString()).apply {
                remove("appIcon")
                remove("saltUi")
            }
        values.keys().forEach { key ->
            val value = values.get(key)
            if (
                key !in keys ||
                    key in boolKeys && value !is Boolean ||
                    key in strings && value !is String
            )
                throw MusicError("备份设置类型无效")
            ranges[key]?.let {
                if (
                    value !is Number ||
                        value.toDouble() != value.toLong().toDouble() ||
                        value.toLong() !in it.first.toLong()..it.last.toLong()
                )
                    throw MusicError("备份设置范围无效")
            }
            if (key == "downloadConnections" && (value as Number).toInt() !in listOf(1, 2, 4))
                throw MusicError("备份下载连接数无效")
            if (
                key == "appTextScale" &&
                    (value !is Number ||
                        !value.toDouble().isFinite() ||
                        value.toDouble() !in 0.8..1.5)
            )
                throw MusicError("备份字体比例无效")
            if (key in listOf("quality", "downloadQuality") && value !in qualities)
                throw MusicError("备份音质无效")
            if (key in listOf("queue", "history")) {
                val array =
                    try {
                        JSONArray(value as String)
                    } catch (_: Exception) {
                        throw MusicError("备份播放记录格式无效")
                    }
                if (
                    array.length() > 100000 ||
                        (0 until array.length()).any {
                            array.opt(it) !is JSONObject || !Song(array.getJSONObject(it)).valid
                        }
                )
                    throw MusicError("备份歌曲记录无效")
            }
        }
        if (backup.str("backup_mode") == "full") {
            val c = backup.obj("credentials")
            if (
                !c.has("cloudmusic") ||
                    c.opt("webdavPassword") !is String ||
                    !c.isNull("cloudmusic") &&
                        (c.opt("cloudmusic") !is JSONObject ||
                            !Session(c.getJSONObject("cloudmusic")).valid)
            )
                throw MusicError("全量备份凭据无效")
        } else if (backup.has("credentials")) throw MusicError("安全备份包含不应有的凭据")
        return values
    }

    fun export(store: MusicStore, full: Boolean): JSONObject {
        store.player?.persist()
        val preferences = JSONObject()
        keys.forEach { if (store.prefs.has(it)) preferences.put(it, store.prefs.get(it)) }
        return json(
                "app" to "redmusic",
                "schema" to 1,
                "backup_mode" to if (full) "full" else "safe",
                "created_at" to java.util.Date().toString(),
                "preferences" to preferences,
            )
            .apply {
                if (full)
                    put(
                        "credentials",
                        json(
                            "cloudmusic" to store.session?.raw,
                            "webdavPassword" to (store.secure.read("webdavPassword") ?: ""),
                        ),
                    )
                validate(this)
            }
    }

    fun restore(store: MusicStore, backup: JSONObject) {
        val values = validate(backup)
        val previous = JSONObject(store.prefs.toString())
        val oldSession = store.session
        val oldPassword = store.secure.read("webdavPassword")
        val full = backup.str("backup_mode") == "full"
        store.player?.stopPlayback()
        store.downloads.cancel()
        try {
            if (full) {
                val credentials = backup.getJSONObject("credentials")
                store.restoreSession(credentials.optJSONObject("cloudmusic")?.let(::Session))
                store.secure.write("webdavPassword", credentials.getString("webdavPassword"))
            } else if (
                values.has("webdavUrl") && values.str("webdavUrl") != previous.str("webdavUrl") ||
                    values.has("webdavUsername") &&
                        values.str("webdavUsername") != previous.str("webdavUsername")
            )
                store.secure.write("webdavPassword", null)
            if (values.optInt("repeat") == 3) values.put("repeat", 2)
            val next = JSONObject(previous.toString())
            values.keys().forEach { next.put(it, values.get(it)) }
            store.replace(next)
            store.player?.engine?.stop()
            store.player?.engine?.clearMediaItems()
            store.player?.restore()
        } catch (e: Exception) {
            store.replace(previous)
            if (full) store.restoreSession(oldSession)
            store.secure.write("webdavPassword", oldPassword)
            store.replace(previous)
            store.player?.restore()
            throw e
        }
    }

    fun baseUrl(raw: String): HttpUrl {
        val value = if ("://" in raw) raw.trim() else "https://${raw.trim()}"
        val url = runCatching { value.toHttpUrl() }.getOrElse { throw MusicError("WebDAV 地址无效") }
        if (
            url.host.isBlank() ||
                url.username.isNotEmpty() ||
                url.password.isNotEmpty() ||
                url.query != null ||
                url.fragment != null ||
                url.scheme != "https" &&
                    !(url.scheme == "http" && url.host in listOf("localhost", "127.0.0.1"))
        )
            throw MusicError("WebDAV 地址必须使用 HTTPS 或本机回环地址")
        return url.newBuilder().encodedPath(url.encodedPath.trimEnd('/') + "/").build()
    }

    fun directoryUrl(server: String, name: String): HttpUrl {
        val directory = name.trim().ifEmpty { "RedMusic" }
        if (directory in listOf(".", "..") || directory.any { it == '/' || it == '\\' || it < ' ' })
            throw MusicError("备份文件夹名称无效")
        return baseUrl(server).newBuilder().addPathSegment(directory).addPathSegment("").build()
    }

    private suspend fun request(
        store: MusicStore,
        url: HttpUrl,
        method: String,
        bytes: ByteArray? = null,
    ): Pair<Int, ByteArray> =
        withContext(Dispatchers.IO) {
            val body =
                if (method in listOf("GET", "HEAD")) null
                else
                    (bytes ?: ByteArray(0)).toRequestBody(
                        "application/json; charset=utf-8".toMediaType()
                    )
            val request =
                Request.Builder()
                    .url(url)
                    .method(method, body)
                    .header(
                        "Authorization",
                        Credentials.basic(
                            store.string("webdavUsername"),
                            store.secure.read("webdavPassword") ?: "",
                        ),
                    )
            if (method == "PROPFIND") request.header("Depth", "0")
            publicHttp.newCall(request.build()).await().use { response ->
                if ((response.body?.contentLength() ?: 0) > MAX_BYTES) throw MusicError("备份超过大小限制")
                val out = ByteArrayOutputStream()
                response.body?.byteStream()?.use { input ->
                    val buffer = ByteArray(8192)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        if (out.size() + n > MAX_BYTES) throw MusicError("备份超过大小限制")
                        out.write(buffer, 0, n)
                    }
                }
                response.code to out.toByteArray()
            }
        }

    suspend fun test(store: MusicStore) {
        if (
            request(store, baseUrl(store.string("webdavUrl")), "PROPFIND").first !in
                listOf(200, 207)
        )
            throw MusicError("WebDAV 连接失败，请检查地址与凭据")
    }

    suspend fun upload(store: MusicStore, full: Boolean) {
        val bytes = export(store, full).toString().toByteArray()
        if (bytes.size > MAX_BYTES) throw MusicError("备份超过大小限制")
        val directory =
            directoryUrl(store.string("webdavUrl"), store.string("webdavDirectory", "RedMusic"))
        if (request(store, directory, "MKCOL").first !in listOf(200, 201, 405))
            throw MusicError("无法创建备份目录")
        val latest = directory.resolve("backup_redmusic_latest.json")!!
        if (request(store, latest, "PUT", bytes).first !in listOf(200, 201, 204))
            throw MusicError("备份上传失败")
        val historical =
            request(
                store,
                directory.resolve("backup_redmusic_${System.currentTimeMillis()}.json")!!,
                "PUT",
                bytes,
            )
        if (historical.first !in listOf(200, 201, 204)) throw MusicError("最新备份已保存，但历史副本上传失败")
    }

    suspend fun download(store: MusicStore): JSONObject {
        val url =
            directoryUrl(store.string("webdavUrl"), store.string("webdavDirectory", "RedMusic"))
                .resolve("backup_redmusic_latest.json")!!
        val (code, bytes) = request(store, url, "GET")
        if (code != 200) throw MusicError("下载备份失败")
        return JSONObject(String(bytes, Charsets.UTF_8)).also { validate(it) }
    }
}
