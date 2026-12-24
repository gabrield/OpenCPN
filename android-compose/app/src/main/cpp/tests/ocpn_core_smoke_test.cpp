#include <cassert>
#include <cmath>
#include <iostream>
#include <string>

#include "ocpn_engine_api.h"
#include "ocpn_plugin_compat.h"

int main() {
  using namespace ocpn::engine;
  using namespace ocpn::plugin_compat;

  assert(InitEngine("", "", ""));

  // 1. NMEA 0183 RMC + DBT ingestion
  IngestNmea0183Sentence("$GPRMC,123519,A,4131.416,N,07040.386,W,007.5,084.4,230394,003.1,W*6A");
  IngestNmea0183Sentence("$SDDBT,39.4,f,12.0,M,6.5,F*00");
  auto own = GetOwnshipState();
  assert(own.gps_valid);
  assert(std::abs(own.lat_deg - 41.5236) < 0.001);
  assert(std::abs(own.lon_deg - (-70.6731)) < 0.001);
  assert(std::abs(own.sog_knots - 7.5) < 0.01);
  assert(std::abs(own.cog_deg - 84.4) < 0.01);
  assert(std::abs(own.depth_meters - 12.0) < 0.01);

  // 2. AIS !AIVDM Class A position report (upstream AisBitstring)
  // Standard ITU-R M.1371 Type 1 sample: MMSI 227006760
  IngestNmea0183Sentence("!AIVDM,1,1,,B,13u?etPv2;0n:dDPwUM1U1Cb069D,0*24");
  auto targets = GetAisTargets();
  assert(targets.size() == 1);
  assert(targets[0].mmsi == 265547250);
  assert(std::abs(targets[0].lat_deg - 57.660353) < 0.01);
  assert(std::abs(targets[0].lon_deg - 11.832977) < 0.01);

  // 3. Route command + upstream geodesic/georef distance
  RouteCommand cmd;
  cmd.type = RouteCommandType::kCreateWaypoint;
  cmd.name = "Test WPT";
  cmd.lat_deg = 41.6000;
  cmd.lon_deg = -70.6000;
  assert(DispatchRouteCommand(cmd));
  auto snap = GetEngineSnapshot();
  assert(!snap.routes.empty());
  assert(snap.routes.front().total_distance_nm > 0.0);

  // 4. Plugin compatibility quarantine policy
  ElfInspectionResult fake_wx_elf;
  fake_wx_elf.is_elf = true;
  fake_wx_elf.needed_libraries = {"libc.so", "libwx_qt_core-3.2.so"};
  std::string reason;
  assert(ShouldQuarantinePlugin("libweather_pi.so", fake_wx_elf, &reason));
  assert(reason.find("libwx_qt_core") != std::string::npos);

  ElfInspectionResult clean_elf;
  clean_elf.is_elf = true;
  clean_elf.needed_libraries = {"libc.so", "libm.so", "libopencpn_core.so"};
  assert(ShouldQuarantinePlugin("libocharts_pi.so", clean_elf, &reason));
  assert(!ShouldQuarantinePlugin("libwmm_headless_pi.so", clean_elf, &reason));

  ShutdownEngine();
  std::cout << "ALL PHASE 2 CORE & PLUGIN COMPAT TESTS PASSED!" << std::endl;
  return 0;
}
