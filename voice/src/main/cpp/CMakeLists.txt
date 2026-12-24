cmake_minimum_required(VERSION 3.22)
project(liftvoice C)
# Keep the builder's folder names, and so their username, out of the published library.
get_filename_component(REPO_ROOT "${CMAKE_CURRENT_SOURCE_DIR}/../../../.." ABSOLUTE)
add_compile_options("-ffile-prefix-map=${REPO_ROOT}=." "-ffile-prefix-map=${CMAKE_ANDROID_NDK}=ndk")
include(FetchContent)
set(OPUS_BUILD_SHARED_LIBRARY OFF CACHE BOOL "" FORCE)
set(OPUS_BUILD_TESTING OFF CACHE BOOL "" FORCE)
set(OPUS_BUILD_PROGRAMS OFF CACHE BOOL "" FORCE)
FetchContent_Declare(opus
    URL https://downloads.xiph.org/releases/opus/opus-1.6.1.tar.gz
    URL_HASH SHA256=6ffcb593207be92584df15b32466ed64bbec99109f007c82205f0194572411a1)
FetchContent_MakeAvailable(opus)
add_library(liftvoice SHARED opus_jni.c)
target_link_libraries(liftvoice PRIVATE opus)
target_link_options(liftvoice PRIVATE "-Wl,-z,max-page-size=16384")
