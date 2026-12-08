# Kmusic

An offline Android player for Android 10 and newer (API 29+). The app reads the system music index and plays local files. No account, server, bundled media or network permission is required.

**APK** — Download the installable debug APK from this repository's [Releases](https://github.com/DevarsheKrushna/Kmusic/releases). The Actions workflow also publishes build artifacts for successful runs. See [TESTING.md](TESTING.md) for verification and [DEPENDENCIES.md](DEPENDENCIES.md) for licenses.

## Contributing

Contributions and reproducible bug reports are welcome. Read [CONTRIBUTING.md](CONTRIBUTING.md) for development setup and checks, follow the [Code of Conduct](CODE_OF_CONDUCT.md), and see [SECURITY.md](SECURITY.md) to report a vulnerability privately.

## Build on Windows

1. Extract the entire folder somewhere writable, for example `C:\Kmusic`. Open the directory containing `settings.gradle.kts` in Android Studio. Use a current stable Android Studio that supports Android Gradle Plugin 8.13.2. Select JDK 17 for Gradle, or use the bundled compatible JDK 21.
2. In **Tools → SDK Manager**, install Android SDK Platform 36, Android SDK Platform-Tools and Android SDK Command-line Tools (latest). In SDK Tools enable **Show Package Details** and install Build-Tools 35.0.0, NDK (Side by side) 28.2.13676358 and CMake 3.22.1. Review and accept the SDK licenses. Android Studio can write the machine-specific SDK location to the ignored local.properties file.
3. Allow Gradle sync to download dependencies. In PowerShell from the project directory run the following. Adjust the two paths if your installation is elsewhere.

```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug
```

Alternatively run `.\build-debug.ps1` for a wrapper checksum check and all three tasks. If PowerShell restricts scripts, the Gradle commands above work directly. Android Studio's Build APK action can also run the debug build. The first build needs access to Gradle, Google Maven and Maven Central. The installed player works offline.

**APK output** — `app\build\outputs\apk\debug\app-debug.apk`. Transfer that file to the phone and open it, or enable USB debugging, authorize your computer, and run the commands below. Use one connected test phone. Root and bootloader changes are unnecessary.

```powershell
& "$env:ANDROID_HOME\platform-tools\adb.exe" devices
& "$env:ANDROID_HOME\platform-tools\adb.exe" install -r .\app\build\outputs\apk\debug\app-debug.apk
```

The debug key is generated outside this project. Updates require the same signing key. A fresh CI runner may use a different key. Uninstalling clears app data, including lyric edits, presets and video links. Export playlists before replacing an incompatible build.

### Linux, macOS or CI

Use JDK 17, Android command-line tools and an ANDROID_HOME pointing to your SDK. Review the SDK license prompts and run:

