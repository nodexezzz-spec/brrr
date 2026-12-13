# Parallel compiler race

Branch: `parallel-compiler-race`

## Intended behavior
The engine race coordinator starts all installed compiler backends concurrently. Candidate display/registration order is Clang/LLVM, Zig, GCC, cproc, then TinyCC as the final fallback (all available candidates still race concurrently). A backend wins only after its output passes the supplied artifact validator. Failed or invalid outputs cannot win; once a valid artifact wins, remaining tasks are cancelled and reported as race losers.

## Candidate backends
1. Clang/LLVM
2. Zig
3. GCC
4. cproc
5. TinyCC (último recurso)

## Important implementation boundary
This commit adds the compiler-race orchestration contract, not five compiler distributions. The current Android APK contains TinyCC only. Clang, Zig, GCC and cproc are reported as unavailable until Android ARM64-hosted compiler binaries/libraries, their matching Android sysroot/linker setup, and executable smoke tests are bundled. NDK's normal Linux-host clang binary cannot simply be copied into an Android APK and run on the phone.

The existing production GB recompiler still calls TinyCC directly. It must not be switched to the race until each backend has a real Android ARM64 implementation and passes a compile + shared-link + ELF validation test. This avoids presenting placeholder commands or five copies of TinyCC as five independent compilers.

## Required backend acceptance test
Each backend must compile the same small C fixture to an Android ARM64 `.so`, link against the same GamePort/SDL2 runtime contract, pass ELF64 little-endian ET_DYN EM_AARCH64 validation, and be load-tested in the isolated process. Only then should it be enabled in the race.


## External process backend implementation (new)
`ExternalCompilerBackend.kt` now contains actual process launchers for Clang, Zig, GCC and cproc. They use separate output directories, compile the same source list, enforce a timeout/cancellation check, collect compiler output, and reject results unless the file is ELF64 little-endian ET_DYN for AArch64. They do not silently substitute one compiler for another.

Expected app-private executable locations:
- `filesDir/toolchains/clang/bin/clang`
- `filesDir/toolchains/zig/zig`
- `filesDir/toolchains/gcc/bin/aarch64-linux-android-gcc`
- `filesDir/toolchains/cproc/bin/cproc`

**Still not complete:** those binaries are not packaged/downloaded by this commit, and this process-backend factory is not yet connected to the native ROM code-generation path. TinyCC remains the existing JNI backend and has not yet been adapted as the fifth concurrent participant. Until those integration steps and device smoke tests pass, the app must report the missing backends as unavailable rather than claim five-way compilation.


## Verified blocker: cproc cannot be a shared-library winner
The upstream cproc documentation explicitly lists position-independent code generation (shared libraries/modules/PIEs) as not implemented. Since the GamePort result must be an Android ARM64 shared object, cproc is deliberately excluded from the available backend factory rather than allowed to produce an invalid artifact. It remains listed in the requested lineup as blocked, not as a functioning compiler. See the upstream cproc README: https://github.com/michaelforney/cproc#whats-missing.

The external command adapters now use Android target arguments for Clang and Zig, define `main=SDL_main`, and point GCC at the Android-hosted `aarch64-unknown-linux-android-gcc` executable name. The app still needs actual toolchain installation/packaging, and the production native recompiler is still TinyCC-only.
