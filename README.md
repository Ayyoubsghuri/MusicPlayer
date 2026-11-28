# Aurora — Android music player

Jetpack Compose + Media3 music player for local files. It has no splash screen and opens straight into the library.

- **Library:** a stacked card deck (wallet style). Each card is tinted from its artwork colours. Swipe to roll through cards; a fling settles on one card with haptics. Tabs for Songs, Albums and Artists, plus sort and live search.
- **Mini player:** a gradient card with a second card peeking behind it. Swipe sideways to skip; tap or drag up to open the player. The artwork flies between the mini and full player.
- **Now Playing:** a dark rounded card over a blurred, slowly rotating artwork backdrop. Includes a scrubber that thickens while you drag, play/pause that changes shape, a volume knob, and shuffle, repeat and queue controls.
- **Lyrics (Apple Music style):** each word fills as it's sung and lifts slightly; long notes glow. Lines scroll with a staggered spring wave, and lines further from the current one get dimmer and more blurred. Instrumental breaks show three breathing dots. Drag to browse lyrics, tap a line to jump to it.
- **Landscape:** artwork on the left fades into lyrics on the right, like the iOS reference.
- **Where lyrics come from:** an imported `.lrc` file, a `.lrc` file next to the audio file, or [LRCLIB](https://lrclib.net) online (cached after the first fetch). Supports enhanced LRC with per-word `<mm:ss.xx>` timing.

## Also included (1.2)
- **Lyrics:** timing fix per song (the clock button, ±0.25 s steps), translation lines from `.lrc` files that repeat a timestamp, long-press a line to share it as an image card.
- **Playback:** gapless playback, fade between songs (0–12 s), volume levelling, a sleep timer that can finish the current song, speed and pitch, and long tracks (20 min+) resume where you stopped.
- **Equalizer:** presets, with a separate saved curve for each speaker or headphone; it switches automatically.
- **Library:** Folders tab, and a "For you" tab with smart lists (most played, recently added, recently played, never played, often skipped, long listens, duplicates, Favorites). Artists credited with "feat.", "&" or commas appear under each artist. Edit song info inside the app, fetch missing covers from iTunes, hide short clips and voice notes.
- **You:** listening stats (minutes, streak, top songs and artists, hour-of-day chart).
- **Backup:** export and restore your stats, playlists and edits as a JSON file.
- **Outside the app:** home-screen widget, Android Auto browsing, headset and Bluetooth resume, and the last queue restored when you reopen the app.

Build: `./gradlew assembleRelease` → `app/build/outputs/apk/release/app-release.apk`.
Fonts: Inter and JetBrains Mono (SIL OFL, see `licenses/`).
