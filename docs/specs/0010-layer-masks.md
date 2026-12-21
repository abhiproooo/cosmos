# Spec 0010 — Layer masks

Status: implemented (v0.4)

Source of behaviour: Blender Manual — Grease Pencil Layers, masks
(`https://docs.blender.org/manual/en/latest/grease_pencil/properties/layers.html`).
No Blender code, assets or icons are reused; the implementation is Cosmos's own.

## Model

`Layer` gains `maskLayerIds: List<Long>` (default empty). Each id names another
layer on the same document whose drawn content clips this layer, mirroring
Blender's Mask list view where any layer can mask any other. `Document.maskLayersFor(layer)`
resolves the list: self references and stale ids are dropped, duplicates are
removed and the list is capped to `MAX_LAYER_MASKS` (8, one stencil bit each).

A mask layer's own visibility only controls whether it is also drawn normally;
its content still masks when hidden, which matches sketching a mask and hiding
it.

## Combining several masks

Blender's masks multiply the masked layer's alpha, so a pixel shows only where
every mask has content. The renderer reproduces that intersection: mask `k`
writes stencil bit `k`, and the masked layer is tested for all bits at once.
A stroke overlapping itself inside one mask still sets that mask's bit once,
so overlaps do not break the combination.

## Rendering

The canvas requests an EGL config with 8 stencil bits
(`setEGLConfigChooser(8, 8, 8, 8, 24, 8)`). For a masked layer the renderer:

1. enables the stencil test and clears stencil to 0;
2. for each mask, draws its fills and strokes for the current frame with
   `glColorMask(false, false, false, false)`, a per-mask stencil write mask and
   stencil op `REPLACE` on pass;
3. restores colour writes and draws the masked layer with stencil test
   `EQUAL` to the combined bits;
4. disables the stencil test.

Masks are one level deep (a mask layer's own mask list is ignored), and
reference image layers are not offered as masks. On a surface without stencil
bits the GL calls are no-ops and the layer draws unmasked instead of
disappearing.

The mask edge is binary: the stencil is written wherever a fragment is
rasterised, so the soft alpha edge of the mask strokes is not reproduced (the
layer's own anti-aliased edge inside the mask is). A per-pixel alpha mask
would need an offscreen buffer pass instead. Blender's per-mask Invert and Hide
buttons are not exposed yet.

## UI

The Layer tab adds a **Masks** dropdown under Blend, listing the other
non-reference layers. Tapping a name adds or removes it; `None` clears the
list. Each change is one undo step.
