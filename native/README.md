# Native recompilation backend

GamePort Studio pins [GBARecompX](https://github.com/james2doyle/gbarecompx) as a Git submodule at `native/gbarecompx`.

Pinned upstream revision: `f2a1e0ef4ca6f19e964348c7fd9fc1bf96bbc630`.

This is a genuine static-recompilation framework for Game Boy Advance ARM/Thumb code, with an Android NativeActivity platform. It is **not a universal ROM converter**. A playable title still needs a game-specific recompilation project, configuration, identity/hash pins, runtime integration and verification against that title. The upstream framework currently documents Final Fantasy Tactics Advance as its reference consumer.

The framework is licensed under PolyForm Noncommercial 1.0.0. Read `native/gbarecompx/LICENSE` before using or redistributing it. This backend is for non-commercial research/personal use under those terms.

## Checkout

```sh
git clone --recurse-submodules https://github.com/nodexezzz-spec/brrr.git
```

If already cloned:

```sh
git submodule update --init --recursive
```

## Validation

The `Native backend checks` GitHub Actions workflow configures the upstream framework with its raylib window backend disabled, builds its test targets and runs CTest. This validates the pinned engine source and its recompilation/runtime components; it does not claim that a particular commercial ROM has been ported.

## Current support boundary

- GBA: recompilation framework integrated as a pinned source dependency; no generic one-click game project generator yet.
- GB/GBC: not supported by GBARecompX; a separate LR35902/Game Boy backend is required.
- The Android APK currently imports and inspects ROM headers. It does not yet invoke the native backend or emit a playable APK.
