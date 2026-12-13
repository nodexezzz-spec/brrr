# GamePort Studio

Android research prototype for inspecting legally obtained Game Boy, Game Boy Color and Game Boy Advance ROM files, with a long-term goal of generating genuine native Android ports.

## Current status

**Prototype 0.1.0 — ROM header inspection only.**

- Import a local ROM using Android's document picker.
- Inspect basic GB/GBC/GBA header metadata.
- Identify a recognized platform header.

It does **not** emulate games and does **not yet** translate ROM code or generate native ports. A ROM-to-native-port compiler is a substantial reverse-engineering and code-generation project; this repository does not claim universal one-click conversion.

## Build the APK

Every push to `main`, or a manual run of the **Build GamePort Studio APK** workflow, builds a debug APK with GitHub Actions.

Open **Actions → Build GamePort Studio APK → latest successful run → Artifacts** and download `GamePort-Studio-debug`.

## Roadmap

1. Robust ROM validation and cartridge metadata.
2. Resource and asset inventory for supported formats.
3. Translation/reconstruction for narrowly defined game families.
4. Generate native Android projects for supported titles.
5. Add per-game touch controls, saves, audio and packaging.

Only use ROMs and assets that you own or are authorized to modify and redistribute. Do not upload copyrighted game files to this repository or workflow artifacts.
