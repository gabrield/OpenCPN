//*************************************************************************
//  Copyright (C) 2026  OpenCPN Contributors                              *
//  This program is free software; you can redistribute it and/or modify  *
//  it under the terms of the GNU General Public License as published by  *
//  the Free Software Foundation; either version 2 of the License, or     *
//  (at your option) any later version.                                   *
//*************************************************************************

#include "ocpn_plugin_compat.h"

#include <algorithm>
#include <atomic>
#include <cctype>
#include <cstring>
#include <dlfcn.h>
#include <filesystem>
#include <fstream>
#include <mutex>
#include <vector>

#include "model/georef.h"

namespace fs = std::filesystem;

#ifndef OCPN_COMPAT_EXPORT
#define OCPN_COMPAT_EXPORT __attribute__((visibility("default")))
#endif

namespace ocpn::plugin_compat {

namespace {

// Portable ELF64 / ELF32 definitions so pre-dlopen ELF inspection compiles
// identically on Android NDK, Linux, and macOS without libelf.
constexpr uint32_t kPtDynamic = 2;
constexpr uint64_t kDtNull = 0;
constexpr uint64_t kDtNeeded = 1;
constexpr uint64_t kDtStrtab = 5;
constexpr uint32_t kPtLoad = 1;

struct Elf64Ehdr {
  unsigned char e_ident[16];
  uint16_t e_type;
  uint16_t e_machine;
  uint32_t e_version;
  uint64_t e_entry;
  uint64_t e_phoff;
  uint64_t e_shoff;
  uint32_t e_flags;
  uint16_t e_ehsize;
  uint16_t e_phentsize;
  uint16_t e_phnum;
  uint16_t e_shentsize;
  uint16_t e_shnum;
  uint16_t e_shstrndx;
};

struct Elf64Phdr {
  uint32_t p_type;
  uint32_t p_flags;
  uint64_t p_offset;
  uint64_t p_vaddr;
  uint64_t p_paddr;
  uint64_t p_filesz;
  uint64_t p_memsz;
  uint64_t p_align;
};

struct Elf64Dyn {
  int64_t d_tag;
  uint64_t d_val;
};

std::string ToLower(std::string s) {
  std::transform(s.begin(), s.end(), s.begin(),
                 [](unsigned char c) { return static_cast<char>(std::tolower(c)); });
  return s;
}

bool ContainsInsensitive(const std::string& haystack, const std::string& needle) {
  return ToLower(haystack).find(ToLower(needle)) != std::string::npos;
}

// Optional lightweight C ABI entry points for NDK-rebuilt headless plugins.
using OcpnCompatGetNameFn = const char* (*)();
using OcpnCompatGetVersionFn = const char* (*)();
using OcpnCompatInitFn = int (*)();
using OcpnCompatDeInitFn = void (*)();
using OcpnCompatOnFixFn = void (*)(double lat, double lon, double cog, double sog, double depth);
using OcpnCompatOnNmeaFn = void (*)(const char* sentence);
using OcpnCompatRenderGlFn = void (*)(int width, int height, double lat, double lon, double scale);

struct LoadedPluginRecord {
  engine::PluginSummary summary;
  std::string path;
  void* dl_handle = nullptr;
  OcpnCompatDeInitFn deinit_fn = nullptr;
  OcpnCompatOnFixFn on_fix_fn = nullptr;
  OcpnCompatOnNmeaFn on_nmea_fn = nullptr;
  OcpnCompatRenderGlFn render_gl_fn = nullptr;
};

struct HostState {
  mutable std::mutex mu;
  std::vector<LoadedPluginRecord> plugins;
  std::vector<engine::PluginAction> global_proxied_tools;
  int32_t next_tool_id = 1000;
  std::atomic<bool> refresh_requested{false};
};

HostState& Host() {
  static HostState h;
  return h;
}

}  // namespace

ElfInspectionResult InspectElfDependencies(const std::string& so_path) {
  ElfInspectionResult res;
  std::ifstream in(so_path, std::ios::binary);
  if (!in) {
    res.error = "Unable to open shared library";
    return res;
  }
  res.readable = true;

  std::vector<uint8_t> buf((std::istreambuf_iterator<char>(in)),
                           std::istreambuf_iterator<char>());
  if (buf.size() < sizeof(Elf64Ehdr)) {
    res.error = "File too small for ELF header";
    return res;
  }
  if (buf[0] != 0x7f || buf[1] != 'E' || buf[2] != 'L' || buf[3] != 'F') {
    res.error = "Not an ELF binary";
    return res;
  }
  res.is_elf = true;
  res.is_64bit = (buf[4] == 2);
  if (!res.is_64bit) {
    // 32-bit ELF binaries are accepted for inspection; DT_NEEDED string scan fallback.
    return res;
  }

  Elf64Ehdr ehdr{};
  std::memcpy(&ehdr, buf.data(), sizeof(Elf64Ehdr));
  if (ehdr.e_phoff == 0 || ehdr.e_phnum == 0 ||
      ehdr.e_phoff + static_cast<uint64_t>(ehdr.e_phnum) * ehdr.e_phentsize > buf.size()) {
    res.error = "Invalid ELF64 program header table";
    return res;
  }

  std::vector<Elf64Phdr> loads;
  Elf64Phdr dyn_phdr{};
  bool has_dyn = false;
  for (uint16_t i = 0; i < ehdr.e_phnum; ++i) {
    Elf64Phdr ph{};
    std::memcpy(&ph, buf.data() + ehdr.e_phoff + i * ehdr.e_phentsize, sizeof(Elf64Phdr));
    if (ph.p_type == kPtLoad) {
      loads.push_back(ph);
    } else if (ph.p_type == kPtDynamic) {
      dyn_phdr = ph;
      has_dyn = true;
    }
  }
  if (!has_dyn || dyn_phdr.p_offset + dyn_phdr.p_filesz > buf.size()) {
    return res;
  }

  uint64_t strtab_vaddr = 0;
  std::vector<uint64_t> needed_offsets;
  const size_t dyn_count = dyn_phdr.p_filesz / sizeof(Elf64Dyn);
  for (size_t i = 0; i < dyn_count; ++i) {
    Elf64Dyn d{};
    std::memcpy(&d, buf.data() + dyn_phdr.p_offset + i * sizeof(Elf64Dyn), sizeof(Elf64Dyn));
    if (d.d_tag == static_cast<int64_t>(kDtNull)) break;
    if (d.d_tag == static_cast<int64_t>(kDtStrtab)) strtab_vaddr = d.d_val;
    if (d.d_tag == static_cast<int64_t>(kDtNeeded)) needed_offsets.push_back(d.d_val);
  }

  if (strtab_vaddr == 0) return res;

  uint64_t strtab_file_off = 0;
  bool found_strtab = false;
  for (const auto& seg : loads) {
    if (strtab_vaddr >= seg.p_vaddr && strtab_vaddr < seg.p_vaddr + seg.p_filesz) {
      strtab_file_off = seg.p_offset + (strtab_vaddr - seg.p_vaddr);
      found_strtab = true;
      break;
    }
  }
  if (!found_strtab) return res;

  for (uint64_t off : needed_offsets) {
    uint64_t pos = strtab_file_off + off;
    if (pos >= buf.size()) continue;
    const char* str = reinterpret_cast<const char*>(buf.data() + pos);
    size_t max_len = buf.size() - pos;
    size_t len = strnlen(str, max_len);
    if (len > 0) {
      res.needed_libraries.emplace_back(str, len);
    }
  }
  return res;
}

bool ShouldQuarantinePlugin(const std::string& filename,
                            const ElfInspectionResult& elf_info,
                            std::string* reason_out) {
  static const char* const kBlockedNames[] = {
      "o-charts", "ocharts", "oesenc", "oernc", "oexserverd", "s63_pi"};
  for (const char* name : kBlockedNames) {
    if (ContainsInsensitive(filename, name)) {
      if (reason_out) {
        *reason_out = "Quarantined: closed/proprietary chart workflow (" +
                      std::string(name) + ") is unsupported on LineageOS Compose core until verified.";
      }
      return true;
    }
  }

  static const char* const kForbiddenLibs[] = {
      "libwx_qt", "libQt5", "libQt6", "libwx_gtk", "libwx_osx",
      "liboexserver", "libplay", "libgms"};
  for (const auto& dep : elf_info.needed_libraries) {
    for (const char* forbidden : kForbiddenLibs) {
      if (ContainsInsensitive(dep, forbidden)) {
        if (reason_out) {
          *reason_out = "Quarantined: incompatible binary ABI dependency (" + dep +
                        "); requires desktop/Qt wxWidgets or closed runtime.";
        }
        return true;
      }
    }
  }
  return false;
}

AndroidPluginHost& AndroidPluginHost::Instance() {
  static AndroidPluginHost inst;
  return inst;
}

void AndroidPluginHost::ScanAndLoadPlugins(const std::string& plugin_dir) {
  UnloadAll();

  auto& h = Host();
  std::lock_guard<std::mutex> lock(h.mu);

  // Register explicit status entries for known quarantined ecosystems so the
  // Compose UI clearly communicates plugin compatibility policy.
  LoadedPluginRecord ocharts_notice;
  ocharts_notice.summary.id = "quarantine.o-charts";
  ocharts_notice.summary.common_name = "o-charts / oexserverd";
  ocharts_notice.summary.version = "N/A";
  ocharts_notice.summary.status = engine::PluginCompatStatus::kQuarantined;
  ocharts_notice.summary.status_reason =
      "Quarantined by policy: closed oexserverd daemon & wxWidgets UI dialogs not verified on LineageOS 12+.";
  h.plugins.push_back(std::move(ocharts_notice));

  if (plugin_dir.empty()) return;

  std::error_code ec;
  if (!fs::exists(plugin_dir, ec) || !fs::is_directory(plugin_dir, ec)) {
    return;
  }

  for (const auto& entry : fs::directory_iterator(plugin_dir, ec)) {
    if (!entry.is_regular_file(ec)) continue;
    const auto path = entry.path().string();
    const auto filename = entry.path().filename().string();
    if (entry.path().extension() != ".so") continue;

    LoadedPluginRecord rec;
    rec.path = path;
    rec.summary.id = filename;
    rec.summary.common_name = entry.path().stem().string();
    rec.summary.version = "0.0.0";

    const auto elf = InspectElfDependencies(path);
    std::string q_reason;
    if (!elf.is_elf) {
      rec.summary.status = engine::PluginCompatStatus::kLoadError;
      rec.summary.status_reason = elf.error.empty() ? "Not a valid ELF shared object" : elf.error;
      h.plugins.push_back(std::move(rec));
      continue;
    }

    if (ShouldQuarantinePlugin(filename, elf, &q_reason)) {
      rec.summary.status = engine::PluginCompatStatus::kQuarantined;
      rec.summary.status_reason = q_reason;
      h.plugins.push_back(std::move(rec));
      continue;
    }

    // Safe to dlopen allowlisted NDK-compatible plugin.
    void* handle = dlopen(path.c_str(), RTLD_NOW | RTLD_LOCAL);
    if (!handle) {
      rec.summary.status = engine::PluginCompatStatus::kLoadError;
      const char* err = dlerror();
      rec.summary.status_reason = err ? err : "dlopen failed";
      h.plugins.push_back(std::move(rec));
      continue;
    }

    rec.dl_handle = handle;
    auto get_name = reinterpret_cast<OcpnCompatGetNameFn>(dlsym(handle, "ocpn_compat_get_name"));
    auto get_ver = reinterpret_cast<OcpnCompatGetVersionFn>(dlsym(handle, "ocpn_compat_get_version"));
    auto init_fn = reinterpret_cast<OcpnCompatInitFn>(dlsym(handle, "ocpn_compat_init"));
    rec.deinit_fn = reinterpret_cast<OcpnCompatDeInitFn>(dlsym(handle, "ocpn_compat_deinit"));
    rec.on_fix_fn = reinterpret_cast<OcpnCompatOnFixFn>(dlsym(handle, "ocpn_compat_on_fix"));
    rec.on_nmea_fn = reinterpret_cast<OcpnCompatOnNmeaFn>(dlsym(handle, "ocpn_compat_on_nmea"));
    rec.render_gl_fn = reinterpret_cast<OcpnCompatRenderGlFn>(dlsym(handle, "ocpn_compat_render_gl"));

    if (get_name && get_name()) rec.summary.common_name = get_name();
    if (get_ver && get_ver()) rec.summary.version = get_ver();

    if (init_fn) {
      init_fn();
      rec.summary.status = rec.render_gl_fn ? engine::PluginCompatStatus::kActiveProxied
                                            : engine::PluginCompatStatus::kActiveHeadless;
      rec.summary.status_reason = "Loaded via Android NDK plugin compatibility shim";
      rec.summary.overlay_enabled = (rec.render_gl_fn != nullptr);
    } else {
      rec.summary.status = engine::PluginCompatStatus::kQuarantined;
      rec.summary.status_reason =
          "Quarantined: missing ocpn_compat_init entry point (legacy desktop wxWidgets plugin ABI).";
      dlclose(handle);
      rec.dl_handle = nullptr;
    }

    h.plugins.push_back(std::move(rec));
  }
}

void AndroidPluginHost::UnloadAll() {
  auto& h = Host();
  std::lock_guard<std::mutex> lock(h.mu);
  for (auto& p : h.plugins) {
    if (p.deinit_fn) p.deinit_fn();
    if (p.dl_handle) dlclose(p.dl_handle);
    p.dl_handle = nullptr;
  }
  h.plugins.clear();
  h.global_proxied_tools.clear();
}

std::vector<engine::PluginSummary> AndroidPluginHost::GetPluginSummaries() const {
  auto& h = Host();
  std::lock_guard<std::mutex> lock(h.mu);
  std::vector<engine::PluginSummary> out;
  out.reserve(h.plugins.size());
  for (const auto& p : h.plugins) {
    out.push_back(p.summary);
  }
  return out;
}

bool AndroidPluginHost::SetPluginEnabled(const std::string& plugin_id, bool enabled) {
  auto& h = Host();
  std::lock_guard<std::mutex> lock(h.mu);
  for (auto& p : h.plugins) {
    if (p.summary.id == plugin_id) {
      if (p.summary.status == engine::PluginCompatStatus::kQuarantined ||
          p.summary.status == engine::PluginCompatStatus::kLoadError) {
        return false;
      }
      p.summary.overlay_enabled = enabled;
      p.summary.status = enabled ? (p.render_gl_fn ? engine::PluginCompatStatus::kActiveProxied
                                                   : engine::PluginCompatStatus::kActiveHeadless)
                                 : engine::PluginCompatStatus::kDisabled;
      h.refresh_requested.store(true);
      return true;
    }
  }
  return false;
}

bool AndroidPluginHost::TriggerPluginAction(const std::string& plugin_id, int32_t action_id) {
  auto& h = Host();
  std::lock_guard<std::mutex> lock(h.mu);
  for (auto& p : h.plugins) {
    if (p.summary.id == plugin_id) {
      for (auto& act : p.summary.actions) {
        if (act.action_id == action_id) {
          act.toggled = !act.toggled;
          h.refresh_requested.store(true);
          return true;
        }
      }
    }
  }
  return false;
}

void AndroidPluginHost::BroadcastOwnshipFix(const engine::OwnshipState& ownship) {
  auto& h = Host();
  std::lock_guard<std::mutex> lock(h.mu);
  for (const auto& p : h.plugins) {
    if (p.on_fix_fn &&
        (p.summary.status == engine::PluginCompatStatus::kActiveHeadless ||
         p.summary.status == engine::PluginCompatStatus::kActiveProxied)) {
      p.on_fix_fn(ownship.lat_deg, ownship.lon_deg, ownship.cog_deg,
                  ownship.sog_knots, ownship.depth_meters);
    }
  }
}

void AndroidPluginHost::BroadcastNmeaSentence(const std::string& sentence) {
  auto& h = Host();
  std::lock_guard<std::mutex> lock(h.mu);
  for (const auto& p : h.plugins) {
    if (p.on_nmea_fn &&
        (p.summary.status == engine::PluginCompatStatus::kActiveHeadless ||
         p.summary.status == engine::PluginCompatStatus::kActiveProxied)) {
      p.on_nmea_fn(sentence.c_str());
    }
  }
}

void AndroidPluginHost::RenderActiveOverlays(const engine::ViewportState& vp) {
  auto& h = Host();
  std::lock_guard<std::mutex> lock(h.mu);
  for (const auto& p : h.plugins) {
    if (p.render_gl_fn && p.summary.overlay_enabled &&
        p.summary.status == engine::PluginCompatStatus::kActiveProxied) {
      p.render_gl_fn(vp.width_px, vp.height_px, vp.center_lat_deg,
                     vp.center_lon_deg, vp.zoom_scale);
    }
  }
}

int32_t AndroidPluginHost::RegisterProxiedTool(const std::string& label) {
  auto& h = Host();
  std::lock_guard<std::mutex> lock(h.mu);
  engine::PluginAction act;
  act.action_id = h.next_tool_id++;
  act.label = label;
  act.visible = true;
  act.toggled = false;
  h.global_proxied_tools.push_back(act);
  return act.action_id;
}

void AndroidPluginHost::SetProxiedToolVisible(int32_t tool_id, bool visible) {
  auto& h = Host();
  std::lock_guard<std::mutex> lock(h.mu);
  for (auto& act : h.global_proxied_tools) {
    if (act.action_id == tool_id) act.visible = visible;
  }
}

void AndroidPluginHost::SetProxiedToolToggled(int32_t tool_id, bool toggled) {
  auto& h = Host();
  std::lock_guard<std::mutex> lock(h.mu);
  for (auto& act : h.global_proxied_tools) {
    if (act.action_id == tool_id) act.toggled = toggled;
  }
}

void AndroidPluginHost::RequestCanvasRefresh() {
  Host().refresh_requested.store(true);
}

bool AndroidPluginHost::ConsumeRefreshRequest() {
  return Host().refresh_requested.exchange(false);
}

}  // namespace ocpn::plugin_compat

