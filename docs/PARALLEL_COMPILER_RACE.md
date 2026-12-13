# Parallel compiler race

Branch: `parallel-compiler-race`

## Native port build route

The production JNI route in `app/src/main/cpp/native-lib.cpp` now generates the GB Recompiled C sources once, then checks for installed Android-hosted compiler executables and launches Clang, Zig and GCC concurrently. Each candidate writes to its own output directory. The first process that exits successfully and produces an ELF64 little-endian ET_DYN AArch64 shared library wins; remaining processes are stopped.

If no external candidate is installed or all external builds fail validation, the integrated TinyCC JNI compiler is invoked as the final fallback. The build result reports the winning compiler. This replaces the previous unconditional TinyCC compilation path.

## Optional compiler locations

The app looks for real executables in its private files directory:

- `filesDir/toolchains/clang/bin/clang`
- `filesDir/toolchains/zig/zig`
- `filesDir/toolchains/gcc/bin/aarch64-unknown-linux-android-gcc`

Clang receives `--target=aarch64-linux-android26`; Zig receives `zig cc -target aarch64-linux-android26`. GCC is expected to be an Android AArch64 cross compiler whose sysroot and linker are configured by its distribution.

**Important:** this change wires the native build route to those executable locations, but it does not yet download or bundle the large Android-hosted toolchains. On a clean install those candidates will be unavailable and TinyCC will be used. The Android NDK's ordinary Linux-host compiler binary cannot simply be copied into the APK and executed on the phone.

## cproc

cproc has been removed from the active race. Its upstream documentation says position-independent code generation for shared libraries/modules/PIEs is not implemented, so it cannot produce the required Android `.so`. It must not be presented as a functioning candidate until that limitation is fixed upstream or replaced by a PIC-capable backend.

## Validation boundary

The JNI route validates ELF magic, 64-bit class, little-endian encoding, ET_DYN and EM_AARCH64 before packaging. This is necessary but not sufficient: each external toolchain still needs an Android device smoke test that loads the generated library and resolves its runtime dependencies. The APK packaging/signing test is separate from a real game-port test.

CI compiles the Android app and native JNI code. A successful CI build does not prove that optional external toolchains are installed on a user's phone or that every ROM can be recompiled.
