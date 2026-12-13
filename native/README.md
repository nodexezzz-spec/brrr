# Native recompilation backends

GamePort Studio pins two GBA-related codebases:

- native/gbarecomp: maintained GBARecomp static-recompilation framework. Its CLI analyzes a GBA cartridge and emits ARM/Thumb-derived native C++ shards and a buildable static library project.
- native/gbarecompx: earlier experimental backend retained for reference and its existing test workflow.

The current working path is native/gbarecomp, pinned to upstream commit 744f78e208e994a10028643a38cec91f015c8382.

## Build the compiler

    git submodule update --init --recursive
    cmake -S native/gbarecomp -B native/gbarecomp/build -G Ninja -DCMAKE_BUILD_TYPE=Release
    cmake --build native/gbarecomp/build --target gba_recompile --parallel 2

## Generate native C++ from your own GBA image

    tools/recompile-gba.sh --rom /private/path/game.gba --output /private/path/game-native

Optional title-specific analysis inputs:

    tools/recompile-gba.sh --rom game.gba --output game-native --config game.toml --symbols symbols.tsv

The tool checks that the compiler exists, calls the upstream CLI, and verifies the generated header, dispatch table, C++ shards and CMake project. ROM-derived output remains local and should not be committed or publicly uploaded without rights.

## Important distinction

This is real static recompilation: ARM/Thumb cartridge instructions are translated into C++ and compiled as native code. The resulting gbarecomp_game static library is not by itself a complete playable game or Android APK. A game-specific host must connect it to the shared GBA runtime, set up cartridge identity and hardware configuration, then be tested for boot, gameplay, input, audio and saves.

There is no GB/GBC backend here yet. Those consoles use a different CPU and hardware model.
