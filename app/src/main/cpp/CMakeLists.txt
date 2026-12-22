# SPDX-License-Identifier: MIT
# Copyright (c) 2026 MTR - Multi Trace Route contributors.
cmake_minimum_required(VERSION 3.22.1)
project(mtrengine LANGUAGES CXX)

if(ANDROID)
    add_library(mtrengine SHARED probe_engine.cpp jni_bridge.cpp)
    target_link_libraries(mtrengine PRIVATE android)
    target_compile_options(mtrengine PRIVATE -fvisibility=hidden -fstack-protector-strong)
    target_link_options(mtrengine PRIVATE
        -Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384
        -Wl,-z,relro -Wl,-z,now)
else()
    add_library(mtrengine STATIC probe_engine.cpp)
endif()

target_compile_features(mtrengine PUBLIC cxx_std_17)
target_compile_options(mtrengine PRIVATE -Wall -Wextra -Wpedantic -Wconversion -Wshadow)
target_include_directories(mtrengine PUBLIC "${CMAKE_CURRENT_SOURCE_DIR}")
