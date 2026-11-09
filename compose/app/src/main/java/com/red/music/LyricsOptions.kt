package com.red.music

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

internal fun MusicStore.lyricsSettings() =
    LyricsSettings(
        fontSize = int("lyricsFontSize", 24).coerceIn(16, 40),
        weight = int("lyricsWeight", 600).coerceIn(100, 900),
        center = bool("lyricsCenter", true),
        blur = bool("lyricsBlur", true),
        stagger = bool("lyricsStagger", true),
        karaoke = KaraokeMode.entries.getOrElse(int("lyricsKaraoke", 3)) { KaraokeMode.All },
    )

@Composable
fun NumberSetting(
    title: String,
    key: String,
    default: Int,
    min: Int,
    max: Int,
    step: Int,
    preview: (Int) -> Unit = {},
) {
    val store = LocalMusic.current
    val saved = store.int(key, default).coerceIn(min, max)
    var value by remember(saved) { mutableIntStateOf(saved) }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Text(value.toString())
        }
        FlutterSlider(
            value.toFloat(),
            {
                value = (it / step).roundToInt() * step
                preview(value)
            },
            min.toFloat()..max.toFloat(),
            (max - min) / step - 1,
            onValueChangeFinished = { store.launch { store.set(key, value) } },
        )
    }
}

@Composable
fun DownloadChoice(title: String, key: String, default: Int, values: Iterable<Int>) {
    val store = LocalMusic.current
    var open by remember { mutableStateOf(false) }
    val selected = store.int(key, default)
    PreferenceRow(title, selected.toString(), Icons.Rounded.Tune) { open = true }
    if (open)
        OriginalBottomSheet({ open = false }) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(title, Modifier.padding(16.dp), style = MaterialTheme.typography.titleLarge)
                values.forEach { value ->
                    ChoiceRow(value.toString(), selected = selected == value) {
                        store.set(key, value)
                        open = false
                    }
                }
                Spacer(Modifier.navigationBarsPadding())
            }
        }
}

@Composable
fun LyricsOptions(store: MusicStore) {
    val settings = store.lyricsSettings()
    var size by remember(settings.fontSize) { mutableIntStateOf(settings.fontSize) }
    var weight by remember(settings.weight) { mutableIntStateOf(settings.weight) }
    var strategy by remember { mutableStateOf(false) }
    Text("设置应用于完整歌词页面。", Modifier.padding(12.dp))
    SectionHeading("文字与动效")
    SectionCard {
        NumberSetting("歌词字号", "lyricsFontSize", 24, 16, 40, 1) { size = it }
        SettingSwitch("歌词居中对齐", "关闭后左对齐", "lyricsCenter", true, Icons.Rounded.FormatAlignCenter)
        NumberSetting("歌词字重", "lyricsWeight", 600, 100, 900, 100) { weight = it }
        SettingSwitch("歌词视图模糊", "轻微模糊非当前行，高对比度模式下关闭", "lyricsBlur", true, Icons.Rounded.BlurOn)
        SettingSwitch("交错滚动效果", "自动跟随时错开各行节奏", "lyricsStagger", true, Icons.Rounded.Lyrics)
    }
    Spacer(Modifier.height(24.dp))
    SectionCard {
        PreferenceRow("逐字动画兼容策略", settings.karaoke.label, Icons.Rounded.Lyrics) { strategy = true }
    }
    Text(settings.karaoke.detail, Modifier.padding(16.dp))
    SectionHeading("文字预览")
    SectionCard {
        Text(
            "让每一句歌词\n跟随音乐流动",
            Modifier.fillMaxWidth().padding(20.dp),
            fontSize = size.sp,
            lineHeight = (size * 1.35f).sp,
            fontWeight = FontWeight(weight),
            textAlign = if (settings.center) TextAlign.Center else TextAlign.Start,
        )
    }
    if (strategy)
        OriginalBottomSheet({ strategy = false }, maxHeightFraction = .8f) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "逐字动画兼容策略",
                    Modifier.padding(16.dp),
                    style = MaterialTheme.typography.titleLarge,
                )
                KaraokeMode.entries.forEach { mode ->
                    ChoiceRow(mode.label, mode.detail, mode == settings.karaoke) {
                        store.set("lyricsKaraoke", mode.ordinal)
                        strategy = false
                    }
                }
                Spacer(Modifier.navigationBarsPadding())
            }
        }
}
