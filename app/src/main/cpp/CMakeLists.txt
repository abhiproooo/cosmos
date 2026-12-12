cmake_minimum_required(VERSION 3.22)
project(cosmos-native LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

# Android NDK toolchain sets ANDROID_ABI, ANDROID_PLATFORM, etc.
add_library(cosmos STATIC
    src/math.cpp
    src/tessellation.cpp
    src/cutter.cpp
    src/interpolator.cpp
    src/jni.cpp
)

target_include_directories(cosmos PRIVATE include)

# Link against Android's OpenGL ES 3.0 and the C++ shared runtime.
target_link_libraries(cosmos
    GLESv3
    EGL
    android
    log
    c++_shared
)

set_target_properties(cosmos PROPERTIES
    POSITION_INDEPENDENT_CODE ON
)
