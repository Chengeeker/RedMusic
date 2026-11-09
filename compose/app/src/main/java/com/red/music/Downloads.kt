package com.red.music

import android.net.Uri
import android.provider.DocumentsContract
import android.util.AtomicFile
import androidx.compose.runtime.*
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

data class Download(
    val song: Song,
    val quality: String,
    val uri: String,
    val bytes: Long,
    val metadata: File,
)

data class DownloadTask(
    val song: Song,
    val stage: String = "等待下载",
    val received: Long = 0,
    val total: Long = 0,
    val speed: Double = 0.0,
    val result: DownloadResult? = null,
    val error: String? = null,
) {
    val fraction: Float?
        get() = if (total > 0) (received.toFloat() / total).coerceIn(0f, 1f) else null
}

enum class DownloadResult {
    Done,
    Skipped,
    Failed,
    Cancelled,
}

private data class DownloadOptions(
    val quality: String,
    val tree: String,
    val lyrics: Boolean,
    val tags: Boolean,
    val concurrent: Int,
    val connections: Int,
    val speed: Int,
    val retries: Int,
    val limit: Long,
)

class Downloads(
    private val store: MusicStore,
    private val http: okhttp3.OkHttpClient = publicHttp,
) {
    private val context = store.context
    private val directory = File(context.filesDir, "music_downloads").apply { mkdirs() }
    private val legacy = File(context.cacheDir, "music_cache")
    private val pattern =
        Regex("^([a-f0-9]{16})-([1-9]\\d*)-(standard|higher|exhigh|lossless|hires)\\.(mp3|flac)$")
    private val taskStates = mutableStateMapOf<Long, DownloadTask>()
    var taskIds by mutableStateOf(emptyList<Long>())
        private set

    var revision by mutableIntStateOf(0)
        private set

    var running by mutableStateOf(false)
        private set

    var cancelling by mutableStateOf(false)
        private set

    var stopReason by mutableStateOf<String?>(null)
        private set

    private var job: Job? = null
    private var owner: String? = null
    private var options: DownloadOptions? = null
    private val workers = mutableMapOf<Long, Job>()
    private val fileMutation = Mutex()
    private val quotaLock = Any()
    private var privateBase = 0L
    private val reservations = mutableMapOf<Long, Long>()

    private fun account() = store.session?.id?.toString() ?: "anonymous"

    fun task(id: Long) = taskStates[id]?.takeIf { owner == account() }

    val activeSong
        get() = taskIds.firstOrNull { task(it)?.let { t -> t.result == null } == true }

    private fun update(id: Long, change: (DownloadTask) -> DownloadTask) {
        taskStates[id]?.let { taskStates[id] = change(it) }
    }

    private val cleanup =
        store.scope.launch(Dispatchers.IO) {
            for (dir in listOf(directory, legacy)) for (file in dir.listFiles().orEmpty()) {
                val base =
                    when {
                        Regex("\\.part\\.segment[0-3]$|\\.part\\.tags\\.part$")
                            .containsMatchIn(file.name) -> file.name.substringBefore(".part")
                        file.name.endsWith(".lrc.part") -> file.name.removeSuffix(".lrc.part")
                        file.name.endsWith(".part") -> file.name.removeSuffix(".part")
                        file.name.endsWith(".json.tmp") -> file.name.removeSuffix(".json.tmp")
                        else -> ""
                    }
                if (pattern.matches(base)) file.delete()
            }
        }

    fun totalBytes(): Long {
        val sizes = linkedMapOf<String, Long>()
        for (dir in listOf(directory, legacy)) for (file in dir.listFiles().orEmpty()) {
            val name = file.name.removeSuffix(".json")
            if (!pattern.matches(name) || sizes.containsKey(name)) continue
            val audio = File(dir, name)
            val bytes =
                if (audio.isFile) audio.length()
                else if (file.name.endsWith(".json") && file.length() <= 32768)
                    runCatching { JSONObject(file.readText()).obj("download").optLong("bytes") }
                        .getOrDefault(0L)
                else 0L
            if (bytes > 0) sizes[name] = bytes
        }
        return sizes.values.sum()
    }

    private fun accountHash(account: String) =
        MessageDigest.getInstance("SHA-256")
            .digest(account.toByteArray())
            .joinToString("") { "%02x".format(it) }
            .take(16)

    private fun checkedUri(raw: String): Uri {
        val uri = Uri.parse(raw)
        require(uri.scheme == "content" && DocumentsContract.isTreeUri(uri))
        val tree =
            DocumentsContract.buildTreeDocumentUri(
                uri.authority!!,
                DocumentsContract.getTreeDocumentId(uri),
            )
        if (
            context.contentResolver.persistedUriPermissions.none {
                it.uri == tree && it.isReadPermission && it.isWritePermission
            }
        )
            throw MusicError("下载文件夹授权已失效，请重新选择")
        return uri
    }

    fun entries(account: String, checkExists: Boolean = true): List<Download> {
        val prefix = accountHash(account)
        val result = linkedMapOf<String, Download>()
        for (dir in listOf(directory, legacy)) for (file in dir.listFiles().orEmpty()) {
            val base =
                if (file.name.endsWith(".json")) File(file.path.removeSuffix(".json")) else file
            val match = pattern.matchEntire(base.name) ?: continue
            if (match.groupValues[1] != prefix || result.containsKey(base.name)) continue
            val metadata = File(base.path + ".json")
            val data =
                if (metadata.exists() && metadata.length() <= 32768)
                    runCatching { JSONObject(metadata.readText()) }.getOrNull()
                else null
            val song =
                Song(
                    data
                        ?: json(
                            "id" to match.groupValues[2].toLong(),
                            "name" to "歌曲 ${match.groupValues[2]}",
                        )
                )
            if (!song.valid || song.id != match.groupValues[2].toLong()) continue
            val external = data?.obj("download")
            val uri =
                if (base.isFile && base.length() > 0) Uri.fromFile(base).toString()
                else external?.str("uri").orEmpty()
            if (uri.isEmpty()) continue
            val bytes = if (base.isFile) base.length() else external?.optLong("bytes") ?: 0
            if (bytes <= 0) continue
            if (
                !base.isFile &&
                    checkExists &&
                    !runCatching {
                            context.contentResolver
                                .openAssetFileDescriptor(checkedUri(uri), "r")
                                ?.use { true } ?: false
                        }
                        .getOrDefault(false)
            )
                continue
            result[base.name] = Download(song, match.groupValues[3], uri, bytes, metadata)
        }
        return result.values.toList()
    }

    fun find(
        account: String,
        id: Long,
        preferred: String = store.string("quality", "standard"),
    ): Download? {
        val entries = entries(account).filter { it.song.id == id }
        return entries.firstOrNull { it.quality == preferred }
            ?: entries.maxByOrNull { qualities.indexOf(it.quality) }
    }

    fun cancel() {
        if (running) {
            cancelling = true
            job?.cancel()
        }
    }

    fun cancel(id: Long) {
        if (task(id)?.result != null) return
        if (workers[id] != null) workers[id]?.cancel()
        else update(id) { it.copy(stage = "已取消", result = DownloadResult.Cancelled) }
    }

    fun retry() {
        if (running || owner != account()) return
        val selected =
            taskIds.mapNotNull(::task).filter {
                it.result in listOf(DownloadResult.Failed, DownloadResult.Cancelled)
            }
        if (selected.isNotEmpty()) start(selected.map { it.song }, options ?: return)
    }

    fun save(song: Song, quality: String) = save(listOf(song), quality)

    fun save(songs: List<Song>, quality: String): Boolean =
        start(
            songs,
            DownloadOptions(
                quality,
                store.string("downloadTree"),
                store.bool("downloadLyrics"),
                store.bool("downloadTags"),
                store.int("downloadConcurrent", 3).coerceIn(1, 5),
                store.int("downloadConnections", 1).takeIf { it in listOf(1, 2, 4) } ?: 1,
                store.int("downloadSpeedKiB").coerceIn(0, 10240),
                store.int("downloadRetries", 2).coerceIn(0, 3),
                store.int("cacheLimitMb", 256).coerceIn(128, 16384).toLong() * 1024 * 1024,
            ),
        )

    private fun start(songs: List<Song>, options: DownloadOptions): Boolean {
        if (running) {
            store.message = "请等待当前下载完成，或先取消"
            return false
        }
        val selected = songs.filter(Song::valid).distinctBy(Song::id)
        if (selected.isEmpty() || options.quality !in qualities) return false
        val account = account()
        val epoch = store.authEpoch
        owner = account
        this.options = options
        taskStates.clear()
        selected.forEach { taskStates[it.id] = DownloadTask(it) }
        taskIds = selected.map(Song::id)
        running = true
        cancelling = false
        stopReason = null
        job =
            store.scope.launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    cleanup.join()
                    val saved =
                        withContext(Dispatchers.IO) {
                            synchronized(quotaLock) {
                                privateBase =
                                    listOf(directory, legacy)
                                        .flatMap { it.listFiles().orEmpty().asList() }
                                        .filter { it.isFile && pattern.matches(it.name) }
                                        .distinctBy { it.name }
                                        .sumOf { it.length() }
                                reservations.clear()
                            }
                            entries(account).map { it.song.id to it.quality }.toSet()
                        }
                    val limiter = DownloadLimiter(options.speed * 1024L)
                    var next = 0
                    coroutineScope {
                        repeat(minOf(options.concurrent, selected.size)) {
                            launch {
                                while (next < selected.size && stopReason == null) {
                                    val song = selected[next++]
                                    if (taskStates[song.id]?.result != null) continue
                                    coroutineScope {
                                        val worker =
                                            launch(start = CoroutineStart.LAZY) {
                                                runTask(
                                                    account,
                                                    epoch,
                                                    song,
                                                    options,
                                                    limiter,
                                                    saved,
                                                )
                                            }
                                        workers[song.id] = worker
                                        try {
                                            worker.join()
                                        } finally {
                                            workers.remove(song.id)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    val done = taskStates.values.count { it.result == DownloadResult.Done }
                    val failed = taskStates.values.count { it.result == DownloadResult.Failed }
                    if (account == account() && !cancelling)
                        store.message = stopReason ?: "下载任务结束：完成 ${done} 首，失败 ${failed} 首"
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (epoch == store.authEpoch) store.showError(e)
                } finally {
                    taskIds.forEach { id ->
                        update(id) {
                            if (it.result == null)
                                it.copy(stage = "已取消", result = DownloadResult.Cancelled)
                            else it
                        }
                    }
                    cancelling = false
                    running = false
                }
            }
        return true
    }

    private suspend fun runTask(
        account: String,
        epoch: Int,
        song: Song,
        options: DownloadOptions,
        limiter: DownloadLimiter,
        saved: Set<Pair<Long, String>>,
    ) {
        try {
            for (attempt in 0..options.retries) {
                try {
                    update(song.id) {
                        DownloadTask(song, if (attempt == 0) "正在解析" else "正在重试（$attempt）")
                    }
                    if ((song.id to options.quality) in saved) {
                        update(song.id) {
                            it.copy(stage = "已下载，跳过", result = DownloadResult.Skipped)
                        }
                        return
                    }
                    val stream = store.api.stream(song, options.quality)
                    if (epoch != store.authEpoch) throw CancellationException()
                    if ((song.id to stream.quality) in saved) {
                        update(song.id) {
                            it.copy(stage = "已下载，跳过", result = DownloadResult.Skipped)
                        }
                        return
                    }
                    val lyrics =
                        if (options.lyrics || options.tags) encodeLrc(store.lyrics(song).await())
                        else ""
                    val detailed =
                        if (options.tags) store.api.details(listOf(song.id)).firstOrNull() ?: song
                        else song
                    val tags = if (options.tags) downloadMetadata(http, detailed, lyrics) else null
                    withContext(Dispatchers.IO) {
                        download(
                            account,
                            detailed,
                            stream,
                            if (options.lyrics) lyrics else "",
                            epoch,
                            options,
                            limiter,
                            tags,
                        )
                    }
                    update(song.id) { it.copy(stage = "下载完成", result = DownloadResult.Done) }
                    revision++
                    return
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val transient =
                        (e is DownloadHttpError &&
                            (e.status in listOf(408, 429) || e.status >= 500)) ||
                            e is java.net.SocketException ||
                            e is java.net.SocketTimeoutException ||
                            e is java.net.UnknownHostException
                    if (transient && attempt < options.retries) {
                        update(song.id) { it.copy(stage = "等待重试") }
                        delay(1000L shl attempt)
                        continue
                    }
                    update(song.id) {
                        it.copy(
                            stage = "下载失败",
                            result = DownloadResult.Failed,
                            error = errorText(e),
                        )
                    }
                    if (e is PrivateQuotaError) {
                        stopReason = errorText(e)
                        workers.filterKeys { it != song.id }.values.forEach { it.cancel() }
                    }
                    return
                }
            }
        } finally {
            update(song.id) {
                if (it.result == null) it.copy(stage = "已取消", result = DownloadResult.Cancelled)
                else it
            }
        }
    }

    private fun reserve(id: Long, bytes: Long, options: DownloadOptions) {
        if (options.tree.isNotEmpty()) return
        synchronized(quotaLock) {
            val other = reservations.values.sum() - (reservations[id] ?: 0L)
            if (bytes > options.limit - privateBase - other) throw PrivateQuotaError()
            reservations[id] = bytes
        }
    }

    private suspend fun download(
        account: String,
        song: Song,
        stream: Stream,
        lyrics: String,
        epoch: Int,
        options: DownloadOptions,
        limiter: DownloadLimiter,
        tags: AudioTags?,
    ) {
        val target =
            File(directory, "${accountHash(account)}-${song.id}-${stream.quality}.${stream.format}")
        val temp = File(target.path + ".part")
        val lrc = File(target.path + ".lrc.part")
        val tagged = File(temp.path + ".tags.part")
        var document: String? = null
        var lyricsDocument: String? = null
        var published = false
        try {
            var lastReport = 0L
            DownloadTransfer(http, limiter)
                .download(
                    stream.url,
                    temp,
                    options.connections,
                    { count, total, speed ->
                        reserve(song.id, maxOf(count, total), options)
                        val now = System.nanoTime()
                        if (
                            lastReport == 0L || now - lastReport >= 200_000_000L || count == total
                        ) {
                            lastReport = now
                            withContext(Dispatchers.Main) {
                                update(song.id) {
                                    it.copy(received = count, total = total, speed = speed)
                                }
                            }
                        }
                    },
                    { stage ->
                        withContext(Dispatchers.Main) { update(song.id) { it.copy(stage = stage) } }
                    },
                )
            currentCoroutineContext().ensureActive()
            if (epoch != store.authEpoch) throw CancellationException()
            if (lyrics.isNotEmpty()) lrc.writeText(lyrics)
            val audio =
                if (tags == null) temp
                else {
                    withContext(Dispatchers.Main) { update(song.id) { it.copy(stage = "正在写入标签") } }
                    writeAudioTags(temp, stream.format, tags)
                }
            reserve(song.id, audio.length(), options)
            val tree = options.tree
            withContext(Dispatchers.Main) { update(song.id) { it.copy(stage = "正在保存文件") } }
            val meta =
                json(
                    "id" to song.id,
                    "name" to song.name,
                    "dt" to song.duration,
                    "ar" to org.json.JSONArray(song.artists),
                    "al" to song.album,
                )
            fileMutation.withLock {
                currentCoroutineContext().ensureActive()
                if (epoch != store.authEpoch) throw CancellationException()
                if (tree.isNotEmpty()) {
                    val name =
                        "${song.name} - ${song.artist} [${song.id}-${stream.quality}]"
                            .replace(Regex("[\\x00-\\x1f/\\\\]"), "_")
                            .take(110)
                    document =
                        writeDocument(
                            tree,
                            "$name.${stream.format}",
                            audio,
                            if (stream.format == "flac") "audio/flac" else "audio/mpeg",
                        )
                    currentCoroutineContext().ensureActive()
                    if (lrc.exists())
                        lyricsDocument = writeDocument(tree, "$name.lrc", lrc, "text/plain")
                    meta.put(
                        "download",
                        json(
                            "uri" to document,
                            "lyricsUri" to lyricsDocument,
                            "bytes" to audio.length(),
                            "date" to java.util.Date().toString(),
                        ),
                    )
                } else {
                    if (target.exists() || !audio.renameTo(target)) throw MusicError("无法保存下载文件")
                    published = true
                    if (
                        lrc.exists() &&
                            !lrc.renameTo(File(target.path.substringBeforeLast('.') + ".lrc"))
                    )
                        throw MusicError("歌词保存失败")
                }
                currentCoroutineContext().ensureActive()
                if (epoch != store.authEpoch) throw CancellationException()
                val metadata = AtomicFile(File(target.path + ".json"))
                val out = metadata.startWrite()
                try {
                    out.write(meta.toString().toByteArray())
                    metadata.finishWrite(out)
                    if (tree.isEmpty())
                        synchronized(quotaLock) {
                            privateBase += target.length()
                            reservations.remove(song.id)
                        }
                } catch (e: Exception) {
                    metadata.failWrite(out)
                    throw e
                }
            }
        } catch (e: Exception) {
            document?.let { runCatching { deleteDocument(it) } }
            lyricsDocument?.let { runCatching { deleteDocument(it) } }
            if (published) {
                target.delete()
                File(target.path.substringBeforeLast('.') + ".lrc").delete()
            }
            throw e
        } finally {
            synchronized(quotaLock) { reservations.remove(song.id) }
            temp.delete()
            tagged.delete()
            lrc.delete()
        }
    }

    private suspend fun writeDocument(
        tree: String,
        name: String,
        file: File,
        mime: String,
    ): String {
        val uri = checkedUri(tree)
        val parent =
            DocumentsContract.buildDocumentUriUsingTree(
                uri,
                DocumentsContract.getTreeDocumentId(uri),
            )
        val document =
            DocumentsContract.createDocument(
                context.contentResolver,
                parent,
                mime,
                "$name.redmusic.part",
            ) ?: throw MusicError("无法创建下载文件")
        try {
            val output =
                context.contentResolver.openOutputStream(document, "w")
                    ?: throw MusicError("无法写入下载文件")
            output.use { out ->
                file.inputStream().use { input ->
                    val buffer = ByteArray(65536)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                    }
                }
            }
            currentCoroutineContext().ensureActive()
            return (DocumentsContract.renameDocument(context.contentResolver, document, name)
                    ?: throw MusicError("文件提供者不支持安全保存"))
                .toString()
        } catch (e: Exception) {
            runCatching { DocumentsContract.deleteDocument(context.contentResolver, document) }
            throw e
        }
    }

    private fun deleteDocument(uri: String) {
        if (!DocumentsContract.deleteDocument(context.contentResolver, checkedUri(uri)))
            throw MusicError("文件删除失败")
    }

    suspend fun remove(account: String, entry: Download) =
        withContext(Dispatchers.IO) {
            fileMutation.withLock {
                if (account != account()) throw MusicError("账号已切换，请刷新")
                if (running) throw MusicError("请先等待下载结束或取消下载")
                val expected =
                    entries(account, false).firstOrNull {
                        it.metadata == entry.metadata && it.uri == entry.uri
                    } ?: throw MusicError("下载记录已变化，请刷新")
                val meta = runCatching { JSONObject(expected.metadata.readText()) }.getOrNull()
                if (Uri.parse(entry.uri).scheme == "content") {
                    deleteDocument(entry.uri)
                    meta
                        ?.obj("download")
                        ?.str("lyricsUri")
                        ?.takeIf { it.isNotEmpty() }
                        ?.let { deleteDocument(it) }
                } else {
                    val file = File(Uri.parse(entry.uri).path!!).canonicalFile
                    require(
                        listOf(directory.canonicalFile, legacy.canonicalFile).any {
                            file.parentFile == it
                        }
                    )
                    if (file.exists() && !file.delete()) throw MusicError("下载删除失败")
                    File(file.path.substringBeforeLast('.') + ".lrc").delete()
                }
                expected.metadata.delete()
                withContext(Dispatchers.Main) { revision++ }
            }
        }
}