```sh
sdkmanager "platform-tools" "platforms;android-36" "build-tools;35.0.0" "ndk;28.2.13676358" "cmake;3.22.1"
bash gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

The included GitHub Actions workflow builds and tests the project. Choose **Actions → Android debug → Run workflow** to start it manually, then download the Kmusic-debug artifact from a successful run. No signing secret is required.

## Start listening

- Grant **Music and audio** access on Android 13+, or storage read access on Android 10–12. Copy audio into Music if Android has not indexed it. Open Settings → Library settings to refresh, show one indexed folder or exclude folders. Filters change what you see. They don't delete files or clear an existing queue.
- Tap a song to play the displayed list from that position. Expand the mini-player or collapse Now Playing with its arrow, a downward drag on the header or Android Back. Use the song menu for favorites, Play next, Add to queue, playlists and video. Play next disables shuffle to guarantee the next item. Queue shows source order. Use each row's menu to move or remove it.
- Create a playlist from Playlists or a song menu. Open the playlist to rename, export or delete it. Import UTF-8 M3U/M3U8. The exporter writes visible tracks as volume/folder/filename entries for Kmusic round-trips. Import tries the exact path and then a unique filename. Unmatched and ambiguous entries are skipped. URLs are never streamed. Other players may require path adjustment.
- Open Lyrics in Now Playing. Embedded text is used when Media3 exposes a supported tag. Import UTF-8 TXT/LRC through the document picker, review or edit it, then save. A timed line such as `[00:08.50]First line` can be tapped to seek. Multiple timestamps and millisecond offsets are supported. Reset removes the local override. Edits stay inside the app. Sidecar files require manual selection.
- Choose a short local video from a song menu. Prefer a modest 720p or 1080p H.264 MP4 for the Poco. Crop with Fill, preserve the frame with Fit, or select Immersive for a full-screen backdrop. The document must remain accessible. Replace or remove it from the same menu. Battery Saver can hide videos. Reduce motion always hides them.
- Settings → Playback offers 0.5–2× speed and a sleep timer. Settings → Appearance follows the system or forces light/dark, with four accents and optional cover tinting.

## Audio

The music player uses AndroidX Media3 ExoPlayer and its normal PCM path. A MediaSessionService owns playback, focus, headset disconnection handling and the media session. Media3 supplies standard notification, lock-screen and transport integration. The design uses one continuous playlist for gapless playback where encoder delay, padding, decoder and device permit. No crossfade or proprietary audio engine is included.

Open Equalizer, enable audio processing, select a band and adjust frequency, gain and Q. The eight independent peaking filters cover 20 Hz to 20 kHz, ±12 dB and Q 0.2–10. A band at or above 49% of the current sample rate is skipped. Preamp spans −24 to +12 dB. Stereo balance attenuates one channel. Custom presets store the bands, preamp, balance and limiter. A preset selection leaves the master switch unchanged. Turn processing off to bypass all effects, or use Reset all for flat defaults. Changes apply on slider release.

The native chain processes interleaved PCM16 with 1–8 channels. It uses double precision filter state, saturation on conversion and a short transition when switching settings. Bypass copies the PCM supplied by Media3 unchanged after the switch settles. This says nothing about upstream decoding, bit depth conversion, Android mixing or Bluetooth encoding. No DAC rate, bit-perfect or high-resolution output is claimed. Android routes the audio. The app does not force a device, output rate or Bluetooth codec.

The optional linked limiter acts on sample peaks, with immediate attenuation and approximately 80 ms recovery. It cannot guarantee protection from intersample peaks or later processing. Start at low listening volume and reduce preamp before boosts. ReplayGain is off by default. When processing and ReplayGain are both enabled, supported REPLAYGAIN_TRACK_GAIN tags add −24 to +12 dB to preamp with combined gain limited to −40…+18 dB. Missing tags add zero. No album normalization or peak-tag adjustment is applied. Tag delivery is asynchronous, so gain can settle after playback starts.

### File support

MediaStore must classify a file as music. Common candidates include MP3, FLAC, AAC in M4A/MP4 or ADTS, PCM WAV, and Ogg Vorbis or Opus. Extraction, decoding, seeking and gapless behavior depend on the container, device and tags. An M4A extension alone doesn't identify the codec. No FFmpeg extension, DRM decryption or universal ALAC, DSD or multichannel guarantee is included. See [Media3 supported formats](https://developer.android.com/media/media3/exoplayer/supported-formats).

## Privacy and distribution

The app requests no broad file-management permission. Android's document picker grants individual access for video, playlist and lyric files. MediaStore volume and row ID identify songs. Re-indexing, reformatting a card or deleting and recreating a file may change that identity. Playlist, favorite and video links may then need repair. Play counts count playback starts, including repeats. Normal pause or seek saves a checkpoint, with a periodic 15-second fallback during playback. Restart restores a paused queue. Sleep timers are session-only.

The source is Apache-2.0 licensed. Keep LICENSE and NOTICE with redistributions and check [dependency notices](DEPENDENCIES.md) before public release. Debug APKs use a debug signing key; replacing an installed APK signed with a different key requires uninstalling the old app first, which removes its local data.
