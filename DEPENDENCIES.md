# Dependencies, design references and distribution

Kmusic uses the Apache License 2.0. It permits commercial and noncommercial modification and redistribution, includes a contributor patent grant, and fits the Apache-licensed AndroidX/Kotlin components. Keep the license, applicable notices and attribution, mark changed files when redistributing modified sources, and preserve third-party license conditions. This license does not grant rights to artists' media or other products' brands. The launcher vector, fallback sleeve geometry, layout and audio filters were written for this project.

## Direct dependencies

These pins are deliberate stable releases for a compile SDK 36 build. They are not a claim that every pin is the newest published version. The build has not resolved the full transitive dependency graph in this environment.

| Component | Pin | Role and license |
|---|---|---|
| [Media3](https://github.com/androidx/media/tree/1.11.1) | 1.11.1 | ExoPlayer, Session, PlayerView. Apache-2.0. [Release table](https://developer.android.com/jetpack/androidx/releases/media3) |
| [Compose BOM](https://developer.android.com/blog/posts/whats-new-in-the-jetpack-compose-december-release) | 2025.12.00 | Material 3 UI and Compose dependency alignment. AndroidX, Apache-2.0 |
| [Material icons](https://github.com/google/material-design-icons/blob/master/LICENSE) | extended 1.7.8 | Rounded icons from Google via Compose. Apache-2.0. The extended artifact increases debug size. Only the launcher and fallback art are custom vectors or drawing code. |
| [Activity](https://developer.android.com/jetpack/androidx/releases/activity), [Core](https://developer.android.com/jetpack/androidx/releases/core), [Lifecycle](https://developer.android.com/jetpack/androidx/releases/lifecycle) | 1.12.3, 1.17.0, 2.10.0 | AndroidX activity, platform compatibility and lifecycle. Apache-2.0 |
| [Kotlin](https://github.com/JetBrains/kotlin/blob/v2.3.0/license/LICENSE.txt) and [coroutines](https://github.com/Kotlin/kotlinx.coroutines/blob/1.10.2/LICENSE.txt) | 2.3.0, 1.10.2 | Language, Compose compiler plugin and background jobs. Apache-2.0 |
| [Android Gradle Plugin](https://developer.android.com/build/releases/agp-8-13-0-release-notes) and [Gradle](https://gradle.org/release-checksums/) | 8.13.2, 8.13 | Build only. Wrapper scripts and JAR from gradle/gradle v8.13.0, Apache-2.0. The JAR includes its license. Wrapper properties pin the final binary ZIP and SHA-256. |
| [JUnit](https://github.com/junit-team/junit4/blob/r4.13.2/LICENSE-junit.txt) | 4.13.2 | Test scope only. EPL-1.0, excluded from runtime. |
| Android SDK 36, NDK r28c and CMake 3.22.1 | see app/build.gradle.kts | Installed separately under their own terms. The NDK toolchain supplies the C++ runtime. Review its LLVM/libc++ notices for public binary releases. |

Prior to publishing any release APK, inspect the merged manifest and resolved dependency list using `gradlew :app:dependencies --configuration releaseRuntimeClasspath`, retain required third-party notices for all bundled code and review the release signing and shrinking configuration. A release license audit and a signed release build are outstanding.

## Design and engineering notes

- Apple's [MiniPlayer and Now Playing guide](https://support.apple.com/en-in/guide/iphone/iph676daac9b/27/ios/27), [queue guide](https://support.apple.com/en-in/guide/iphone/ipha4521ef7d/27/ios/27) and [lyrics guide](https://support.apple.com/en-gb/guide/iphone/iphb9bf483aa/26/ios/26) informed the artwork hierarchy, transition from the mini-player and proximity of queue and lyrics. No screenshots, typefaces, logos or Apple source are included.
- [Media3 background playback](https://developer.android.com/media/media3/session/background-playback) handles Android session and service integration. A second audio engine such as libVLC would bring extra native binaries and integration work. A platform Equalizer offers device-dependent centers and bandwidths. An in-process [custom audio sink](https://developer.android.com/reference/androidx/media3/exoplayer/DefaultRenderersFactory) lets one small, testable filter engine control frequency, Q and gain at the cost of an NDK build, a PCM16 path and a version-sensitive Media3 hook. No proprietary Poweramp component is used.
- [Shared media access](https://developer.android.com/training/data-storage/shared/media) supplies the system catalog. Document picker grants cover other file types individually. No service scrapes lyrics.
- [Spotify's track API](https://developer.spotify.com/documentation/web-api/reference/get-track) does not establish Canvas download and reuse rights. Apple's [animated artwork documentation](https://developer.apple.com/documentation/mediaplayer/providing-animated-artwork-for-media-items) describes providing artwork for one's own items. Neither established a reusable catalog with matching, caching and playback rights for this player. Video association is manual.
- [Jamendo authentication](https://developer.jamendo.com/v3.0/authentication) requires application registration. Its [tracks API](https://developer.jamendo.com/v3.0/tracks) and [download endpoint](https://developer.jamendo.com/v3.0/tracks/file) distinguish playback from artist-authorized file downloads. A stream URL alone is insufficient. No project registration or distribution agreement was established, so no catalog, credentials or downloads are included. Recheck terms, attribution, per-track licenses and caching rules before any future integration.
