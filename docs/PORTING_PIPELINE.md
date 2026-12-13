# Native GBA port build pipeline

GamePort Studio now has a repeatable build entry point for **existing, title-specific GBARecomp projects**. This produces an Android APK whose game code is statically recompiled to native code and linked with the project's Android runtime. It is not a full-system emulator wrapper.

## What this pipeline can build

- A GBA title that already has a working GBARecomp game project.
- A title-specific Android Gradle app, CMake integration, and pinned engine submodule.
- Only the exact ROM revision whose SHA-1 is declared in both the Android Gradle manifest and `game_android.toml`.

## What it cannot do yet

- Turn an arbitrary `.gba` file into a finished game port without a game-specific project.
- Create missing title-specific configuration, function coverage, cartridge support, or Android UI automatically.
- Convert GB or GBC ROMs. The current native backend is GBA-only.
- Build directly on the Android phone from the GamePort Studio UI. The current builder script runs on a computer with Android SDK/NDK, JDK 17, CMake 3.24+, Python 3.11+, and the game's required submodules.

## Build a configured title

Keep the ROM and BIOS outside Git. Clone the game project with its submodules and then run:

```sh
tools/build-native-port.sh \
  --game-dir /path/to/GameRecompProject \
  --rom /private/path/to/your-game.gba \
  --bios /private/path/to/gba_bios.bin \
  --abi arm64-v8a
```

The script:
1. Checks the game project's Android and CMake integration.
2. Calculates the ROM SHA-1 and refuses a mismatch against the title's own Android manifests.
3. Calls the project's Android Gradle build with the ROM/BIOS paths as local build inputs.
4. Verifies that `app-debug.apk` was produced.

The normal APK setup screen asks the player to select their own matching ROM and BIOS. The script does **not** embed either file, upload them, or commit them. Do not publish ROM-derived code or APKs unless you have permission to distribute them and have checked every dependency's license.

## Backend and licensing

The framework is [GBARecomp](https://github.com/mstan/gbarecomp), a static recompilation toolchain. It and some game integrations use the PolyForm Noncommercial 1.0.0 license. Read the upstream license and each title project's license before using or redistributing a build. A successful C++ compile is not proof of full gameplay compatibility; validate boot, menus, input, audio, saves, and gameplay on a real device.

GB and GBC require a separate Game Boy CPU/backend and are not covered by this pipeline.
