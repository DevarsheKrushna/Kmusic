# Contributing to Kmusic

Thanks for your interest in improving Kmusic. Bug reports, thoughtful feature proposals, documentation fixes and code contributions are welcome. Please keep project discussions respectful and follow the [Code of Conduct](CODE_OF_CONDUCT.md).

## Before opening an issue

- Search existing issues to avoid duplicates.
- For bugs, include the app version, device and Android version, steps to reproduce, expected behavior and actual behavior.
- Remove personal information from screenshots and logs. Never attach music files, credentials, signing keys or private data.
- For security vulnerabilities, follow [SECURITY.md](SECURITY.md) instead of filing a public issue.

## Development setup

Install JDK 17, Android SDK Platform 36, Build-Tools 35.0.0, NDK 28.2.13676358 and CMake 3.22.1. Set `JAVA_HOME` and `ANDROID_HOME`, then build and run the checks:

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
.\tests\check.ps1
```

The native DSP regression test can also be run with a C++17 compiler:

```sh
g++ -std=c++17 -O2 -Wall -Wextra -Werror tests/audio.cpp -o /tmp/kmusic-audio
/tmp/kmusic-audio
```

See [TESTING.md](TESTING.md) for what these checks cover and for the remaining device-validation plan.

## Pull requests

- Keep changes focused and explain the user-visible or technical reason for them.
- Add or update tests for behavior changes; update documentation when build steps, behavior or limitations change.
- Run the relevant checks above and report any that could not be run.
- Do not commit generated APKs, local SDK configuration, credentials or signing material.
- Preserve the Apache-2.0 license and third-party notices when changing dependencies.

By submitting a contribution, you agree that it may be distributed under the project's [Apache-2.0 license](LICENSE).
