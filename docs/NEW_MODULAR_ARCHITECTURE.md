# Modular GamePort Studio architecture

This branch introduces a pure Kotlin `:engine` module and a shared native
runtime contract while preserving the existing Android app and its GB
Recompiled/TinyCC backend.

## Current migration boundary

- `:app` remains the existing Android application. Its current UI is a
  traditional Android Activity, not yet the proposed Compose navigation UI.
- `:player` remains the SDL2 player APK template.
- `:engine` contains platform-independent build models, a stage contract,
  an ordered pipeline and source ingestion validation.
- `runtime/include/port_game.h` defines the proposed game-to-runtime ABI.
- `runtime/src/main.c` is only a migration anchor; it is not yet the active
  SDL event loop and does not replace the current GB runtime.
- ROM translation, native build orchestration, APK packaging and signing in
  the new engine are explicit not-yet-implemented stages. They fail loudly
  rather than claiming to produce a port.

## Source types

1. GBDK source project: native source input. It can be built for an Android
   runtime only after its Game Boy-specific APIs are adapted/replaced.
2. Existing .gb/.gbc ROM: requires the GB Recompiled translation backend.
   GBDK itself does not convert an arbitrary ROM into C source.

## Next migration steps

1. Connect the existing ROM recompilation backend to an engine stage.
2. Connect the existing TinyCC/ARM64 compilation and SDL2 runtime link.
3. Reuse the current APK template builder and Android Keystore signer.
4. Add Room persistence and a Compose UI after the pipeline is callable from
   Android and its progress/log callbacks are tested.
5. Add a real SDL runtime loop implementing the contract and migrate the
   current GB runtime behind it.

Do not remove the legacy Gradle Groovy files until the Kotlin DSL build has
been exercised in CI. Gradle prefers the `.kts` settings/root files added
here; the Android app module intentionally retains its existing Groovy build
script during this incremental migration.
