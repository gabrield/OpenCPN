//*************************************************************************
//  Copyright (C) 2026  OpenCPN Contributors                              *
//  This program is free software; you can redistribute it and/or modify  *
//  it under the terms of the GNU General Public License as published by  *
//  the Free Software Foundation; either version 2 of the License, or     *
//  (at your option) any later version.                                   *
//*************************************************************************

#pragma once

#include <cstdint>
#include <limits>
#include <string>
#include <vector>

namespace ocpn::engine {

constexpr double kNaN = std::numeric_limits<double>::quiet_NaN();

struct OwnshipState {
  double lat_deg = 0.0;
  double lon_deg = 0.0;
  double cog_deg = kNaN;
  double sog_knots = kNaN;
  double hdt_deg = kNaN;
  double depth_meters = kNaN;
  bool gps_valid = false;
  int64_t timestamp_utc_ms = 0;
};

struct AisTarget {
  int32_t mmsi = 0;
  std::string name;
  std::string callsign;
  double lat_deg = 0.0;
  double lon_deg = 0.0;
  double cog_deg = 0.0;
  double sog_knots = 0.0;
  double heading_deg = 0.0;
  int32_t nav_status = 15;          // ais_nav_status::UNDEFINED
  int32_t transponder_class = 0;    // 0=ClassA, 1=ClassB, 2=AtoN
  double cpa_nm = 0.0;
  double tcpa_min = 0.0;
  bool cpa_valid = false;
  int32_t alert_state = 0;          // 0=None, 1=AlertSet
  int64_t last_update_utc_ms = 0;
};

struct ViewportState {
  int32_t width_px = 0;
  int32_t height_px = 0;
  double center_lat_deg = 41.5236;
  double center_lon_deg = -70.6731;
  double zoom_scale = 50000.0;      // Chart scale denominator (e.g. 1:50000)
  double rotation_deg = 0.0;        // 0 = North-Up
};

enum class RouteCommandType : int32_t {
  kCreateWaypoint = 0,
  kDeleteWaypoint = 1,
  kActivateRoute = 2,
  kDeactivateRoute = 3,
  kAppendRoutePoint = 4,
  kImportGpxFile = 5
};

struct RouteCommand {
  RouteCommandType type = RouteCommandType::kCreateWaypoint;
  std::string route_guid;
  std::string waypoint_guid;
  std::string name;
  double lat_deg = 0.0;
  double lon_deg = 0.0;
  std::string gpx_path;
};

struct WaypointSummary {
  std::string guid;
  std::string name;
  double lat_deg = 0.0;
  double lon_deg = 0.0;
};

struct RouteSummary {
  std::string guid;
  std::string name;
  bool active = false;
  double total_distance_nm = 0.0;
  std::vector<WaypointSummary> waypoints;
};

enum class PluginCompatStatus : int32_t {
  kActiveHeadless = 0,
  kActiveProxied = 1,
  kDisabled = 2,
  kQuarantined = 3,
  kLoadError = 4
};

struct PluginAction {
  int32_t action_id = 0;
  std::string label;
  bool visible = true;
  bool toggled = false;
};

struct PluginSummary {
  std::string id;
  std::string common_name;
  std::string version;
  PluginCompatStatus status = PluginCompatStatus::kDisabled;
  std::string status_reason;
  bool overlay_enabled = false;
  std::vector<PluginAction> actions;
};

struct ChartSummary {
  std::string path;
  std::string format;  // "S57", "BSB", "CM93"
  double min_lat = 0.0;
  double max_lat = 0.0;
  double min_lon = 0.0;
  double max_lon = 0.0;
};

struct EngineSnapshot {
  bool initialized = false;
  int32_t loaded_chart_count = 0;
  OwnshipState ownship;
  ViewportState viewport;
  std::vector<AisTarget> ais_targets;
  std::vector<RouteSummary> routes;
  std::vector<PluginSummary> plugins;
};

// Lifecycle & Chart Directory Initialization (paths resolved via Android SAF / app storage).
bool InitEngine(const std::string& chart_dir,
                const std::string& data_dir = "",
                const std::string& plugin_dir = "");
void ShutdownEngine();

// Rendering & Viewport (called on EGL / GLSurfaceView render thread)
void SetViewport(const ViewportState& vp);
void OnSurfaceCreated();
void OnSurfacePaused();
void OnSurfaceResumed();
void OnSurfaceDraw(int32_t width_px, int32_t height_px,
                   double center_lat_deg, double center_lon_deg,
                   double zoom_scale);

// State Queries (thread-safe snapshots for Kotlin StateFlow repository)
OwnshipState GetOwnshipState();
std::vector<AisTarget> GetAisTargets();
std::vector<PluginSummary> GetPlugins();
EngineSnapshot GetEngineSnapshot();

// Route / Waypoint Commands (GPX via upstream pugixml + geodesic math)
bool DispatchRouteCommand(const RouteCommand& cmd, std::string* error_out = nullptr);

// Plugin Compatibility Layer Controls
bool SetPluginEnabled(const std::string& plugin_id, bool enabled);
bool TriggerPluginAction(const std::string& plugin_id, int32_t action_id);

// Navigation Data Ingestion (hooked from Android foreground GPS/AIS/TCP/UDP service)
void IngestNmea0183Sentence(const std::string& sentence);
void IngestNmea2000Pgn(uint32_t pgn, const uint8_t* payload, size_t length);
void UpdateOwnshipFix(double lat_deg, double lon_deg,
                      double cog_deg, double sog_knots,
                      double depth_meters, int64_t timestamp_utc_ms);

}  // namespace ocpn::engine
