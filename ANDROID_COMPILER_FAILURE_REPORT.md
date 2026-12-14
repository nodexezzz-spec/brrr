# GamePort Studio: compiler failure investigation (2026-12-14)

Branch: `parallel-compiler-race`

## Confirmed defects

1. **Android sysroot directory mismatch.** `app/build.gradle` stages NDK API 30 files (`crtbegin_so.o`, `crtend_so.o`, `libc.so`, `libm.so`, `libdl.so`) into `assets/gameport_cckit/sysroot/usr/lib/aarch64-linux-android/26`, while `native-lib.cpp` searches `filesDir/gameport-cckit/sysroot/usr/lib/aarch64-linux-android/30`. The app therefore reports Zig/Clang as not ready and skips the external compiler. Fixed on this branch by staging into directory `30`.

2. **The CI verifier was hiding the actual Zig binary format.** The APK build completed successfully, but the workflow failed at `llvm-readelf -h libzig.so | grep AArch64`. The workflow now prints `file`, the full ELF header, and dynamic dependencies before asserting the AArch64 machine type. This is diagnostic; it does not prove that the Linux Zig executable can run under Android's Bionic linker.

## Critical unresolved compatibility question

Gradle downloads the upstream archive `zig-aarch64-linux-0.17.0.tar.xz` and renames its executable `zig` to `libzig.so` solely so it can be packaged in the ARM64 JNI directory. Renaming a Linux executable to `.so` does **not** make it an Android shared library or an Android executable. The native process later extracts it and calls `execv()`. It must be verified that this exact binary is executable on Android ARM64/Bionic. A Linux AArch64 ELF can still depend on glibc or a Linux interpreter unavailable on Android.

The current `runTool()` in `app/src/main/cpp/native-lib.cpp` calls `execv()` and exits with status 127 if execution fails, but does not record `errno`. Thus an incompatible executable can look like a compiler that returned no output. Add explicit `errno` diagnostics around `execv`, and run a minimal Android-device smoke test that executes:
- `zig version`
- `zig clang --version`
- a tiny C compile targeting `aarch64-linux-android30`
- a tiny shared-object link with `zig ld.lld`

Do not claim this compiler works on Android until these tests pass on an ARM64 Android runtime.

## Another verified fact

The workflow run `49227859469` built the APK successfully (`assembleDebug` succeeded); it failed only in the post-build Zig ELF verification step. That CI result is not a successful on-device compiler test.

## Guidance for Claude

Please inspect this branch and resolve the Android-hosted compiler problem rather than merely silencing CI:
1. Confirm the Zig archive's ELF interpreter and DT_NEEDED libraries.
2. If the official Linux Zig binary cannot run under Bionic, replace it with an actually Android/Termux-built ARM64 Zig binary or another Android-native compiler/linker toolchain, with a reproducible pinned source and checksum.
3. Do not put an executable in `jniLibs` as though it were a shared library unless the Android packaging/loading implications are handled deliberately. Prefer staging it as an asset and extracting it to app-private storage with executable permissions, if compatible with Android's execution policy.
4. Add a dedicated isolated service smoke test that records stdout, stderr, exit status, signal, and `errno`; it must test the actual executable before beginning ROM analysis.
5. Keep TinyCC as a fallback only after proving its smoke test passes. Avoid treating a CI APK build as proof that the compiler works on the phone.
6. Verify all staged paths agree exactly between Gradle, Kotlin asset extraction, and C++.
