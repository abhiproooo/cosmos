# Spec 0002 — Drawing keys (per-frame drawings)

Status: implemented (v0.3)

Source of behaviour: Blender Manual — Grease Pencil, "Draw mode" keyframes and
the timeline/dope sheet (`https://docs.blender.org/manual/en/5.3/grease_pencil/`).
No Blender code is used; only the documented behaviour.

## Model

A `Layer` owns two kinds of drawing:

- `strokes` — the static drawing when the layer has no drawing keys.
- `drawings: List<DrawingKey>` — one drawing per keyed frame. Each `DrawingKey`
  stores its full stroke list and a `breakdown` flag (keys created by the
  Interpolate tool).

A layer with no keys behaves as one static drawing. As soon as the first drawing
key is inserted, `drawings` becomes the authoritative timeline and `strokes` is
kept only as the pre-key state.

## Frame semantics

Grease Pencil holds the last key forward and the first key backward: a missing
key at the playhead is never an empty drawing. `Layer.shownKey(frame)` returns
the latest key at or before `frame`, or the first key if the playhead is before
all keys.

## Editing

- `Document.editDrawing(layerId, frame, block)` edits the drawing displayed at
  `frame`. On a keyless layer it edits the static drawing; on a keyed layer it
  edits/replaces the key at `frame`, inserting one on first edit (auto-key).
- `insertDrawingKey` copies the currently displayed drawing into a new key at
  `frame`.
- `deleteDrawingKey` removes the key; deleting the final key folds its drawing
  back into the static drawing so artwork is not lost.
- The Tweak drag edits the drawing at the playhead, auto-inserting a key first
  when the layer is keyed and the playhead is unkeyed, so one gesture is one
  undo step.

## Undo

Undo is snapshot-based; the document is immutable. Tweak drags do not push an
undo step per frame — `endTweakDrag` pushes one step when the document changed.
