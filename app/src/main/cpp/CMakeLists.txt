cmake_minimum_required(VERSION 3.22.1)
project(yola_game_runtime LANGUAGES CXX)

if(NOT ANDROID)
    message(FATAL_ERROR "YOLA's native game backend must be built with the Android NDK.")
endif()

# SweetLoader's bundled GlossHook binary is arm64-only. Keep the regular YOLA
# launcher buildable on armeabi-v7a, but never package a fake 32-bit game runtime.
if(CMAKE_ANDROID_ARCH_ABI STREQUAL "arm64-v8a")
    add_subdirectory(sweetloader)
else()
    message(STATUS "SweetLoader game runtime is disabled for ${CMAKE_ANDROID_ARCH_ABI}; launcher remains available.")
endif()
