#pragma once

#include <cstdint>
#include <vector>

#include "cosmos/math.h"
#include "cosmos/stroke.h"

namespace cosmos {

// Triangle ribbon for a stroke. Square (flat) ends; round caps are deferred.
MeshData tessellateRibbon(const Stroke& stroke);

// Triangulated fill of a closed stroke, with optional holes. Ear clipping.
MeshData tessellateFill(const std::vector<StrokePoint>& points,
                        uint32_t colorArgb,
                        const std::vector<std::vector<StrokePoint>>& holes);

// Chain-of-stamps for DOTS / SQUARES line types.
MeshData tessellateStamps(const std::vector<StrokePoint>& points,
                          uint32_t colorArgb,
                          float width,
                          LineType lineType);

} // namespace cosmos
