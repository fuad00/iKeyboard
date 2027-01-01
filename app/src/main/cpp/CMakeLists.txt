cmake_minimum_required(VERSION 3.24)
project(hcvoice LANGUAGES CXX)

if(ANDROID_ABI STREQUAL "arm64-v8a")
    set(triple aarch64-linux-android)
elseif(ANDROID_ABI STREQUAL "x86_64")
    set(triple x86_64-linux-android)
else()
    message(FATAL_ERROR "Unsupported TinyASR ABI: ${ANDROID_ABI}")
endif()

find_program(CARGO cargo HINTS "$ENV{HOME}/.cargo/bin" REQUIRED)
set(crate "${CMAKE_CURRENT_SOURCE_DIR}/tinyasr")
set(target_dir "${CMAKE_CURRENT_BINARY_DIR}/cargo")
set(runtime "${target_dir}/${triple}/release/libtinyasr.a")
file(GLOB_RECURSE sources CONFIGURE_DEPENDS "${crate}/src/*.rs")
add_custom_command(OUTPUT "${runtime}"
    COMMAND "${CARGO}" build --manifest-path "${crate}/Cargo.toml"
            --frozen --release --features c-api --target "${triple}" --target-dir "${target_dir}"
    DEPENDS ${sources} "${crate}/Cargo.toml" "${crate}/Cargo.lock"
    VERBATIM)
add_custom_target(tinyasr_runtime DEPENDS "${runtime}")
add_library(hcvoice SHARED voice.cpp)
add_dependencies(hcvoice tinyasr_runtime)
target_include_directories(hcvoice PRIVATE "${crate}/include")
target_compile_features(hcvoice PRIVATE cxx_std_17)
target_link_libraries(hcvoice PRIVATE "${runtime}" android dl log m)
