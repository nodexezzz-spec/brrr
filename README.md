# GamePort Studio

Android project focused on creating genuine native game ports, not packaging emulators.

## Current development status

**Prototype 0.4.0 — GBA native static-library build stage integrated.**

- Android app imports and inspects GB, GBC and GBA ROM headers.
- The maintained [GBARecomp](https://github.com/mstan/gbarecomp) engine is pinned at native/gbarecomp.
- The older GBARecompX experiment remains pinned separately for reference and CI tests.
- tools/recompile-gba.sh runs the maintained GBARecomp CLI and validates generated ARM/Thumb-derived C++ shards, dispatch table and CMake project.
- tools/build-native-port.sh runs recompilation and compiles the generated C++ into libgbarecomp_game.a.
- GitHub Actions builds the actual native GBARecomp compiler and uploads it as an artifact.

**Important:** this is not yet a one-click ROM-to-APK product. Static recompilation now also builds the generated C++ into a native static library. A playable app still needs the shared Android host connected to that library, title-specific cartridge configuration, and device testing. The engine includes an SDL-based Android host; GamePort Studio has not integrated it into its APK yet. See [Android runtime integration](docs/ANDROID_RUNTIME_INTEGRATION.md). The Android app does not yet invoke that build pipeline. See [Port development status](docs/PORTING_PIPELINE.md).

GB and GBC are not supported by the GBA backend. They require a separate native LR35902 recompilation/runtime project.

## Native GBA compiler

The [GBA native recompiler workflow](https://github.com/nodexezzz-spec/brrr/actions/workflows/gba-recompiler.yml) builds the pinned engine and publishes the compiler binary as a short-lived artifact.

To build locally:

    git clone --recurse-submodules https://github.com/nodexezzz-spec/brrr.git
    cmake -S native/gbarecomp -B native/gbarecomp/build -G Ninja -DCMAKE_BUILD_TYPE=Release
    cmake --build native/gbarecomp/build --target gba_recompile --parallel 2

To generate and compile native C++ from a GBA image you are authorized to use:

    tools/build-native-port.sh --rom /path/to/game.gba --output /path/to/game-native

The ROM and generated output stay on your machine. The generated static library is not a complete playable game; host/runtime integration remains required.

## Android app APK

The **Build GamePort Studio APK** workflow builds the Android ROM-inspector app. Download its GamePort-Studio-debug artifact from GitHub Actions. Do not confuse this utility APK with a game port.

## Licensing

Read the license of the engine and every game-specific project before building or distributing anything. GBARecomp is PolyForm Noncommercial 1.0.0. Use only ROMs, BIOS files and assets you are authorized to use. Never commit them or upload them to public CI artifacts.
