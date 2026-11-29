<h1 align="center">Aurora</h1>
<p align="center"><b>A music player for the songs on your phone, built around beautiful synced lyrics.</b></p>

<p align="center">
  <a href="https://github.com/Ayyoubsghuri/MusicPlayer/releases/latest">
    <img alt="Download the latest APK" src="https://img.shields.io/badge/Download-latest%20APK-FF5A36?style=for-the-badge&logo=android&logoColor=white" height="56">
  </a>
</p>
<p align="center">
  <img alt="Android 8.0+" src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white">
  <img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white">
  <img alt="Media3" src="https://img.shields.io/badge/Playback-Media3%20ExoPlayer-444">
  <img alt="No ads" src="https://img.shields.io/badge/ads-none-brightgreen">
</p>

---

## 🎤 Lyrics
- **Apple Music–style synced lyrics:** words light up as they're sung, lines roll in a wave, and far lines fade and blur.
- **Arabic and mixed lines** read right-to-left, with proper Arabic fonts (Cairo, Amiri, Ruqaa).
- **Auto-translation** on your phone, plus translation lines from `.lrc` files.
- **Fix the timing** of any song with the ⏱ button.
- **Share cards:** pick several lines, then choose the font, colors, background and shape.
- **Where lyrics come from:** a `.lrc` file next to the song, a file you import, or the free [LRCLIB](https://lrclib.net) catalogue.

## 🎧 Player
- A card player that floats over a **blurred, wavy background** taken from the cover, or fills the full screen.
- Jump buttons, counted repeats, A→B loop, sleep timer, speed and pitch.
- Smart fade (albums stay gapless), volume levelling, and an **equalizer saved per headphone**.
- True random shuffle, and **linked songs** that always play together.

## 📚 Library
- A **card-deck** library with Songs, Albums, Artists, Folders and *For you* tabs.
- Smart lists: most played, recently added, never played, often skipped and more.
- A **duplicate cleaner** that keeps the copy with lyrics or the best quality.
- Delete songs (to the trash), edit song info, and find missing covers.

## 📱 Everywhere
- **Home-screen widget** with live lyrics. You can make it blurred, colored, glass, dark or transparent.
- Android Auto, headset and Bluetooth resume, and listening stats.
- Backup and restore.

---

### Install
Download the APK from **[Releases](https://github.com/Ayyoubsghuri/MusicPlayer/releases/latest)**, open it, and allow *Install unknown apps* if Android asks.

### Build it yourself
```bash
./gradlew assembleRelease
# → app/build/outputs/apk/release/app-release.apk
```

### Privacy
Your music, stats and settings stay on your phone. Only two features use the internet:
- **Lyrics lookup** sends the song title and artist to LRCLIB.
- **Find missing covers** sends the artist and album name to the iTunes search.

Translation runs on the phone after a one-time download of the language pack.

<sub>Fonts: Inter, JetBrains Mono, Cairo, Amiri and Aref Ruqaa, all under the SIL Open Font License (see <code>licenses/</code>).</sub>
