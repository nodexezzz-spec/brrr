cmake_minimum_required(VERSION 3.22.1)
project(gameport_player LANGUAGES C CXX)

# Build the exact same ARM64 native runtime bundle as GamePort Studio.
add_subdirectory("${CMAKE_CURRENT_LIST_DIR}/../../../../app/src/main/cpp"
                 "${CMAKE_CURRENT_BINARY_DIR}/gameport-native")

# Placeholder replaced with the ROM-specific linked SDL_main library by the
# on-device APK builder before signing.
add_library(main SHARED main_stub.c)
