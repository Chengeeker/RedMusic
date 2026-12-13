package com.red.music

import java.io.ByteArrayOutputStream
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.ensureActive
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
            "miniPlayerRecovery",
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
            if (key == "miniPlayerRecovery" && value !in listOf("manual", "track", "resume"))
                throw MusicError("迷你播放器恢复选项无效")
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
        val account=store.session;val epoch=store.backupEpoch
        check(!full || account!=null || store.secure.read("session")==null){"本机登录尚未成功读取，已停止全量备份，避免覆盖云端账号资料"}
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
                            "cloudmusic" to account?.raw,
                            "webdavPassword" to (store.secure.read("webdavPassword") ?: ""),
                        ),
                    )
                check(store.backupEpoch==epoch && store.session===account){"账号已改变，请重新备份"}
                put("accountMode",if(account==null)"GUEST"else"COOKIE")
                validate(this)
            }
    }

    private val restoreMutex=kotlinx.coroutines.sync.Mutex()
    suspend fun restore(store: MusicStore, backup: JSONObject,verify:suspend (Session)->Session={store.api.profile(it.cookies)}):String = restoreMutex.withLock {
        val values=validate(backup)
        val previous=JSONObject(store.prefs.toString());val oldSession=store.session;val epoch=store.backupEpoch
        val secure=store.secure as? SecureStore;val oldEncrypted=secure?.encryptedSnapshot()
        val oldPassword=if(secure==null)store.secure.read("webdavPassword")else null
        val full=backup.str("backup_mode")=="full"
        val candidate=if(full)backup.obj("credentials").optJSONObject("cloudmusic")?.let(::Session)else null
        var verified:Session?=null
        if(candidate!=null) {
            try{verified=verify(candidate).also{check(it.id==candidate.id){"登录校验账号不匹配"}}}
            catch(e:kotlinx.coroutines.CancellationException){throw e}
            catch(_:Exception){}
        }
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        check(store.backupEpoch==epoch && store.session===oldSession && store.prefs.toString()==previous.toString()) {"账号或设置已改变，请重新恢复"}
        store.player?.stopPlayback();store.downloads.cancel()
        val next=JSONObject(previous.toString())
        if(values.optInt("repeat")==3)values.put("repeat",2)
        values.keys().forEach{next.put(it,values.get(it))}
        if(verified!=null)next.put("flutterCredentialsCopied",true)
        var appliedEncrypted:Map<String,*>?=null;var appliedEpoch:Int?=null;var wroteSettings=false
        try {
            store.replace(next);wroteSettings=true
            if(full) {
                val password=backup.obj("credentials").getString("webdavPassword")
                if(secure!=null)secure.writeRestored("webdavPassword",password)else store.secure.write("webdavPassword",password)
                appliedEncrypted=secure?.encryptedSnapshot()
                if(verified!=null){store.restoreSession(verified,epoch);appliedEpoch=store.backupEpoch;appliedEncrypted=secure?.encryptedSnapshot()}
            }else if(listOf("webdavUrl","webdavUsername").any{values.has(it)&&values.get(it)!=previous.opt(it)}) {
                store.secure.write("webdavPassword",null);appliedEncrypted=secure?.encryptedSnapshot()
            }
            store.player?.engine?.stop();store.player?.engine?.clearMediaItems();store.player?.restore()
        }catch(e:Exception){
            try {
                if(secure!=null&&appliedEncrypted!=null&&oldEncrypted!=null)secure.rollbackEncrypted(appliedEncrypted,oldEncrypted)
                if(secure==null&&store.backupEpoch==(appliedEpoch?:epoch))store.secure.write("webdavPassword",oldPassword)
                appliedEpoch?.let{store.rollbackBackupSession(oldSession,it)}
                if(wroteSettings&&store.prefs.toString()==next.toString())store.replace(previous)
                store.player?.restore()
            }catch(rollback:Exception){e.addSuppressed(rollback)}
            throw e
        }
        when {
            verified!=null->"设置和本地资料已恢复，账号登录已通过验证并恢复。"
            candidate!=null->"资料已恢复，但账号登录未恢复，请重试或重新登录。当前会话保持不变。"
            full->"设置和本地资料已恢复。备份未包含有效登录凭据，当前会话保持不变。"
            else->"设置和本地资料已恢复，当前账号登录保持不变。"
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

    private val transport = WebDavTransport(publicHttp, MAX_BYTES.toLong())
    private suspend fun request(store: MusicStore, url: HttpUrl, method: String, bytes: ByteArray? = null, authorization: String? = null): Pair<Int, ByteArray> {
        val response = transport.request(url, method, (authorization ?: Credentials.basic(store.string("webdavUsername"), store.secure.read("webdavPassword") ?: "", Charsets.UTF_8)), bytes)
        response.requireStatus(if (method == "GET") "下载" else method, if (method == "MKCOL") setOf(200, 201, 405) else setOf(200, 201, 204, 207))
        return response.code to response.bytes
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

    suspend fun download(store: MusicStore, server: String = store.string("webdavUrl"), username: String = store.string("webdavUsername"),
        password: String = store.secure.read("webdavPassword").orEmpty(), directory: String = store.string("webdavDirectory", "RedMusic")): JSONObject {
        val url =
            directoryUrl(server, directory)
                .resolve("backup_redmusic_latest.json")!!
        val (code, bytes) = request(store, url, "GET", authorization = Credentials.basic(username,password,Charsets.UTF_8))
        if (code != 200) throw MusicError("下载备份失败")
        return WebDavResponse(code, bytes, null).json().also { validate(it) }
    }
}
