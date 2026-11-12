package com.red.music

import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.*
import org.json.JSONArray
import org.json.JSONObject

suspend fun Call.await(): Response = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(
        object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                continuation.resume(response, onCancellation = { response.close() })
            }
        }
    )
}

val publicHttp =
    OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .build()

// Protocol port of the retained AGPL-3.0 implementation; credentials never enter the media client.
class MusicApi(
    val deviceId: String = UUID.randomUUID().toString(),
    private val http: OkHttpClient = publicHttp,
) {
    @Volatile var session: Session? = null

    fun requireSession() = session?.takeIf { it.valid } ?: throw MusicError("请先登录账号")

    suspend fun request(
        path: String,
        data: JSONObject = JSONObject(),
        post: Boolean = false,
        identity: Session? = session,
        loginCookies: JSONObject? = null,
        check: Boolean = true,
    ): JSONObject =
        withContext(Dispatchers.IO) {
            require(path.startsWith("/api/") && !path.contains("..") && !path.contains('?'))
            val builder = Request.Builder().header("Referer", "https://music.163.com/")
            if (post) {
                val header =
                    json(
                        "os" to "pc",
                        "appver" to "3.1.17.204416",
                        "osver" to "Microsoft-Windows-10-Professional-build-19045-64bit",
                        "deviceId" to deviceId,
                        "channel" to "netease",
                        "versioncode" to "140",
                        "mobilename" to "",
                        "buildver" to "${System.currentTimeMillis()/1000}",
                        "resolution" to "1920x1080",
                        "requestId" to
                            "${System.currentTimeMillis()}_${(0..999).random().toString().padStart(4,'0')}",
                        "__csrf" to "",
                    )
                val cookies = loginCookies ?: identity?.cookies ?: JSONObject()
                cookies.keys().forEach {
                    if (it in cookieNames && validCookie(cookies.str(it)))
                        header.put(it, cookies.getString(it))
                }
                val body = JSONObject(data.toString()).put("header", header).put("e_r", false)
                builder
                    .url("https://interfacepc.music.163.com/eapi/${path.substring(5)}")
                    .header("User-Agent", "NeteaseMusic 9.0.90/5038 (iPhone; iOS 16.2; zh_CN)")
                    .header(
                        "Cookie",
                        header.keys().asSequence().joinToString("; ") {
                            "$it=${java.net.URLEncoder.encode(header.get(it).toString(), "UTF-8")}"
                        },
                    )
                    .post(
                        FormBody.Builder().add("params", encryptEapi(path, body.toString())).build()
                    )
            } else {
                val url = HttpUrl.Builder().scheme("https").host("music.163.com").encodedPath(path)
                data.keys().forEach { url.addQueryParameter(it, data.get(it).toString()) }
                builder
                    .url(url.build())
                    .header("User-Agent", WEB_USER_AGENT)
                    .header("Cookie", identity?.header.orEmpty())
            }
            http.newCall(builder.build()).await().use { response ->
                if (!response.isSuccessful) throw MusicError("网络请求失败（HTTP ${response.code}）")
                if (
                    loginCookies == null &&
                        identity != null &&
                        identity.id > 0 &&
                        session?.id != identity.id
                )
                    throw MusicError("账号已切换，请刷新")
                val result = JSONObject(response.body?.string() ?: throw MusicError("服务未返回数据"))
                val code = result.optInt("code")
                if (check && code != 200)
                    throw MusicError(
                        if (code in listOf(301, 302, 401)) "登录已失效，请重新登录" else "服务暂时无法完成请求（$code）",
                        code,
                    )
                loginCookies?.let { target ->
                    response.headers.values("Set-Cookie").forEach { raw ->
                        val pair = raw.substringBefore(';').split('=', limit = 2)
                        if (
                            pair.size == 2 &&
                                pair[0].trim() in cookieNames &&
                                validCookie(pair[1].trim())
                        )
                            target.put(pair[0].trim(), pair[1].trim())
                    }
                }
                result
            }
        }

    suspend fun eapi(path: String, data: JSONObject = JSONObject()) = request(path, data, true)

    suspend fun profile(cookies: JSONObject): Session {
        val value =
            Session(
                request("/api/nuser/account/get", identity = Session(json("cookies" to cookies)))
                    .obj("profile")
                    .put("cookies", JSONObject(cookies.toString()))
            )
        if (!value.valid) throw MusicError("尚未完成登录，请确认后重试", 301)
        return value
    }

    suspend fun featured() =
        request("/api/personalized/playlist", json("limit" to 24)).rows("result")

    suspend fun charts() = request("/api/toplist/detail").rows("list")

    suspend fun recommended(): List<JSONObject> {
        requireSession()
        return request("/api/v1/discovery/recommend/resource").rows("recommend")
    }

    suspend fun daily(): List<Song> {
        requireSession()
        return request("/api/v3/discovery/recommend/songs").obj("data").songs("dailySongs")
    }

    suspend fun radio(): List<Song> {
        requireSession()
        return details(
            eapi("/api/v1/radio/get", json("mode" to "DEFAULT", "limit" to 3))
                .rows("data")
                .map { it.optLong("id") }
                .filter { it > 0 }
        )
    }

    suspend fun suggestions(query: String): List<String> {
        if (query.isBlank()) return emptyList()
        val r = request("/api/search/suggest/web", json("s" to query)).obj("result")
        return listOf("songs", "artists", "albums", "playlists")
            .flatMap { r.rows(it) }
            .map { it.str("name") }
            .filter { it.isNotBlank() }
            .distinct()
            .take(8)
    }

    suspend fun search(query: String, kind: Int, offset: Int): Page {
        val r =
            request(
                    "/api/cloudsearch/pc",
                    json(
                        "s" to query,
                        "type" to listOf(1, 100, 10, 1000)[kind],
                        "offset" to offset,
                        "limit" to 30,
                        "total" to true,
                    ),
                )
                .obj("result")
        val entries = r.rows(listOf("songs", "artists", "albums", "playlists")[kind])
        val next = offset + entries.size
        val total =
            r.optInt(listOf("songCount", "artistCount", "albumCount", "playlistCount")[kind])
        return Page(entries, next, entries.isNotEmpty() && next < total, total)
    }

    suspend fun details(ids: List<Long>): List<Song> {
        require(ids.all { it > 0 })
        val out = mutableListOf<Song>()
        ids.chunked(400).forEach { batch ->
            val byId =
                eapi(
                        "/api/v3/song/detail",
                        json("c" to JSONArray(batch.map { json("id" to it) }).toString()),
                    )
                    .songs("songs")
                    .associateBy { it.id }
            out += batch.mapNotNull { byId[it] }
        }
        return out
    }

    suspend fun playlist(id: Long): JSONObject {
        require(id > 0)
        val r =
            request("/api/v6/playlist/detail", json("id" to id, "n" to 0, "s" to 0)).obj("playlist")
        if (r.optLong("id") != id) throw MusicError("未返回有效歌单")
        return r
    }

    suspend fun playlistPage(id: Long, offset: Int): Page {
        val detail = playlist(id)
        val ids = detail.rows("trackIds")
        if (ids.isEmpty()) {
            val all = detail.rows("tracks")
            return Page(
                all.drop(offset).take(100),
                minOf(offset + 100, all.size),
                offset + 100 < all.size,
            )
        }
        val tracks = details(ids.drop(offset).take(100).map { it.optLong("id") }.filter { it > 0 })
        return Page(tracks.map { it.raw }, minOf(offset + 100, ids.size), offset + 100 < ids.size)
    }

    suspend fun allPlaylistSongs(id: Long): List<Song> {
        val detail = playlist(id)
        val tracks = detail.songs("tracks")
        val ids = detail.rows("trackIds").map { it.optLong("id") }
        val count = detail.optInt("trackCount", -1)
        if (ids.isEmpty() && count <= tracks.size) return tracks.distinctBy(Song::id)
        if (ids.size < count || ids.any { it <= 0 }) throw MusicError("服务端未返回完整歌单，请刷新后重试")
        val unique = ids.distinct()
        val songs = details(unique)
        if (songs.size != unique.size) throw MusicError("部分歌曲详情无法读取，请刷新后重试")
        return songs
    }

    suspend fun album(id: Long) = request("/api/v1/album/$id").songs("songs")

    suspend fun artist(id: Long) = request("/api/v1/artist/$id").songs("hotSongs")

    suspend fun artistAlbums(id: Long, offset: Int) =
        request("/api/artist/albums/$id", json("offset" to offset, "limit" to 30)).rows("hotAlbums")

    suspend fun stream(song: Song, quality: String): Stream {
        require(song.valid && quality in qualities)
        val row =
            eapi(
                    "/api/song/enhance/player/url/v1",
                    json(
                        "ids" to "[${song.id}]",
                        "level" to quality,
                        "encodeType" to
                            if (quality in listOf("lossless", "hires")) "flac" else "mp3",
                    ),
                )
                .rows("data")
                .firstOrNull()
        if (row == null || !row.isNull("freeTrialInfo")) throw MusicError("此歌曲暂无可用的完整音源，请确认账号权限")
        if (!trustedStream(row.str("url"))) throw MusicError("此歌曲暂无可用音源，请确认账号或地区权限")
        val format = row.str("type").lowercase()
        if (format !in listOf("mp3", "flac")) throw MusicError("暂不支持此音频格式")
        return Stream(
            row.str("url").replaceFirst("http:", "https:"),
            row.str("level").takeIf { it in qualities } ?: quality,
            format,
        )
    }

    suspend fun lyrics(song: Song): List<Lyric> {
        val r = request("/api/song/lyric", json("id" to song.id, "lv" to 1, "tv" to -1))
        return parseLyrics(r.obj("lrc").str("lyric"), r.obj("tlyric").str("lyric"))
    }

    suspend fun userPlaylists(): List<JSONObject> {
        val user = requireSession()
        val out = mutableListOf<JSONObject>()
        val seen = hashSetOf<Long>()
        for (offset in 0 until 10000 step 200) {
            val r =
                request(
                    "/api/user/playlist",
                    json("uid" to user.id, "limit" to 200, "offset" to offset),
                    identity = user,
                )
            if (session?.id != user.id) throw MusicError("账号已切换，请刷新")
            val entries = r.rows("playlist")
            val fresh = entries.filter { seen.add(it.optLong("id")) }
            out += fresh
            if (entries.size < 200 || !r.optBoolean("more", true)) return out
            if (fresh.isEmpty()) throw MusicError("歌单分页重复，请稍后重试")
        }
        throw MusicError("歌单数量超出本次加载范围")
    }

    suspend fun ordinary(id: Long) {
        val user = requireSession()
        val p = playlist(id)
        if (
            session?.id != user.id ||
                p.obj("creator").optLong("userId") != user.id ||
                p.optInt("specialType") == 5
        )
            throw MusicError("只能编辑自己创建的普通歌单")
    }

    fun validateName(name: String) {
        if (
            name.isBlank() ||
                name.codePointCount(0, name.length) > 40 ||
                name.any { it < ' ' || it == '\u007f' }
        )
            throw MusicError("歌单名称应为 1–40 个字符且不含控制字符")
    }

    suspend fun create(name: String) {
        requireSession()
        validateName(name)
        val result =
            eapi(
                "/api/playlist/create",
                json("name" to name.trim(), "privacy" to "0", "type" to "NORMAL"),
            )
        if (result.obj("playlist").optLong("id") <= 0 && result.optLong("id") <= 0)
            throw MusicError("未确认歌单创建结果，请刷新检查后再操作")
    }

    suspend fun rename(id: Long, name: String) {
        validateName(name)
        ordinary(id)
        eapi("/api/playlist/update/name", json("id" to "$id", "name" to name.trim()))
    }

    suspend fun delete(id: Long) {
        ordinary(id)
        eapi("/api/playlist/remove", json("ids" to "[$id]"))
    }

    suspend fun editSongs(id: Long, songs: List<Long>, add: Boolean) {
        require(songs.size in 1..100 && songs.all { it > 0 })
        ordinary(id)
        eapi(
            "/api/playlist/manipulate/tracks",
            json(
                "op" to if (add) "add" else "del",
                "pid" to "$id",
                "trackIds" to JSONArray(songs).toString(),
                "imme" to "true",
            ),
        )
    }

    suspend fun likedIds(): List<Long> {
        val user = requireSession()
        val r = request("/api/song/like/get", json("uid" to user.id), true)
        if (session?.id != user.id) throw MusicError("账号已切换，请刷新")
        val ids = r.optJSONArray("ids") ?: throw MusicError("未返回喜欢状态")
        return (0 until ids.length()).map { ids.optLong(it) }.filter { it > 0 }
    }

    suspend fun likeSong(id: Long, like: Boolean) {
        requireSession()
        eapi(
            "/api/radio/like",
            json("trackId" to "$id", "like" to like, "alg" to "itembased", "time" to 25),
        )
    }

    suspend fun savePlaylist(id: Long, save: Boolean) {
        requireSession()
        eapi("/api/playlist/${if(save) "subscribe" else "unsubscribe"}", json("id" to "$id"))
    }

    suspend fun likedAlbums(offset: Int): Page {
        requireSession()
        val r = eapi("/api/album/sublist", json("limit" to 30, "offset" to offset, "total" to true))
        val items = r.rows("data")
        return Page(items, offset + items.size, r.optBoolean("hasMore") && items.isNotEmpty())
    }

    suspend fun albumLiked(id: Long): Boolean {
        val identity = requireSession()
        var offset = 0
        val seen = hashSetOf<Long>()
        while (offset < 10000) {
            val page = likedAlbums(offset)
            if (session?.id != identity.id) throw MusicError("账号已切换，请刷新")
            if (page.entries.any { it.optLong("id") == id }) return true
            if (!page.more) return false
            if (page.next <= offset || page.entries.none { seen.add(it.optLong("id")) })
                throw MusicError("专辑分页未前进，请刷新")
            offset = page.next
        }
        throw MusicError("专辑数量超出本次加载范围")
    }

    suspend fun saveAlbum(id: Long, save: Boolean) {
        requireSession()
        eapi("/api/album/${if(save) "sub" else "unsub"}", json("id" to "$id"))
    }

    suspend fun comments(id: Long, offset: Int, hot: Boolean): Page {
        val r =
            request(
                "/api/v1/resource/comments/R_SO_4_$id",
                json("offset" to if (hot) 0 else offset, "limit" to 30),
            )
        val rows = r.rows(if (hot) "hotComments" else "comments")
        return Page(
            rows,
            offset + rows.size,
            !hot && r.optBoolean("more") && rows.isNotEmpty(),
            r.optInt("total"),
        )
    }

    companion object {
        const val WEB_USER_AGENT =
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Safari/605.1.15"
    }
}
