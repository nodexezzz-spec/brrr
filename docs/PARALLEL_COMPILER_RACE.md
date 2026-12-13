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
