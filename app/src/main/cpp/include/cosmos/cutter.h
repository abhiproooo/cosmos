#pragma once

#include <cstdint>
#include <vector>

#include "cosmos/math.h"
#include "cosmos/stroke.h"

namespace cosmos {

// Trim: deletes points inside the lasso, snapping both cut ends to stroke
// crossings within `threshold` world units, else to the lasso edge.
// `flatCaps` sets square ends on the cut pieces.
// Strokes with userLocked == true are left untouched.
std::vector<Stroke> trim(const std::vector<Stroke>& strokes,
                         const std::vector<Vec2>& lasso,
                         float threshold,
                         bool flatCaps);

// Carver: removes everything inside the closed lasso.
// Strokes with userLocked == true are left untouched.
// userFillable decides whether a stroke's fill is carved.
// userOutline decides whether a hole gets an outline ring.
std::vector<Stroke> carve(const std::vector<Stroke>& strokes,
                          const std::vector<Vec2>& lasso);

} // namespace cosmos
