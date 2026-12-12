# Spec 0003 — Trim and Carver tools

Status: implemented (v0.3)

Source of behaviour: Blender Manual — Grease Pencil draw tools "Trim" and
"Carver" (`https://docs.blender.org/manual/en/5.3/grease_pencil/modes/draw/tools/`).
No Blender code is used; only the documented behaviour.

## Trim

The user draws a dotted lasso over strokes. Points inside the lasso are deleted
and both cut ends are snapped to the nearest crossing with another stroke, so a
cut lands on an intersection rather than on the jagged edge of the lasso. If no
crossing is found within `Trim Threshold` (world units), the cut snaps to the
lasso edge.

- `StrokeCutter.trim(strokes, lasso, newId, flatCaps, threshold, locked)`.
- `flatCaps` ends the cut with square ends (`StrokeSettings.capRound = false`);
  otherwise the brush's round caps are kept.
- Strokes fully inside the lasso are removed entirely; strokes untouched are
  kept. Strokes with locked materials are never cut.
- Fills are separate objects: once a fill's outline stroke has been trimmed the
  fill is dropped so a stale filled shape is not left behind.

## Carver

The user draws a closed lasso. Everything inside it is removed:

- Open strokes are split at the lasso edge.
- Closed/fill strokes are clipped; the result is one ring per remaining island.
- A lasso fully inside a fill cuts a real hole (spliced into the fill's ring);
  a material with both stroke and fill also draws an outline around that hole.

- `StrokeCutter.carve(strokes, lasso, newId, fills, outlines, locked)`.
- `fills(stroke)` decides whether a stroke's fill is carved (fill-only strokes
  and fill-enabled materials).
- `outlines(stroke)` decides whether the hole gets an outline ring.
- Strokes with locked materials are never carved.

## Input

Both tools use a live dotted lasso overlay while dragging; releasing applies the
cut to the drawing at the playhead as one undo step.
