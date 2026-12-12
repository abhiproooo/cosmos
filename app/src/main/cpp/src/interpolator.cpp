#include "cosmos/interpolator.h"
#include "cosmos/math.h"
#include <algorithm>
#include <cmath>
#include <limits>

namespace cosmos {

static float centroidX(const std::vector<StrokePoint>& pts) {
    float sx = 0.0f;
    for (const StrokePoint& p : pts) sx += p.position.x;
    return sx / static_cast<float>(std::max<size_t>(pts.size(), 1));
}
static float centroidY(const std::vector<StrokePoint>& pts) {
    float sy = 0.0f;
    for (const StrokePoint& p : pts) sy += p.position.y;
    return sy / static_cast<float>(std::max<size_t>(pts.size(), 1));
}

static float strokeDistance(const Stroke& a, const Stroke& b) {
    const float caX = centroidX(a.points), caY = centroidY(a.points);
    const float cbX = centroidX(b.points), cbY = centroidY(b.points);
    const float dx = caX - cbX, dy = caY - cbY;
    return std::sqrt(dx * dx + dy * dy);
}

// Resample a polyline to exactly [count] points by arc length.
static std::vector<StrokePoint> resample(const std::vector<StrokePoint>& points, size_t count) {
    std::vector<StrokePoint> out;
    if (points.empty()) {
        out.resize(count, StrokePoint{Vec3{0.0f, 0.0f, 0.0f}, 1.0f});
        return out;
    }
    if (points.size() == 1) {
        out.resize(count, points[0]);
        return out;
    }

    std::vector<float> cumulative(points.size(), 0.0f);
    for (size_t i = 1; i < points.size(); ++i) {
        const float dx = points[i].position.x - points[i - 1].position.x;
        const float dy = points[i].position.y - points[i - 1].position.y;
        cumulative[i] = cumulative[i - 1] + std::sqrt(dx * dx + dy * dy);
    }
    const float total = cumulative.back();

    if (total < 1e-5f) {
        out.resize(count, points[0]);
        return out;
    }

    out.reserve(count);
    size_t seg = 1;
    for (size_t n = 0; n < count; ++n) {
        const float distance = count == 1 ? 0.0f : total * static_cast<float>(n) / static_cast<float>(count - 1);
        while (seg < points.size() - 1 && cumulative[seg] < distance) ++seg;
        const StrokePoint& pa = points[seg - 1];
        const StrokePoint& pb = points[seg];
        const float span = std::max(cumulative[seg] - cumulative[seg - 1], 1e-6f);
        const float t = std::min(std::max((distance - cumulative[seg - 1]) / span, 0.0f), 1.0f);
        out.push_back(StrokePoint{
            Vec3{
                pa.position.x + (pb.position.x - pa.position.x) * t,
                pa.position.y + (pb.position.y - pa.position.y) * t,
                pa.position.z + (pb.position.z - pa.position.z) * t,
            },
            pa.pressure + (pb.pressure - pa.pressure) * t,
        });
    }
    return out;
}

static bool shouldFlip(const std::vector<StrokePoint>& a,
                       const std::vector<StrokePoint>& b,
                       FlipMode mode) {
    if (mode == FlipMode::FLIP) return true;
    if (mode == FlipMode::NONE) return false;
    // AUTO: pick the order with the shorter total travel.
    float direct = 0.0f, reversed = 0.0f;
    for (size_t i = 0; i < a.size(); ++i) {
        const float ax = a[i].position.x, ay = a[i].position.y;
        const float bx = b[i].position.x, by = b[i].position.y;
        const float rx = b[a.size() - 1 - i].position.x;
        const float ry = b[a.size() - 1 - i].position.y;
        direct += (ax - bx) * (ax - bx) + (ay - by) * (ay - by);
        reversed += (ax - rx) * (ax - rx) + (ay - ry) * (ay - ry);
    }
    return reversed < direct;
}

static std::vector<StrokePoint> smooth(const std::vector<StrokePoint>& points,
                                       int32_t iterations, bool closed) {
    std::vector<StrokePoint> current = points;
    for (int32_t it = 0; it < iterations && it < 16; ++it) {
        if (current.size() < 3) break;
        std::vector<StrokePoint> next;
        next.reserve(current.size());
        for (size_t i = 0; i < current.size(); ++i) {
            const bool hasPrev = closed || i > 0;
            const bool hasNext = closed || i < current.size() - 1;
            if (!hasPrev || !hasNext) {
                next.push_back(current[i]);
                continue;
            }
            const Vec2 prev = current[(i - 1 + current.size()) % current.size()].position;
            const Vec2 after = current[(i + 1) % current.size()].position;
            const Vec2& p = current[i].position;
            next.push_back(StrokePoint{
                Vec3{
                    p.x + ((prev.x + after.x) * 0.5f - p.x) * 0.5f,
                    p.y + ((prev.y + after.y) * 0.5f - p.y) * 0.5f,
                    p.z,
                },
                current[i].pressure,
            });
        }
        current = std::move(next);
    }
    return current;
}

std::vector<Stroke> interpolate(const std::vector<Stroke>& from,
                                const std::vector<Stroke>& to,
                                float factor,
                                const InterpolationSettings& settings) {
    const float t = std::min(std::max(factor, 0.0f), 1.0f);

    std::vector<bool> used(to.size(), false);
    std::vector<int32_t> match(from.size(), -1);

    for (size_t i = 0; i < from.size(); ++i) {
        int32_t best = -1;
        float bestDistance = std::numeric_limits<float>::max();
        for (size_t j = 0; j < to.size(); ++j) {
            if (used[j]) continue;
            const float d = strokeDistance(from[i], to[j]);
            if (d < bestDistance) { bestDistance = d; best = static_cast<int32_t>(j); }
        }
        if (best >= 0) {
            used[best] = true;
            match[i] = best;
        }
    }

    std::vector<Stroke> out;
    out.reserve(from.size() + to.size());

    for (size_t i = 0; i < from.size(); ++i) {
        const int32_t j = match[i];
        const Stroke& source = from[i];
        if (j < 0) {
            Stroke s = source;
            s.id = 0; // JNI side assigns IDs
            out.push_back(std::move(s));
            continue;
        }

        std::vector<StrokePoint> a = resample(source.points, std::max<size_t>(2, source.points.size()));
        std::vector<StrokePoint> b = resample(to[static_cast<size_t>(j)].points,
                                              std::max<size_t>(2, to[static_cast<size_t>(j)].points.size()));
        const size_t n = std::max(a.size(), b.size());
        a = resample(source.points, n);
        b = resample(to[static_cast<size_t>(j)].points, n);

        if (shouldFlip(a, b, settings.flipMode)) std::reverse(b.begin(), b.end());

        std::vector<StrokePoint> points;
        points.reserve(n);
        for (size_t k = 0; k < n; ++k) {
            const Vec2 pa = {a[k].position.x, a[k].position.y};
            const Vec2 pb = {b[k].position.x, b[k].position.y};
            points.push_back(StrokePoint{
                Vec3{
                    pa.x + (pb.x - pa.x) * t,
                    pa.y + (pb.y - pa.y) * t,
                    a[k].position.z + (b[k].position.z - a[k].position.z) * t,
                },
                a[k].pressure + (b[k].pressure - a[k].pressure) * t,
            });
        }

        if (settings.smooth && settings.iterations > 0) {
            points = smooth(points, settings.iterations,
                            source.closed || to[static_cast<size_t>(j)].closed);
        }

        Stroke s = source;
        s.id = 0;
        s.points = std::move(points);
        s.closed = source.closed || to[static_cast<size_t>(j)].closed;
        out.push_back(std::move(s));
    }

    // Strokes present only in `to` pass through unchanged.
    for (size_t j = 0; j < to.size(); ++j) {
        if (!used[j]) {
            Stroke s = to[j];
            s.id = 0;
            out.push_back(std::move(s));
        }
    }

    return out;
}

} // namespace cosmos
