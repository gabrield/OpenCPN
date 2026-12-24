//*************************************************************************
//  Copyright (C) 2026  OpenCPN Contributors                              *
//  This program is free software; you can redistribute it and/or modify  *
//  it under the terms of the GNU General Public License as published by  *
//  the Free Software Foundation; either version 2 of the License, or     *
//  (at your option) any later version.                                   *
//*************************************************************************

#pragma once

#include <cstdint>
#include <string>
#include <vector>

#include "ocpn_engine_api.h"

namespace ocpn::plugin_compat {

struct ElfInspectionResult {
  bool readable = false;
  bool is_elf = false;
  bool is_64bit = false;
  std::vector<std::string> needed_libraries;
  std::string error;
};

// Inspects ELF DT_NEEDED entries before calling dlopen() so binary wxWidgets/Qt,
// closed o-charts/oexserverd, or GMS-coupled .so files are quarantined safely.
ElfInspectionResult InspectElfDependencies(const std::string& so_path);

// Evaluates whether a plugin candidate should be quarantined based on its
// filename and ELF DT_NEEDED list.
bool ShouldQuarantinePlugin(const std::string& filename,
                            const ElfInspectionResult& elf_info,
                            std::string* reason_out);

class AndroidPluginHost {
public:
  static AndroidPluginHost& Instance();

  // Scans plugin_dir for *.so plugins, runs ELF quarantine checks, and loads
  // allowlisted NDK-compatible headless/proxied plugins.
  void ScanAndLoadPlugins(const std::string& plugin_dir);
  void UnloadAll();

  std::vector<engine::PluginSummary> GetPluginSummaries() const;
  bool SetPluginEnabled(const std::string& plugin_id, bool enabled);
  bool TriggerPluginAction(const std::string& plugin_id, int32_t action_id);

  // Dispatches ownship/NMEA updates to active Tier 1/2 plugins (worker thread).
  void BroadcastOwnshipFix(const engine::OwnshipState& ownship);
  void BroadcastNmeaSentence(const std::string& sentence);

  // Invokes RenderGLOverlay hooks for active plugins with overlay_enabled=true
  // (must be called on the EGL render thread).
  void RenderActiveOverlays(const engine::ViewportState& vp);

  // Host-side registration hooks called by the C ABI symbol shims.
  int32_t RegisterProxiedTool(const std::string& label);
  void SetProxiedToolVisible(int32_t tool_id, bool visible);
  void SetProxiedToolToggled(int32_t tool_id, bool toggled);
  void RequestCanvasRefresh();
  bool ConsumeRefreshRequest();

private:
  AndroidPluginHost() = default;
  struct Impl;
};

}  // namespace ocpn::plugin_compat
