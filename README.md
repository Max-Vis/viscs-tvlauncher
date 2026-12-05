# Dock — an Android TV launcher

A minimal, dark home screen for Android TV (built and tested on a Xiaomi TV with Android 10).

- **Top bar:** clock, weather (Open-Meteo, set your city in settings), input switcher (Live TV / HDMI / AV) and settings.
- **Continue watching:** your Nuvio watch progress, ordered like Nuvio's own home row (next episodes, new releases, resume points). Hold OK on a card to hide it.
- **Dock:** pinned apps plus "All apps"; hold OK in All apps to pin or unpin.
- **Wallpapers:** rotating dark wallpapers from [wallhaven.cc](https://wallhaven.cc) (safe-for-work only, brightness filter).

## Build

Requirements: JDK 17, Android SDK (platform 35, build-tools 35.0.0).

1. Copy `local.properties.example` to `local.properties` and set `sdk.dir`.
2. Build: `./gradlew assembleDebug` (Windows: `gradlew.bat assembleDebug`).
3. Install: `adb install -r app/build/outputs/apk/debug/app-debug.apk`

On Windows, `build-and-install.ps1 -Device <tv-ip>:5555` builds and installs in one step.

## Make it the home screen

Stock Android TV launchers have system priority, so Android ignores a different default home app while they are enabled:

```
adb shell pm disable-user --user 0 com.google.android.tvlauncher
adb shell cmd package set-home-activity dev.docklauncher/.MainActivity
```

Undo with `adb shell pm enable com.google.android.tvlauncher`.

## Continue watching

Android only lets privileged system apps read other apps' Watch Next entries, so the row reads your progress from your Nuvio account instead (sign in via the gear icon with a QR code). The backend address and public key are not included in this repository; put them in `local.properties`.
