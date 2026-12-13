@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)

package com.red.music

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun SettingsHome() {
    val store = LocalMusic.current
    val navigate = LocalNavigate.current
    var logout by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(top = LocalTopSpace.current)
            .padding(horizontal = 16.dp)
            .padding(top = 36.dp, bottom = 24.dp)
    ) {
        SectionHeading("外观与交互")
        SectionCard {
            PreferenceRow("个性化", icon = Icons.Outlined.Palette) {
                navigate(Route("themeSettings", "个性化"))
            }
        }
        Spacer(Modifier.height(24.dp))
        SectionHeading("播放与歌词")
        SectionCard {
            PreferenceRow("播放设置", icon = Icons.Outlined.Headphones) {
                navigate(Route("playbackSettings", "播放设置"))
            }
            SectionDivider()
            PreferenceRow("歌词界面", icon = Icons.Outlined.Lyrics) {
                navigate(Route("lyricsSettings", "歌词界面"))
            }
            SectionDivider()
            PreferenceRow("播放通知", icon = Icons.Outlined.NotificationsNone) {
                navigate(Route("notificationSettings", "播放通知"))
            }
        }
        Spacer(Modifier.height(24.dp))
        SectionHeading("下载与存储")
        SectionCard {
            PreferenceRow("存储设置", icon = Icons.Outlined.FolderOpen) {
                navigate(Route("storageSettings", "存储设置"))
            }
            SectionDivider()
            PreferenceRow("下载歌曲", icon = Icons.Outlined.Download) {
                navigate(Route("downloads", "下载歌曲"))
            }
            SectionDivider()
            PreferenceRow("下载设置", icon = Icons.Outlined.Downloading) {
                navigate(Route("downloadSettings", "下载设置"))
            }
            SectionDivider()
            PreferenceRow("缓存管理", icon = Icons.Outlined.CleaningServices) {
                navigate(Route("cacheSettings", "缓存管理"))
            }
        }
        Spacer(Modifier.height(24.dp))
        SectionHeading("账号与备份")
        SectionCard {
            if (store.session == null)
                PreferenceRow("登录 云音乐", icon = Icons.Rounded.Login) {
                    navigate(Route("login", "登录"))
                }
            else {
                PreferenceRow(store.session!!.name, "刷新账号与登录状态", Icons.Outlined.AccountCircle) {
                    store.launch {
                        store.refreshSession()
                        store.message = "账号状态已更新"
                    }
                }
                SectionDivider()
                PreferenceRow("退出登录", icon = Icons.Rounded.Logout) { logout = true }
            }
            SectionDivider()
            PreferenceRow("WebDAV备份", icon = Icons.Outlined.CloudSync) {
                navigate(Route("webdav", "WebDAV 云端备份与恢复"))
            }
        }
        Spacer(Modifier.height(24.dp))
        SectionHeading("关于")
        SectionCard {
            OriginalListItem(
                headlineContent = {
                    Text("RedMusic", style = MaterialTheme.typography.titleMedium)
                },
                supportingContent = { Text("${BuildConfig.VERSION_NAME} · 音乐与日常") },
                leadingContent = { Icon(Icons.Rounded.MusicNote, null) },
                colors =
                    ListItemDefaults.colors(
                        containerColor = androidx.compose.ui.graphics.Color.Transparent
                    ),
            )
            SectionDivider()
            PreferenceRow(
                "开源许可",
                "MyGo CloudMusic · AGPL-3.0 / Review · MIT",
                Icons.Outlined.Description,
            ) {
                navigate(Route("licenses", "开源许可"))
            }
        }
        Text(
            "音乐版权归各权利人所有。可播放音源与音质由 云音乐账号、会员和地区权限决定。",
            Modifier.padding(horizontal = 8.dp, vertical = 24.dp),
            style =
                MaterialTheme.typography.bodySmall.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                ),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
    if (logout)
        ConfirmDialog("退出登录", "退出并停止播放，清除本机登录凭据？已下载歌曲保留，重新登录原账号后可见。", { logout = false }) {
            logout = false
            store.logout()
        }
}

