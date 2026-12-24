//*************************************************************************
//  Copyright (C) 2026  OpenCPN Contributors                              *
//  This program is free software; you can redistribute it and/or modify  *
//  it under the terms of the GNU General Public License as published by  *
//  the Free Software Foundation; either version 2 of the License, or     *
//  (at your option) any later version.                                   *
//*************************************************************************

#include "ocpn_gles_renderer.h"

#include <cmath>
#include <vector>

#include "model/georef.h"

#ifdef __ANDROID__
#include <GLES2/gl2.h>
#include <android/log.h>
#endif

namespace ocpn::render {

namespace {

constexpr double kPi = 3.14159265358979323846;

#ifdef __ANDROID__
constexpr const char* kVertexShaderSrc = R"(
  attribute vec2 aPos;
  uniform float uPointSize;
  void main() {
    gl_Position = vec4(aPos, 0.0, 1.0);
    gl_PointSize = uPointSize;
  }
)";

constexpr const char* kFragmentShaderSrc = R"(
  precision mediump float;
  uniform vec4 uColor;
  void main() {
    gl_FragColor = uColor;
  }
)";

GLuint CompileShader(GLenum type, const char* src) {
  GLuint shader = glCreateShader(type);
  glShaderSource(shader, 1, &src, nullptr);
  glCompileShader(shader);
  GLint ok = 0;
  glGetShaderiv(shader, GL_COMPILE_STATUS, &ok);
  if (!ok) {
    char log[256];
    glGetShaderInfoLog(shader, sizeof(log), nullptr, log);
    __android_log_print(ANDROID_LOG_ERROR, "OpenCPN-GLES", "Shader compile error: %s", log);
    glDeleteShader(shader);
    return 0;
  }
  return shader;
}

void LatLonToNdc(double lat, double lon, const engine::ViewportState& vp,
                 float* out_x, float* out_y) {
  // Project using upstream OpenCPN Mercator projection (model/src/georef.cpp).
  double x_m = 0.0;
  double y_m = 0.0;
  toSM(lat, lon, vp.center_lat_deg, vp.center_lon_deg, &x_m, &y_m);

  // Convert scale denominator to meters-per-pixel (assume ~96 logical DPI baseline,
  // scaled cleanly by zoom_scale).
  const double meters_per_px = std::max(0.25, vp.zoom_scale / 3780.0);
  const double half_w = std::max(1.0, vp.width_px * 0.5);
  const double half_h = std::max(1.0, vp.height_px * 0.5);

  *out_x = static_cast<float>((x_m / meters_per_px) / half_w);
  *out_y = static_cast<float>((y_m / meters_per_px) / half_h);
}

void DrawPrimitives(GLint pos_attr, GLint color_uniform, GLint point_size_uniform,
                    GLenum mode, const std::vector<float>& verts,
                    float r, float g, float b, float a,
                    float line_width = 2.0f, float point_size = 10.0f) {
  if (verts.empty()) return;
  glUniform4f(color_uniform, r, g, b, a);
  glUniform1f(point_size_uniform, point_size);
  glLineWidth(line_width);
  glVertexAttribPointer(static_cast<GLuint>(pos_attr), 2, GL_FLOAT, GL_FALSE, 0, verts.data());
  glEnableVertexAttribArray(static_cast<GLuint>(pos_attr));
  glDrawArrays(mode, 0, static_cast<GLsizei>(verts.size() / 2));
}
#endif

}  // namespace

void GlesChartRenderer::ReleaseGpuResources() {
#ifdef __ANDROID__
  if (program_ != 0) {
    glDeleteProgram(program_);
    program_ = 0;
  }
#endif
  pos_attr_ = -1;
  color_uniform_ = -1;
  point_size_uniform_ = -1;
  initialized_ = false;
}

