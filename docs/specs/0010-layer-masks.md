# Spec 0010 — Layer masks

Status: implemented (v0.4)

Source of behaviour: Blender Manual — Grease Pencil Layers, masks
(`https://docs.blender.org/manual/en/latest/grease_pencil/modes/object/layers.html`).
No Blender code, assets or icons are reused; the implementation is Cosmos's own.

## Model

`Layer` gains `maskLayerId: Long?` (default null). It names another layer on
the same document whose drawn content clips this layer. `Document.maskLayerFor(layer)`
resolves it and returns null when the layer is unmasked, names itself, or the
target no longer exists, so stale ids never hide artwork.

The mask layer's own visibility only controls whether it is also drawn
normally; its content still masks even when hidden, which matches using a
sketch layer as a mask and hiding it.

## Rendering

The canvas requests an EGL config with 8 stencil bits
(`setEGLConfigChooser(8, 8, 8, 8, 24, 8)`). For a masked layer the renderer:

1. enables the stencil test and clears stencil to 0;
2. draws the mask layer's fills and strokes for the current frame with
   `glColorMask(false, false, false, false)` and stencil op `REPLACE` on pass,
   so every covered pixel becomes 1;
3. restores colour writes and draws the masked layer with stencil test
   `EQUAL 1`;
4. disables the stencil test.

Masks are one level deep (a mask layer's own mask is ignored), and reference
image layers are not offered as masks. On a surface without stencil bits the
GL calls are no-ops and the layer draws unmasked instead of disappearing.

The mask edge is binary: the stencil is written wherever a fragment is
rasterised, so the soft alpha edge of the mask strokes is not reproduced (the
layer's own anti-aliased edge inside the mask is). A per-pixel alpha mask
would need an offscreen buffer pass instead.

## UI

The Layer tab adds a **Mask** dropdown (None plus the other non-reference
layers) under Blend. It edits the active layer as one undo step.
