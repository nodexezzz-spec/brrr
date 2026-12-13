cmake_minimum_required(VERSION 3.22.1)
project(gameport_native LANGUAGES C CXX)

include(FetchContent)

# TinyCC is the embedded C backend used after GB Recompiled emits C.
set(LIBTCC_BUILD_TYPE STATIC CACHE STRING "" FORCE)
set(LIBTCC_TARGET_SPECIFIC_NAME FALSE CACHE BOOL "" FORCE)
set(LIBTCC_INSTALL_RUNTIME TRUE CACHE BOOL "" FORCE)
set(LIBTCC_RUNTIME_PATH "gameport_tcc" CACHE STRING "" FORCE)
set(LIBTCC_ENABLE_EXTENSION TRUE CACHE BOOL "" FORCE)
FetchContent_Declare(
    libtcc_source
    GIT_REPOSITORY https://github.com/Alex2804/libtcc-cmake.git
    GIT_TAG 09a037a7d1f8de9fc1aba3baeb37a017132ba1f3
    GIT_SHALLOW FALSE
)
FetchContent_MakeAvailable(libtcc_source)

# Integrate the actual GB/GBC static recompiler core into the Android native
# library. Pin the source revision so generated output is reproducible.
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

# Stage TinyCC headers/runtime sources as Android assets. The source layout is
# checked by CI; the APK asset path is app/src/main/assets/gameport_tcc.
set(GAMEPORT_TCC_ASSETS "${CMAKE_CURRENT_SOURCE_DIR}/../assets/gameport_tcc")
file(MAKE_DIRECTORY "${GAMEPORT_TCC_ASSETS}")
if(EXISTS "${libtcc_source_SOURCE_DIR}/runtime/android/include")
    file(COPY "${libtcc_source_SOURCE_DIR}/runtime/android/include"
         DESTINATION "${GAMEPORT_TCC_ASSETS}")
endif()
if(EXISTS "${libtcc_source_SOURCE_DIR}/extension/runtime/libtcc1_src")
    file(COPY "${libtcc_source_SOURCE_DIR}/extension/runtime/libtcc1_src"
         DESTINATION "${GAMEPORT_TCC_ASSETS}")
endif()

find_library(log-lib log)
find_library(android-lib android)

add_library(gameport-native SHARED native-lib.cpp)
target_compile_features(gameport-native PRIVATE cxx_std_20)
target_link_libraries(gameport-native PRIVATE
    libtcc
    gbrecomp_core
    ${log-lib}
    ${android-lib}
)