void GlesChartRenderer::OnSurfaceCreated() {
  ReleaseGpuResources();
  paused_ = false;
#ifdef __ANDROID__
  GLuint vs = CompileShader(GL_VERTEX_SHADER, kVertexShaderSrc);
  GLuint fs = CompileShader(GL_FRAGMENT_SHADER, kFragmentShaderSrc);
  if (!vs || !fs) return;

  GLuint prog = glCreateProgram();
  glAttachShader(prog, vs);
  glAttachShader(prog, fs);
  glLinkProgram(prog);
  glDeleteShader(vs);
  glDeleteShader(fs);

  GLint linked = 0;
  glGetProgramiv(prog, GL_LINK_STATUS, &linked);
  if (!linked) {
    glDeleteProgram(prog);
    return;
  }

  program_ = prog;
  pos_attr_ = glGetAttribLocation(prog, "aPos");
  color_uniform_ = glGetUniformLocation(prog, "uColor");
  point_size_uniform_ = glGetUniformLocation(prog, "uPointSize");
  initialized_ = true;
#else
  initialized_ = true;
#endif
}

void GlesChartRenderer::OnSurfacePaused() {
  paused_ = true;
  ReleaseGpuResources();
}

void GlesChartRenderer::OnSurfaceResumed() {
  paused_ = false;
}

