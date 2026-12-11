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

- the ribbon direction at sample `i` is the normal of the tangent between `i-1` and `i+1`
- half-width at `i` = `width/2 * (minPressureScale + (1 - minPressureScale) * pressure)`
- each vertex carries the arc parameter `u` and the side `-1 / +1`

A single-point stroke becomes a small quad so a tap leaves a visible dot.

Tessellation happens **only** when the stroke's samples or settings change. Moving
the stroke afterwards (layer transform, bone deformation) must not re-tessellate.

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
