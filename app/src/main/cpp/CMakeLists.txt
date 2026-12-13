cmake_minimum_required(VERSION 3.22.1)
project(gameport_native LANGUAGES C CXX)

# Static runtime/compiler archives are linked into shared Android libraries.
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

include(FetchContent)

# SDL2 is built for Android ARM64 as part of GamePort Studio. This ensures
# the exact SDL shared library and headers are available locally to the port
# pipeline; no SDL installation on the user's device is needed.
set(SDL_SHARED ON CACHE BOOL "" FORCE)
set(SDL_STATIC OFF CACHE BOOL "" FORCE)
set(SDL_TEST OFF CACHE BOOL "" FORCE)
set(SDL_TESTS OFF CACHE BOOL "" FORCE)
set(SDL_INSTALL OFF CACHE BOOL "" FORCE)
set(SDL2_DISABLE_INSTALL ON CACHE BOOL "" FORCE)
FetchContent_Declare(
    sdl2_source
    GIT_REPOSITORY https://github.com/libsdl-org/SDL.git
    GIT_TAG release-2.30.11
    GIT_SHALLOW TRUE
)
FetchContent_MakeAvailable(sdl2_source)

# TinyCC is the embedded C backend used after GB Recompiled emits C.
set(LIBTCC_BUILD_TYPE STATIC CACHE STRING "" FORCE)
set(LIBTCC_TARGET_SPECIFIC_NAME FALSE CACHE BOOL "" FORCE)
set(LIBTCC_INSTALL_RUNTIME TRUE CACHE BOOL "" FORCE)
set(LIBTCC_RUNTIME_PATH "../../../build/cmake-tinycc/gameport_tcc" CACHE STRING "" FORCE)
set(LIBTCC_ENABLE_EXTENSION TRUE CACHE BOOL "" FORCE)
FetchContent_Declare(
    libtcc_source
    GIT_REPOSITORY https://github.com/Alex2804/libtcc-cmake.git
    GIT_TAG 09a037a7d1f8de9fc1aba3baeb37a017132ba1f3
    GIT_SHALLOW FALSE
)
FetchContent_MakeAvailable(libtcc_source)

# Pin the recompiler and its complete C/C++ runtime.
FetchContent_Declare(
    gb_recompiled_source
    GIT_REPOSITORY https://github.com/arcanite24/gb-recompiled.git
    GIT_TAG 9150f87d82fa98abcb6ea22329170463f9702eb8
    GIT_SHALLOW FALSE
)
FetchContent_GetProperties(gb_recompiled_source)
if(NOT gb_recompiled_source_POPULATED)
    FetchContent_Populate(gb_recompiled_source)
endif()

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
add_subdirectory(
    "${gb_recompiled_source_SOURCE_DIR}/recompiler"
    "${CMAKE_CURRENT_BINARY_DIR}/gb-recompiler"
)

# The upstream runtime CMakeLists uses find_package(SDL2). SDL2 has already
# been added above, so expose its target to that runtime configuration.
set(SDL2_FOUND TRUE)
set(SDL2_INCLUDE_DIRS "${sdl2_source_SOURCE_DIR}/include")
# GB Recompiled's runtime calls find_package(SDL2) internally. Since SDL2 is
# supplied by FetchContent here (not an installed SDK package), make that
# lookup deterministic so the real SDL backend and joypad globals are built.
set(_gbrt_cmake "${gb_recompiled_source_SOURCE_DIR}/runtime/CMakeLists.txt")
file(READ "${_gbrt_cmake}" _gbrt_cmake_text)
string(REPLACE "find_package(SDL2 QUIET)" "set(SDL2_FOUND TRUE)" _gbrt_cmake_text "${_gbrt_cmake_text}")
file(WRITE "${_gbrt_cmake}" "${_gbrt_cmake_text}")
add_subdirectory(
    "${gb_recompiled_source_SOURCE_DIR}/runtime"
    "${CMAKE_CURRENT_BINARY_DIR}/gb-runtime"
)

find_library(log-lib log)
find_library(android-lib android)

add_library(gameport-tcc-smoke SHARED tcc-smoke.cpp)
target_link_libraries(gameport-tcc-smoke PRIVATE libtcc ${log-lib} ${android-lib})

add_library(gameport-native SHARED native-lib.cpp)
target_compile_features(gameport-native PRIVATE cxx_std_20)
target_link_libraries(gameport-native PRIVATE
    libtcc
    gbrecomp_core
    "-Wl,--whole-archive"
    gbrt
    "-Wl,--no-whole-archive"
    SDL2
    ${log-lib}
    ${android-lib}
)
