package com.red.music

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException

@Composable
fun BatchDownload(title: String, load: suspend () -> List<Song>) {
    val store = LocalMusic.current
    val navigate = LocalNavigate.current
    PageActions("批量下载") {}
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
    val density = LocalDensity.current
    val bottomSpace = LocalBottomSpace.current
    val topSpace = LocalTopSpace.current
    var footerHeight by remember { mutableIntStateOf(0) }
    val list = songs
    Box(Modifier.fillMaxSize()) {
        when {
            error.isNotEmpty() ->
                Box(Modifier.padding(top = topSpace)) { ErrorOrEmpty(error) { retry++ } }
            list == null ->
                Column(
                    Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    CircularProgressIndicator()
                    Text("正在读取完整歌单…", Modifier.padding(top = 16.dp))
                }
            list.isEmpty() -> Box(Modifier.padding(top = topSpace)) { EmptyPanel("歌单里没有可下载的歌曲") }
            else -> {
                val count = selected.size
                val active = store.downloads.running
                val quality = store.string("downloadQuality", store.string("quality", "standard"))
                LazyColumn(
                    Modifier.align(Alignment.TopCenter).widthIn(max = 680.dp).fillMaxSize(),
                    contentPadding =
                        PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = topSpace + 16.dp,
                            bottom = bottomSpace + with(density) { footerHeight.toDp() } + 12.dp,
                        ),
                ) {
                    item {
                        Text(
                            title,
                            style = MaterialTheme.typography.headlineSmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(12.dp))
                        SectionCard {
                            val summary =
                                listOfNotNull(
                                        fullQualityName(quality),
                                        "写入标签".takeIf { store.bool("downloadTags") },
                                        "保存 LRC".takeIf { store.bool("downloadLyrics") },
                                    )
                                    .joinToString(" · ")
                            PreferenceRow("下载设置", summary, Icons.Rounded.Tune) {
                                navigate(Route("downloadSettings", "下载设置"))
                            }
                            SectionDivider()
                            val privateDirectory = store.string("downloadTree").isEmpty()
                            val limitMb = store.int("cacheLimitMb", 256)
                            val limit =
                                if (limitMb < 1024) "$limitMb MB" else "${limitMb / 1024} GB"
                            PreferenceRow(
                                if (privateDirectory) "私有目录" else "公有目录",
                                if (privateDirectory) "上限 $limit" else "仅受实际可用空间限制",
                                Icons.Outlined.Storage,
                            ) {
                                navigate(Route("storageSettings", "存储设置"))
                            }
                        }
                        Spacer(Modifier.height(20.dp))
                        SectionHeading("选择歌曲")
                        val all =
                            when (count) {
                                list.size -> ToggleableState.On
                                0 -> ToggleableState.Off
                                else -> ToggleableState.Indeterminate
                            }
                        val toggle = musicClick {
                            selected.clear()
                            if (all != ToggleableState.On) list.forEach { selected[it.id] = true }
                        }
                        SectionCard(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)) {
                            OriginalListItem(
                                modifier =
                                    Modifier.triStateToggleable(
                                        all,
                                        role = Role.Checkbox,
                                        onClick = toggle,
                                    ),
                                headlineContent = { Text("全选") },
                                supportingContent = { Text("已选 $count / ${list.size} 首") },
                                trailingContent = { TriStateCheckbox(all, onClick = null) },
                            )
                        }
                    }
                    itemsIndexed(list, key = { _, song -> song.id }) { index, song ->
                        val checked = selected.containsKey(song.id)
                        SectionCard(
                            if (index == list.lastIndex)
                                RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp)
                            else RectangleShape
                        ) {
                            SectionDivider(16.dp, 16.dp)
                            OriginalListItem(
                                modifier =
                                    Modifier.toggleable(
                                        checked,
                                        role = Role.Checkbox,
                                        onValueChange =
                                            musicChange { chosen ->
                                                if (chosen) selected[song.id] = true
                                                else selected.remove(song.id)
                                            },
                                    ),
                                headlineContent = {
                                    Text(song.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                },
                                supportingContent = {
                                    Text(
                                        song.artist,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                trailingContent = { Checkbox(checked, onCheckedChange = null) },
                            )
                        }
                    }
                }
                FeedbackButton(
                    modifier =
                        Modifier.align(Alignment.BottomCenter)
                            .padding(bottom = bottomSpace)
                            .onSizeChanged { footerHeight = it.height }
                            .widthIn(max = 680.dp)
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                            .heightIn(min = 48.dp),
                    enabled = count > 0 && !active && epoch == store.authEpoch,
                    onClick = {
                        if (
                            epoch == store.authEpoch &&
                                store.downloads.save(
                                    list.filter { selected.containsKey(it.id) },
                                    quality,
                                )
                        ) {
                            navigate(Route("downloads", "下载歌曲"))
                        }
                    },
                ) {
                    Icon(Icons.Rounded.Download, null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (active) "已有下载任务进行中" else "下载所选 $count 首")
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
