# On-device GB compiler feasibility spike

This branch is a technical spike, not a finished ROM-to-APK feature.

## Findings

- GB Recompiled has an Android generator for one ROM at a time. Its documented Android target is `arm64-v8a`, landscape/fullscreen, and controller-first; it still expects an external SDL2 source checkout, Android SDK/NDK, Gradle and a host-built `gbrecomp`.
- GB Recompiled's recompiler is C++20 and emits portable C plus a C runtime. TinyCC/libtcc is a C compiler, so it cannot replace the C++20 recompiler. The viable split is to compile the analyzer/recompiler into GamePort Studio's native JNI library ahead of time, then use an embedded ARM64 libtcc to compile generated C on the phone.
- The libtcc-cmake project documents Android ARM64 support and includes an Android integration sample using `TCC_OUTPUT_MEMORY` and `tcc_relocate`. This is a more plausible on-device compiler than trying to execute the Linux NDK Clang binary on Android.
- This spike packages TinyCC's native library and Android headers/runtime assets in GamePort Studio, then exposes a button that compiles a tiny C function and runs it in memory. It does not yet invoke GB Recompiled or create a game APK.

## Current spike scope

1. Build the ARM64 libtcc native library as part of the Android app.
2. Package its Android include files and `libtcc1` source assets in the app.
3. Run a small C expression through TinyCC from JNI and expect `42`.
4. Keep this experiment on a separate branch until the APK build and on-device test pass.

## Remaining work before a real local port

1. Build the pinned GB Recompiled core as an Android JNI library. Its CLI currently assumes a desktop process, filesystem paths and C++ runtime; an Android entry point/progress API is still needed.
2. Adapt the generated project to use the embedded compiler. TinyCC must compile every generated game C unit and the GB runtime, with the correct Android headers, ABI, linker symbols and SDL2 libraries.
3. Package a per-game Android application from a local template: activity classes, manifest, resources, SDL2 shared library, generated game library, saves and metadata.
4. Sign and align the generated APK locally, then offer it through Android's document picker/installer flow.
5. Test the compiler and generated game on a real ARM64 Android device. CI can prove that the app compiles and packages the compiler, but cannot prove that in-memory native code execution or a game runs correctly on the user's device.

## Android and security considerations

- Android 14+ requires dynamically loaded files to be read-only before loading. This spike uses TinyCC's in-memory output mode rather than writing a new executable library to disk, but actual ARM64 memory execution still needs device testing.
- GamePort Studio should compile only the ROM selected locally by the user. ROM-derived C code is executable code and must remain inside the app's private process/storage; it must not be sent to a server or silently shared.
- TinyCC/libtcc-cmake carries LGPL obligations. Before distributing an APK containing it, include the required notices and make the corresponding source and modifications available under the applicable license terms.
- GB Recompiled remains experimental; successful code generation is not proof that every GB/GBC game works.

## Pinned compiler source

The spike pins `Alex2804/libtcc-cmake` at commit `09a037a7d1f8de9fc1aba3baeb37a017132ba1f3`. Its README documents Android ARM64 support and points to its Android sample.

References:
- [GB Recompiled Android workflow](https://github.com/arcanite24/gb-recompiled/blob/main/ANDROID.md)
- [GB Recompiled CGB status](https://github.com/arcanite24/gb-recompiled/blob/main/GBC.md)
- [libtcc-cmake](https://github.com/Alex2804/libtcc-cmake)
- [libtcc Android sample](https://github.com/Alex2804/libtcc-cmake-android)
- [Android 14 dynamic-code-loading requirement](https://developer.android.com/about/versions/14/behavior-changes-14#safer-dynamic-code-loading)
