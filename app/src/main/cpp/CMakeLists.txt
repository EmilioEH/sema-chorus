cmake_minimum_required(VERSION 3.22)
project(sematalk CXX)
set(CMAKE_CXX_STANDARD 17)

# get-engine.sh puts llama.cpp's own headers in llama/ and its libraries next to the app's.
if(ANDROID)
  set(ENGINE ${CMAKE_SOURCE_DIR}/../jniLibs/${ANDROID_ABI})
else()
  set(ENGINE ${CMAKE_SOURCE_DIR}/llama/computer)
  find_package(JNI REQUIRED)
endif()
add_library(sematalk SHARED talk.cpp)
target_include_directories(sematalk PRIVATE llama ${JNI_INCLUDE_DIRS})
# The engine is one fixed version, so its older, simpler calls are safe to use.
target_compile_options(sematalk PRIVATE -Wall -Wextra -Werror -Wno-deprecated-declarations)
target_link_libraries(sematalk PRIVATE ${ENGINE}/libllama.so ${ENGINE}/libggml.so ${ENGINE}/libggml-base.so)
if(ANDROID)
  target_link_options(sematalk PRIVATE -Wl,-z,max-page-size=16384)
endif()
