# On-device GB port builder (experimental)

This document describes the **on-device TinyCC experiment** on branch `on-device-tcc-spike`. It supersedes older README statements about the app only inspecting ROM headers for this branch, but it does not claim that arbitrary ROM-to-APK generation is already proven end-to-end.

## Source and reproducibility

- Repository: https://github.com/nodexezzz-spec/brrr
- Branch: `on-device-tcc-spike`
- Latest source commit: `ecf3ceb54dcfdc5bf4068d11ea9e276aab1d3c07` (defers native library loading until the user starts a compiler action).\n- Diagnostic build commit: `3c6bf6f527ac65c2c5ebbbff3fae56dadb258f33`
- Documentation commits: `1745265cf1001082b89e688679cfd4430ae85069` and `a849f750b9896068e34227adc6858417695b2f61`
- Workflow: `.github/workflows/android-ondevice-tcc.yml`
- Workflow run 70: https://github.com/nodexezzz-spec/brrr/actions/runs/49145873373
- Result: GitHub Actions completed successfully (Gradle build, player template build, TinyCC asset check, artifact upload).
- Artifact: `GamePort-Studio-0.13.0-APK-builder`, artifact ID `16689358759`. GitHub Actions artifacts expire; this run's expiry is 2027-01-12.
- Downloaded APK SHA-256: `05751be53b1dc16aeb0186d582d2525833d9da444be538b21196ef45a10e411b`.

## Integrated components

- GB Recompiled: https://github.com/arcanite24/gb-recompiled, pinned upstream revision `9150f87d82fa98abcb6ea22329170463f9702eb8`.
- TinyCC through libtcc-cmake: https://github.com/Alex2804/libtcc-cmake, pinned revision `09a037a7d1f8de9fc1aba3baeb37a017132ba1f3`.
- SDL2 source release `2.30.11`.
- SDL2 player template module, packaged into the app as `assets/gameport-player-template.apk`.
- Android APK signing/verification dependency: `com.android.tools.build:apksig:8.7.3`.

The exact build scripts, Gradle files, native C/C++ integration, Kotlin app code, manifest, and CI workflow are tracked in this branch. The workflow stages TinyCC headers/runtime source and GBRT headers into the APK assets. No ROM is uploaded by this workflow.

## Intended pipeline

1. User selects a local GB ROM using Android's document picker.
2. GB Recompiled generates C sources and ROM data.
3. TinyCC compiles the generated C into an ARM64 shared object (`libmain.so`), with the game entry point adapted to SDL's `SDL_main`.
4. The generated library links against the packaged native runtime (`libgameport-native.so`) and SDL2.
5. The APK builder copies the player template, replaces the placeholder `libmain.so`, assigns a deterministic per-ROM package ID, signs with a locally generated Android Keystore key, and verifies the APK with apksig.
6. The app offers the resulting APK through Android's document picker.

This is the design implemented in code, not a guarantee that every step has succeeded on a physical Android device.

## Verification record

### Confirmed for diagnostic build 0.13.0

- GitHub Actions workflow run `49145873373` completed with conclusion `success`.
- Gradle built the app and standalone SDL2 player template.
- CI's TinyCC asset verification step passed.
- Downloaded APK archive passed `unzip -t` (no ZIP integrity errors).
- APK contains `libSDL2.so`, `libgameport-native.so`, `assets/gameport-player-template.apk`, TinyCC headers/runtime source, and GBRT headers.
- Extracted native libraries identify as ELF64 / AArch64.
- `libgameport-native.so` declares `libSDL2.so` as a dynamic dependency.
- ELF symbol inspection confirmed `gb_platform_init` and `gb_context_create` are exported as global symbols.
- The nested player-template APK also passed ZIP integrity checking and contains `libSDL2.so`, `libgameport-native.so`, and the placeholder `libmain.so`.

### Latest startup change\n\n- `MainActivity` no longer calls `System.loadLibrary("gameport-native")` during `onCreate`. It attempts to load the native library only after the user presses the compiler smoke-test or port-generation button. This is intended to keep the launcher UI accessible if native loading fails.\n- The change is committed as `ecf3ceb54dcfdc5bf4068d11ea9e276aab1d3c07`.\n- CI run: https://github.com/nodexezzz-spec/brrr/actions/runs/49146555657 (status was in progress when this note was written).\n\n### Not yet verified (do not describe these as working)

