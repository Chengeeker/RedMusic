package com.red.music

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.compose.runtime.*
import androidx.media3.common.*
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.*
import org.json.JSONArray

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlaybackService : MediaSessionService() {
    lateinit var engine: ExoPlayer
    private lateinit var mediaSession: MediaSession
    private lateinit var store: MusicStore
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    var queue by mutableStateOf(emptyList<Song>())
        private set

    var index by mutableIntStateOf(-1)
        private set

    var playing by mutableStateOf(false)
        private set

    var loading by mutableStateOf(false)
        private set

    var requestedPlay by mutableStateOf(false)
        private set

    var position by mutableLongStateOf(0)
        private set

    var duration by mutableLongStateOf(0)
        private set

    var error by mutableStateOf("")
        private set

    var localPlayback by mutableStateOf(false)
        private set

    var actualQuality by mutableStateOf("")
        private set

    var shuffle by mutableStateOf(false)
        private set

    var repeat by mutableIntStateOf(0)
        private set

    var speed by mutableFloatStateOf(1f)
        private set

    val current
        get() = queue.getOrNull(index)

    private var generation = 0
    private var resolving: Job? = null
    private var resumption: SettableFuture<MediaSession.MediaItemsWithStartPosition>? = null
    private var randomNext: Int? = null
    private val shuffleCommand = SessionCommand("com.red.music.shuffle", Bundle.EMPTY)
    private val repeatCommand = SessionCommand("com.red.music.repeat", Bundle.EMPTY)

    override fun onCreate() {
        super.onCreate()
        store = (application as MusicApp).store
        val http =
            DefaultHttpDataSource.Factory()
                .setUserAgent("RedMusic/2")
                .setAllowCrossProtocolRedirects(false)
        engine =
            ExoPlayer.Builder(this)
                .setMediaSourceFactory(
                    DefaultMediaSourceFactory(DefaultDataSource.Factory(this, http))
                )
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                        .build(),
                    true,
                )
                .setHandleAudioBecomingNoisy(true)
                .setWakeMode(C.WAKE_MODE_LOCAL)
                .build()
        val pending =
            PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        // Forward system transport to the same queue and generation guard used by the UI.
        val forwarding =
            object : ForwardingPlayer(engine) {
                override fun play() {
                    requestedPlay = true
                    if (engine.mediaItemCount == 0 && index >= 0) select(index, position)
                    else engine.play()
                }

                override fun pause() {
                    resumption?.cancel(false)
                    requestedPlay = false
                    engine.pause()
                }

                override fun stop() {
                    stopPlayback()
                }

                override fun seekToNextMediaItem() = next()

                override fun seekToNext() = next()

                override fun seekToPreviousMediaItem() = previous()

                override fun seekToPrevious() = previous()

                override fun hasNextMediaItem() = queue.isNotEmpty()

                override fun hasPreviousMediaItem() = queue.isNotEmpty()

                override fun isCommandAvailable(command: Int) =
                    getAvailableCommands().contains(command)

                override fun getAvailableCommands() =
                    super.getAvailableCommands()
                        .buildUpon()
                        .add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                        .add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                        .add(Player.COMMAND_SEEK_TO_NEXT)
                        .add(Player.COMMAND_SEEK_TO_PREVIOUS)
                        .build()

                override fun setShuffleModeEnabled(enabled: Boolean) {
                    updateShuffle(enabled)
                }

                override fun getShuffleModeEnabled() = shuffle

                override fun setRepeatMode(mode: Int) {
                    updateRepeat(mode)
                }

                override fun getRepeatMode() = repeat
            }
        mediaSession =
            MediaSession.Builder(this, forwarding)
                .setBitmapLoader(androidx.media3.datasource.DataSourceBitmapLoader(this, 1024))
                .setSessionActivity(pending)
                .setCallback(
                    object : MediaSession.Callback {
                        override fun onPlaybackResumption(
                            session: MediaSession,
                            controller: MediaSession.ControllerInfo,
                            isForPlayback: Boolean,
                        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> =
                            resumePlayback(isForPlayback)

                        override fun onConnect(
                            session: MediaSession,
                            controller: MediaSession.ControllerInfo,
                        ): MediaSession.ConnectionResult {
                            if (!controller.isTrusted && controller.packageName != packageName)
                                return MediaSession.ConnectionResult.reject()
                            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                                .setAvailableSessionCommands(
                                    MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS
                                        .buildUpon()
                                        .add(shuffleCommand)
                                        .add(repeatCommand)
                                        .build()
                                )
                                .setMediaButtonPreferences(modeButtons())
                                .build()
                        }

                        override fun onCustomCommand(
                            session: MediaSession,
                            controller: MediaSession.ControllerInfo,
                            command: SessionCommand,
                            args: Bundle,
                        ): com.google.common.util.concurrent.ListenableFuture<SessionResult> {
                            when (command.customAction) {
                                shuffleCommand.customAction -> updateShuffle(!shuffle)
                                repeatCommand.customAction ->
                                    updateRepeat(
                                        when (repeat) {
                                            0 -> 2
                                            2 -> 1
                                            else -> 0
                                        }
                                    )
                                else ->
                                    return Futures.immediateFuture(
                                        SessionResult(
                                            androidx.media3.session.SessionError.ERROR_NOT_SUPPORTED
                                        )
                                    )
                            }
                            return Futures.immediateFuture(
                                SessionResult(SessionResult.RESULT_SUCCESS)
                            )
                        }
                    }
                )
                .build()
        setMediaNotificationProvider(
            object : DefaultMediaNotificationProvider(this) {
                    override fun getMediaButtons(
                        session: MediaSession,
                        commands: Player.Commands,
                        custom: ImmutableList<CommandButton>,
                        showPauseButton: Boolean,
                    ): ImmutableList<CommandButton> {
                        return ImmutableList.copyOf(
                            listOf(
                                CommandButton.Builder(CommandButton.ICON_PREVIOUS)
                                    .setPlayerCommand(Player.COMMAND_SEEK_TO_PREVIOUS)
                                    .setDisplayName("上一首")
                                    .setIconResId(R.drawable.ic_media_skip_previous)
                                    .build(),
                                CommandButton.Builder(
                                        if (showPauseButton) CommandButton.ICON_PAUSE
                                        else CommandButton.ICON_PLAY
                                    )
                                    .setPlayerCommand(Player.COMMAND_PLAY_PAUSE)
                                    .setDisplayName(if (showPauseButton) "暂停" else "播放")
                                    .setIconResId(
                                        if (showPauseButton) R.drawable.ic_media_pause
                                        else R.drawable.ic_media_play_arrow
                                    )
                                    .build(),
                                CommandButton.Builder(CommandButton.ICON_NEXT)
                                    .setPlayerCommand(Player.COMMAND_SEEK_TO_NEXT)
                                    .setDisplayName("下一首")
                                    .setIconResId(R.drawable.ic_media_skip_next)
                                    .build(),
                            ) + modeButtons()
                        )
                    }
                }
                .apply { setSmallIcon(R.drawable.ic_stat_music) }
        )
        engine.addListener(
            object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    playing = isPlaying
                }

                override fun onPlaybackStateChanged(state: Int) {
                    loading = state == Player.STATE_BUFFERING
                    if (state == Player.STATE_ENDED) {
                        if (repeat == Player.REPEAT_MODE_ONE) seekAndPlay(0)
                        else next(automatic = true)
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    loading = false
                    this@PlaybackService.error = "播放失败，请重试或切换音质"
                }
            }
        )
        restore()
        refreshModeButtons()
        store.player = this
        scope.launch {
            while (isActive) {
                if (engine.mediaItemCount > 0) position = engine.currentPosition.coerceAtLeast(0)
                duration = engine.duration.takeIf { it > 0 } ?: current?.duration ?: 0
                delay(500)
            }
        }
        scope.launch {
            while (isActive) {
                delay(15000)
                if (playing) store.set("position", position)
            }
        }
    }

    fun restore() {
        queue =
            runCatching {
                    JSONArray(store.string("queue", "[]")).objects().map(::Song).filter { it.valid }
                }
                .getOrDefault(emptyList())
        index = store.int("queueIndex", 0).coerceIn(-1, (queue.size - 1).coerceAtLeast(-1))
        position = store.prefs.optLong("position")
        shuffle = store.bool("shuffle")
        repeat = store.int("repeat").coerceIn(0, 2)
        if (::mediaSession.isInitialized) refreshModeButtons()
    }

    fun persist() {
        store.replace(
            org.json
                .JSONObject(store.prefs.toString())
                .put("queue", JSONArray(queue.map { it.raw }).toString())
                .put("queueIndex", index)
                .put("position", position)
                .put("shuffle", shuffle)
                .put("repeat", repeat)
        )
    }

    fun play(songs: List<Song>, at: Int = 0) {
        queue = songs.filter { it.valid }
        if (queue.isEmpty()) return
        select(at.coerceIn(queue.indices))
    }

    fun playDownloaded(entry: Download) {
        queue = listOf(entry.song)
        select(0, download = entry)
    }

    fun enqueue(song: Song) {
        if (!song.valid) return
        queue = queue + song
        if (index < 0) index = 0
        persist()
        store.message = "已加入播放队列"
    }

    fun select(at: Int, start: Long = 0, autoPlay: Boolean = true, download: Download? = null) {
        if (at !in queue.indices) return
        resumption?.cancel(false)
        resolving?.cancel()
        val token = ++generation
        index = at
        randomNext = null
        engine.stop()
        engine.clearMediaItems()
        position = start
        localPlayback = false
        error = ""
        loading = true
        requestedPlay = autoPlay
        persist()
        val song = queue[at]
        resolving =
            scope.launch {
                try {
                    val item = resolveItem(song, download, token)
                    engine.setMediaItem(item, start)
                    engine.prepare()
                    engine.playWhenReady = requestedPlay
                    val history =
                        runCatching {
                                JSONArray(store.string("history", "[]")).objects().map(::Song)
                            }
                            .getOrDefault(emptyList())
                    store.set(
                        "history",
                        JSONArray(
                                (listOf(song) + history.filter { it.id != song.id }).take(100).map {
                                    it.raw
                                }
                            )
                            .toString(),
                    )
                    persist()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (token == generation) {
                        loading = false
                        error = errorText(e)
                    }
                }
            }
    }

    private fun metadataItem(song: Song): MediaItem.Builder =
        MediaItem.Builder()
            .setMediaId(song.id.toString())
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(song.name)
                    .setArtist(song.artist)
                    .setArtworkUri(song.cover.takeIf { it.isNotEmpty() }?.let(Uri::parse))
                    .build()
            )

    private suspend fun resolveItem(song: Song, download: Download?, token: Int): MediaItem {
        store.initialization.join()
        currentCoroutineContext().ensureActive()
        val account = store.session?.id?.toString() ?: "anonymous"
        val local =
            withContext(Dispatchers.IO) {
                if (download != null)
                    store.downloads.entries(account).firstOrNull {
                        it.metadata == download.metadata && it.uri == download.uri
                    } ?: throw MusicError("下载文件已不可用，请刷新")
                else store.downloads.find(account, song.id)
            }
        val stream =
            if (local == null) store.api.stream(song, store.string("quality", "standard")) else null
        if (token != generation) throw CancellationException()
        localPlayback = local != null
        actualQuality = stream?.quality ?: local!!.quality
        return metadataItem(song).setUri(stream?.url ?: local!!.uri).build()
    }

    internal fun resumePlayback(
        forPlayback: Boolean
    ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
        val song = current ?: return Futures.immediateFailedFuture(MusicError("播放队列为空"))
        if (!forPlayback)
            return Futures.immediateFuture(
                MediaSession.MediaItemsWithStartPosition(
                    listOf(metadataItem(song).build()),
                    0,
                    position,
                )
            )
        resolving?.cancel()
        resumption?.cancel(false)
        val token = ++generation
        val start = position
        val future = SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()
        resumption = future
        resolving =
            scope.launch {
                try {
                    val item = resolveItem(song, null, token)
                    future.set(MediaSession.MediaItemsWithStartPosition(listOf(item), 0, start))
                } catch (e: Exception) {
                    future.setException(e)
                    if (e is CancellationException) throw e
                } finally {
                    if (resumption === future) resumption = null
                }
            }
        future.addListener(
            {
                if (future.isCancelled)
                    scope.launch {
                        if (resumption === future) {
                            generation++
                            resolving?.cancel()
                        }
                    }
            },
            com.google.common.util.concurrent.MoreExecutors.directExecutor(),
        )
        return future
    }

    fun targetNext(): Int {
        if (queue.isEmpty()) return -1
        if (shuffle && queue.size > 1)
            return randomNext
                ?: queue.indices.filter { it != index }.random().also { randomNext = it }
        return (index + 1) % queue.size
    }

    fun next(automatic: Boolean = false) {
        if (queue.isEmpty()) return
        if (automatic && !shuffle && index == queue.lastIndex && repeat == 0) {
            engine.pause()
            return
        }
        select(targetNext())
    }

    fun previous() {
        if (queue.isNotEmpty()) select((index - 1 + queue.size) % queue.size)
    }

    fun toggle() {
        if (loading && resolving?.isActive == true) {
            requestedPlay = !requestedPlay
            return
        }
        if (engine.mediaItemCount == 0) {
            if (index >= 0) select(index, position)
        } else if (engine.playWhenReady) {
            requestedPlay = false
            engine.pause()
            persist()
        } else {
            requestedPlay = true
            engine.play()
        }
    }

    fun seek(value: Long) {
        engine.seekTo(value.coerceIn(0, duration.coerceAtLeast(0)))
        position = value
    }

    private fun seekAndPlay(value: Long) {
        engine.seekTo(value)
        engine.play()
    }

    private fun modeButtons() =
        listOf(
            CommandButton.Builder(
                    if (shuffle) CommandButton.ICON_SHUFFLE_ON else CommandButton.ICON_SHUFFLE_OFF
                )
                .setSessionCommand(shuffleCommand)
                .setDisplayName(if (shuffle) "关闭随机播放" else "随机播放")
                .setIconResId(
                    if (shuffle) R.drawable.ic_media_shuffle_on else R.drawable.ic_media_shuffle
                )
                .setSlots(CommandButton.SLOT_BACK_SECONDARY)
                .build(),
            CommandButton.Builder(
                    when (repeat) {
                        1 -> CommandButton.ICON_REPEAT_ONE
                        2 -> CommandButton.ICON_REPEAT_ALL
                        else -> CommandButton.ICON_REPEAT_OFF
                    }
                )
                .setSessionCommand(repeatCommand)
                .setDisplayName(
                    when (repeat) {
                        1 -> "单曲循环"
                        2 -> "列表循环"
                        else -> "顺序播放"
                    }
                )
                .setIconResId(
                    when (repeat) {
                        1 -> R.drawable.ic_media_repeat_one_on
                        2 -> R.drawable.ic_media_repeat_on
                        else -> R.drawable.ic_media_repeat
                    }
                )
                .setSlots(CommandButton.SLOT_FORWARD_SECONDARY)
                .build(),
        )

    private fun refreshModeButtons() {
        mediaSession.setMediaButtonPreferences(modeButtons())
        mediaSession.setCustomLayout(modeButtons())
    }

    fun updateShuffle(value: Boolean) {
        shuffle = value
        randomNext = null
        refreshModeButtons()
        persist()
    }

    fun updateRepeat(value: Int) {
        repeat = value.coerceIn(0, 2)
        refreshModeButtons()
        persist()
    }

    fun updateSpeed(value: Float) {
        speed = value.coerceIn(.5f, 2f)
        engine.setPlaybackSpeed(speed)
    }

    fun remove(at: Int) {
        if (at !in queue.indices) return
        val remaining = queue.toMutableList().apply { removeAt(at) }
        if (remaining.isEmpty()) {
            clear()
            return
        }
        queue = remaining
        randomNext = null
        if (at == index) select(at.coerceAtMost(queue.lastIndex))
        else {
            if (at < index) index--
            persist()
        }
    }

    fun stopPlayback() {
        resumption?.cancel(false)
        generation++
        resolving?.cancel()
        requestedPlay = false
        engine.stop()
        engine.clearMediaItems()
        loading = false
        playing = false
        localPlayback = false
        error = ""
        persist()
    }

    fun clear() {
        stopPlayback()
        queue = emptyList()
        index = -1
        position = 0
        persist()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!engine.playWhenReady) stopSelf()
    }

    override fun onDestroy() {
        persist()
        scope.cancel()
        engine.release()
        mediaSession.release()
        store.player = null
        super.onDestroy()
    }
}
