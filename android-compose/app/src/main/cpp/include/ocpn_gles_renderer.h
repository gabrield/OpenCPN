//*************************************************************************
//  Copyright (C) 2026  OpenCPN Contributors                              *
//  This program is free software; you can redistribute it and/or modify  *
//  it under the terms of the GNU General Public License as published by  *
//  the Free Software Foundation; either version 2 of the License, or     *
//  (at your option) any later version.                                   *
//*************************************************************************

#pragma once

#include "ocpn_engine_api.h"

namespace ocpn::render {

// Pure OpenGL ES 2.0/3.0 chartplotter renderer (zero wxGLCanvas / qopengl.h).
// Driven directly by Android's GLSurfaceView / SurfaceView EGL context.
//
// TODO(maintainer): Wire EGL pause/resume lifecycle callbacks from Android
// GLSurfaceView / SurfaceHolder so GPU texture caches and VBOs are released on
// surface destruction and rebuilt cleanly on OnSurfaceCreated().
class GlesChartRenderer {
public:
  GlesChartRenderer() = default;
  ~GlesChartRenderer() = default;

  void OnSurfaceCreated();
  void OnSurfaceDraw(const engine::EngineSnapshot& snapshot,
                     const std::vector<engine::ChartSummary>& charts);

private:
  bool initialized_ = false;
  uint32_t program_ = 0;
  int32_t pos_attr_ = -1;
  int32_t color_uniform_ = -1;
  int32_t point_size_uniform_ = -1;
};

}  // namespace ocpn::render
