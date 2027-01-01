# Spec 0007 — Adaptive stroke simplification and Edit Mode select modes

Status: implemented (v0.4)

Source of behaviour: Blender Manual — Grease Pencil Edit Mode selection modes
(Points / Strokes / Segments) and the Draw brush's Simplify post-processing
option, plus the Sketchy Squirrel head-turn tutorial workflow of reducing dense
freehand strokes to a handful of editable anchors. The implementation below is
Cosmos's own.

## Stroke representation

`Stroke` gains two optional fields that default to the old behaviour:

- `smooth: Boolean` — when true, `points` are sparse control points that render
  through a centripetal Catmull-Rom spline instead of straight segments.
- `StrokePoint.corner: Boolean` — on a smooth stroke, breaks the spline at this
  control point so sharp tips are never rounded.

`Stroke.expandedPoints()` returns the renderable samples: smooth plain strokes
are expanded at 8 subdivisions per control span (cyclic for closed rings, split
at corner anchors); every other stroke returns its stored points unchanged.
`Stroke.expandedAnchored()` returns the same samples paired with the control
segment each belongs to, used for segment hit-testing, overlays and editing.
Rendering, fills, native tessellation/trim/carve and hit-testing consume the
expanded geometry; editing operations on anchor indices still use `points`.

## Simplification

Freehand brush strokes are simplified automatically on release
(`CanvasView.commitFreehand`) with a tolerance of
`max(width * 0.35, 2.5 / zoom)` in world units. The live preview stays assigned
during simplification and is only cleared after the committed stroke is added
to the document, so releasing never leaves a blank frame while the smooth
geometry is rebuilt. Dense legacy open plain strokes are simplified once when
first opened for point editing; closed shapes, curves and fill-only objects are
never auto-simplified.

Algorithm (`StrokeSimplifier`):

1. Deduplicate near-identical samples; dots stay single points.
2. Detect sharp corners from the turn angle over a local arc window; corners
   are pinned through presmoothing and kept as single anchors.
3. Presmooth non-corner samples with two `1-2-1` passes.
4. Fit open spans with an adaptive Catmull-Rom error test until every sample is
   within tolerance of the rendered curve. A straight chord with only a small
   one-sided bow keeps a coherence apex so small curves are not flattened.
5. Straight open lines with two surviving endpoints are resampled to 3–5
   evenly spaced anchors by chord length.
6. Closed loops start from corners (or three evenly spaced seeds) and add the
   worst-fitting sample until the rendered ring is within tolerance. The stored
   ring has no duplicated closing point.
7. Every simplified stroke is marked `smooth = true`, with `corner = true` only
   on the detected sharp tips.

The stored control points remain the editable anchors. After simplification,
freehand commits run `StrokeResampler` with a screen-space target of about
24 pixels (`24 / camera.zoom` world units). The resampler measures spacing along
`expandedPoints()`, keeps the fitted spline anchors and corner anchors as
sampling boundaries, and writes the result back with `smooth = true`; sharp
corners and endpoints remain exact. This gives Edit Mode a manageable point
density without converting the stroke to a dense plain polyline.

Editing operations that convert geometry to a plain polyline (erase runs, trim,
carve, welded joins) either expand first or set `smooth = false` so expanded
samples are never expanded twice.

## Edit Mode select modes

The Edit bar exposes Blender's three selection granularities:

- **Points** — taps pick individual anchors of the open stroke; tapping empty
  space opens another stroke; dragging moves picked anchors (and weld peers);
  Add inserts a point; All/None/Delete act on anchors; marquee selection picks
  anchors of the open stroke.
- **Strokes** — taps select whole strokes, dragging moves selected strokes
  together, and All/None/Delete operate on stroke selection.
- **Segments** — taps pick the nearest adjacent anchor pair on the rendered
  curve; dragging moves that pair, Delete removes the selected points, All
  selects every segment of the open stroke, and selected segments are drawn
  highlighted in the edit overlay.

Switching modes carries selection over where possible: an open point-edited
stroke becomes the selected stroke in Strokes mode, and a single selected stroke
opens for point or segment editing when switching back. Close and Weld remain
available in all modes; Weld joins simplified strokes using their expanded
outlines.
