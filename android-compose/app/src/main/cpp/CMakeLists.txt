#*************************************************************************
#  Copyright (C) 2026  OpenCPN Contributors                              *
#  This program is free software; you can redistribute it and/or modify  *
#  it under the terms of the GNU General Public License as published by  *
#  the Free Software Foundation; either version 2 of the License, or     *
#  (at your option) any later version.                                   *
#*************************************************************************

cmake_minimum_required(VERSION 3.22.1)
project(opencpn_android_core LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

get_filename_component(OCPN_ROOT "${CMAKE_CURRENT_LIST_DIR}/../../../../.." ABSOLUTE)

set(OCPN_CORE_SOURCES
  # Upstream UI-agnostic C++ core components (shared directly with desktop)
  ${OCPN_ROOT}/model/src/ais_bitstring.cpp
  ${OCPN_ROOT}/model/src/geodesic.cpp
  ${OCPN_ROOT}/model/src/georef.cpp
  ${OCPN_ROOT}/libs/N2KParser/src/N2KParser.cpp
  ${OCPN_ROOT}/libs/N2KParser/src/N2kMessages.cpp
  ${OCPN_ROOT}/libs/N2KParser/src/N2kMsg.cpp
  ${OCPN_ROOT}/libs/pugixml/pugixml.cpp

  # Headless Android core, GLES 2/3 renderer, and plugin compatibility layer
  ${CMAKE_CURRENT_LIST_DIR}/src/ocpn_engine.cpp
  ${CMAKE_CURRENT_LIST_DIR}/src/ocpn_plugin_compat.cpp
  ${CMAKE_CURRENT_LIST_DIR}/src/ocpn_gles_renderer.cpp
)

if (ANDROID)
  list(APPEND OCPN_CORE_SOURCES ${CMAKE_CURRENT_LIST_DIR}/src/opencpn_jni.cpp)
endif ()

add_library(opencpn_core SHARED ${OCPN_CORE_SOURCES})

target_compile_definitions(opencpn_core
  PRIVATE
    OCPN_ANDROID_NATIVE=1
    PUGIXML_NO_EXCEPTIONS=0
)

target_include_directories(opencpn_core
  PUBLIC
    ${CMAKE_CURRENT_LIST_DIR}/include
  PRIVATE
    ${CMAKE_CURRENT_LIST_DIR}/wx_shim
    ${OCPN_ROOT}/model/include
    ${OCPN_ROOT}/libs/N2KParser/include
    ${OCPN_ROOT}/libs/pugixml
)

if (ANDROID)
  find_library(ANDROID_LOG_LIB log REQUIRED)
  find_library(ANDROID_GLES2_LIB GLESv2 REQUIRED)
  find_library(ANDROID_EGL_LIB EGL REQUIRED)
  find_library(ANDROID_LIB android REQUIRED)

  target_link_libraries(opencpn_core
    PRIVATE
      ${ANDROID_LOG_LIB}
      ${ANDROID_GLES2_LIB}
      ${ANDROID_EGL_LIB}
      ${ANDROID_LIB}
      dl
  )
else ()
  if (UNIX AND NOT APPLE)
    target_link_libraries(opencpn_core PRIVATE dl)
  endif ()

  option(OCPN_BUILD_ANDROID_CORE_TESTS "Build host smoke tests for Android headless core" OFF)
  if (OCPN_BUILD_ANDROID_CORE_TESTS)
    add_executable(ocpn_android_core_tests
      ${CMAKE_CURRENT_LIST_DIR}/tests/ocpn_core_smoke_test.cpp
    )
    target_link_libraries(ocpn_android_core_tests PRIVATE opencpn_core)
  endif ()
endif ()
