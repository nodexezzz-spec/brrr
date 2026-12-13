# On-device compiler setup (GamePort Studio 0.14.0)

The Android APK now bundles the statically linked Zig 0.17.0 AArch64 Linux executable as `lib/arm64-v8a/libzig.so`. It runs on Android ARM64 and provides the Clang 22 and LLD 22 drivers through the `zig clang` and `zig ld.lld` subcommands. The build downloads the official archive and verifies its pinned SHA-256 before packaging.

The build also stages a data-only Android NDK sysroot for API 26:
- Bionic headers from NDK 27.2.12479018.
- Zig 0.17.0 Clang builtin headers.
- API 26 `crtbegin_so.o`, `crtend_so.o`, `libc.so`, `libm.so`, and `libdl.so` linker stubs.
- NDK `libclang_rt.builtins-aarch64-android.a`.

At runtime, `PortBuildService` extracts the sysroot into the app's private files directory and copies the executable from Android's extracted native-library directory. The JNI build compiles each GB Recompiled C translation unit with Zig's Clang targeting `aarch64-linux-android26`, then links the objects with Zig's LLD against the Android sysroot and `libgameport-native.so`.

## Compiler status

1. **Zig 0.17.0 / Clang 22 / LLD 22** — bundled ARM64 on-device compiler toolchain. Clang and LLD are drivers shipped inside Zig, not separate independent compilers.
2. **TinyCC** — integrated final fallback.
3. **GCC** — not bundled or enabled; no Android-hosted GCC package has passed the required device/link test.
4. **cproc** — excluded because upstream documents that PIC/shared-library output is not implemented.

This version does not claim five independent compilers. It contains one complete external Android-hosted compiler toolchain plus TinyCC fallback. CI verifies the executable's ARM64 ELF header and the required sysroot assets inside the APK; this is not a substitute for running the toolchain on a physical Samsung device or successfully recompiling every ROM.

## References

- Zig Android on-device compiler implementation and pinned release: https://github.com/Nycolazs/LASRecomp-Android-Plus/blob/main/docs/android-ondevice-build.md
- Zig 0.17.0 archive SHA-256 pin: https://github.com/Nycolazs/LASRecomp-Android-Plus/blob/main/tools/fetch_zig.sh
