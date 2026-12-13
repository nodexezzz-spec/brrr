# GamePort Studio

Android project for researching and building genuine native ports from legally usable Game Boy, Game Boy Color and Game Boy Advance game projects.

## Current status

**Prototype 0.3.0 — ROM inspection plus a title-verified native GBA APK build pipeline.**

- Import a local ROM using Android's document picker.
- Inspect GB/GBC/GBA header metadata.
- Pin [GBARecompX](https://github.com/james2doyle/gbarecompx) as a GBA static-recompilation backend in `native/gbarecompx`, with its own CI build/tests.
- Provide `tools/build-native-port.sh` for building an Android APK from an existing, title-specific [GBARecomp game project](https://github.com/mstan/gbarecomp).
- Verify the input ROM SHA-1 against that game's Android manifests before building.

**Important limits:** the GamePort Studio Android app itself still imports and inspects ROMs; it does not yet invoke the recompiler or generate a new game-specific project on the phone. The new host-side script can build an actual native Android APK only when a game-specific GBARecomp project already exists and the supplied ROM matches its declared revision. It does not convert arbitrary ROMs automatically. See [the porting pipeline](docs/PORTING_PIPELINE.md).

GB/GBC still have no native port backend in this project. The GBA backend uses PolyForm Noncommercial 1.0.0; read the upstream licenses and each game project's license before using or redistributing any output.

## Build the GamePort Studio APK

Every push to `main`, or a manual run of the **Build GamePort Studio APK** workflow, builds a debug APK with GitHub Actions.

Open **Actions → Build GamePort Studio APK → latest successful run → Artifacts** and download `GamePort-Studio-debug`.

## Validate the GBARecompX backend

The **Native backend checks** workflow checks out the pinned GBARecompX source and its nested dependencies, builds its headless/stub configuration, and runs its test suite. This validates the framework, not a particular game port.

See [native/README.md](native/README.md) and [docs/NATIVE_BACKEND.md](docs/NATIVE_BACKEND.md).

## Next milestones

1. Connect the title-specific native build pipeline to a supported-game registry.
2. Build and device-test one legally redistributable homebrew title end-to-end.
3. Make the Android app create and submit a private build request without storing ROMs in the public repository.
4. Develop a separate GB/GBC backend.
5. Add device-level smoke tests, touch controls, saves, audio and packaging.

Only use ROMs and assets that you own or are authorized to modify and redistribute. Do not upload copyrighted game files to this repository or public workflow artifacts.
