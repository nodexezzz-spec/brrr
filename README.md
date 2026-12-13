# GamePort Studio

Android project focused on creating genuine native game ports, not packaging emulators.

## Current development status

**Prototype 0.5.0 — first title-specific native Android port pipeline added.**

- Android app imports and inspects GB, GBC and GBA ROM headers.
- The maintained [GBARecomp](https://github.com/mstan/gbarecomp) engine is pinned at native/gbarecomp.
- The shared Android launcher UI is pinned at native/recomp-ui.
- tools/recompile-gba.sh runs the maintained GBARecomp CLI and validates generated ARM/Thumb-derived C++ shards, dispatch table and CMake project.
- tools/build-native-port.sh runs recompilation and compiles the generated C++ into libgbarecomp_game.a.
- `ports/rkanoid` is the first title-specific integration, using the MIT-licensed @rkanoid Modern GBA homebrew as a test target. Its workflow builds an ARM64 Android APK with the shared SDL host.

**Important:** this is not yet a universal one-click ROM-to-APK product. The @rkanoid sample has a title-specific build pipeline that connects generated C++ to the shared Android SDL host. Other games still need their own cartridge configuration, runtime hooks and device testing. The main GamePort Studio inspector APK does not yet compile arbitrary games itself. See [Android runtime integration](docs/ANDROID_RUNTIME_INTEGRATION.md) and [the sample port](ports/rkanoid/README.md).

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