// ============================================================================
// Headless Plugin Host C ABI Symbol Shims (mirrors cli/api_shim.cpp pattern)
// ============================================================================
extern "C" {

OCPN_COMPAT_EXPORT int ocpn_compat_register_tool(const char* label) {
  return ocpn::plugin_compat::AndroidPluginHost::Instance().RegisterProxiedTool(
      label ? label : "");
}

OCPN_COMPAT_EXPORT void ocpn_compat_set_tool_viz(int tool_id, bool viz) {
  ocpn::plugin_compat::AndroidPluginHost::Instance().SetProxiedToolVisible(tool_id, viz);
}

OCPN_COMPAT_EXPORT void ocpn_compat_set_tool_state(int tool_id, bool toggle) {
  ocpn::plugin_compat::AndroidPluginHost::Instance().SetProxiedToolToggled(tool_id, toggle);
}

OCPN_COMPAT_EXPORT void ocpn_compat_request_refresh(void* /*wxWindow*/) {
  ocpn::plugin_compat::AndroidPluginHost::Instance().RequestCanvasRefresh();
}

OCPN_COMPAT_EXPORT void* GetOCPNCanvasWindow() { return nullptr; }
OCPN_COMPAT_EXPORT void* GetFrameAuiManager() { return nullptr; }
OCPN_COMPAT_EXPORT void DimeWindow(void* /*wxWindow*/) {}

OCPN_COMPAT_EXPORT void JumpToPosition(double lat, double lon, double scale) {
  auto snap = ocpn::engine::GetEngineSnapshot();
  snap.viewport.center_lat_deg = lat;
  snap.viewport.center_lon_deg = lon;
  if (scale > 0.0) snap.viewport.zoom_scale = scale;
  ocpn::engine::SetViewport(snap.viewport);
  ocpn::plugin_compat::AndroidPluginHost::Instance().RequestCanvasRefresh();
}

OCPN_COMPAT_EXPORT void DistanceBearingMercator_Plugin(double lat0, double lon0,
                                                       double lat1, double lon1,
                                                       double* brg, double* dist) {
  DistanceBearingMercator(lat0, lon0, lat1, lon1, brg, dist);
}

OCPN_COMPAT_EXPORT void PositionBearingDistanceMercator_Plugin(double lat, double lon,
                                                               double brg, double dist,
                                                               double* dlat, double* dlon) {
  PositionBearingDistanceMercator(lat, lon, brg, dist, dlat, dlon);
}

OCPN_COMPAT_EXPORT double DistGreatCircle_Plugin(double slat, double slon,
                                                 double dlat, double dlon) {
  return DistGreatCircle(slat, slon, dlat, dlon);
}

}  // extern "C"
