# Verification

## Results on 9 December 2026

| Check | Observed outcome |
|---|---|
| Windows host, JDK 21, Android SDK and NDK | `:app:assembleDebug`, `:app:testDebugUnitTest` and `:app:lintDebug` passed. The generated APK signature was verified. |
| GitHub Actions | Native DSP regression tests, Android build, JVM unit tests, APK artifact upload and Android lint passed on the `master` push. See the [workflow run](https://github.com/DevarsheKrushna/Kmusic/actions/runs/48126291103). |
| APK release | The installable debug APK is attached to [release v0.1.0](https://github.com/DevarsheKrushna/Kmusic/releases/tag/v0.1.0). |
| Device, emulator, UI, audio route and performance tests | Pending. No physical-device listening, screenshot, battery, latency, output fidelity or scrolling benchmark is claimed. |

To repeat native tests use `.\tests\check.ps1` on Windows with MinGW g++, or run:

```sh
g++ -std=c++17 -O2 -Wall -Wextra -Werror tests/audio.cpp -o /tmp/kmusic-audio
/tmp/kmusic-audio
```

The test suite compares signed PCM16 extremes and seeded random samples across 1, 2, 6 and 8 channels at 32000, 44100, 48000 and 96000 Hz. It tests bypass before activation and after transition, unity, preamp sample rounding, linked limiting, stereo balance, 1 kHz peak response (+6 and −9 dB), bandwidth changes and silence on the unexcited channel. It processes nonuniform final blocks. JNI, ExoPlayer conversion and the physical Android audio route remain outside these checks. JVM tests cover LRC offsets, duplicate timestamps, Unicode, malformed ID3 text, preset round trips and bypass flags.

## First Android validation pass

1. Run the README build commands. Preserve the first compiler error and Gradle reports. Verify APK and merged manifest, package dev.kmusic and absence of network or unrestricted storage permissions. Confirm native libraries on arm64-v8a and x86_64.
2. Install on the Poco at low volume. Use owned test files on internal storage and microSD. Start in airplane mode. Deny audio access, grant it from Settings, test an empty index, add an MP3 and FLAC, then remove one during playback. Check metadata, missing art and unsupported file errors.
3. Tap Library → Songs → a track. Check seek, pause, previous, next, current item highlighting and mini-player. Lock for five minutes. Test notification controls, Bluetooth buttons, wired unplug, Bluetooth disconnect, an incoming call and a competing audio-focus request. Verify sleep timer and speed at 1.25×. Restart after pausing and compare queue, index and position.
4. Add a duplicate, reorder it, remove the current item, enable repeat and shuffle, and test Play next. Compare exported and reimported playlists with missing files and ambiguous names. Check favorites, count on each new play and history after restarting.
5. Load a UTF-8 LRC with repeated timestamps. Tap a line, seek backwards, replace with plain text, edit and reset. Try MP3 USLT and FLAC Vorbis LYRICS. Confirm resets never edit source files.
6. Associate an MP4 with an obvious audio track. Confirm only music is audible in Fill, Fit and Immersive. Pause, background, rotate, lock, activate Battery Saver, enable reduced motion and revoke document access. Check decoder release and fallback art, then replace and remove the clip.
7. Compare bypass and flat processing at matched low volume. Check presets, left/right balance, sample-rate changes, track gain and an encoded gapless pair. Monitor clipping, underruns and gain transitions when seeking, switching tracks and changing routes. Test an incompatible format.
8. Capture screenshots in light/dark at default and 200% text sizes. Check gesture and three-button insets, landscape, TalkBack labels and touch targets. Profile cold scan, search, memory and scrolling on a library of 5,000 tracks. Repeat on API 29 and an API 36+ 16 KB page-size emulator. Record measurements before making performance claims.
