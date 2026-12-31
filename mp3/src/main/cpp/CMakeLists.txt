# LAME 3.100 (lame/, unmodified source, encoder only) and the few calls Mp3Encoder.kt makes to it.
cmake_minimum_required(VERSION 3.22.1)
project(mp3 C)
file(GLOB LAME ${CMAKE_CURRENT_SOURCE_DIR}/lame/*.c)
add_library(mp3 SHARED mp3.c ${LAME})
target_include_directories(mp3 PRIVATE lame)
target_compile_definitions(mp3 PRIVATE STDC_HEADERS HAVE_STDINT_H HAVE_LIMITS_H HAVE_ERRNO_H HAVE_FCNTL_H
    HAVE_STRCHR HAVE_MEMCPY PACKAGE="lame" PACKAGE_VERSION="3.100" ieee754_float32_t=float)
target_compile_options(mp3 PRIVATE -O2 -ffast-math -fvisibility=hidden -ffunction-sections -fdata-sections -w)
target_link_options(mp3 PRIVATE -Wl,--gc-sections -Wl,-z,max-page-size=16384)
target_link_libraries(mp3 m)