void GlesChartRenderer::OnSurfaceDraw(const engine::EngineSnapshot& snapshot,
                                      const std::vector<engine::ChartSummary>& charts) {
#ifdef __ANDROID__
  if (paused_) return;
  if (!initialized_) {
    OnSurfaceCreated();
  }
  const auto& vp = snapshot.viewport;
  if (vp.width_px <= 0 || vp.height_px <= 0) return;

  glViewport(0, 0, vp.width_px, vp.height_px);
  glEnable(GL_BLEND);
  glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);

  // Clean nautical deep-water chartplotter palette (Navionics-inspired).
  glClearColor(0.067f, 0.165f, 0.275f, 1.0f);
  glClear(GL_COLOR_BUFFER_BIT);

  if (!initialized_ || program_ == 0) return;
  glUseProgram(program_);

  // 1. Nautical lat/lon graticule grid
  const double step_deg = (vp.zoom_scale > 250000.0) ? 0.5
                        : (vp.zoom_scale > 80000.0)  ? 0.1
                                                     : 0.02;
  const double base_lat = std::floor(vp.center_lat_deg / step_deg) * step_deg;
  const double base_lon = std::floor(vp.center_lon_deg / step_deg) * step_deg;
  std::vector<float> grid_verts;
  grid_verts.reserve(160);
  for (int i = -6; i <= 6; ++i) {
    float x0, y0, x1, y1;
    LatLonToNdc(base_lat + i * step_deg, base_lon - 8 * step_deg, vp, &x0, &y0);
    LatLonToNdc(base_lat + i * step_deg, base_lon + 8 * step_deg, vp, &x1, &y1);
    grid_verts.insert(grid_verts.end(), {x0, y0, x1, y1});

    LatLonToNdc(base_lat - 8 * step_deg, base_lon + i * step_deg, vp, &x0, &y0);
    LatLonToNdc(base_lat + 8 * step_deg, base_lon + i * step_deg, vp, &x1, &y1);
    grid_verts.insert(grid_verts.end(), {x0, y0, x1, y1});
  }
  DrawPrimitives(pos_attr_, color_uniform_, point_size_uniform_,
                 GL_LINES, grid_verts, 0.25f, 0.45f, 0.65f, 0.32f, 1.5f);

  // 1b. Scanned chart footprints (BSB/S-57/CM93 extents)
  for (const auto& chart : charts) {
    if (chart.max_lat <= chart.min_lat || chart.max_lon <= chart.min_lon) continue;
    float x0, y0, x1, y1, x2, y2, x3, y3;
    LatLonToNdc(chart.min_lat, chart.min_lon, vp, &x0, &y0);
    LatLonToNdc(chart.min_lat, chart.max_lon, vp, &x1, &y1);
    LatLonToNdc(chart.max_lat, chart.max_lon, vp, &x2, &y2);
    LatLonToNdc(chart.max_lat, chart.min_lon, vp, &x3, &y3);
    std::vector<float> box = {x0, y0, x1, y1, x2, y2, x3, y3, x0, y0};
    DrawPrimitives(pos_attr_, color_uniform_, point_size_uniform_,
                   GL_LINE_STRIP, box, 0.35f, 0.80f, 0.95f, 0.65f, 2.0f);
  }

  // 2. Routes & waypoints
  for (const auto& route : snapshot.routes) {
    if (route.waypoints.empty()) continue;
    std::vector<float> line_verts;
    line_verts.reserve(route.waypoints.size() * 2);
    for (const auto& wp : route.waypoints) {
      float x, y;
      LatLonToNdc(wp.lat_deg, wp.lon_deg, vp, &x, &y);
      line_verts.push_back(x);
      line_verts.push_back(y);
    }
    if (route.waypoints.size() >= 2) {
      if (route.active) {
        DrawPrimitives(pos_attr_, color_uniform_, point_size_uniform_,
                       GL_LINE_STRIP, line_verts, 1.0f, 0.28f, 0.52f, 0.95f, 5.0f);
      } else {
        DrawPrimitives(pos_attr_, color_uniform_, point_size_uniform_,
                       GL_LINE_STRIP, line_verts, 0.65f, 0.78f, 0.92f, 0.65f, 3.0f);
      }
    }
    DrawPrimitives(pos_attr_, color_uniform_, point_size_uniform_,
                   GL_POINTS, line_verts, 1.0f, 0.85f, 0.25f, 1.0f, 2.0f, 16.0f);
  }

  // 3. AIS targets + heading vectors
  for (const auto& target : snapshot.ais_targets) {
    float tx, ty;
    LatLonToNdc(target.lat_deg, target.lon_deg, vp, &tx, &ty);
    const bool alert = (target.alert_state != 0);
    const float r = alert ? 1.0f : 0.20f;
    const float g = alert ? 0.25f : 0.92f;
    const float b = alert ? 0.25f : 0.55f;

    std::vector<float> pt = {tx, ty};
    DrawPrimitives(pos_attr_, color_uniform_, point_size_uniform_,
                   GL_POINTS, pt, r, g, b, 1.0f, 2.0f, 18.0f);

    if (std::isfinite(target.cog_deg)) {
      double rad = (90.0 - target.cog_deg) * kPi / 180.0;
      float vx = tx + static_cast<float>(std::cos(rad) * 0.045);
      float vy = ty + static_cast<float>(std::sin(rad) * 0.045);
      std::vector<float> vec = {tx, ty, vx, vy};
      DrawPrimitives(pos_attr_, color_uniform_, point_size_uniform_,
                     GL_LINES, vec, r, g, b, 0.9f, 3.0f);
    }
  }

  // 4. Ownship marker + COG vector
  float ox, oy;
  LatLonToNdc(snapshot.ownship.lat_deg, snapshot.ownship.lon_deg, vp, &ox, &oy);
  const double cog_deg = std::isfinite(snapshot.ownship.cog_deg) ? snapshot.ownship.cog_deg : 0.0;
  const double rad = (90.0 - cog_deg) * kPi / 180.0;
  const float aspect = static_cast<float>(vp.height_px) / std::max(1.0f, static_cast<float>(vp.width_px));
  const float size = 0.045f;
  const float bow_x = ox + static_cast<float>(std::cos(rad)) * size * aspect;
  const float bow_y = oy + static_cast<float>(std::sin(rad)) * size;
  const float port_x = ox + static_cast<float>(std::cos(rad + 2.4)) * size * 0.7f * aspect;
  const float port_y = oy + static_cast<float>(std::sin(rad + 2.4)) * size * 0.7f;
  const float stbd_x = ox + static_cast<float>(std::cos(rad - 2.4)) * size * 0.7f * aspect;
  const float stbd_y = oy + static_cast<float>(std::sin(rad - 2.4)) * size * 0.7f;

  std::vector<float> ship_tri = {bow_x, bow_y, port_x, port_y, stbd_x, stbd_y};
  DrawPrimitives(pos_attr_, color_uniform_, point_size_uniform_,
                 GL_TRIANGLES, ship_tri, 1.0f, 0.34f, 0.20f, 1.0f);

  std::vector<float> cog_line = {
      ox, oy,
      ox + static_cast<float>(std::cos(rad)) * 0.14f * aspect,
      oy + static_cast<float>(std::sin(rad)) * 0.14f};
  DrawPrimitives(pos_attr_, color_uniform_, point_size_uniform_,
                 GL_LINES, cog_line, 1.0f, 0.85f, 0.25f, 0.9f, 3.0f);
#else
  (void)snapshot;
#endif
}

}  // namespace ocpn::render
