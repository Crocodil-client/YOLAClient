cmake_minimum_required(VERSION 3.22)
project(yola_client_native LANGUAGES CXX)

if(NOT ANDROID)
    message(FATAL_ERROR "YOLA native mod must be built with the Android NDK toolchain.")
endif()

if(NOT ANDROID_ABI STREQUAL "arm64-v8a")
    message(FATAL_ERROR "YOLA native mod currently supports arm64-v8a only.")
endif()

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

include(FetchContent)
FetchContent_Declare(
    preloader_android
    GIT_REPOSITORY https://github.com/LiteLDev/preloader-android.git
    GIT_TAG 0.2.3
)
FetchContent_MakeAvailable(preloader_android)

add_library(yola_client SHARED
    src/YolaClientMod.cpp
)

target_include_directories(yola_client PRIVATE
    "${preloader_android_SOURCE_DIR}/include"
)

target_link_libraries(yola_client PRIVATE preloader)

find_library(android-log log REQUIRED)
target_link_libraries(yola_client PRIVATE ${android-log})

target_compile_options(yola_client PRIVATE
    -Wall
    -Wextra
    -Wpedantic
    -fvisibility=hidden
    -fvisibility-inlines-hidden
)

target_link_options(yola_client PRIVATE
    "-Wl,-z,max-page-size=16384"
)

set_target_properties(yola_client PROPERTIES
    OUTPUT_NAME "yola_client"
    LIBRARY_OUTPUT_DIRECTORY "${CMAKE_BINARY_DIR}/out/${ANDROID_ABI}"
)
