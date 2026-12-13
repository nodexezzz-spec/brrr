# GamePort Studio

Android project focused on creating genuine native game ports, not packaging a traditional full-system emulator.

## Current development status

**The on-device GB/TinyCC builder is an experimental development branch, not a proven universal converter.**

The current implementation work on `on-device-tcc-spike` integrates GB Recompiled, TinyCC, SDL2 and a standalone player APK template. The app is intended to compile generated GB game C code locally and package a separate APK without uploading ROMs or requiring a GitHub token.

**Important:** A previous README described a different ROM-inspection / multi-console prototype. The current on-device TinyCC experiment is documented separately in [docs/ON_DEVICE_TCC_STATUS.md](docs/ON_DEVICE_TCC_STATUS.md). Do not assume the old GBA or GBC claims apply to this experimental branch.

### What has been verified

- GitHub Actions can build the Android app and SDL2 player template.
- TinyCC and GBRT development assets are packaged in the app.
- The downloaded diagnostic APK has valid ZIP structure and contains ARM64 SDL2/runtime libraries.
- CI verifies the expected TinyCC assets.

### What has NOT been verified yet

- A real device successfully starting this app.
- Compiling a real ROM on-device into a working native shared library.
- Generating, installing and running a game-specific APK end-to-end.
- GBC support, universal compatibility, or a working Game Boy touch overlay.

The user reported that previous builds closed immediately. A diagnostic build now records uncaught Java/Kotlin exceptions and offers the report on the next launch. Native crashes may still require Android Logcat/tombstone diagnostics.

## On-device GB builder

See [On-device TinyCC status and test record](docs/ON_DEVICE_TCC_STATUS.md) for the architecture, pinned dependencies, workflow run, APK artifact, verification results and remaining blockers.

The relevant code and workflow are in the `on-device-tcc-spike` branch. APKs are published as GitHub Actions artifacts rather than committed as binary files in the source tree. Artifacts expire according to GitHub's retention policy.

## ROMs and licensing

Use only ROMs and assets you are authorized to use. Do not commit commercial ROMs, generated ROM-derived code, private signing keys, or copyrighted game assets. Respect the license of every upstream engine and dependency.
