# GamePort Studio

Android project for researching and building genuine native ports from legally usable Game Boy, Game Boy Color and Game Boy Advance game projects.

## Current status

**Prototype 0.2.0 — GBA native recompilation backend integrated at source level.**

- Import a local ROM using Android's document picker.
- Inspect GB/GBC/GBA header metadata.
- Pin [GBARecompX](https://github.com/james2doyle/gbarecompx) as the GBA static-recompilation backend in `native/gbarecompx`.
- Run an independent CI build/test workflow for that native backend.

**Important:** the current Android APK still only inspects ROM headers. It does not yet invoke GBARecompX or generate a playable port. GBARecompX is a framework, not a universal one-click converter: a playable title needs its own game-specific recompilation project, configuration and verification. It is licensed under PolyForm Noncommercial 1.0.0; read its license before using it. See [native backend documentation](docs/NATIVE_BACKEND.md).

GBARecompX does not support GB/GBC. Those formats need a separate native recompilation backend.

## Build the APK

Every push to `main`, or a manual run of the **Build GamePort Studio APK** workflow, builds a debug APK with GitHub Actions.

Open **Actions → Build GamePort Studio APK → latest successful run → Artifacts** and download `GamePort-Studio-debug`.

## Validate the native backend

The **Native backend checks** workflow checks out the pinned GBARecompX source and its nested dependencies, builds its headless/stub configuration, and runs its test suite. This validates the backend framework, not a specific commercial game port.

See [native/README.md](native/README.md) for checkout instructions and [docs/NATIVE_BACKEND.md](docs/NATIVE_BACKEND.md) for the integration plan.

## Roadmap

1. Validate the pinned GBARecompX build in CI.
2. Define a per-game project manifest and supported-title registry.
3. Build one legally redistributable homebrew GBA title end-to-end as a native Android APK.
4. Connect the per-game build pipeline to the app/project generator.
5. Develop a separate GB/GBC backend.
6. Add device-level smoke tests, touch controls, saves, audio and packaging.

Only use ROMs and assets that you own or are authorized to modify and redistribute. Do not upload copyrighted game files to this repository or workflow artifacts.
