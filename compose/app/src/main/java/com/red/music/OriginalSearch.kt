@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.red.music

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.nestedscroll.*
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.distinctUntilChanged

@Composable
fun Search() {
    val store = LocalMusic.current
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val dismissKeyboardOnDrag =
        remember(focus, keyboard) {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    if (source == NestedScrollSource.UserInput && available.y != 0f) {
                        focus.clearFocus()
                        keyboard?.hide()
                    }
                    return Offset.Zero
                }
            }
        }
    var query by rememberSaveable { mutableStateOf("") }
    var submitted by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableIntStateOf(0) }
    var suggestions by remember { mutableStateOf(emptyList<String>()) }
    var page by remember { mutableStateOf(Page(emptyList(), 0, false)) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var offset by remember { mutableIntStateOf(0) }
    var retry by remember { mutableIntStateOf(0) }
    val active = LocalPageActive.current
    val listState = rememberLazyListState()
    fun submit(value: String = query) {
        query = value
        submitted = value.trim()
        offset = 0
        page = Page(emptyList(), 0, false)
        suggestions = emptyList()
        retry++
        focus.clearFocus()
    }
    LaunchedEffect(query, submitted) {
        if (query == submitted) {
            suggestions = emptyList()
            return@LaunchedEffect
        }
        delay(250)
        suggestions =
            try {
                store.api.suggestions(query)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                emptyList()
            }
    }
    LaunchedEffect(submitted, kind, offset, retry) {
        if (submitted.isBlank()) {
            loading = false
            return@LaunchedEffect
        }
        loading = true
        error = ""
        try {
            val next = store.api.search(submitted, kind, offset)
            val previous = if (offset == 0) emptyList() else page.entries
            val seen = previous.map { it.optLong("id") }.toSet()
            val fresh = next.entries.filter { it.optLong("id") !in seen }
            val advanced = next.next > offset && (offset == 0 || fresh.isNotEmpty())
            page =
                next.copy(
                    entries = (previous + fresh).distinctBy { it.optLong("id") },
                    more = next.more && advanced,
                )
            if (next.more && !advanced) error = "服务端搜索分页未前进，请重新搜索"
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            error = errorText(e)
        }
        loading = false
    }
    LaunchedEffect(active, page.next, page.more, loading, error) {
        if (!active || !page.more || loading || error.isNotEmpty()) return@LaunchedEffect
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .distinctUntilChanged()
            .collect { last ->
                if (last >= listState.layoutInfo.totalItemsCount - 5) offset = page.next
            }
    }
    LazyColumn(
        modifier = Modifier.nestedScroll(dismissKeyboardOnDrag),
        state = listState,
        contentPadding =
            PaddingValues(top = LocalTopSpace.current, bottom = LocalBottomSpace.current),
    ) {
        item {
            Column(Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 12.dp)) {
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = originalSearchColor(MaterialTheme.colorScheme),
                ) {
                    Row(
                        Modifier.fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .padding(start = 8.dp, end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Search, null)
                        Spacer(Modifier.width(8.dp))
                        BasicTextField(
                            query,
                            { query = it },
                            Modifier.weight(1f),
                            singleLine = true,
                            textStyle =
                                MaterialTheme.typography.bodyLarge.copy(
                                    color = MaterialTheme.colorScheme.onSurface
                                ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { submit() }),
                            decorationBox = { inner ->
                                Box {
                                    if (query.isEmpty())
                                        Text(
                                            "歌曲、歌手、专辑、歌单",
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    inner()
                                }
                            },
                        )
                        ActionIcon("开始搜索", Icons.Rounded.ArrowForward) { submit() }
                    }
                }
                Spacer(Modifier.height(16.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("歌曲", "歌手", "专辑", "歌单").forEachIndexed { i, label ->
                        OriginalChoiceChip(
                            kind == i,
                            {
                                kind = i
                                if (submitted.isNotEmpty()) submit()
                            },
                            label = { Text(label) },
                        )
                    }
                }
                if (submitted.isNotEmpty())
                    Text(
                        "“$submitted” · 共 ${page.total} 项",
                        Modifier.padding(top = 16.dp),
                        style =
                            MaterialTheme.typography.bodySmall.copy(
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            ),
                    )
            }
        }
        if (suggestions.isNotEmpty())
            items(suggestions) { value ->
                Entry(value, icon = Icons.Rounded.Search) { submit(value) }
            }
        else {
            val songs = page.entries.map(::Song).filter { it.valid }
            if (kind == 0)
                itemsIndexed(songs, key = { _, s -> s.id }) { i, s -> SongRow(s, songs, i) }
            else
                items(page.entries, key = { it.optLong("id") }) {
                    EntityRow(it, listOf("song", "artist", "album", "playlist")[kind])
                }
        }
        item {
            when {
                error.isNotEmpty() -> ErrorOrEmpty(error) { retry++ }
                loading ->
                    Box(
                        Modifier.fillMaxWidth().padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                submitted.isEmpty() -> EmptyPanel("搜索你想听的音乐", Icons.Rounded.Search)
                page.entries.isEmpty() -> EmptyPanel("没有找到结果，换个关键词试试")
                page.more ->
                    FeedbackOutlinedButton(
                        onClick = { offset = page.next },
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                    ) {
                        Text("加载更多")
                    }
            }
        }
    }
}

@Composable
fun EmptyPanel(
    message: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector =
        androidx.compose.material.icons.Icons.Outlined.LibraryMusic,
) {
    Column(
        Modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(16.dp))
        Text(message, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}
