cmake_minimum_required(VERSION 3.22.1)
project(gameport_native LANGUAGES C CXX)

# TinyCC is embedded as a native library. It is compiled into GamePort Studio;
# no compiler executable, SDK, network access or shell is needed on the phone.
include(FetchContent)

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

find_library(log-lib log)
find_library(android-lib android)

add_library(gameport-native SHARED native-lib.cpp)
target_compile_features(gameport-native PRIVATE cxx_std_17)
target_link_libraries(gameport-native PRIVATE libtcc ${log-lib} ${android-lib})
