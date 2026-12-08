# Kmusic status • 9 December 2026

**Stage** — Android debug build, JVM unit tests, native DSP regression tests and Android lint pass locally and in GitHub Actions. The installable debug APK is available in [release v0.1.0](https://github.com/DevarsheKrushna/Kmusic/releases/tag/v0.1.0). Physical-device installation, listening session and visual QA remain pending; this is not a claim of device validation.

## Next validation

Install the APK on a supported Android device and work through the device-validation plan in [TESTING.md](TESTING.md). Record the device model, Android version, observed results and any fixes. Do not make playback quality, battery, latency or compatibility claims without measurements.

## Source map

- Library.kt uses MediaStore as the durable index. A debounced observer handles IDs in batches and falls back to full queries. Loading and sorting run on workers. Audio permission is version-dependent. System music folders can be selected or excluded. No arbitrary unindexed directory crawler is included.
- MusicService.kt owns one ExoPlayer, MediaSession, focus, noisy-output handling, track events, repeat, shuffle, playback speed, sleep timer and checkpoint restoration. A session controller binds the activity. The in-process UI observes and controls the same service player. Separate serialized preference writes store transport state and user data.
- MainActivity.kt, Browse.kt, PlayerScreen.kt, Artwork.kt and Settings.kt implement navigation, search, library sections, queue editing, playback UI, themes and accessibility labels. Artwork jobs are limited to two and a 20 MiB decoded cache. Playlists.kt handles persistent playlist edits and M3U import/export.
- Video.kt attaches a muted, audio-disabled player to the visible song only. Fit, Fill, Immersive, power saving, replace/remove, document grants and motion controls are implemented.
- Lyrics.kt and LyricsParser.kt handle manual UTF-8 files, edits, timestamp scrolling and seek. ToneProcessor.kt reads exposed ID3 and Vorbis tags. The Media3 sink bridges to app/src/main/cpp for eight peaking filters, gain, balance, limiter and bypass. Track ReplayGain and user presets are optional.
- Gradle wrapper, CI, contribution guidance, issue forms, security reporting guidance, build guide, notices, Apache-2.0, host regression tests and JUnit cases are included. See TESTING.md for verification scope.

## Known limits and remaining work

- No Android compiler, lint, device or UI results yet. Verify Kotlin/Compose dependencies, service binding and foreground behavior, JNI lifecycle, route changes, battery use, visual spacing and performance. The toolchain was unavailable locally and shell downloads could not resolve dependency hosts.
- Gapless behavior relies on Media3 and device support. Crossfade is deferred pending a reliable dual-stream design. No output-rate guarantees. Balance is stereo only. EQ runs on PCM16. Low and high bands can shape bass and treble, with no separate shelf filters. ReplayGain is track-only and metadata arrives asynchronously.
- Folder filters apply to indexed music. Genre is unclassified on Android 10. Albums with identical titles are grouped together. Lyrics sidecars use the picker. Video permissions and MediaStore IDs can become stale. Playlist export includes visible songs only. Queue order survives restart, but a shuffled permutation can change.
- No automatic clips, lyrics scraping or online tab. Documented rights and integration constraints are in DEPENDENCIES.md. These omissions do not affect offline use.
- Profile very large playlists and lyric edits. Preferences currently hold user state, including edited text. Consider a database or per-song files if write cost is material. Review third-party release notices and signing before distribution. Keep keys and machine paths outside version control.
