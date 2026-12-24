//*************************************************************************
//  Copyright (C) 2026  OpenCPN Contributors                              *
//  This program is free software; you can redistribute it and/or modify  *
//  it under the terms of the GNU General Public License as published by  *
//  the Free Software Foundation; either version 2 of the License, or     *
//  (at your option) any later version.                                   *
//*************************************************************************

#include "ocpn_engine_api.h"

#include <algorithm>
#include <chrono>
#include <cmath>
#include <cctype>
#include <filesystem>
#include <fstream>
#include <mutex>
#include <sstream>
#include <unordered_map>

#include "N2kMessages.h"
#include "N2kMsg.h"
#include "model/ais_bitstring.h"
#include "model/georef.h"
#include "ocpn_gles_renderer.h"
#include "ocpn_plugin_compat.h"
#include "pugixml.hpp"

namespace fs = std::filesystem;

namespace ocpn::engine {

namespace {

constexpr double kRadToDeg = 180.0 / 3.14159265358979323846;
constexpr double kMsToKnots = 1.9438444924406048;

int64_t NowUtcMs() {
  using namespace std::chrono;
  return duration_cast<milliseconds>(system_clock::now().time_since_epoch()).count();
}

std::string ToLower(std::string s) {
  std::transform(s.begin(), s.end(), s.begin(),
                 [](unsigned char c) { return static_cast<char>(std::tolower(c)); });
  return s;
}

std::vector<std::string> SplitCsv(const std::string& line) {
  std::vector<std::string> out;
  std::string body = line;
  auto star = body.find('*');
  if (star != std::string::npos) body = body.substr(0, star);
  std::stringstream ss(body);
  std::string item;
  while (std::getline(ss, item, ',')) {
    out.push_back(item);
  }
  return out;
}

double ParseNmeaLatLon(const std::string& dm, const std::string& hemi) {
  if (dm.empty() || hemi.empty()) return kNaN;
  double raw = 0.0;
  try {
    raw = std::stod(dm);
  } catch (...) {
    return kNaN;
  }
  double deg = std::floor(raw / 100.0);
  double mins = raw - (deg * 100.0);
  double val = deg + (mins / 60.0);
  if (hemi == "S" || hemi == "W") val = -val;
  return val;
}

double SafeStod(const std::string& s) {
  if (s.empty()) return kNaN;
  try {
    return std::stod(s);
  } catch (...) {
    return kNaN;
  }
}

double ComputeRouteDistanceNm(const std::vector<WaypointSummary>& wps) {
  if (wps.size() < 2) return 0.0;
  double total_nm = 0.0;
  for (size_t i = 1; i < wps.size(); ++i) {
    double brg = 0.0;
    double dist = 0.0;
    DistanceBearingMercator(wps[i].lat_deg, wps[i].lon_deg,
                            wps[i - 1].lat_deg, wps[i - 1].lon_deg,
                            &brg, &dist);
    if (std::isfinite(dist)) total_nm += dist;
  }
  return total_nm;
}

struct EngineState {
  std::mutex mu;
  bool initialized = false;
  std::string chart_dir;
  std::string data_dir;
  std::string plugin_dir;

  OwnshipState ownship;
  ViewportState viewport;
  std::unordered_map<int32_t, AisTarget> ais_targets;
  std::vector<RouteSummary> routes;
  std::vector<ChartSummary> charts;
  uint64_t next_id = 1;