- App startup on a real phone. The user previously reported that earlier builds close immediately; this diagnostic build adds a persistent Java/Kotlin uncaught-exception report for the next launch.
- Native crashes such as SIGSEGV are not guaranteed to be captured by that Java exception handler; Android Logcat/tombstone data may still be needed.
- Running TinyCC on-device to produce a valid game-specific `libmain.so`.
- Successful runtime linking of a generated game library.
- Signing and installing a generated per-game APK on a device.
- A real GB ROM booting and being playable.
- GBC support, broad ROM compatibility, and touch controls. The current player does not yet have a validated Game Boy touch overlay.

## Diagnostic behaviour

The app registers `GamePortApplication` to save an uncaught Java/Kotlin exception to `filesDir/last-crash.txt`. On the next launch, `MainActivity` checks for the report and offers to share it. This is diagnostic instrumentation only; it is not itself a crash fix.

## Device and ABI

The current native packaging is ARM64 (`arm64-v8a`) only. A 32-bit ARM or x86 device is not supported by this build.

## Where the APK lives

The APK is published as a GitHub Actions artifact attached to the workflow run above, rather than stored as a binary in Git history. This keeps the source branch reviewable and avoids adding a large generated binary to every source checkout. The artifact is temporary and follows GitHub's retention period. The exact APK downloaded and inspected in this session is also supplied separately in the chat.

## Security and licensing

- ROMs and generated game code should remain local. Do not commit commercial ROMs, ROM-derived C files, or game assets to this public repository.
- The APK signing key is generated and retained locally in Android Keystore; it must not be committed or embedded in the repository.
- Respect the upstream projects' licenses and only use ROMs/assets you are authorized to use.


## TinyCC crash isolation update (2026-12-13)

- Commit `fd3a9125d5b4f418df4e9a1127d88b6f3553f5d1` replaced the old smoke test, which generated libtcc1, relocated generated code into executable memory and called it. The new test is deliberately compile-only: it creates a TinyCC state, compiles a small C function to an ELF object file, and checks that the object exists. It does not run generated machine code and does not claim that the full ROM-to-APK pipeline works.
- Commit `ff3cf44aa28a0c184aaac38669120d3a4b2744d7` corrected newline escaping in the C test source and diagnostic messages.
- The test writes phase markers to Android log tag `GamePortTCC` and catches ordinary C++ exceptions at the JNI boundary. A native fatal signal can still terminate the process before the app can display a message.
- This is a diagnostic isolation change, not a confirmed fix for the Samsung device crash. The updated Android build must pass CI and still needs on-device verification.


## TinyCC core smoke test correction (2026-12-13)

- Commit `041ff1e6159a3690a98a416a307b0cb260838fe9` changes the isolated C smoke test to call core `tcc_new()` instead of extension helper `atcc_new()`.
- The pinned libtcc-cmake extension source shows that `atcc_new()` checks for the runtime `libtcc1.a` and automatically calls `atcc_build_libtcc1()` if it is absent. That operation requires the extension's asset manager and configured runtime paths. The compile-only smoke test had omitted that setup, so it was unintentionally invoking the libtcc1 builder while claiming to isolate the core compiler.
- Core `tcc_new()` avoids that implicit build. The smoke test compiles a minimal C source to an ELF64 object only; it does not prove libtcc1 generation, GB code generation, runtime linking, or APK creation.
- Version bumped to 0.13.2. CI result and on-device result are pending; no claim of a runtime fix is made until the build passes and the test runs on Android.


## APK builder self-test (2026-12-13)

- Added a separate **PROBAR GENERADOR DE APK** action in the app, independent of the TinyCC smoke test and ROM recompilation.
- It copies the bundled SDL2 player template, extracts its harmless placeholder `libmain.so`, invokes the same `ApkPortBuilder.build()` path used for real ports with synthetic fixture bytes (not a ROM), then checks the resulting APK ZIP entries and verifies its signature with `ApkVerifier`.
- Temporary test files are deleted afterward. The test may create the persistent local Android Keystore signing identity if it does not yet exist.
- A passing result proves only the template-copy/package-ID-patch/APK-signing/verification path. It does not prove that TinyCC generated a playable game library or that the output game APK runs.
- Implementation commits: `414d5e5f8d9591dfac1804921874e6a5b8267653` (UI action) and `2a46e25a53c269d8eca918b71962a25985c8bb37` (builder test).
- CI and physical-device execution are pending.
