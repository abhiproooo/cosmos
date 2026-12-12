#include "cosmos/tessellation.h"
#include "cosmos/math.h"
#include <algorithm>
#include <cmath>
#include <numeric>

namespace cosmos {

constexpr int FLOATS_PER_VERTEX = 17;

static void writeVertex(std::vector<float>& v, float x, float y, float z,
                        float r, float g, float b, float a,
                        float u, float side) {
    v.push_back(x); v.push_back(y); v.push_back(z);
    v.push_back(r); v.push_back(g); v.push_back(b); v.push_back(a);
    v.push_back(u); v.push_back(side);
    v.push_back(0.0f); v.push_back(0.0f); v.push_back(0.0f); v.push_back(0.0f);
    v.push_back(1.0f); v.push_back(0.0f); v.push_back(0.0f); v.push_back(0.0f);
}

static void appendQuad(std::vector<float>& v, std::vector<uint32_t>& indices,
                       float x0, float y0, float x1, float y1,
                       float r, float g, float b, float a,
                       uint32_t base) {
    writeVertex(v, x0, y0, 0.0f, r, g, b, a, 0.0f, -1.0f);
    writeVertex(v, x1, y0, 0.0f, r, g, b, a, 0.0f,  1.0f);
    writeVertex(v, x0, y1, 0.0f, r, g, b, a, 1.0f, -1.0f);
    writeVertex(v, x1, y1, 0.0f, r, g, b, a, 1.0f,  1.0f);
    indices.push_back(base);     indices.push_back(base + 1);
    indices.push_back(base + 2); indices.push_back(base + 1);
    indices.push_back(base + 3); indices.push_back(base + 2);
}

MeshData tessellateRibbon(const Stroke& stroke) {
    MeshData out;
    const auto& pts = stroke.points;
    if (pts.empty()) return out;

    const uint32_t c = stroke.settings.colorArgb;
    const float r = ((c >> 16) & 0xFF) / 255.0f;
    const float g = ((c >> 8) & 0xFF) / 255.0f;
    const float b = (c & 0xFF) / 255.0f;
    const float a = ((c >> 24) & 0xFF) / 255.0f;
    const float width = std::max(stroke.settings.width, 0.5f);
    const float minScale = std::min(std::max(stroke.settings.minPressureScale, 0.0f), 1.0f);

    auto halfWidth = [&](float p) {
        float pp = std::min(std::max(p, 0.0f), 1.0f);
        return width * 0.5f * (minScale + (1.0f - minScale) * pp);
    };

    if (pts.size() == 1) {
        const Vec3& p = pts[0].position;
        const float hw = halfWidth(pts[0].pressure);
        writeVertex(out.vertices, p.x - hw, p.y - hw, p.z, r, g, b, a, 0.0f, -1.0f);
        writeVertex(out.vertices, p.x + hw, p.y - hw, p.z, r, g, b, a, 0.0f,  1.0f);
        writeVertex(out.vertices, p.x - hw, p.y + hw, p.z, r, g, b, a, 1.0f, -1.0f);
        writeVertex(out.vertices, p.x + hw, p.y + hw, p.z, r, g, b, a, 1.0f,  1.0f);
        out.indices = {0, 1, 2, 1, 3, 2};
        return out;
    }

    const size_t n = pts.size();
    out.vertices.reserve(n * 2 * FLOATS_PER_VERTEX);
    out.indices.reserve((n - 1) * 6);

    for (size_t i = 0; i < n; ++i) {
        const Vec3 prev = pts[(i - 1 + n) % n].position;
        const Vec3 next = pts[(i + 1) % n].position;
        const float tx = next.x - prev.x;
        const float ty = next.y - prev.y;
        const float len = std::sqrt(tx * tx + ty * ty);
        const float nx = len > 1e-6f ? -ty / len : 0.0f;
        const float ny = len > 1e-6f ? tx / len : 1.0f;

        const float hw = halfWidth(pts[i].pressure);
        const float u = static_cast<float>(i) / static_cast<float>(n - 1);

        writeVertex(out.vertices, pts[i].position.x + nx * hw,
                               pts[i].position.y + ny * hw, pts[i].position.z,
                               r, g, b, a, u, 1.0f);
        writeVertex(out.vertices, pts[i].position.x - nx * hw,
                               pts[i].position.y - ny * hw, pts[i].position.z,
                               r, g, b, a, u, -1.0f);
    }

    for (size_t i = 0; i < n - 1; ++i) {
        const uint32_t l0 = static_cast<uint32_t>(i * 2);
        const uint32_t r0 = static_cast<uint32_t>(i * 2 + 1);
        const uint32_t l1 = static_cast<uint32_t>((i + 1) * 2);
        const uint32_t r1 = static_cast<uint32_t>((i + 1) * 2 + 1);
        out.indices.push_back(l0); out.indices.push_back(r0);
        out.indices.push_back(l1); out.indices.push_back(r0);
        out.indices.push_back(r1); out.indices.push_back(l1);
    }

    return out;
}

// ------------------------------------------------------------------
// Polygon helpers shared by fill tessellation
// ------------------------------------------------------------------

namespace {

float signedArea(const std::vector<Vec2>& ring) {
    if (ring.size() < 3) return 0.0f;
    float sum = 0.0f;
    size_t j = ring.size() - 1;
    for (size_t i = 0; i < ring.size(); ++i) {
        sum += ring[j].x * ring[i].y - ring[i].x * ring[j].y;
        j = i;
    }
    return sum * 0.5f;
}

std::vector<Vec2> cleanRing(const std::vector<Vec2>& points) {
    std::vector<Vec2> out;
    out.reserve(points.size());
    for (const Vec2& p : points) {
        if (!out.empty() && std::abs(out.back().x - p.x) < 1e-5f &&
                      std::abs(out.back().y - p.y) < 1e-5f) {
            continue;
        }
        out.push_back(p);
    }
    if (out.size() > 1 && std::abs(out.front().x - out.back().x) < 1e-5f &&
                          std::abs(out.front().y - out.back().y) < 1e-5f) {
        out.pop_back();
    }
    return out;
}

float distToSegment(const Vec2& p, const Vec2& a, const Vec2& b) {
    const float abx = b.x - a.x;
    const float aby = b.y - a.y;
    const float len2 = abx * abx + aby * aby;
    if (len2 < 1e-9f) {
        const float dx = p.x - a.x;
        const float dy = p.y - a.y;
        return std::sqrt(dx * dx + dy * dy);
    }
    float t = ((p.x - a.x) * abx + (p.y - a.y) * aby) / len2;
    t = std::min(std::max(t, 0.0f), 1.0f);
    const float dx = p.x - (a.x + abx * t);
    const float dy = p.y - (a.y + aby * t);
    return std::sqrt(dx * dx + dy * dy);
}

bool pointInRing(const std::vector<Vec2>& ring, const Vec2& point) {
    if (ring.size() < 3) return false;
    bool inside = false;
    size_t j = ring.size() - 1;
    for (size_t i = 0; i < ring.size(); ++i) {
        const float xi = ring[i].x, yi = ring[i].y;
        const float xj = ring[j].x, yj = ring[j].y;
        if ((yi > point.y) != (yj > point.y)) {
            const float denom = yj - yi;
            const float xcross = (std::abs(denom) < 1e-9f) ?
                (xi + 1e-9f) : ((xj - xi) * (point.y - yi) / denom + xi);
            if (point.x < xcross) inside = !inside;
        }
        j = i;
    }
    return inside;
}

// Ear clipping on a single ring (CCW).
void earClip(const std::vector<Vec2>& points,
             std::vector<uint32_t>& indices) {
    const size_t n = points.size();
    if (n < 3) return;

    std::vector<size_t> remaining(n);
    std::iota(remaining.begin(), remaining.end(), 0);

    size_t guard = n * n + 8;
    while (remaining.size() > 3 && guard-- > 0) {
        bool clipped = false;
        for (size_t i = 0; i < remaining.size(); ++i) {
            const size_t ia = remaining[(i + remaining.size() - 1) % remaining.size()];
            const size_t ib = remaining[i];
            const size_t ic = remaining[(i + 1) % remaining.size()];
            const Vec2& a = points[ia];
            const Vec2& b = points[ib];
            const Vec2& c = points[ic];

            const float cross = (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x);
            if (cross <= 1e-5f) continue;

            bool blocked = false;
            for (size_t j = 0; j < remaining.size(); ++j) {
                if (j == ia || j == ib || j == ic) continue;
                const Vec2& p = points[j];
                const float area = (b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x);
                if (std::abs(area) < 1e-9f) continue;
                const float w0 = ((b.x - p.x) * (c.y - p.y) - (b.y - p.y) * (c.x - p.x)) / area;
                const float w1 = ((c.x - p.x) * (a.y - p.y) - (c.y - p.y) * (a.x - p.x)) / area;
                const float w2 = 1.0f - w0 - w1;
                if (w0 > 1e-4f && w1 > 1e-4f && w2 > 1e-4f) {
                    blocked = true;
                    break;
                }
            }
            if (blocked) continue;

            indices.push_back(static_cast<uint32_t>(ia));
            indices.push_back(static_cast<uint32_t>(ib));
            indices.push_back(static_cast<uint32_t>(ic));
            remaining.erase(remaining.begin() + static_cast<ptrdiff_t>(i));
            clipped = true;
            break;
        }
        if (!clipped) break;
    }

    if (remaining.size() == 3) {
        indices.push_back(static_cast<uint32_t>(remaining[0]));
        indices.push_back(static_cast<uint32_t>(remaining[1]));
        indices.push_back(static_cast<uint32_t>(remaining[2]));
    } else if (remaining.size() > 3) {
        // Degenerate input: fan the leftover.
        for (size_t i = 1; i < remaining.size() - 1; ++i) {
            indices.push_back(static_cast<uint32_t>(remaining[0]));
            indices.push_back(static_cast<uint32_t>(remaining[i]));
            indices.push_back(static_cast<uint32_t>(remaining[i + 1]));
        }
    }
}

} // namespace

MeshData tessellateFill(const std::vector<StrokePoint>& points,
                        uint32_t colorArgb,
                        const std::vector<std::vector<StrokePoint>>& holesIn) {
    MeshData out;

    auto sanitise = [](const std::vector<StrokePoint>& src) {
        std::vector<Vec2> ring;
        for (const StrokePoint& p : src) {
            const Vec2 v{p.position.x, p.position.y};
            if (!ring.empty() && std::abs(ring.back().x - v.x) < 1e-6f &&
                               std::abs(ring.back().y - v.y) < 1e-6f) {
                continue;
            }
            ring.push_back(v);
        }
        if (ring.size() > 1 && std::abs(ring.front().x - ring.back().x) < 1e-6f &&
                               std::abs(ring.front().y - ring.back().y) < 1e-6f) {
            ring.pop_back();
        }
        return ring;
    };

    std::vector<Vec2> outer = sanitise(points);
    if (outer.size() < 3) return out;

    std::vector<std::vector<Vec2>> holeRings;
    for (const auto& h : holesIn) {
        auto hr = sanitise(h);
        if (hr.size() >= 3) holeRings.push_back(std::move(hr));
    }

    if (!holeRings.empty()) {
        // Keyhole merge: splice each hole into the outer ring at the closest vertex pair.
        if (signedArea(outer) < 0.0f) std::reverse(outer.begin(), outer.end());

        // Sort holes by descending max x to process deterministically.
        std::vector<size_t> holeOrder(holeRings.size());
        std::iota(holeOrder.begin(), holeOrder.end(), 0);
        std::sort(holeOrder.begin(), holeOrder.end(),
                  [&holeRings](size_t a, size_t b) {
                      float ma = 0.0f, mb = 0.0f;
                      for (const auto& p : holeRings[a]) ma = std::max(ma, p.x);
                      for (const auto& p : holeRings[b]) mb = std::max(mb, p.x);
                      return ma > mb;
                  });

        for (size_t hi : holeOrder) {
            std::vector<Vec2> hole = holeRings[hi];
            if (signedArea(hole) > 0.0f) std::reverse(hole.begin(), hole.end());

            size_t bestOuter = 0, bestHole = 0;
            float best = std::numeric_limits<float>::max();
            for (size_t i = 0; i < outer.size(); ++i) {
                for (size_t j = 0; j < hole.size(); ++j) {
                    const float dx = outer[i].x - hole[j].x;
                    const float dy = outer[i].y - hole[j].y;
                    const float d = dx * dx + dy * dy;
                    if (d < best) { best = d; bestOuter = i; bestHole = j; }
                }
            }

            std::vector<Vec2> merged;
            merged.reserve(outer.size() + hole.size() + 2);
            for (size_t i = 0; i <= bestOuter; ++i) merged.push_back(outer[i]);
            for (size_t k = 0; k <= hole.size(); ++k)
                merged.push_back(hole[(bestHole + k) % hole.size()]);
            merged.push_back(outer[bestOuter]);
            for (size_t i = bestOuter + 1; i < outer.size(); ++i) merged.push_back(outer[i]);
            outer = std::move(merged);
        }
    }

    if (signedArea(outer) < 0.0f) std::reverse(outer.begin(), outer.end());

    earClip(outer, out.indices);
    if (out.indices.empty()) return out;

    const float r = ((colorArgb >> 16) & 0xFF) / 255.0f;
    const float g = ((colorArgb >> 8) & 0xFF) / 255.0f;
    const float b = (colorArgb & 0xFF) / 255.0f;
    const float a = ((colorArgb >> 24) & 0xFF) / 255.0f;

    out.vertices.reserve(outer.size() * FLOATS_PER_VERTEX);
    for (const Vec2& p : outer) {
        writeVertex(out.vertices, p.x, p.y, 0.0f, r, g, b, a, 0.0f, 0.0f);
    }

    return out;
}

MeshData tessellateStamps(const std::vector<StrokePoint>& points,
                          uint32_t colorArgb,
                          float width,
                          LineType lineType) {
    MeshData out;
    if (points.empty()) return out;

    const float w = std::max(width, 0.5f);
    const float step = std::max(w * 1.35f, 1.5f);

    // Sample evenly along the polyline.
    std::vector<float> cumulative(points.size(), 0.0f);
    for (size_t i = 1; i < points.size(); ++i) {
        const float dx = points[i].position.x - points[i - 1].position.x;
        const float dy = points[i].position.y - points[i - 1].position.y;
        cumulative[i] = cumulative[i - 1] + std::sqrt(dx * dx + dy * dy);
    }
    const float total = cumulative.back();
    const size_t count = total < 1e-4f ? 1 :
        static_cast<size_t>(total / step) + 1;

    const float r = ((colorArgb >> 16) & 0xFF) / 255.0f;
    const float g = ((colorArgb >> 8) & 0xFF) / 255.0f;
    const float b = (colorArgb & 0xFF) / 255.0f;
    const float a = ((colorArgb >> 24) & 0xFF) / 255.0f;

    const bool squares = (lineType == LineType::SQUARES);
    const size_t vertsPerStamp = squares ? 4 : 10;
    const size_t trisPerStamp = squares ? 2 : 8;

    out.vertices.reserve(count * vertsPerStamp * FLOATS_PER_VERTEX);
    out.indices.reserve(count * trisPerStamp * 3);

    for (size_t n = 0; n < count; ++n) {
        const float distance = count == 1 ? 0.0f : total * static_cast<float>(n) / static_cast<float>(count - 1);
        size_t seg = 1;
        while (seg < points.size() - 1 && cumulative[seg] < distance) ++seg;
        const StrokePoint& pa = points[seg - 1];
        const StrokePoint& pb = points[seg];
        const float span = std::max(cumulative[seg] - cumulative[seg - 1], 1e-6f);
        const float t = std::min(std::max((distance - cumulative[seg - 1]) / span, 0.0f), 1.0f);

        const float sx = pa.position.x + (pb.position.x - pa.position.x) * t;
        const float sy = pa.position.y + (pb.position.y - pa.position.y) * t;
        const float sz = pa.position.z + (pb.position.z - pa.position.z) * t;
        const float pressure = pa.pressure + (pb.pressure - pa.pressure) * t;
        const float hw = w * 0.5f * (0.35f + 0.65f * std::min(std::max(pressure, 0.0f), 1.0f));

        if (squares) {
            const uint32_t base = static_cast<uint32_t>(out.vertices.size() / FLOATS_PER_VERTEX);
            writeVertex(out.vertices, sx - hw, sy - hw, sz, r, g, b, a, 0.0f, -1.0f);
            writeVertex(out.vertices, sx + hw, sy - hw, sz, r, g, b, a, 0.0f,  1.0f);
            writeVertex(out.vertices, sx - hw, sy + hw, sz, r, g, b, a, 1.0f, -1.0f);
            writeVertex(out.vertices, sx + hw, sy + hw, sz, r, g, b, a, 1.0f,  1.0f);
            out.indices.push_back(base);     out.indices.push_back(base + 1);
            out.indices.push_back(base + 2); out.indices.push_back(base + 1);
            out.indices.push_back(base + 3); out.indices.push_back(base + 2);
        } else {
            const uint32_t base = static_cast<uint32_t>(out.vertices.size() / FLOATS_PER_VERTEX);
            writeVertex(out.vertices, sx, sy, sz, r, g, b, a, 0.0f, 0.0f);
            for (int k = 0; k < 8; ++k) {
                const float angle = (static_cast<float>(k) / 8.0f) * (2.0f * 3.14159265358979323846f);
                const float px = sx + std::cos(angle) * hw;
                const float py = sy + std::sin(angle) * hw;
                writeVertex(out.vertices, px, py, sz, r, g, b, a, 0.0f, 0.0f);
            }
            for (int k = 0; k < 8; ++k) {
                out.indices.push_back(base);
                out.indices.push_back(static_cast<uint32_t>(base + 1 + k));
                out.indices.push_back(static_cast<uint32_t>(base + 1 + ((k + 1) % 8)));
            }
        }
    }

    return out;
}

} // namespace cosmos
