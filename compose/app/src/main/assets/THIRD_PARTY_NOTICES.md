# Third-party notices

RedMusic is distributed under AGPL-3.0. See LICENSE.

- Protocol, account, catalogue and playlist logic is adapted from [egoist/mygo-cloudmusic](https://github.com/egoist/mygo-cloudmusic), snapshot `2b6673e3144016cbd1231ce768a6ad25b741bb3e`, under AGPL-3.0. Original reference files and their license are retained in `vendor_reference/mygo-cloudmusic`.
- The Flutter application structure, player, download/storage bridge and UI were adapted from the local GreenMusic project under AGPL-3.0. Its service-specific protocol and login implementation are not included.
- Shared Material 3 components and preferences originate from Review, under the MIT license retained in `docs/REVIEW_LICENSE`.
- Album subscription paths were checked against the `album_sub` and `album_sublist` modules in [api-enhanced](https://github.com/NeteaseCloudMusicApiEnhanced/api-enhanced). No backend package or service is bundled.
- The original Flutter edition retains its own bundled package notices. The Compose glass capsule optics and interaction parameters are adapted from the retained liquid_glass_widgets shaders and indicator under MIT; its copyright and third-party notices follow in the license screen. The Compose edition does not bundle the Flutter engine or Dart packages.
- The application icon was supplied by the user. Music and artwork remain the property of their respective rights holders.

- Notification transport, shuffle and repeat icons use [Google Material Icons Round](https://github.com/google/material-design-icons), under Apache-2.0. The license is retained in `docs/MATERIAL_ICONS_LICENSE` and the app license page.

## Native Android dependencies

- AndroidX Compose, Activity, Lifecycle, Media3 and their AndroidX dependencies: Apache-2.0, https://android.googlesource.com/platform/frameworks/support/
- Kotlin and kotlinx.coroutines: Apache-2.0, https://github.com/JetBrains/kotlin and https://github.com/Kotlin/kotlinx.coroutines
- Material Components and Material Color Utilities: Apache-2.0, https://github.com/material-components/material-components-android
- OkHttp and Okio: Apache-2.0, https://github.com/square/okhttp and https://github.com/square/okio
- Coil: Apache-2.0, https://github.com/coil-kt/coil
- ZXing: Apache-2.0, https://github.com/zxing/zxing
- Guava: Apache-2.0, https://github.com/google/guava

The full Apache-2.0 text and retained Review MIT notice follow in the license screen. Dependency archives retain their upstream notices; test-only JUnit and Robolectric are not bundled in the release APK.
