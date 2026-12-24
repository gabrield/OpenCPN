//*************************************************************************
//  Copyright (C) 2026  OpenCPN Contributors                              *
//  This program is free software; you can redistribute it and/or modify  *
//  it under the terms of the GNU General Public License as published by  *
//  the Free Software Foundation; either version 2 of the License, or     *
//  (at your option) any later version.                                   *
//*************************************************************************

#include <jni.h>
#include <string>
#include <vector>

#include "ocpn_engine_api.h"

namespace {

std::string FromJString(JNIEnv* env, jstring s) {
  if (!s) return {};
  const char* chars = env->GetStringUTFChars(s, nullptr);
  if (!chars) return {};
  std::string out(chars);
  env->ReleaseStringUTFChars(s, chars);
  return out;
}

jobject ToOwnshipObject(JNIEnv* env, const ocpn::engine::OwnshipState& st) {
  jclass cls = env->FindClass("org/opencpn/compose/model/OwnshipState");
  jmethodID ctor = env->GetMethodID(cls, "<init>", "(DDDDDDZJ)V");
  return env->NewObject(cls, ctor,
                        st.lat_deg, st.lon_deg, st.cog_deg, st.sog_knots,
                        st.hdt_deg, st.depth_meters,
                        static_cast<jboolean>(st.gps_valid),
                        static_cast<jlong>(st.timestamp_utc_ms));
}

jobjectArray ToAisTargetArray(JNIEnv* env, const std::vector<ocpn::engine::AisTarget>& targets) {
  jclass cls = env->FindClass("org/opencpn/compose/model/AisTarget");
  jmethodID ctor = env->GetMethodID(
      cls, "<init>",
      "(ILjava/lang/String;Ljava/lang/String;DDDDDIIDDZIJ)V");
  jobjectArray arr = env->NewObjectArray(static_cast<jsize>(targets.size()), cls, nullptr);
  for (jsize i = 0; i < static_cast<jsize>(targets.size()); ++i) {
    const auto& t = targets[static_cast<size_t>(i)];
    jstring jname = env->NewStringUTF(t.name.c_str());
    jstring jcall = env->NewStringUTF(t.callsign.c_str());
    jobject obj = env->NewObject(
        cls, ctor,
        static_cast<jint>(t.mmsi), jname, jcall,
        t.lat_deg, t.lon_deg, t.cog_deg, t.sog_knots, t.heading_deg,
        static_cast<jint>(t.nav_status), static_cast<jint>(t.transponder_class),
        t.cpa_nm, t.tcpa_min, static_cast<jboolean>(t.cpa_valid),
        static_cast<jint>(t.alert_state), static_cast<jlong>(t.last_update_utc_ms));
    env->SetObjectArrayElement(arr, i, obj);
    env->DeleteLocalRef(obj);
    env->DeleteLocalRef(jname);
    env->DeleteLocalRef(jcall);
  }
  return arr;
}

jobjectArray ToPluginSummaryArray(JNIEnv* env,
                                  const std::vector<ocpn::engine::PluginSummary>& plugins) {
  jclass cls = env->FindClass("org/opencpn/compose/model/PluginSummary");
  jmethodID ctor = env->GetMethodID(
      cls, "<init>",
      "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;ILjava/lang/String;Z)V");
  jobjectArray arr = env->NewObjectArray(static_cast<jsize>(plugins.size()), cls, nullptr);
  for (jsize i = 0; i < static_cast<jsize>(plugins.size()); ++i) {
    const auto& p = plugins[static_cast<size_t>(i)];
    jstring jid = env->NewStringUTF(p.id.c_str());
    jstring jname = env->NewStringUTF(p.common_name.c_str());
    jstring jver = env->NewStringUTF(p.version.c_str());
    jstring jreason = env->NewStringUTF(p.status_reason.c_str());
    jobject obj = env->NewObject(
        cls, ctor, jid, jname, jver,
        static_cast<jint>(p.status), jreason,
        static_cast<jboolean>(p.overlay_enabled));
    env->SetObjectArrayElement(arr, i, obj);
    env->DeleteLocalRef(obj);
    env->DeleteLocalRef(jid);
    env->DeleteLocalRef(jname);
    env->DeleteLocalRef(jver);
    env->DeleteLocalRef(jreason);
  }
  return arr;
}

jobjectArray ToRouteSummaryArray(JNIEnv* env,
                                 const std::vector<ocpn::engine::RouteSummary>& routes) {
  jclass wp_cls = env->FindClass("org/opencpn/compose/model/WaypointSummary");
  jmethodID wp_ctor = env->GetMethodID(
      wp_cls, "<init>", "(Ljava/lang/String;Ljava/lang/String;DD)V");

  jclass r_cls = env->FindClass("org/opencpn/compose/model/RouteSummary");
  jmethodID r_ctor = env->GetMethodID(
      r_cls, "<init>",
      "(Ljava/lang/String;Ljava/lang/String;ZD[Lorg/opencpn/compose/model/WaypointSummary;)V");

  jobjectArray r_arr = env->NewObjectArray(static_cast<jsize>(routes.size()), r_cls, nullptr);
  for (jsize i = 0; i < static_cast<jsize>(routes.size()); ++i) {
    const auto& r = routes[static_cast<size_t>(i)];
    jobjectArray wp_arr = env->NewObjectArray(
        static_cast<jsize>(r.waypoints.size()), wp_cls, nullptr);
    for (jsize j = 0; j < static_cast<jsize>(r.waypoints.size()); ++j) {
      const auto& w = r.waypoints[static_cast<size_t>(j)];
      jstring wguid = env->NewStringUTF(w.guid.c_str());
      jstring wname = env->NewStringUTF(w.name.c_str());
      jobject wobj = env->NewObject(wp_cls, wp_ctor, wguid, wname, w.lat_deg, w.lon_deg);
      env->SetObjectArrayElement(wp_arr, j, wobj);
      env->DeleteLocalRef(wobj);
      env->DeleteLocalRef(wguid);
      env->DeleteLocalRef(wname);
    }
    jstring rguid = env->NewStringUTF(r.guid.c_str());
    jstring rname = env->NewStringUTF(r.name.c_str());
    jobject robj = env->NewObject(
        r_cls, r_ctor, rguid, rname,
        static_cast<jboolean>(r.active), r.total_distance_nm, wp_arr);
    env->SetObjectArrayElement(r_arr, i, robj);
    env->DeleteLocalRef(robj);
    env->DeleteLocalRef(rguid);
    env->DeleteLocalRef(rname);
    env->DeleteLocalRef(wp_arr);
  }
  return r_arr;
}

}  // namespace

