cmake_minimum_required(VERSION 3.22)
project(yola_client_android LANGUAGES CXX)

if(NOT ANDROID)
    message(FATAL_ERROR "Use the Android NDK toolchain.")
endif()
if(NOT DEFINED PRELOADER_ANDROID_ROOT OR
   NOT EXISTS "${PRELOADER_ANDROID_ROOT}/include/pl/Mod.hpp")
    message(FATAL_ERROR "Set PRELOADER_ANDROID_ROOT to LiteLDev/preloader-android.")
endif()
if(NOT DEFINED YOLA_RUST_CORE_LIBRARY OR NOT EXISTS "${YOLA_RUST_CORE_LIBRARY}")
    message(FATAL_ERROR "Build Rust first and pass YOLA_RUST_CORE_LIBRARY.")
endif()

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
add_link_options("-Wl,-z,max-page-size=16384")

add_subdirectory("${PRELOADER_ANDROID_ROOT}" "${CMAKE_BINARY_DIR}/_preloader_android")
find_library(YOLA_LOG_LIBRARY log REQUIRED)

add_library(yola_rust_core STATIC IMPORTED GLOBAL)
set_target_properties(yola_rust_core PROPERTIES IMPORTED_LOCATION "${YOLA_RUST_CORE_LIBRARY}")

add_library(yola_client SHARED src/YolaClient.cpp)
target_include_directories(yola_client PRIVATE "${PRELOADER_ANDROID_ROOT}/include")
target_link_libraries(yola_client PRIVATE preloader yola_rust_core "${YOLA_LOG_LIBRARY}")
target_compile_options(yola_client PRIVATE -Wall -Wextra -Wpedantic)
set_target_properties(yola_client PROPERTIES OUTPUT_NAME "yola_client")
