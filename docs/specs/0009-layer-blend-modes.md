# Spec 0009 — Layer blend modes

Status: implemented (v0.4)

Source of behaviour: Blender Manual — Grease Pencil Layers, layer blend modes
(`https://docs.blender.org/manual/en/latest/grease_pencil/modes/object/layers.html`).
No Blender code, assets or icons are reused; the implementation is Cosmos's own.

## Model

`Layer` gains `blendMode: LayerBlendMode` (default `NORMAL`) in core. `LayerBlendMode`
is the practical subset that maps onto fixed-function OpenGL blending, so no
shader variant is needed:

| Mode | Label | GL blend |
|---|---|---|
| `NORMAL` | Regular | `srcA, 1-srcA` (alpha over) |
| `ADD` | Add | `srcA, 1` |
| `MULTIPLY` | Multiply | `dst, 1-srcA` |
| `SCREEN` | Screen | `srcA, 1-src` |
| `SUBTRACT` | Subtract | reverse-subtract, `srcA, 1` |

Colours in the canvas are non-premultiplied (the shader emits straight
alpha), which is why `MULTIPLY` uses `dst * src + dst * (1 - srcA)` instead of
the premultiplied `dst, 1-srcA` form: opaque strokes multiply, feathered edges
keep the destination instead of darkening it twice. `SCREEN` uses
`src * srcA + dst * (1 - src)`, a screen-like lighten that still respects the
stroke's alpha. `SUBTRACT` is `dst - src * srcA`.

Blend state is set per layer while drawing (fills and strokes alike) and reset
to `NORMAL` for reference images, onion-skin ghosts, the in-progress stroke and
the cursor. The draw order is unchanged: layers bottom to top.

## UI

The Layer tab adds a **Blend** dropdown under Lines / Fills. It edits the active
layer and is one undo step, like the other layer properties.

## Limits

Overlay, Hue/Saturation/Value/Color and the other modes that need per-pixel
shader work are not exposed yet; only the fixed-function subset above is.
