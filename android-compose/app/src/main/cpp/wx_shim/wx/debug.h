// Minimal wx/debug.h shim strictly scoped to the headless Android NDK target
// (OCPN_ANDROID_NATIVE) so upstream model/src/georef.cpp compiles cleanly
// without pulling in desktop wxWidgets headers.
#pragma once

#include <cassert>

#ifndef wxASSERT
#define wxASSERT(cond) assert(cond)
#endif

#ifndef wxASSERT_MSG
#define wxASSERT_MSG(cond, msg) assert(cond)
#endif

#ifndef wxCHECK
#define wxCHECK(cond, rc) do { if (!(cond)) return (rc); } while (0)
#endif
