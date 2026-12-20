# Spec 0006 — Bleeding ink pen brush

Status: implemented (v0.3)

Source of behaviour: Blender Manual — Grease Pencil Draw Brushes
(`https://docs.blender.org/manual/en/latest/grease_pencil/modes/draw/brushes/draw.html`),
specifically the Draw brush's Randomize → Radius option and Stroke Smoothing, plus
the tutorial's observation that the *Ink Pen Rough* preset has an irregular line
width. No Blender code, brush asset or shader is reused; the implementation below
is Cosmos's own.

## Settings

Two optional fields on `StrokeSettings`, both clamped to `0..1` and defaulting to
`0` so existing strokes tessellate exactly as before:

- `roughness` — how irregular the stroke width is along its samples.
- `bleed` — how far a soft, translucent ink spill feathers outside the core.

They are captured from the active brush like width and opacity, so a stroke keeps
its ink character when the brush changes later. Trim, Carve and Interpolate carry
both fields through the native round trip.

## Roughness (irregular width)

A deterministic pseudo-random value in `-1..1` is derived from the stroke id and
each sample index. For multi-point strokes it is smoothed with two passes of a
`1-2-1` kernel (cyclic for closed strokes, clamped at open ends), matching the
idea of a randomized pressure radius followed by smoothing.

The per-sample half-width becomes:

```
half = width / 2 * (minPressureScale + (1 - minPressureScale) * pressure)
       * (1 + roughness * 0.42 * smoothedNoise)
```

At `roughness = 1` the factor stays in `0.58..1.42`. A single-point tap uses its
unsmoothed value, so ink dots also vary slightly. The existing miter join uses this rough half-width
per sample, so corners and closed loops keep the irregularity without pinching.

## Bleed (feathered ink spill)

A bleeding stroke's ribbon geometry is expanded by

```
spread = 1 + bleed * 0.75
```

while the fragment shader redraws the opaque core at the normalized edge
`1 / spread`. Between the core edge and the expanded outer edge the shader adds a
soft halo whose opacity is `bleed * (0.18 + 0.30 * spillNoise)` and fades to zero
at the outer edge. The spill noise varies along `u`, so the bleed is uneven like
ink wicking into paper rather than a uniform outline. The paper-coloured halo is
not a separate stroke: it is part of the same cached ribbon and follows the same
alpha, layer opacity and selection highlight.

With `bleed = 0` and `roughness = 0` the shader reduces to the previous analytic
edge antialiasing formula. With `roughness > 0` a small noise term nibbles the
core edge as well.

A single-point bleeding tap is built as a 16-segment disc fan (center side `0`,
rim side `1`) so the halo is round instead of square.

## Preset and UI

The Brush tab and datablock dropdown gain the **Bleeding Ink** preset:

| Field | Value |
|---|---|
| Size | 8 px |
| Strength | 1.0 |
| Roughness | 0.6 |
| Bleed | 0.4 |
| Pressure | on |

This is Cosmos's stand-in for the tutorial's *Ink Pen Rough* brush. Roughness and
Bleed are editable in the Brush tab. Selecting a preset reloads its settings.

## Cache

The renderer geometry hash includes roughness and bleed, and each stroke draw sets
the ink uniforms (`uBleed`, `uRoughness`, `uCoreEdge`, `uSeed`) from that stroke.
Highlights reuse the same ink settings so they surround the rough stroke; fills
and the cursor draw with ink disabled.
