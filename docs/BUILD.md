# Android build

Open the `compose` directory in Android Studio with JDK 21 and Android SDK 36, or run the Gradle wrapper from that directory:

```powershell
.\gradlew.bat :app:testReleaseUnitTest :app:lintRelease :app:assembleRelease
```

The output is an arm64-v8a release APK in `app/build/outputs/apk/release/`. A source checkout builds an unsigned release unless local signing is configured. The project release script requires the established signing identity for distributable builds. Keep signing files and SDK paths in local, ignored configuration.
