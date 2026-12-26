cmake_minimum_required(VERSION 3.16)
project(lingxi_pinyin LANGUAGES CXX)

file(GLOB PINYIN_SOURCES CONFIGURE_DEPENDS share/*.cpp)
add_library(lingxi_pinyin SHARED lingxi_pinyin.cpp ${PINYIN_SOURCES})
target_include_directories(lingxi_pinyin PRIVATE include)
target_compile_features(lingxi_pinyin PRIVATE cxx_std_11)
target_compile_options(lingxi_pinyin PRIVATE -fvisibility=hidden)

add_custom_command(TARGET lingxi_pinyin POST_BUILD
  COMMAND "${CMAKE_COMMAND}" -E copy_if_different "$<TARGET_FILE:lingxi_pinyin>"
          "${CMAKE_CURRENT_SOURCE_DIR}/../../lib/${ANDROID_ABI}/liblingxi_pinyin.so")
