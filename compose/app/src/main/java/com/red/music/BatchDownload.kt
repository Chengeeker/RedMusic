package com.red.music

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException

@Composable
fun BatchDownload(onClose: () -> Unit, load: suspend () -> List<Song>) {
    val store = LocalMusic.current
    val navigate = LocalNavigate.current
    val epoch = remember { store.authEpoch }
    var songs by remember { mutableStateOf<List<Song>?>(null) }
    var error by remember { mutableStateOf("") }
    var retry by remember { mutableIntStateOf(0) }
    val selected = remember { mutableStateMapOf<Long, Boolean>() }
    LaunchedEffect(retry) {
        error = ""
        try {
            val loaded = load()
            if (epoch != store.authEpoch) return@LaunchedEffect
            songs = loaded.also { list -> list.forEach { selected[it.id] = true } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = errorText(e)
        }
    }
    OriginalBottomSheet(onClose, maxHeightFraction = .85f) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.78f).padding(horizontal = 16.dp)) {
            Text("批量下载", style = MaterialTheme.typography.titleLarge)
            val list = songs
            when {
                error.isNotEmpty() -> ErrorOrEmpty(error) { retry++ }
                list == null -> CircularProgressIndicator(Modifier.padding(16.dp))
                list.isEmpty() -> EmptyPanel("这里还没有歌曲")
                else -> {
                    val count = selected.values.count { it }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FeedbackTextButton({
                            list.forEach { selected[it.id] = count != list.size }
                        }) {
                            Text(if (count == list.size) "清空选择" else "全选")
                        }
                        FeedbackTextButton({
                            onClose()
                            navigate(Route("downloadSettings", "下载设置"))
                        }) {
                            Text("下载设置")
                        }
                    }
                    LazyColumn(Modifier.weight(1f)) {
                        items(list, key = Song::id) { song ->
                            OriginalListItem(
                                modifier =
                                    Modifier.musicClickable {
                                        selected[song.id] = selected[song.id] != true
                                    },
                                headlineContent = { Text(song.name) },
                                supportingContent = { Text(song.artist) },
                                leadingContent = {
                                    Checkbox(selected[song.id] == true, onCheckedChange = null)
                                },
                            )
                        }
                    }
                    FeedbackButton(
                        enabled = count > 0 && !store.downloads.running,
                        onClick = {
                            val quality =
                                store.string("downloadQuality", store.string("quality", "standard"))
                            if (
                                epoch == store.authEpoch &&
                                    store.downloads.save(
                                        list.filter { selected[it.id] == true },
                                        quality,
                                    )
                            ) {
                                onClose()
                                navigate(Route("downloads", "下载歌曲"))
                            }
                        },
                    ) {
                        Text("下载所选（$count）")
                    }
                }
            }
        }
    }
}

@Composable
fun DownloadQueueSummary(downloads: Downloads) {
    val tasks = downloads.taskIds.mapNotNull(downloads::task)
    val done = tasks.count { it.result == DownloadResult.Done }
    val skipped = tasks.count { it.result == DownloadResult.Skipped }
    val failed = tasks.count { it.result == DownloadResult.Failed }
    val cancelled = tasks.count { it.result == DownloadResult.Cancelled }
    SectionCard {
        Text("下载任务 · 完成 $done / 跳过 $skipped / 失败 $failed / 取消 $cancelled", Modifier.padding(16.dp))
        downloads.stopReason?.let {
            Text(it, Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error)
        }
        if (downloads.running)
            FeedbackTextButton(downloads::cancel, enabled = !downloads.cancelling) {
                Text(if (downloads.cancelling) "正在取消…" else "取消全部")
            }
        else if (failed + cancelled > 0) FeedbackTextButton(downloads::retry) { Text("重试未完成") }
    }
}

@Composable
fun DownloadTaskRow(downloads: Downloads, task: DownloadTask) {
    OriginalListItem(
        headlineContent = { Text(task.song.name) },
        supportingContent = {
            Column {
                Text(task.error ?: task.stage)
                if (task.result == null && task.received > 0) {
                    Text("${downloadSize(task.received)} · ${(task.speed / 1024).toInt()} KB/s")
                    task.fraction?.let { value ->
                        LinearProgressIndicator(
                            progress = { value },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        },
        trailingContent =
            if (task.result == null) {
                { ActionIcon("取消下载", Icons.Rounded.Close) { downloads.cancel(task.song.id) } }
            } else null,
    )
}
