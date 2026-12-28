cmake_minimum_required(VERSION 3.22.1)
project(livetraductor LANGUAGES C)
add_library(live SHARED live.c)
target_compile_options(live PRIVATE -Wall -Wextra -Werror -Wno-unused-parameter)
target_link_options(live PRIVATE -Wl,-z,max-page-size=16384)
target_include_directories(live PRIVATE "${MT}/include" "${DEPS}/tiny/include")
target_link_libraries(live PRIVATE "${DEPS}/tiny/target/aarch64-linux-android/release/libtinyasr.a"
    "${MT}/lib/libvoxnexus-mt.so" "${MT}/lib/libggml.so" dl log m)
