#include "cosmos/cutter.h"
#include "cosmos/math.h"
#include <algorithm>
#include <cmath>
#include <limits>

namespace cosmos {

constexpr float EPS = 1e-4f;

struct SegmentHit { Vec2 point; float t; float u; };

static float signedArea(const std::vector<Vec2>& ring) {
    if (ring.size() < 3) return 0.0f;
    float sum = 0.0f;
    size_t j = ring.size() - 1;
    for (size_t i = 0; i < ring.size(); ++i) {
        sum += ring[j].x * ring[i].y - ring[i].x * ring[j].y;
        j = i;
    }
    return sum * 0.5f;
}

static std::vector<Vec2> cleanRing(const std::vector<Vec2>& points) {
    std::vector<Vec2> out;
    for (const Vec2& p : points) {
        if (!out.empty() && std::abs(out.back().x - p.x) < 1e-5f &&
                          std::abs(out.back().y - p.y) < 1e-5f) continue;
        out.push_back(p);
    }
    if (out.size() > 1 && std::abs(out.front().x - out.back().x) < 1e-5f &&
                          std::abs(out.front().y - out.back().y) < 1e-5f) out.pop_back();
    return out;
}

static bool pointInRing(const std::vector<Vec2>& ring, const Vec2& point) {
    if (ring.size() < 3) return false;
    bool inside = false;
    size_t j = ring.size() - 1;
    for (size_t i = 0; i < ring.size(); ++i) {
        const float xi = ring[i].x, yi = ring[i].y;
        const float xj = ring[j].x, yj = ring[j].y;
        if ((yi > point.y) != (yj > point.y)) {
            const float denom = yj - yi;
            const float xcross = std::abs(denom) < 1e-9f ?
                (xi + 1e-9f) : ((xj - xi) * (point.y - yi) / denom + xi);
            if (point.x < xcross) inside = !inside;
        }
        j = i;
    }
    return inside;
}

static bool segmentIntersection(const Vec2& a, const Vec2& b,
                                const Vec2& c, const Vec2& d,
                                SegmentHit& hit) {
    const float rx = b.x - a.x, ry = b.y - a.y;
    const float sx = d.x - c.x, sy = d.y - c.y;
    const float denom = rx * sy - ry * sx;
    if (std::abs(denom) < 1e-9f) return false;
    const float qx = c.x - a.x, qy = c.y - a.y;
    const float t = (qx * sy - qy * sx) / denom;
    const float u = (qx * ry - qy * rx) / denom;
    if (t < -EPS || t > 1.0f + EPS || u < -EPS || u > 1.0f + EPS) return false;
    hit.point = {a.x + rx * t, a.y + ry * t};
    hit.t = t;
    hit.u = u;
    return true;
}

static float distToSegment(const Vec2& p, const Vec2& a, const Vec2& b) {
    const float abx = b.x - a.x, aby = b.y - a.y;
    const float len2 = abx * abx + aby * aby;
    if (len2 < 1e-9f) {
        const float dx = p.x - a.x, dy = p.y - a.y;
        return std::sqrt(dx * dx + dy * dy);
    }
    float t = ((p.x - a.x) * abx + (p.y - a.y) * aby) / len2;
    t = std::min(std::max(t, 0.0f), 1.0f);
    const float dx = p.x - (a.x + abx * t);
    const float dy = p.y - (a.y + aby * t);
    return std::sqrt(dx * dx + dy * dy);
}

static Vec2 centroid(const std::vector<Vec2>& ring) {
    Vec2 c{0.0f, 0.0f};
    for (const Vec2& p : ring) { c.x += p.x; c.y += p.y; }
    const float n = static_cast<float>(ring.size());
    return {c.x / n, c.y / n};
}

// ------------------------------------------------------------------
// Trim
// ------------------------------------------------------------------

static std::vector<StrokePoint> uniquePoints(const std::vector<StrokePoint>& pts) {
    if (pts.size() < 2) return pts;
    const StrokePoint& first = pts.front();
    const StrokePoint& last = pts.back();
    if (std::abs(first.position.x - last.position.x) < 1e-5f &&
        std::abs(first.position.y - last.position.y) < 1e-5f) {
        return std::vector<StrokePoint>(pts.begin(), pts.end() - 1);
    }
    return pts;
}

struct CutRun {
    std::vector<StrokePoint> points;
    std::vector<StrokePoint> head;
    std::vector<StrokePoint> tail;
};

static std::vector<CutRun> cutRuns(const std::vector<StrokePoint>& points,
                                   const std::vector<bool>& inside,
                                   bool closed) {
    std::vector<StrokePoint> pts = points;
    std::vector<bool> in = inside;
    if (closed) {
        size_t pivot = 0;
        bool found = false;
        for (size_t i = 0; i < in.size(); ++i) { if (in[i]) { pivot = i; found = true; break; } }
        if (!found) return {};
        if (pivot != 0) {
            std::vector<StrokePoint> np;
            np.reserve(pts.size());
            np.insert(np.end(), pts.begin() + static_cast<ptrdiff_t>(pivot), pts.end());
            np.insert(np.end(), pts.begin(), pts.begin() + static_cast<ptrdiff_t>(pivot));
            pts = np;
            std::vector<bool> ni;
            ni.reserve(in.size());
            ni.insert(ni.end(), in.begin() + static_cast<ptrdiff_t>(pivot), in.end());
            ni.insert(ni.end(), in.begin(), in.begin() + static_cast<ptrdiff_t>(pivot));
            in = ni;
        }
    }

    std::vector<CutRun> out;
    size_t i = 0;
    while (i < pts.size()) {
        if (in[i]) { ++i; continue; }
        size_t start = i;
        while (i < pts.size() && !in[i]) ++i;
        size_t end = i - 1;
        if (end - start + 1 >= 2) {
            CutRun run;
            run.points.assign(pts.begin() + static_cast<ptrdiff_t>(start),
                              pts.begin() + static_cast<ptrdiff_t>(end + 1));
            run.head.assign(pts.begin(), pts.begin() + static_cast<ptrdiff_t>(start));
            std::reverse(run.head.begin(), run.head.end());
            run.tail.assign(pts.begin() + static_cast<ptrdiff_t>(end + 1), pts.end());
            out.push_back(std::move(run));
        }
    }
    return out;
}

static std::vector<Vec2> snapToCrossing(const Vec2& start,
                                        const std::vector<StrokePoint>& path,
                                        const std::vector<Stroke>& others,
                                        float maxDistance) {
    if (path.empty()) return {};
    Vec2 from = start;
    float travelled = 0.0f;
    for (const StrokePoint& sample : path) {
        const Vec2 to = {sample.position.x, sample.position.y};
        SegmentHit best;
        bool found = false;
        for (const Stroke& other : others) {
            for (size_t i = 0; i + 1 < other.points.size(); ++i) {
                const Vec2 a{other.points[i].position.x, other.points[i].position.y};
                const Vec2 b{other.points[i + 1].position.x, other.points[i + 1].position.y};
                SegmentHit h;
                if (segmentIntersection(from, to, a, b, h)) {
                    if (!found || h.t < best.t) { best = h; found = true; }
                }
            }
        }
        if (found && travelled + (to - from).length() * best.t <= maxDistance) {
            return {best.point};
        }
        travelled += (to - from).length();
        if (travelled > maxDistance) return {};
        from = to;
    }
    return {};
}

static std::vector<Vec2> boundaryCrossing(const StrokePoint& insideSample,
                                          const StrokePoint& outsideSample,
                                          const std::vector<Vec2>& ring) {
    const Vec2 a{insideSample.position.x, insideSample.position.y};
    const Vec2 b{outsideSample.position.x, outsideSample.position.y};
    SegmentHit best;
    bool found = false;
    for (size_t i = 0; i < ring.size(); ++i) {
        const Vec2 c{ring[i].x, ring[i].y};
        const Vec2 d{ring[(i + 1) % ring.size()].x, ring[(i + 1) % ring.size()].y};
        SegmentHit h;
        if (segmentIntersection(a, b, c, d, h)) {
            if (!found || h.t < best.t) { best = h; found = true; }
        }
    }
    return found ? std::vector<Vec2>{best.point} : std::vector<Vec2>{};
}

std::vector<Stroke> trim(const std::vector<Stroke>& strokes,
                         const std::vector<Vec2>& lasso,
                         float threshold,
                         bool flatCaps) {
    const std::vector<Vec2> ring = cleanRing(lasso);
    if (ring.size() < 3) return strokes;

    std::vector<Stroke> out;
    out.reserve(strokes.size());

    for (const Stroke& stroke : strokes) {
        if (stroke.userLocked || stroke.fillOnly || stroke.points.size() < 2) {
            out.push_back(stroke);
            continue;
        }

        const std::vector<StrokePoint> pts = uniquePoints(stroke.points);
        std::vector<bool> flags;
        flags.reserve(pts.size());
        for (const StrokePoint& p : pts) flags.push_back(pointInRing(ring, {p.position.x, p.position.y}));

        bool none = true, all = true;
        for (bool f : flags) { if (f) none = false; if (!f) all = false; }
        if (none) { out.push_back(stroke); continue; }
        if (all) continue;

        const std::vector<CutRun> runs = cutRuns(pts, flags, stroke.closed);
        std::vector<Stroke> others;
        for (const Stroke& o : strokes) {
            if (o.id == stroke.id || o.fillOnly || o.userLocked || o.points.size() < 2) continue;
            others.push_back(o);
        }

        for (const CutRun& run : runs) {
            Vec2 head{run.points.front().position.x, run.points.front().position.y};
            Vec2 tail{run.points.back().position.x, run.points.back().position.y};

            auto headHit = snapToCrossing(head, run.head, others, threshold);
            if (!headHit.empty()) head = headHit[0];
            auto tailHit = snapToCrossing(tail, run.tail, others, threshold);
            if (!tailHit.empty()) tail = tailHit[0];

            std::vector<StrokePoint> result;
            if (!headHit.empty()) result.push_back({{head.x, head.y, run.points.front().position.z}, run.points.front().pressure});
            result.insert(result.end(), run.points.begin(), run.points.end());
            if (!tailHit.empty()) result.push_back({{tail.x, tail.y, run.points.back().position.z}, run.points.back().pressure});

            if (result.size() >= 2) {
                Stroke s = stroke;
                s.id = 0; // JNI side assigns IDs
                s.points = std::move(result);
                s.closed = false;
                s.holes.clear();
                s.settings.capRound = flatCaps ? false : stroke.settings.capRound;
                out.push_back(std::move(s));
            }
        }
    }
    return out;
}

// ------------------------------------------------------------------
// Carver
// ------------------------------------------------------------------

static int ringCrossings(const std::vector<Vec2>& subject, const std::vector<Vec2>& clip) {
    int count = 0;
    for (size_t i = 0; i < subject.size(); ++i) {
        const Vec2 a = subject[i];
        const Vec2 b = subject[(i + 1) % subject.size()];
        for (size_t j = 0; j < clip.size(); ++j) {
            const Vec2 c = clip[j];
            const Vec2 d = clip[(j + 1) % clip.size()];
            SegmentHit h;
            if (segmentIntersection(a, b, c, d, h)) {
                if (h.t > 1e-3f && h.t < 1.0f - 1e-3f &&
                    h.u > 1e-3f && h.u < 1.0f - 1e-3f) {
                    ++count;
                }
            }
        }
    }
    return count;
}

struct Piece { Vec2 a, b; bool inside; };

static std::vector<Piece> classify(const std::vector<Vec2>& ring,
                                   const std::vector<Vec2>& other) {
    std::vector<Vec2> vertices;
    for (size_t i = 0; i < ring.size(); ++i) {
        const Vec2 a = ring[i];
        const Vec2 b = ring[(i + 1) % ring.size()];
        vertices.push_back(a);
        std::vector<std::pair<float, Vec2>> hits;
        for (size_t j = 0; j < other.size(); ++j) {
            const Vec2 c = other[j];
            const Vec2 d = other[(j + 1) % other.size()];
            SegmentHit h;
            if (segmentIntersection(a, b, c, d, h)) {
                if (h.t > 1e-3f && h.t < 1.0f - 1e-3f &&
                    h.u > 1e-3f && h.u < 1.0f - 1e-3f) {
                    hits.push_back({h.t, h.point});
                }
            }
        }
        std::sort(hits.begin(), hits.end(),
                  [](const std::pair<float, Vec2>& x, const std::pair<float, Vec2>& y) {
                      return x.first < y.first;
                  });
        for (const auto& [_, p] : hits) vertices.push_back(p);
    }

    std::vector<Piece> pieces;
    for (size_t i = 0; i < vertices.size(); ++i) {
        const Vec2 a = vertices[i];
        const Vec2 b = vertices[(i + 1) % vertices.size()];
        const Vec2 mid{(a.x + b.x) * 0.5f, (a.y + b.y) * 0.5f};
        pieces.push_back({a, b, pointInRing(other, mid)});
    }
    return pieces;
}

static std::vector<std::vector<Vec2>> outsideRuns(const std::vector<Piece>& pieces) {
    const size_t n = pieces.size();
    if (n == 0) return {};

    size_t start = n;
    for (size_t i = 0; i < n; ++i) {
        const size_t prev = (i + n - 1) % n;
        if (!pieces[i].inside && pieces[prev].inside) { start = i; break; }
    }
    if (start == n) return {};

    std::vector<std::vector<Vec2>> runs;
    std::vector<Vec2> current;
    for (size_t k = 0; k < n; ++k) {
        const Piece& piece = pieces[(start + k) % n];
        if (!piece.inside) {
            if (current.empty()) current.push_back(piece.a);
            current.push_back(piece.b);
        } else if (!current.empty()) {
            runs.push_back(cleanRing(current));
            current.clear();
        }
    }
    if (!current.empty()) runs.push_back(cleanRing(current));
    std::vector<std::vector<Vec2>> filtered;
    for (auto& r : runs) if (r.size() >= 2) filtered.push_back(std::move(r));
    return filtered;
}

static std::vector<Vec2> clipArc(const std::vector<Piece>& pieces,
                                 const Vec2& from, const Vec2& to) {
    const size_t n = pieces.size();
    if (n == 0) return {};

    for (size_t s = 0; s < n; ++s) {
        if (!pieces[s].inside) continue;
        if (std::abs(pieces[s].a.x - from.x) > 1e-5f || std::abs(pieces[s].a.y - from.y) > 1e-5f) continue;

        for (int dir : {1, -1}) {
            std::vector<Vec2> points;
            bool ok = false;
            size_t i = s;
            for (size_t step = 0; step < n; ++step) {
                const Piece& piece = pieces[i];
                if (!piece.inside) break;
                if (std::abs(piece.b.x - to.x) < 1e-5f && std::abs(piece.b.y - to.y) < 1e-5f) {
                    ok = true;
                    break;
                }
                points.push_back(piece.b);
                i = (i + static_cast<size_t>(dir) + n) % n;
            }
            if (ok) return points;
        }
    }
    return {};
}

static std::vector<std::vector<Vec2>> subtractRing(const std::vector<Vec2>& subject,
                                                   const std::vector<Vec2>& clip) {
    const std::vector<Piece> subjectPieces = classify(subject, clip);
    const std::vector<Piece> clipPieces = classify(clip, subject);
    const std::vector<std::vector<Vec2>> runs = outsideRuns(subjectPieces);

    std::vector<std::vector<Vec2>> out;
    for (const std::vector<Vec2>& run : runs) {
        if (run.size() < 2) continue;
        std::vector<Vec2> ring = run;
        const std::vector<Vec2> arc = clipArc(clipPieces, run.back(), run.front());
        if (!arc.empty()) {
            for (const Vec2& p : arc) {
                if (!ring.empty() &&
                    std::abs(ring.back().x - p.x) < 1e-5f &&
                    std::abs(ring.back().y - p.y) < 1e-5f) continue;
                ring.push_back(p);
            }
        }
        const std::vector<Vec2> cleaned = cleanRing(ring);
        if (cleaned.size() >= 3) out.push_back(cleaned);
    }
    return out;
}

std::vector<Stroke> carve(const std::vector<Stroke>& strokes,
                          const std::vector<Vec2>& lasso) {
    const std::vector<Vec2> clip = cleanRing(lasso);
    if (clip.size() < 3) return strokes;

    std::vector<Stroke> out;
    out.reserve(strokes.size());

    for (const Stroke& stroke : strokes) {
        if (stroke.userLocked || stroke.points.size() < 2) {
            out.push_back(stroke);
            continue;
        }

        const std::vector<StrokePoint> pts = uniquePoints(stroke.points);
        std::vector<bool> flags;
        flags.reserve(pts.size());
        for (const StrokePoint& p : pts) flags.push_back(pointInRing(clip, {p.position.x, p.position.y}));

        bool none = true;
        for (bool f : flags) { if (f) { none = false; break; } }
        if (none) {
            // No sample inside the lasso. Open strokes are untouched. Closed
            // strokes fall through: the lasso may sit inside them (carve a hole).
            const bool fillable = (stroke.closed || stroke.fillOnly) && stroke.userFillable;
            if (!fillable) { out.push_back(stroke); continue; }
        }

        bool allInside = true;
        for (bool f : flags) { if (!f) { allInside = false; break; } }
        if (allInside) continue;

        const bool fillable = (stroke.closed || stroke.fillOnly) && stroke.userFillable;
        if (!fillable) {
            // Open strokes: split at the lasso edge.
            size_t i = 0;
            while (i < pts.size()) {
                if (flags[i]) { ++i; continue; }
                size_t start = i;
                while (i < pts.size() && !flags[i]) ++i;
                size_t end = i - 1;
                if (end - start + 1 >= 2) {
                    std::vector<StrokePoint> run(pts.begin() + static_cast<ptrdiff_t>(start),
                                                 pts.begin() + static_cast<ptrdiff_t>(end + 1));
                    // Clip run ends at the lasso boundary.
                    if (start > 0 && flags[start - 1]) {
                        // find crossing between pts[start-1] and pts[start]
                        const Vec2 a{pts[start - 1].position.x, pts[start - 1].position.y};
                        const Vec2 b{pts[start].position.x, pts[start].position.y};
                        for (size_t j = 0; j < clip.size(); ++j) {
                            const Vec2 c{clip[j].x, clip[j].y};
                            const Vec2 d{clip[(j + 1) % clip.size()].x, clip[(j + 1) % clip.size()].y};
                            SegmentHit h;
                            if (segmentIntersection(a, b, c, d, h) && h.t > 1e-3f && h.t < 1.0f - 1e-3f) {
                                run.insert(run.begin(), {{h.point.x, h.point.y, pts[start].position.z}, pts[start].pressure});
                                break;
                            }
                        }
                    }
                    if (end + 1 < pts.size() && flags[end + 1]) {
                        const Vec2 a{pts[end].position.x, pts[end].position.y};
                        const Vec2 b{pts[end + 1].position.x, pts[end + 1].position.y};
                        for (size_t j = 0; j < clip.size(); ++j) {
                            const Vec2 c{clip[j].x, clip[j].y};
                            const Vec2 d{clip[(j + 1) % clip.size()].x, clip[(j + 1) % clip.size()].y};
                            SegmentHit h;
                            if (segmentIntersection(a, b, c, d, h) && h.t > 1e-3f && h.t < 1.0f - 1e-3f) {
                                run.push_back({{h.point.x, h.point.y, pts[end].position.z}, pts[end].pressure});
                                break;
                            }
                        }
                    }
                    if (run.size() >= 2) {
                        Stroke s = stroke;
                        s.id = 0;
                        s.points = std::move(run);
                        s.closed = false;
                        s.holes.clear();
                        out.push_back(std::move(s));
                    }
                }
            }
            continue;
        }

        // Closed / fillable stroke.
        const std::vector<Vec2> ring = cleanRing(
            std::vector<Vec2>(pts.begin(), pts.end(),
                              [](const StrokePoint& p) { return Vec2{p.position.x, p.position.y}; }));
        if (ring.size() < 3) { out.push_back(stroke); continue; }

        const int crossings = ringCrossings(ring, clip);
        if (crossings == 0) {
            if (pointInRing(ring, centroid(clip))) {
                Stroke s = stroke;
                s.id = 0;
                std::vector<StrokePoint> hole;
                hole.reserve(clip.size());
                const float z = pts.front().position.z;
                for (const Vec2& p : clip) hole.push_back({{p.x, p.y, z}, 1.0f});
                s.holes.push_back(std::move(hole));
                out.push_back(std::move(s));
                if (!stroke.fillOnly && stroke.userOutline) {
                    Stroke holeOutline = stroke;
                    holeOutline.id = 0;
                    std::vector<StrokePoint> hp;
                    hp.reserve(clip.size() + 1);
                    const float z2 = pts.front().position.z;
                    for (const Vec2& p : clip) hp.push_back({{p.x, p.y, z2}, 1.0f});
                    hp.push_back(hp.front());
                    holeOutline.points = std::move(hp);
                    holeOutline.closed = true;
                    holeOutline.fillOnly = false;
                    holeOutline.outlineOnly = true;
                    holeOutline.holes.clear();
                    out.push_back(std::move(holeOutline));
                }
            } else {
                out.push_back(stroke);
            }
            continue;
        }

        const std::vector<std::vector<Vec2>> rings = subtractRing(ring, clip);
        for (const std::vector<Vec2>& r : rings) {
            if (r.size() < 3) continue;
            const float z = pts.front().position.z;
            std::vector<StrokePoint> ringPoints;
            ringPoints.reserve(r.size() + 1);
            for (const Vec2& p : r) ringPoints.push_back({{p.x, p.y, z}, 1.0f});
            ringPoints.push_back(ringPoints.front());

            Stroke s = stroke;
            s.id = 0;
            s.points = std::move(ringPoints);
            s.closed = true;
            s.holes.clear();
            s.fillOnly = stroke.fillOnly || !stroke.userOutline;
            out.push_back(std::move(s));
        }
    }
    return out;
}

} // namespace cosmos