extern "C" {

JNIEXPORT jboolean JNICALL
Java_org_opencpn_compose_nativebridge_OpenCpnNative_initEngine(
    JNIEnv* env, jobject /*thiz*/, jstring chartDir, jstring dataDir, jstring pluginDir) {
  return static_cast<jboolean>(ocpn::engine::InitEngine(
      FromJString(env, chartDir),
      FromJString(env, dataDir),
      FromJString(env, pluginDir)));
}

JNIEXPORT void JNICALL
Java_org_opencpn_compose_nativebridge_OpenCpnNative_shutdownEngine(
    JNIEnv* /*env*/, jobject /*thiz*/) {
  ocpn::engine::ShutdownEngine();
}

JNIEXPORT void JNICALL
Java_org_opencpn_compose_nativebridge_OpenCpnNative_onSurfaceCreated(
    JNIEnv* /*env*/, jobject /*thiz*/) {
  ocpn::engine::OnSurfaceCreated();
}

JNIEXPORT void JNICALL
Java_org_opencpn_compose_nativebridge_OpenCpnNative_onSurfacePaused(
    JNIEnv* /*env*/, jobject /*thiz*/) {
  ocpn::engine::OnSurfacePaused();
}

JNIEXPORT void JNICALL
Java_org_opencpn_compose_nativebridge_OpenCpnNative_onSurfaceResumed(
    JNIEnv* /*env*/, jobject /*thiz*/) {
  ocpn::engine::OnSurfaceResumed();
}

JNIEXPORT void JNICALL
Java_org_opencpn_compose_nativebridge_OpenCpnNative_onSurfaceDraw(
    JNIEnv* /*env*/, jobject /*thiz*/, jint width, jint height,
    jdouble lat, jdouble lon, jdouble zoom) {
  ocpn::engine::OnSurfaceDraw(width, height, lat, lon, zoom);
}

JNIEXPORT jobject JNICALL
Java_org_opencpn_compose_nativebridge_OpenCpnNative_getOwnshipState(
    JNIEnv* env, jobject /*thiz*/) {
  return ToOwnshipObject(env, ocpn::engine::GetOwnshipState());
}

JNIEXPORT jobjectArray JNICALL
Java_org_opencpn_compose_nativebridge_OpenCpnNative_getAisTargets(
    JNIEnv* env, jobject /*thiz*/) {
  return ToAisTargetArray(env, ocpn::engine::GetAisTargets());
}

JNIEXPORT jobjectArray JNICALL
Java_org_opencpn_compose_nativebridge_OpenCpnNative_getPlugins(
    JNIEnv* env, jobject /*thiz*/) {
  return ToPluginSummaryArray(env, ocpn::engine::GetPlugins());
}

JNIEXPORT jobjectArray JNICALL
Java_org_opencpn_compose_nativebridge_OpenCpnNative_getRoutes(
    JNIEnv* env, jobject /*thiz*/) {
  return ToRouteSummaryArray(env, ocpn::engine::GetEngineSnapshot().routes);
}

JNIEXPORT jint JNICALL
Java_org_opencpn_compose_nativebridge_OpenCpnNative_getLoadedChartCount(
    JNIEnv* /*env*/, jobject /*thiz*/) {
  return static_cast<jint>(ocpn::engine::GetEngineSnapshot().loaded_chart_count);
}

JNIEXPORT jboolean JNICALL
Java_org_opencpn_compose_nativebridge_OpenCpnNative_dispatchRouteCommand(
    JNIEnv* env, jobject /*thiz*/, jint type, jstring routeGuid,
    jstring waypointGuid, jstring name, jdouble lat, jdouble lon, jstring gpxPath) {
  ocpn::engine::RouteCommand cmd;
  cmd.type = static_cast<ocpn::engine::RouteCommandType>(type);
  cmd.route_guid = FromJString(env, routeGuid);
  cmd.waypoint_guid = FromJString(env, waypointGuid);
  cmd.name = FromJString(env, name);
  cmd.lat_deg = lat;
  cmd.lon_deg = lon;
  cmd.gpx_path = FromJString(env, gpxPath);
  return static_cast<jboolean>(ocpn::engine::DispatchRouteCommand(cmd));
}

JNIEXPORT jboolean JNICALL
Java_org_opencpn_compose_nativebridge_OpenCpnNative_setPluginEnabled(
    JNIEnv* env, jobject /*thiz*/, jstring pluginId, jboolean enabled) {
  return static_cast<jboolean>(
      ocpn::engine::SetPluginEnabled(FromJString(env, pluginId), enabled == JNI_TRUE));
}

JNIEXPORT void JNICALL
Java_org_opencpn_compose_nativebridge_OpenCpnNative_ingestNmea0183Sentence(
    JNIEnv* env, jobject /*thiz*/, jstring sentence) {
  ocpn::engine::IngestNmea0183Sentence(FromJString(env, sentence));
}

JNIEXPORT void JNICALL
Java_org_opencpn_compose_nativebridge_OpenCpnNative_updateOwnshipFix(
    JNIEnv* /*env*/, jobject /*thiz*/, jdouble lat, jdouble lon,
    jdouble cog, jdouble sog, jdouble depth, jlong timestampUtcMs) {
  ocpn::engine::UpdateOwnshipFix(lat, lon, cog, sog, depth, timestampUtcMs);
}

}  // extern "C"