  render::GlesChartRenderer renderer;
};

EngineState& State() {
  static EngineState s;
  return s;
}

void ParseBsbChartExtent(const std::string& path, ChartSummary& cs) {
  std::ifstream in(path, std::ios::binary);
  if (!in) return;
  double min_lat = 90.0, max_lat = -90.0, min_lon = 180.0, max_lon = -180.0;
  bool found_ply = false;
  std::string line;
  int lines_read = 0;
  // BSB/.kap ASCII header ends at 0x1A; PLY/<idx>,<lat>,<lon> gives chart polygon corners.
  while (lines_read++ < 512 && std::getline(in, line)) {
    if (line.find('\x1a') != std::string::npos) break;
    if (line.rfind("PLY/", 0) == 0) {
      auto parts = SplitCsv(line.substr(4));
      if (parts.size() >= 3) {
        double lat = SafeStod(parts[1]);
        double lon = SafeStod(parts[2]);
        if (std::isfinite(lat) && std::isfinite(lon) &&
            lat >= -90.0 && lat <= 90.0 && lon >= -180.0 && lon <= 180.0) {
          min_lat = std::min(min_lat, lat);
          max_lat = std::max(max_lat, lat);
          min_lon = std::min(min_lon, lon);
          max_lon = std::max(max_lon, lon);
          found_ply = true;
        }
      }
    }
  }
  if (found_ply) {
    cs.min_lat = min_lat;
    cs.max_lat = max_lat;
    cs.min_lon = min_lon;
    cs.max_lon = max_lon;
  }
}

void ScanChartsLocked(EngineState& st) {
  st.charts.clear();
  if (st.chart_dir.empty()) return;

  std::error_code ec;
  if (!fs::exists(st.chart_dir, ec) || !fs::is_directory(st.chart_dir, ec)) {
    return;
  }

  for (auto it = fs::recursive_directory_iterator(
           st.chart_dir, fs::directory_options::skip_permission_denied, ec);
       !ec && it != fs::recursive_directory_iterator(); it.increment(ec)) {
    if (!it->is_regular_file(ec)) continue;
    const auto ext = ToLower(it->path().extension().string());
    std::string fmt;
    if (ext == ".000") {
      fmt = "S57";
    } else if (ext == ".kap" || ext == ".bsb") {
      fmt = "BSB";
    } else if (ext == ".cm93" || ToLower(it->path().filename().string()) == "cm93dictionary.dic") {
      fmt = "CM93";
    }
    if (!fmt.empty()) {
      ChartSummary cs;
      cs.path = it->path().string();
      cs.format = fmt;
      if (fmt == "BSB") {
        ParseBsbChartExtent(cs.path, cs);
      }
      st.charts.push_back(std::move(cs));
    }
  }
}

void SeedDefaultNavigationStateLocked(EngineState& st) {
  if (st.ownship.timestamp_utc_ms == 0) {
    // Default Vineyard Sound / Woods Hole reference viewport until live GNSS fix arrives.
    st.ownship.lat_deg = 41.5236;
    st.ownship.lon_deg = -70.6731;
    st.ownship.cog_deg = 048.5;
    st.ownship.sog_knots = 6.4;
    st.ownship.hdt_deg = 047.0;
    st.ownship.depth_meters = 14.2;
    st.ownship.gps_valid = false;  // Becomes true once Android GNSS / NMEA fix arrives
    st.ownship.timestamp_utc_ms = NowUtcMs();

    st.viewport.center_lat_deg = st.ownship.lat_deg;
    st.viewport.center_lon_deg = st.ownship.lon_deg;
    st.viewport.zoom_scale = 35000.0;
  }

  if (st.routes.empty()) {
    RouteSummary demo;
    demo.guid = "route-default-1";
    demo.name = "Woods Hole Passage";
    demo.active = true;
    demo.waypoints = {
        {"wp-1", "Nobska Pt", 41.5150, -70.6550},
        {"wp-2", "Red Ledge", 41.5285, -70.6710},
        {"wp-3", "Tarpaulin Cove", 41.4712, -70.7580},
    };
    demo.total_distance_nm = ComputeRouteDistanceNm(demo.waypoints);
    st.routes.push_back(std::move(demo));
  }
}

bool ImportGpxFileLocked(EngineState& st, const std::string& gpx_path,
                         std::string* error_out) {
  pugi::xml_document doc;
  pugi::xml_parse_result res = doc.load_file(gpx_path.c_str());
  if (!res) {
    if (error_out) *error_out = std::string("GPX parse error: ") + res.description();
    return false;
  }

  pugi::xml_node gpx = doc.child("gpx");
  if (!gpx) {
    if (error_out) *error_out = "Missing <gpx> root element";
    return false;
  }

  for (pugi::xml_node rte : gpx.children("rte")) {
    RouteSummary rs;
    rs.guid = "gpx-rte-" + std::to_string(st.next_id++);
    rs.name = rte.child_value("name");
    if (rs.name.empty()) rs.name = "Imported GPX Route";
    for (pugi::xml_node pt : rte.children("rtept")) {
      WaypointSummary wp;
      wp.guid = "gpx-wp-" + std::to_string(st.next_id++);
      wp.name = pt.child_value("name");
      if (wp.name.empty()) wp.name = "WPT";
      wp.lat_deg = pt.attribute("lat").as_double(0.0);
      wp.lon_deg = pt.attribute("lon").as_double(0.0);
      rs.waypoints.push_back(std::move(wp));
    }
    rs.total_distance_nm = ComputeRouteDistanceNm(rs.waypoints);
    st.routes.push_back(std::move(rs));
  }
  return true;
}

}  // namespace

bool InitEngine(const std::string& chart_dir,
                const std::string& data_dir,
                const std::string& plugin_dir) {
  {
    auto& st = State();
    std::lock_guard<std::mutex> lock(st.mu);
    st.chart_dir = chart_dir;
    st.data_dir = data_dir;
    st.plugin_dir = plugin_dir;
    st.initialized = true;
    ScanChartsLocked(st);
    SeedDefaultNavigationStateLocked(st);
  }

  if (!plugin_dir.empty()) {
    plugin_compat::AndroidPluginHost::Instance().ScanAndLoadPlugins(plugin_dir);
  }
  return true;
}

void ShutdownEngine() {
  plugin_compat::AndroidPluginHost::Instance().UnloadAll();
  auto& st = State();
  std::lock_guard<std::mutex> lock(st.mu);
  st.initialized = false;
  st.charts.clear();
  st.ais_targets.clear();
}

void SetViewport(const ViewportState& vp) {
  auto& st = State();
  std::lock_guard<std::mutex> lock(st.mu);
  st.viewport = vp;
}

void OnSurfaceCreated() {
  auto& st = State();
  std::lock_guard<std::mutex> lock(st.mu);
  st.renderer.OnSurfaceCreated();
}

void OnSurfacePaused() {
  auto& st = State();
  std::lock_guard<std::mutex> lock(st.mu);
  st.renderer.OnSurfacePaused();
}

void OnSurfaceResumed() {
  auto& st = State();
  std::lock_guard<std::mutex> lock(st.mu);
  st.renderer.OnSurfaceResumed();
}

void OnSurfaceDraw(int32_t width_px, int32_t height_px,
                   double center_lat_deg, double center_lon_deg,
                   double zoom_scale) {
  EngineSnapshot snapshot;
  std::vector<ChartSummary> charts_copy;
  {
    auto& st = State();
    std::lock_guard<std::mutex> lock(st.mu);
    st.viewport.width_px = width_px;
    st.viewport.height_px = height_px;
    st.viewport.center_lat_deg = center_lat_deg;
    st.viewport.center_lon_deg = center_lon_deg;
    st.viewport.zoom_scale = std::clamp(zoom_scale, 1000.0, 20000000.0);

    snapshot.initialized = st.initialized;
    snapshot.loaded_chart_count = static_cast<int32_t>(st.charts.size());
    snapshot.ownship = st.ownship;
    snapshot.viewport = st.viewport;
    snapshot.routes = st.routes;
    snapshot.ais_targets.reserve(st.ais_targets.size());
    for (const auto& kv : st.ais_targets) {
      snapshot.ais_targets.push_back(kv.second);
    }
    charts_copy = st.charts;
  }

  auto& st = State();
  st.renderer.OnSurfaceDraw(snapshot, charts_copy);
  plugin_compat::AndroidPluginHost::Instance().RenderActiveOverlays(snapshot.viewport);
}

OwnshipState GetOwnshipState() {
  auto& st = State();
  std::lock_guard<std::mutex> lock(st.mu);
  return st.ownship;
}

std::vector<AisTarget> GetAisTargets() {
  auto& st = State();
  std::lock_guard<std::mutex> lock(st.mu);
  std::vector<AisTarget> out;
  out.reserve(st.ais_targets.size());
  for (const auto& kv : st.ais_targets) {
    out.push_back(kv.second);
  }
  return out;
}

std::vector<PluginSummary> GetPlugins() {
  return plugin_compat::AndroidPluginHost::Instance().GetPluginSummaries();
}

EngineSnapshot GetEngineSnapshot() {
  EngineSnapshot snap;
  {
    auto& st = State();
    std::lock_guard<std::mutex> lock(st.mu);
    snap.initialized = st.initialized;
    snap.loaded_chart_count = static_cast<int32_t>(st.charts.size());
    snap.ownship = st.ownship;
    snap.viewport = st.viewport;
    snap.routes = st.routes;
    snap.ais_targets.reserve(st.ais_targets.size());
    for (const auto& kv : st.ais_targets) {
      snap.ais_targets.push_back(kv.second);
    }
  }
  snap.plugins = plugin_compat::AndroidPluginHost::Instance().GetPluginSummaries();
  return snap;
}

bool DispatchRouteCommand(const RouteCommand& cmd, std::string* error_out) {
  auto& st = State();
  std::lock_guard<std::mutex> lock(st.mu);

  switch (cmd.type) {
    case RouteCommandType::kCreateWaypoint: {
      if (st.routes.empty()) {
        RouteSummary rs;
        rs.guid = "route-" + std::to_string(st.next_id++);
        rs.name = "Active Route";
        rs.active = true;
        st.routes.push_back(std::move(rs));
      }
      auto& target = st.routes.front();
      WaypointSummary wp;
      wp.guid = cmd.waypoint_guid.empty()
                    ? ("wp-" + std::to_string(st.next_id++))
                    : cmd.waypoint_guid;
      wp.name = cmd.name.empty() ? ("WPT " + std::to_string(target.waypoints.size() + 1))
                                 : cmd.name;
      wp.lat_deg = cmd.lat_deg;
      wp.lon_deg = cmd.lon_deg;
      target.waypoints.push_back(std::move(wp));
      target.total_distance_nm = ComputeRouteDistanceNm(target.waypoints);
      return true;
    }
    case RouteCommandType::kDeleteWaypoint: {
      for (auto& r : st.routes) {
        auto old_size = r.waypoints.size();
        r.waypoints.erase(
            std::remove_if(r.waypoints.begin(), r.waypoints.end(),
                           [&](const WaypointSummary& w) { return w.guid == cmd.waypoint_guid; }),
            r.waypoints.end());
        if (r.waypoints.size() != old_size) {
          r.total_distance_nm = ComputeRouteDistanceNm(r.waypoints);
          return true;
        }
      }
      if (error_out) *error_out = "Waypoint not found";
      return false;
    }
    case RouteCommandType::kActivateRoute: {
      bool found = false;
      for (auto& r : st.routes) {
        r.active = (r.guid == cmd.route_guid);
        if (r.active) found = true;
      }
      if (!found && error_out) *error_out = "Route not found";
      return found;
    }
    case RouteCommandType::kDeactivateRoute: {
      for (auto& r : st.routes) {
        if (cmd.route_guid.empty() || r.guid == cmd.route_guid) r.active = false;
      }
      return true;
    }
    case RouteCommandType::kAppendRoutePoint: {
      for (auto& r : st.routes) {
        if (r.guid == cmd.route_guid) {
          WaypointSummary wp;
          wp.guid = "wp-" + std::to_string(st.next_id++);
          wp.name = cmd.name.empty() ? "WPT" : cmd.name;
          wp.lat_deg = cmd.lat_deg;
          wp.lon_deg = cmd.lon_deg;
          r.waypoints.push_back(std::move(wp));
          r.total_distance_nm = ComputeRouteDistanceNm(r.waypoints);
          return true;
        }
      }
      if (error_out) *error_out = "Route not found";
      return false;
    }
    case RouteCommandType::kImportGpxFile:
      return ImportGpxFileLocked(st, cmd.gpx_path, error_out);
  }
  return false;
}

bool SetPluginEnabled(const std::string& plugin_id, bool enabled) {
  return plugin_compat::AndroidPluginHost::Instance().SetPluginEnabled(plugin_id, enabled);
}

bool TriggerPluginAction(const std::string& plugin_id, int32_t action_id) {
  return plugin_compat::AndroidPluginHost::Instance().TriggerPluginAction(plugin_id, action_id);
}

void DecodeAisPayloadLocked(EngineState& st, const std::string& payload) {
  if (payload.empty()) return;
  AisBitstring bstr(payload.c_str());
  if (bstr.GetBitCount() < 38) return;

  const int msg_type = bstr.GetInt(1, 6);
  const int mmsi = bstr.GetInt(9, 30);
  if (mmsi <= 0) return;

  auto& tgt = st.ais_targets[mmsi];
  tgt.mmsi = mmsi;
  tgt.last_update_utc_ms = NowUtcMs();

  if ((msg_type == 1 || msg_type == 2 || msg_type == 3) && bstr.GetBitCount() >= 149) {
    tgt.transponder_class = 0;  // Class A
    tgt.nav_status = bstr.GetInt(39, 4);
    const int sog_raw = bstr.GetInt(51, 10);
    const int lon_raw = bstr.GetInt(62, 28, true);
    const int lat_raw = bstr.GetInt(90, 27, true);
    const int cog_raw = bstr.GetInt(117, 12);
    const int hdg_raw = bstr.GetInt(129, 9);

    if (lon_raw != 0x6791AC0 && lat_raw != 0x3412140) {
      tgt.lon_deg = lon_raw / 600000.0;
      tgt.lat_deg = lat_raw / 600000.0;
    }
    if (sog_raw < 1023) tgt.sog_knots = sog_raw / 10.0;
    if (cog_raw < 3600) tgt.cog_deg = cog_raw / 10.0;
    if (hdg_raw < 360) tgt.heading_deg = static_cast<double>(hdg_raw);
  } else if (msg_type == 18 && bstr.GetBitCount() >= 133) {
    tgt.transponder_class = 1;  // Class B
    const int sog_raw = bstr.GetInt(47, 10);
    const int lon_raw = bstr.GetInt(58, 28, true);
    const int lat_raw = bstr.GetInt(86, 27, true);
    const int cog_raw = bstr.GetInt(113, 12);
    const int hdg_raw = bstr.GetInt(125, 9);

    if (lon_raw != 0x6791AC0 && lat_raw != 0x3412140) {
      tgt.lon_deg = lon_raw / 600000.0;
      tgt.lat_deg = lat_raw / 600000.0;
    }
    if (sog_raw < 1023) tgt.sog_knots = sog_raw / 10.0;
    if (cog_raw < 3600) tgt.cog_deg = cog_raw / 10.0;
    if (hdg_raw < 360) tgt.heading_deg = static_cast<double>(hdg_raw);
  } else if (msg_type == 5 && bstr.GetBitCount() >= 232) {
    char call[8] = {};
    char name[21] = {};
    bstr.GetStr(71, 42, call, sizeof(call) - 1);
    bstr.GetStr(113, 120, name, sizeof(name) - 1);
    auto trim = [](std::string s) {
      while (!s.empty() && (s.back() == '@' || s.back() == ' ')) s.pop_back();
      return s;
    };
    tgt.callsign = trim(call);
    tgt.name = trim(name);
  }
}

void IngestNmea0183Sentence(const std::string& sentence) {
  if (sentence.size() < 6) return;
  auto fields = SplitCsv(sentence);
  if (fields.empty() || fields[0].size() < 6) return;
  const std::string tag = fields[0].substr(fields[0].size() - 3);

  OwnshipState broadcast_copy;
  bool updated_fix = false;
  {
    auto& st = State();
    std::lock_guard<std::mutex> lock(st.mu);
    if ((tag == "VDM" || tag == "VDO") && fields.size() >= 6) {
      // Single-fragment AIS sentence (fields[1] == "1", fields[2] == "1").
      if (fields[1] == "1" && fields[2] == "1") {
        DecodeAisPayloadLocked(st, fields[5]);
      }
    } else if (tag == "RMC" && fields.size() >= 9) {
      if (fields[2] == "A") {
        double lat = ParseNmeaLatLon(fields[3], fields[4]);
        double lon = ParseNmeaLatLon(fields[5], fields[6]);
        if (std::isfinite(lat) && std::isfinite(lon)) {
          st.ownship.lat_deg = lat;
          st.ownship.lon_deg = lon;
          st.ownship.gps_valid = true;
          st.ownship.timestamp_utc_ms = NowUtcMs();
          updated_fix = true;
        }
        double sog = SafeStod(fields[7]);
        double cog = SafeStod(fields[8]);
        if (std::isfinite(sog)) st.ownship.sog_knots = sog;
        if (std::isfinite(cog)) st.ownship.cog_deg = cog;
      }
    } else if (tag == "DBT" && fields.size() >= 5) {
      double depth_m = SafeStod(fields[3]);
      if (std::isfinite(depth_m)) st.ownship.depth_meters = depth_m;
    } else if (tag == "DPT" && fields.size() >= 2) {
      double depth_m = SafeStod(fields[1]);
      double offset_m = (fields.size() >= 3) ? SafeStod(fields[2]) : 0.0;
      if (std::isfinite(depth_m)) {
        st.ownship.depth_meters = depth_m + (std::isfinite(offset_m) ? offset_m : 0.0);
      }
    } else if (tag == "HDT" && fields.size() >= 2) {
      double hdt = SafeStod(fields[1]);
      if (std::isfinite(hdt)) st.ownship.hdt_deg = hdt;
    }
    broadcast_copy = st.ownship;
  }

  plugin_compat::AndroidPluginHost::Instance().BroadcastNmeaSentence(sentence);
  if (updated_fix) {
    plugin_compat::AndroidPluginHost::Instance().BroadcastOwnshipFix(broadcast_copy);
  }
}

void IngestNmea2000Pgn(uint32_t pgn, const uint8_t* payload, size_t length) {
  if (!payload || length == 0) return;

  tN2kMsg msg;
  msg.PGN = pgn;
  msg.DataLen = static_cast<int>(std::min<size_t>(length, tN2kMsg::MaxDataLen));
  for (int i = 0; i < msg.DataLen; ++i) {
    msg.Data[i] = payload[i];
  }

  auto& st = State();
  std::lock_guard<std::mutex> lock(st.mu);

  if (pgn == 128267UL) {
    unsigned char sid = 0;
    double depth_m = N2kDoubleNA;
    double offset_m = N2kDoubleNA;
    double range_m = N2kDoubleNA;
    if (ParseN2kPGN128267(msg, sid, depth_m, offset_m, range_m) && !N2kIsNA(depth_m)) {
      st.ownship.depth_meters = depth_m + (N2kIsNA(offset_m) ? 0.0 : offset_m);
    }
  } else if (pgn == 129025UL) {
    double lat = N2kDoubleNA;
    double lon = N2kDoubleNA;
    if (ParseN2kPGN129025(msg, lat, lon) && !N2kIsNA(lat) && !N2kIsNA(lon)) {
      st.ownship.lat_deg = lat;
      st.ownship.lon_deg = lon;
      st.ownship.gps_valid = true;
      st.ownship.timestamp_utc_ms = NowUtcMs();
    }
  } else if (pgn == 129026UL) {
    unsigned char sid = 0;
    tN2kHeadingReference ref = N2khr_true;
    double cog_rad = N2kDoubleNA;
    double sog_ms = N2kDoubleNA;
    if (ParseN2kPGN129026(msg, sid, ref, cog_rad, sog_ms)) {
      if (!N2kIsNA(cog_rad)) st.ownship.cog_deg = cog_rad * kRadToDeg;
      if (!N2kIsNA(sog_ms)) st.ownship.sog_knots = sog_ms * kMsToKnots;
    }
  }
}

void UpdateOwnshipFix(double lat_deg, double lon_deg,
                      double cog_deg, double sog_knots,
                      double depth_meters, int64_t timestamp_utc_ms) {
  OwnshipState copy;
  {
    auto& st = State();
    std::lock_guard<std::mutex> lock(st.mu);
    st.ownship.lat_deg = lat_deg;
    st.ownship.lon_deg = lon_deg;
    if (std::isfinite(cog_deg)) st.ownship.cog_deg = cog_deg;
    if (std::isfinite(sog_knots)) st.ownship.sog_knots = sog_knots;
    if (std::isfinite(depth_meters)) st.ownship.depth_meters = depth_meters;
    st.ownship.gps_valid = true;
    st.ownship.timestamp_utc_ms = (timestamp_utc_ms > 0) ? timestamp_utc_ms : NowUtcMs();
    copy = st.ownship;
  }
  plugin_compat::AndroidPluginHost::Instance().BroadcastOwnshipFix(copy);
}

}  // namespace ocpn::engine
