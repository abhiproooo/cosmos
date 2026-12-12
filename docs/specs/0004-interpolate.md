# Spec 0004 — Interpolate tool

Status: implemented (v0.3)

Source of behaviour: Blender Manual — Grease Pencil draw tool "Interpolate"
(`https://docs.blender.org/manual/en/5.3/grease_pencil/modes/draw/tools/`).
No Blender code is used; only the documented behaviour.

## Workflow

The playhead sits between two drawing keys on a layer. Dragging horizontally in
the viewport sets a factor from 0 (previous key) to 1 (next key). Releasing
creates a breakdown key at the playhead frame showing the blended drawing.

## Matching

Strokes from the previous key are greedily matched to strokes of the next key
by nearest centroid. Each pair is resampled to the longer point count (arc
length), then positions and pressure are linearly blended at the factor.

Direction: `FlipMode.AUTO` chooses whichever point order gives the shorter total
travel; `FLIP` always reverses the next stroke; `NONE` never reverses.

Smoothing applies a Laplacian pass repeated `Iterations` times (fixed ends for
open strokes, wrap-around for closed).

Strokes present in only one of the two keys pass through unchanged, so a
breakdown never silently deletes artwork.

## Settings

- Layer: Active Layer or All visible layers.
- Only Selected: blend only selected strokes; unselected strokes from the
  previous key are carried over.
- Exclude Breakdowns: ignore breakdown keys when picking the two extremes.
- Flip Mode: Automatic / Flip / No Flip.
- Smooth + Iterations.

## Non-destructive preview

While dragging, a `previewDocument` is shown with temporary breakdown keys at
the playhead; the real document is untouched. `commitInterpolation` writes the
breakdown keys as one undo step; `cancelInterpolation` discards the preview.

`StrokeInterpolator.interpolate(from, to, factor, settings, newId)` is the pure
core, unit tested on the JVM.
