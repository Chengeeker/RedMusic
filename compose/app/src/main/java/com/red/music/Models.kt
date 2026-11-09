package com.red.music

import java.net.URI
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONArray
import org.json.JSONObject

fun json(vararg pairs: Pair<String, Any?>) =
    JSONObject().apply { pairs.forEach { put(it.first, it.second ?: JSONObject.NULL) } }

fun JSONObject.rows(key: String) = optJSONArray(key)?.objects().orEmpty()

fun JSONArray.objects() = (0 until length()).mapNotNull { optJSONObject(it) }

fun JSONObject.str(vararg keys: String) =
    keys.firstNotNullOfOrNull { (opt(it) as? String)?.takeIf { v -> v.isNotBlank() } }.orEmpty()

fun JSONObject.obj(key: String) = optJSONObject(key) ?: JSONObject()

class MusicError(message: String, val code: Int = 0) : Exception(message)

fun errorText(e: Throwable) = if (e is MusicError) e.message.orEmpty() else "操作未完成，请检查网络、存储权限后重试"

val qualities = listOf("standard", "higher", "exhigh", "lossless", "hires")
val qualityNames = listOf("标准 MP3", "较高品质 MP3", "高品质 MP3", "无损 FLAC", "Hi-Res FLAC")
val cookieNames = setOf("MUSIC_U", "__csrf", "NMTID")

fun validCookie(v: String) =
    v.isNotEmpty() && v.length <= 16384 && v.none { it <= ' ' || it == '\u007f' || it in ";," }

fun parseCookies(raw: String): JSONObject {
    if (raw.length > 65536 || raw.contains('\r') || raw.contains('\n'))
        throw MusicError("Cookie 格式无效")
    val out = JSONObject()
    raw.trim().replace(Regex("^cookie:\\s*", RegexOption.IGNORE_CASE), "").split(';').forEach {
        val pair = it.split('=', limit = 2)
        if (pair.size == 2 && pair[0].trim() in cookieNames) {
            val key = pair[0].trim()
            val value = pair[1].trim()
            if (!validCookie(value) || out.has(key) && out.getString(key) != value)
                throw MusicError("Cookie 无效或冲突")
            out.put(key, value)
        }
    }
    if (!out.has("MUSIC_U")) throw MusicError("请复制包含 MUSIC_U 的 Cookie")
    return out
}

data class Session(val raw: JSONObject) {
    val id
        get() = raw.optLong("userId")

    val cookies
        get() = raw.obj("cookies")

    val name
        get() = raw.str("nickname").ifEmpty { id.toString() }

    val valid
        get() =
            id > 0 &&
                validCookie(cookies.str("MUSIC_U")) &&
                cookies.keys().asSequence().all {
                    it in cookieNames &&
                        cookies.opt(it) is String &&
                        validCookie(cookies.getString(it))
                }

    val header
        get() =
            cookies
                .keys()
                .asSequence()
                .filter { it in cookieNames && validCookie(cookies.str(it)) }
                .joinToString("; ") { "$it=${cookies.getString(it)}" }
}

data class Song(val raw: JSONObject) {
    val id
        get() = raw.optLong("id")

    val name
        get() = raw.str("name", "title")

    val valid
        get() = id > 0 && name.isNotBlank()

    val artists
        get() =
            raw.rows(
                if (raw.optJSONArray("ar") != null) "ar"
                else if (raw.optJSONArray("artists") != null) "artists" else "singer"
            )

    val artist
        get() = artists.joinToString(" / ") { it.str("name") }

    val album
        get() = raw.obj(if (raw.has("al")) "al" else "album")

    val cover
        get() = coverUrl(album.str("picUrl", "albumPic"))

    val releaseYear: String
        get() {
            val time = album.optLong("publishTime").takeIf { it > 0 } ?: return ""
            return java.text
                .SimpleDateFormat("yyyy", java.util.Locale.ROOT)
                .apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
                .format(java.util.Date(time))
                .takeIf { it.toIntOrNull() in 1000..9999 }
                .orEmpty()
        }

    val duration
        get() = raw.optLong("dt", raw.optLong("duration", raw.optLong("interval") * 1000))

    fun bytes(q: String) =
        raw.obj(listOf("l", "m", "h", "sq", "hr")[qualities.indexOf(q).coerceAtLeast(0)])
            .optLong("size")
}

fun JSONObject.songs(key: String) = rows(key).map(::Song).filter { it.valid }

fun coverUrl(raw: String, size: Int = 500): String =
    runCatching {
            val normalized = if (raw.startsWith("//")) "https:$raw" else raw
            val u = URI(normalized)
            if (
                u.scheme !in listOf("http", "https") || u.host.isNullOrEmpty() || u.userInfo != null
            )
                ""
            else
                normalized
                    .toHttpUrl()
                    .newBuilder()
                    .scheme("https")
                    .setQueryParameter("param", "${size}y$size")
                    .build()
                    .toString()
        }
        .getOrDefault("")

fun trustedStream(raw: String) =
    runCatching {
            val u = URI(raw)
            val host = u.host.orEmpty().lowercase()
            u.scheme in listOf("http", "https") &&
                u.userInfo == null &&
                u.port in listOf(-1, 80, 443) &&
                (host == "music.126.net" || host.endsWith(".music.126.net"))
        }
        .getOrDefault(false)

fun trustedWeb(raw: String) =
    runCatching {
            val u = URI(raw)
            val h = u.host.orEmpty().lowercase()
            u.scheme == "https" &&
                u.userInfo == null &&
                u.port in listOf(-1, 443) &&
                (h == "music.163.com" ||
                    h.endsWith(".music.163.com") ||
                    h in listOf("reg.163.com", "dl.reg.163.com", "passport.163.com"))
        }
        .getOrDefault(false)

fun encryptEapi(path: String, encoded: String): String {
    val digest =
        MessageDigest.getInstance("MD5")
            .digest("nobody${path}use${encoded}md5forencrypt".toByteArray())
            .joinToString("") { "%02x".format(it) }
    val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
    cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec("e82ckenh8dichen8".toByteArray(), "AES"))
    return cipher
        .doFinal("$path-36cd479b6b5-$encoded-36cd479b6b5-$digest".toByteArray())
        .joinToString("") { "%02X".format(it) }
}

data class Page(
    val entries: List<JSONObject>,
    val next: Int,
    val more: Boolean,
    val total: Int = 0,
)

data class Stream(val url: String, val quality: String, val format: String)
