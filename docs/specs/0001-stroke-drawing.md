# Spec 0001 — Stroke drawing

Status: implemented (v0)

Source of behaviour: Blender Manual — Grease Pencil, drawing strokes and the Stroke
menu (`https://docs.blender.org/manual/en/latest/grease_pencil/`). No Blender code is
used; only the documented behaviour.

## Model

A stroke is an ordered list of samples. Each sample has a position in 2.5D space
(`x`, `y`, `z`) and a pressure value in `0..1`.

- The stroke stores **raw samples**, never its rendered appearance.
- Rendering appearance (ribbon triangles) is derived and cached, never authoritative.
- Z is a per-object depth, not perspective. It exists so layers can be ordered in
  depth and so strokes belong to a 3D space, as Blender's do.

## Tessellation

For a stroke of `n` samples the renderer builds a triangle ribbon with `2n` vertices:

- half-width at `i` = `width/2 * (minPressureScale + (1 - minPressureScale) * pressure)`
- each vertex carries the arc parameter `u` and the side `-1 / +1`
- joins are **mitered**: the incoming and outgoing segment normals are summed and
  normalised, then scaled by `1 / cos(angle / 2)` so both edges keep the same
  perpendicular width through a corner. The miter is clamped to 2 half-widths so
  sharp corners cannot spike. A straight run has `cos = 1` and is unchanged.
- a closed stroke wraps its join across the seam. A repeated closing point is
  dropped from the ring, so the seam gets the same miter as any other corner and
  a four-corner rectangle stays four vertex pairs, not five.
- open ends are square: the endpoint uses its single segment's normal.
- a single-point stroke becomes a small quad so a tap leaves a visible dot.

The camera is a uniform orthographic scale, so world-XY and view-space expansion
are identical today. A perspective/orbit camera will move expansion after the
model-view transform (ADR 0002).

Width is clamped to a minimum on screen (`1.5 dp`, converted to world units by
dividing by zoom) so hairlines stay visible when zoomed out. The effective width
is part of the geometry hash, so zooming only re-tessellates strokes whose width
actually changed.

Tessellation happens **only** when the stroke's samples, pressure, effective
width or settings change. Moving the stroke afterwards (layer transform, bone
deformation) must not re-tessellate.

Edge antialiasing is analytic in the ribbon fragment shader: the interpolated
side coordinate is compared with its screen-space derivative (`fwidth`) so the
last pixel before each edge fades rather than stair-stepping.

## Input

- One pointer draws. Historical samples from the motion event are included so fast
  strokes stay smooth and do not show polygon artefacts.
- Stylus pressure is taken from the pointer's pressure channel.
- A second pointer switches the gesture to pan/zoom and commits the current stroke.
- Pan is one-to-one with the finger; zoom is multiplicative around the focal point
  between the two pointers.

## Undo

Undo is snapshot-based: the document is immutable, so an undo step is a reference to
the previous document. Limits: 64 steps in v0.

## Open questions

1. Should a stylus eraser button erase, or does erase need an explicit tool mode?
2. Is pressure smoothing required (a moving average over the last N samples) or does
   the raw pressure curve match what you want to draw?
3. Minimum/maximum stroke width bounds in the UI.
