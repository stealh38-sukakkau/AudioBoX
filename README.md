# AudioBoX 🎧

**A modern Android music player built with Kotlin and Jetpack Compose.**

AudioBoX is an open-source Android music player focused on a clean, modern listening experience inspired by Apple Music—supporting online discovery, YouTube Music playback, local files, and Jellyfin servers.

> **Current version:** v2.0.0  
> **Requires:** Android 8.0+ (`minSdk 26`)  
> **License:** GNU GPL-3.0

## ✨ Features

- 🎵 **YouTube Music playback** with improved audio matching and source selection.
- 🔎 **Online discovery** powered by iTunes catalog metadata (Top Songs, Top Albums, genre charts, artist & album pages).
- 📚 **Online Library** — save favorites, create playlists, and import public or unlisted YouTube playlists.
- 📻 **Music for You & Radio autoplay** for continuous listening.
- 📝 **Synchronized lyrics** with LRCLIB lookup and fallback handling.
- 🖥️ **Local & Jellyfin support** for your own music libraries.
- 🎨 **Apple Music-inspired UI** with artwork-driven themes, updated Mini Player, rounded progress bar, and honest codec/bitrate display.
- 📦 **Queue & cache controls** with separate priority and base queues.

## 🛠️ Tech Stack

- **Language:** Kotlin
- **UI Framework:** Jetpack Compose
- **Playback:** AndroidX Media3
- **Storage:** Room Database
- **Platform:** Android 8.0+ (API 26+)
- **IDE:** Android Studio

## 📥 Installation

1. Open the [Releases](https://github.com/stealh38-sukakkau/AudioBoX/releases) page.
2. Download the latest `app-release.apk`.
3. Open the downloaded APK on your Android device and follow the installation prompts.
4. Launch AudioBoX.

If Android asks for permission to install apps from your browser or file manager, allow it only for the app you are using to install AudioBoX.

### ⚠️ Google Play Protect Notice

Because AudioBoX is distributed outside Google Play, Play Protect may display a warning when installing the APK. Always make sure you downloaded `app-release.apk` directly from the official [AudioBoX GitHub Releases](https://github.com/stealh38-sukakkau/AudioBoX/releases) page, and feel free to inspect the source code before installing.

## 🗺️ Roadmap

- In-app update checker via GitHub Releases.
- Optional additional audio sources.
- Continued UI/UX, playback, and stability improvements.

*The roadmap is subject to change.*

## 🚀 Development

To build AudioBoX locally:

1. Clone this repository:

   ```bash
   git clone [https://github.com/stealh38-sukakkau/AudioBoX.git](https://github.com/stealh38-sukakkau/AudioBoX.git)
   ```

2. Open the project in Android Studio.
3. Let Gradle sync.
4. Connect an Android device or start an emulator, then run the app.

## ⚠️ Disclaimer

AudioBoX is an unofficial music client and is **not** affiliated with, endorsed by, or sponsored by YouTube, Google, Apple, or Jellyfin.

## 📄 License

This project is licensed under the **GNU General Public License v3.0 (GPL-3.0)** — see the `LICENSE` file in this repository for details.

## 👨‍💻 Author

Developed as an independent open-source Android project.

**Made with Kotlin, Codex, Antigravity, and Love**

**AudioBoX — Your music, your experience.** 🎧
