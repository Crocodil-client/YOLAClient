cmake_minimum_required(VERSION 3.22)

project(yola_client_android LANGUAGES CXX)

if(NOT ANDROID)
    message(FATAL_ERROR "YOLA native client must be built with the Android NDK toolchain.")
endif()

if(NOT DEFINED PRELOADER_ANDROID_ROOT OR
   NOT EXISTS "${PRELOADER_ANDROID_ROOT}/include/pl/Mod.hpp")
    message(FATAL_ERROR
        "Set PRELOADER_ANDROID_ROOT to a checkout of LiteLDev/preloader-android.")
endif()

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
add_link_options("-Wl,-z,max-page-size=16384")

add_subdirectory("${PRELOADER_ANDROID_ROOT}" "${CMAKE_BINARY_DIR}/_preloader_android")

find_library(YOLA_LOG_LIBRARY log REQUIRED)

add_library(yola_client SHARED
    src/YolaClient.cpp
)

target_include_directories(yola_client PRIVATE
    "${PRELOADER_ANDROID_ROOT}/include"
)

target_link_libraries(yola_client PRIVATE
    preloader
    "${YOLA_LOG_LIBRARY}"
)

target_compile_options(yola_client PRIVATE
    $<$<COMPILE_LANG_AND_ID:CXX,Clang,GNU>:-Wall -Wextra -Wpedantic>
    $<$<COMPILE_LANG_AND_ID:CXX,Clang,GNU>:-fvisibility=hidden -fvisibility-inlines-hidden>
)

set_target_properties(yola_client PROPERTIES
    OUTPUT_NAME "yola_client"
    CXX_STANDARD 20
    CXX_STANDARD_REQUIRED YES
    CXX_EXTENSIONS NO
)
