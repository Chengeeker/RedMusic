# RedMusic

一个使用 Kotlin 和 Jetpack Compose 构建的 Android 音乐应用，采用 Material 3 界面。

- 发现、歌曲/歌手/专辑/歌单搜索与详情。
- 播放队列、逐字歌词和翻译、音质选择、评论和账号歌单。
- 批量下载、并发与限速、音频标签、文件夹选择、播放通知和 WebDAV 备份。
- 深浅色、动态取色、字号/字重以及可选悬浮导航。

应用标识为 `com.red.music`，安装包仅包含 `arm64-v8a`。音源和音质取决于账号权限与服务可用性。

当前源码为 2.1.3+11。Android Studio 工程位于 `compose/`。从项目根目录运行 `./tools/build_release.ps1` 可验证并构建正式 APK，交付文件为 `RedMusic_v<版本>_arm64-v8a.apk`。签名配置保存在本机忽略的 `.local/signing/`。使用 JDK 21 和 Android SDK 36。

协议参考 [mygo-cloudmusic](https://github.com/egoist/mygo-cloudmusic)，来源与许可证见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
