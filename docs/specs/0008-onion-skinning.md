# Spec 0008 — Onion skinning

Status: implemented (v0.4)

Source of behaviour: Blender Manual — Grease Pencil Onion Skinning
(`https://docs.blender.org/manual/en/latest/grease_pencil/animation/onion_skinning.html`)
and the tutorial workflow of reading motion between drawings while animating a
head turn. No Blender code, assets or icons are reused; the implementation is
Cosmos's own.

## Settings

`OnionSkinSettings` (core) is a viewport preference, not document data: it is
never saved with the artwork and never enters the undo stack.

- `enabled` — master toggle (default off).
- `before` / `after` — how many drawing *keys* to ghost on each side
  (0..`MAX_KEYS` = 8).
- `opacity` — alpha of the nearest ghost; a ghost `k` keys away is drawn at
  `opacity / k`.
- `beforeColorArgb` / `afterColorArgb` — ghost tints (red before, green after by
  default, matching the classic onion-paper convention).

The controls live in the Layer tab of the properties panel: a "Show Onion
Skin" check row plus Before / After / Opacity number fields. Changing them
redraws immediately (`RENDERMODE_CONTINUOUSLY`); pressing Timeline keys
updates the ghosts as the playhead moves.

## Which drawings are ghosted

`Layer.onionSkins(frame, before, after)` returns the neighbouring drawing keys
of the key shown at `frame` on that layer:

- Keys are sorted by frame; the shown key (held forward like normal display)
  is the centre and is never ghosted itself.
- Negative offsets are keys before it, positive offsets after it, clamped to
  the keys that exist.
- The result is furthest-first so nearer ghosts draw on top.
- Layers without drawing keys have nothing to ghost.

## Rendering

`CanvasRenderer.draw` takes the settings and, for each visible layer with
strokes, draws its ghosts just before that layer's current drawing: a ghost
sits under its own layer but over the layers below, so an eye ghost is not
hidden by an opaque head drawn later. Ghosts are drawn with their strokes'
geometry but the tint colour and a faded alpha; fills are tinted too. Hidden
materials are skipped.

Ghost strokes get synthetic cache ids (high bits set) so they never replace
the real artwork's cached meshes. Their geometry hash includes the tint, width
and points, so a cache-id collision could only cause a re-tessellation, never
a wrong mesh.

## Limits

Ghosts follow drawing keys ("keyframes" mode), not every frame; looping and
custom colours per level are not exposed yet.