@Composable
fun ChoiceRow(title: String, summary: String = "", selected: Boolean, onClick: () -> Unit) {
    OriginalListItem(
        verticalPadding = 2.dp,
        minLeadingWidth = 40.dp,
        headlineContent = {
            Text(title, style = MaterialTheme.typography.titleMedium.copy(lineHeight = 21.6.sp))
        },
        supportingContent =
            summary
                .takeIf { it.isNotEmpty() }
                ?.let {
                    {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 19.6.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
        leadingContent = { RadioButton(selected, null) },
        colors =
            ListItemDefaults.colors(
                containerColor = androidx.compose.ui.graphics.Color.Transparent
            ),
        modifier = Modifier.musicClickable(onClick = onClick),
    )
}

@Composable
fun SettingSwitch(
    title: String,
    summary: String = "",
    key: String,
    default: Boolean = false,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
) {
    val store = LocalMusic.current
    OriginalListItem(
        modifier =
            Modifier.toggleable(
                store.bool(key, default),
                interactionSource =
                    remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null,
                role = Role.Switch,
                onValueChange = musicChange { store.set(key, it) },
            ),
        headlineContent = {
            Text(
                title,
                style =
                    MaterialTheme.typography.titleMedium.copy(
                        fontSize = 16.sp,
                        lineHeight = 21.6.sp,
                    ),
            )
        },
        supportingContent =
            summary
                .takeIf { it.isNotEmpty() }
                ?.let {
                    {
                        Text(
                            it,
                            style =
                                MaterialTheme.typography.bodyMedium.copy(
                                    fontSize = 14.sp,
                                    lineHeight = 19.6.sp,
                                ),
                        )
                    }
                },
        leadingContent = { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) },
        trailingContent = { Switch(store.bool(key, default), null) },
        colors =
            ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
    )
}

@Composable
fun SettingsScreen(type: String) {
    val store = LocalMusic.current
    val navigate = LocalNavigate.current
    val context = LocalContext.current
    var notificationRevision by remember { mutableIntStateOf(0) }
    val permission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            notificationRevision++
        }
    val tree =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null)
                runCatching {
                        context.contentResolver.takePersistableUriPermission(
                            uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION or
                                Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                        )
                        val document =
                            android.provider.DocumentsContract.buildDocumentUriUsingTree(
                                uri,
                                android.provider.DocumentsContract.getTreeDocumentId(uri),
                            )
                        val name =
                            context.contentResolver
                                .query(
                                    document,
                                    arrayOf(
                                        android.provider.DocumentsContract.Document
                                            .COLUMN_DISPLAY_NAME
                                    ),
                                    null,
                                    null,
                                    null,
                                )
                                ?.use { if (it.moveToFirst()) it.getString(0) else null }
                        store.set("downloadTree", uri.toString())
                        store.set("downloadTreeLabel", name ?: "所选文件夹")
                    }
                    .onFailure { store.message = "未能取得目录读写授权，请重试" }
        }
    Column(
        Modifier.fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(top = LocalTopSpace.current)
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        when (type) {
            "themeSettings" -> {
                AppearanceModes(store.int("themeMode"), { store.set("themeMode", it) }, store.bool("pureBlack"), { store.set("pureBlack", it) })
                Spacer(Modifier.height(16.dp))
                AppearancePalette(store.bool("dynamicColor",true), { store.set("dynamicColor", it) },
                    store.int("colorIndex"), { store.set("colorIndex", it) }, themeSeeds.map { it.toLong() and 0xffffffffL }, themeNames)
                Spacer(Modifier.height(16.dp))
                FontWeightSetting(store.bool("customFontWeight"), store.int("fontWeightDelta"), "RedMusic",
                    hapticsEnabled = store.bool("haptics", true), onReset = { store.set("customFontWeight", false) },
                    onCommit = { store.set("fontWeightDelta", it); store.set("customFontWeight", true) })
                Spacer(Modifier.height(16.dp))
                FontSizeSetting(store.appTextScale) { value ->
                    try { store.set("appTextScale", value.toDouble()) } catch (_: Exception) { store.message = "设置保存失败" }
                }
                Spacer(Modifier.height(16.dp))
                AppearanceSection("底部导航") {
                    SettingSwitch("使用悬浮底栏", "居中显示悬浮式导航栏", "floatingNav", true, Icons.Rounded.Dock)
                }
                Spacer(Modifier.height(16.dp))
                AppearanceSection("显示效果") {
                    SettingSwitch(
                        "使用液态玻璃效果",
                        "用于悬浮底栏、迷你播放器和更多操作菜单",
                        "liquidGlass",
                        false,
                        Icons.Rounded.BlurOn,
                    )
                    if(store.bool("liquidGlass")) NavigationGlassChoice(store.bool("translucentNavigationGlass", false), hapticsEnabled = store.bool("haptics", true)) { store.set("translucentNavigationGlass", it) }
                }
                Spacer(Modifier.height(16.dp))
                AppearanceSection("屏幕显示") {
                    PreferenceRow(
                        "屏幕帧率设置",
                        refreshRateLabel(store.int("screenRefreshRateMode")),
                        Icons.Rounded.Speed,
                    ) {
                        navigate(Route("refreshSettings", "屏幕帧率设置"))
                    }
                }
                Spacer(Modifier.height(16.dp))
                AppearanceSection("触感与震动") {
                    SettingSwitch(
                        "触感与震动反馈",
                        summary = "按键、卡片点击、手势滑动与底栏切换的触感反馈",
                        key = "haptics",
                        default = true,
                        icon = Icons.Rounded.Vibration,
                    )
                }
            }
            "playbackSettings" -> {
                SectionHeading("默认音质")
                SectionCard {
                    listOf("standard", "exhigh", "lossless").forEach { q ->
                        ChoiceRow(
                            fullQualityName(q),
                            if (q == "standard") "匿名可用音源优先" else "需要账号及相应权限；不可用时降级",
                            store.string("quality", "standard") == q,
                        ) {
                            store.set("quality", q)
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
                SectionHeading("迷你播放器收起后恢复")
                SectionCard {
                    listOf(
                        "manual" to ("手动恢复" to "收起后保持隐藏，可点播放器占位恢复"),
                        "track" to ("切歌时恢复" to "自动播放下一首或切换歌曲时重新显示"),
                        "resume" to ("切歌或恢复播放时显示" to "切歌，或暂停后再次播放时重新显示"),
                    ).forEach { (key, copy) ->
                        ChoiceRow(copy.first, copy.second, store.string("miniPlayerRecovery", "manual") == key) {
                            store.set("miniPlayerRecovery", key)
                        }
                    }
                }
            }
            "lyricsSettings" -> LyricsOptions(store)
            "storageSettings" -> {
                Text(
                    "空间上限只计算所有账号的应用私有下载。自选文件夹不受此上限限制。下载音质、保存位置和歌词可在“下载设置”中调整。",
                    Modifier.padding(12.dp),
                )
                SectionHeading("下载空间上限")
                SectionCard {
                    listOf(128, 256, 512, 1024, 2048, 4096, 8192, 16384).forEach { mb ->
                        ChoiceRow(
                            if (mb >= 1024) "${mb / 1024} GB" else "$mb MB",
                            selected = store.int("cacheLimitMb", 256) == mb,
                        ) {
                            store.set("cacheLimitMb", mb)
                        }
                    }
                }
                Text("空间不足时暂停新增下载，不会自动删除已下载歌曲。降低上限后，已有歌曲仍保留。", Modifier.padding(16.dp))
            }
            "downloadSettings" -> {
                SectionHeading("下载音质")
                SectionCard {
                    qualities.forEach { q ->
                        ChoiceRow(
                            fullQualityName(q),
                            if (q == "standard") "" else "需要相应账号权限；不可用时降级",
                            store.string("downloadQuality", store.string("quality", "standard")) ==
                                q,
                        ) {
                            store.set("downloadQuality", q)
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
                SectionHeading("保存位置")
                SectionCard {
                    PreferenceRow(
                        "歌曲保存文件夹",
                        store.string("downloadTreeLabel", "应用专用目录"),
                        Icons.Outlined.FolderOpen,
                    ) {
                        tree.launch(null)
                    }
                    if (store.string("downloadTree").isNotEmpty())
                        PreferenceRow("恢复应用专用目录", icon = Icons.Rounded.Restore) {
                            store.set("downloadTree", "")
                            store.set("downloadTreeLabel", "")
                        }
                }
                Text(
                    if (store.string("downloadTree").isEmpty())
                        "选择文件夹时由系统授予读写权限。应用专用目录中的歌曲会随卸载删除。修改位置只影响新下载，已有歌曲仍可在下载列表中管理。"
                    else "新歌曲及歌词保存到所选文件夹，卸载后仍保留。请保持文件夹授权；修改位置只影响新下载，已有歌曲仍在原位置。",
                    Modifier.padding(16.dp),
                )
                SectionHeading("任务与速度")
                SectionCard {
                    DownloadChoice("同时下载歌曲数", "downloadConcurrent", 3, 1..5)
                    SectionDivider()
                    DownloadChoice("每首歌曲连接数", "downloadConnections", 1, listOf(1, 2, 4))
                    SectionDivider()
                    DownloadChoice("失败自动重试次数", "downloadRetries", 2, 0..3)
                    SectionDivider()
                    NumberSetting("总下载限速（KB/s，0 为不限）", "downloadSpeedKiB", 0, 0, 10240, 128)
                }
                Text("服务器支持范围请求且提供可靠版本标识时才使用分段。限速由所有音频连接共享。", Modifier.padding(16.dp))
                SectionHeading("歌词与标签")
                SectionCard {
                    SettingSwitch(
                        "同时下载 LRC 歌词",
                        "新下载包含时间标签和可用翻译；没有歌词的歌曲仅保存音频",
                        "downloadLyrics",
                        false,
                        Icons.Rounded.Lyrics,
                    )
                    SectionDivider()
                    SettingSwitch(
                        "写入音频标签",
                        "新下载的 MP3 / FLAC 保存可用封面、歌曲信息和歌词",
                        "downloadTags",
                        false,
                        Icons.Rounded.MusicNote,
                    )
                }
            }
            "notificationSettings" -> {
                val lifecycleState by
                    androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
                        .currentStateFlow
                        .collectAsState()
                val enabled =
                    remember(notificationRevision, lifecycleState) {
                        context
                            .getSystemService(NotificationManager::class.java)
                            .areNotificationsEnabled()
                    }
                SectionHeading("通知权限")
                SectionCard {
                    PreferenceRow(
                        if (enabled) "通知已开启" else "开启播放通知",
                        "播放时在通知中心显示歌曲、上一首、播放/暂停和下一首",
                        Icons.Outlined.NotificationsNone,
                    ) {
                        if (
                            Build.VERSION.SDK_INT >= 33 &&
                                context.checkSelfPermission(
                                    Manifest.permission.POST_NOTIFICATIONS
                                ) != PackageManager.PERMISSION_GRANTED
                        )
                            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        else
                            context.startActivity(
                                Intent(
                                        if (Build.VERSION.SDK_INT >= 26)
                                            Settings.ACTION_APP_NOTIFICATION_SETTINGS
                                        else Settings.ACTION_APPLICATION_DETAILS_SETTINGS
                                    )
                                    .apply {
                                        if (Build.VERSION.SDK_INT >= 26)
                                            putExtra(
                                                Settings.EXTRA_APP_PACKAGE,
                                                context.packageName,
                                            )
                                        else data = Uri.parse("package:${context.packageName}")
                                    }
                            )
                    }
                }
            }
            "cacheSettings" -> {
                var bytes by remember { mutableLongStateOf(0) }
                var coverBytes by remember {
                    mutableLongStateOf(
                        (coil.Coil.imageLoader(context).memoryCache?.size ?: 0).toLong()
                    )
                }
                LaunchedEffect(store.downloads.revision) {
                    bytes = withContext(Dispatchers.IO) { store.downloads.totalBytes() }
                }
                SectionCard {
                    PreferenceRow(
                        "下载歌曲",
                        "%.1f MB".format(bytes / 1048576.0),
                        Icons.Rounded.MusicNote,
                    ) {
                        navigate(Route("downloads", "下载歌曲"))
                    }
                }
                Spacer(Modifier.height(16.dp))
                SectionCard {
                    PreferenceRow(
                        "封面内存缓存",
                        "%.1f MB".format(coverBytes / 1048576.0),
                        Icons.Rounded.Image,
                    ) {
                        coil.Coil.imageLoader(context).memoryCache?.clear()
                        coverBytes =
                            (coil.Coil.imageLoader(context).memoryCache?.size ?: 0).toLong()
                        store.message = "封面内存缓存已清理"
                    }
                }
            }
            "refreshSettings" -> {
                Text("仅列出设备报告支持的显示模式，实际刷新率由系统决定。", Modifier.padding(8.dp))
                val activity = context as? Activity
                val modes = remember {
                    activity?.windowManager?.defaultDisplay?.supportedModes.orEmpty()
                }
                val native = modes.maxOfOrNull { it.physicalWidth } ?: 0
                SectionCard {
                    ChoiceRow("自动 · 跟随系统", selected = store.int("screenRefreshRateMode") == 0) {
                        store.set("screenRefreshRateMode", 0)
                    }
                    for (i in 1..8) {
                        val width = if (i <= 4) native else 1080
                        val rate = listOf(120, 90, 72, 60)[(i - 1) % 4]
                        val mode =
                            modes.firstOrNull {
                                it.physicalWidth == width &&
                                    kotlin.math.abs(it.refreshRate - rate) < .6f
                            }
                        if (mode != null)
                            ChoiceRow(
                                "${width}×${mode.physicalHeight} @ $rate Hz",
                                selected = store.int("screenRefreshRateMode") == i,
                            ) {
                                store.set("screenRefreshRateMode", i)
                            }
                    }
                }
            }
        }
    }
}

fun fontLabel(delta: Int) =
    when (delta) {
        -100 -> "偏细"
        100 -> "中等"
        200 -> "偏粗"
        300 -> "加粗"
        else -> "默认"
    }

fun fullQualityName(q: String) =
    when (q) {
        "higher" -> "较高品质 MP3"
        "exhigh" -> "高品质 MP3"
        "lossless" -> "无损 FLAC"
        "hires" -> "Hi-Res FLAC"
        else -> "标准 MP3"
    }

fun refreshRateLabel(mode: Int): String =
    if (mode in 1..8) "${if(mode<=4) "原生分辨率" else "1080P"} ${listOf(120,90,72,60)[(mode-1)%4]}Hz"
    else "自动"
