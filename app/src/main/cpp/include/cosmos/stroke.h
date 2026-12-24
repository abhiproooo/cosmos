#pragma once

#include <cstdint>
#include <vector>

#include "cosmos/math.h"

namespace cosmos {

enum class StrokeMode : int32_t { STROKE = 0, FILL = 1, BOTH = 2 };

enum class LineType : int32_t { LINE = 0, DOTS = 1, SQUARES = 2 };

struct StrokeSettings {
    float width = 8.0f;
    uint32_t colorArgb = 0xFF141414u;
    float minPressureScale = 0.2f;
    float opacity = 1.0f;
    float roughness = 0.0f;
    float bleed = 0.0f;
    bool capRound = true;
};

struct StrokePoint {
    Vec3 position;
    float pressure = 1.0f;
};

struct Stroke {
    int64_t id = 0;
    std::vector<StrokePoint> points;
    StrokeSettings settings;
    int32_t materialSlot = 0;   // index into the owning object's ordered material slots
    bool closed = false;
    bool fillOnly = false;
    bool outlineOnly = false;
    StrokeMode mode = StrokeMode::BOTH;
    std::vector<std::vector<StrokePoint>> holes;
    bool userLocked = false;      // set by Kotlin before trim/carve
    bool userFillable = false;    // set by Kotlin before carve
    bool userOutline = false;     // set by Kotlin before carve
};

struct Material {
    int64_t id = 0;
    // name is omitted on the native side; the Kotlin side keeps it.
    uint32_t strokeColorArgb = 0xFF141414u;
    uint32_t fillColorArgb = 0xFFC9CCD2u;
    bool strokeEnabled = true;
    bool fillEnabled = false;
    LineType lineType = LineType::LINE;
    bool visible = true;
    bool locked = false;
};

struct Layer {
    int64_t id = 0;
    // name omitted on native side
    std::vector<Stroke> strokes;
    bool visible = true;
    float opacity = 1.0f;
    float lineOpacity = 1.0f;
    float fillOpacity = 1.0f;
    bool locked = false;
    std::vector<std::vector<Stroke>> drawings; // keyed drawings per frame
    std::vector<int32_t> drawingFrames;        // parallel frame numbers
};

// A flat mesh buffer produced by the tessellators.
struct MeshData {
    std::vector<float> vertices;   // 17 floats per vertex (see RibbonTessellator)
    std::vector<uint32_t> indices;
};

} // namespace cosmos
