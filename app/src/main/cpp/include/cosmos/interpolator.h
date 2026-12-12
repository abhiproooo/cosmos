#pragma once

#include <cstdint>
#include <vector>

#include "cosmos/math.h"
#include "cosmos/stroke.h"

namespace cosmos {

enum class FlipMode : int32_t { AUTO = 0, FLIP = 1, NONE = 2 };

struct InterpolationSettings {
    FlipMode flipMode = FlipMode::AUTO;
    bool smooth = false;
    int32_t iterations = 2;
};

// Greedy centroid matching, arc-length resample, linear blend.
std::vector<Stroke> interpolate(const std::vector<Stroke>& from,
                                const std::vector<Stroke>& to,
                                float factor,
                                const InterpolationSettings& settings);

} // namespace cosmos
