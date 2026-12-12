# AndroidLab

AndroidLab is a native Android application built with Kotlin and Jetpack Compose, using a Dark AMOLED interface with purple accents.

## Version 1.0 features

- AMOLED dashboard and bottom navigation.
- Six locally generated gradient wallpapers, applied through Android's WallpaperManager.
- In-app accent color themes.
- Device information: manufacturer/model, Android version, battery percentage, storage and app-process memory.
- Shortcuts to Android display, sound, battery, storage, Wi-Fi, Bluetooth and accessibility settings.
- GitHub Actions build for a debug APK, with artifact upload and automatic GitHub Release publishing when a `v*` tag is pushed.

## Build and download

1. Open the project in Android Studio with JDK 17 and Android SDK Platform 35.
2. Or push the project to a GitHub repository. The **Actions** workflow builds `app-debug.apk` on every push to `main`/ `master` and can be started manually.
3. Download `AndroidLab-debug-apk` from the workflow run's Artifacts section.
4. To publish a GitHub Release containing the APK, create and push a version tag, for example `v1.0.0`.

## Requirements

- Android 8.0 (API 26) or newer.
- Android Studio with JDK 17 for local builds.

## Current limitations

- The wallpaper gallery currently contains generated gradient wallpapers, not an online image catalogue.
- Icon packs and home-screen widgets are not yet installed/applied by the app. Android restricts changing launcher icons and system UI from an ordinary app; launcher-specific support or a dedicated widget provider is needed.
- Theme colors currently affect AndroidLab itself, not every app or the whole Android system.
- Memory information is limited to the AndroidLab app process, not total device RAM.
- Some Settings destinations vary by Android version and manufacturer.

## Application ID

`com.androidlab.app`
