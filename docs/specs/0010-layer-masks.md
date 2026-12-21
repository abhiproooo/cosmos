# Spec 0010 — Layer masks

Status: implemented (v0.4)

Source of behaviour: Blender Manual — Grease Pencil Layers, masks
(`https://docs.blender.org/manual/en/latest/grease_pencil/properties/layers.html`).
No Blender code, assets or icons are reused; the implementation is Cosmos's own.

## Model

`Layer` gains `masks: List<LayerMask>` (default empty). `LayerMask` is one
entry of the mask list:

- `layerId` — another layer on the same document whose drawn content clips
  this layer (Blender: any layer can mask any other).
- `invert` — the mask passes outside the mask layer's artwork instead of
  inside it (Blender's Invert icon).
- `enabled` — the entry takes part in masking (Blender's Hide icon; here it
  disables the mask entry, not the mask layer's own visibility).

`Document.masksOf(layer)` resolves the list: self references and stale ids are
dropped, duplicates removed and the list capped to `MAX_LAYER_MASKS` (8, one
stencil bit each). A mask layer's own visibility only controls whether it is
also drawn normally; its content masks even when hidden.

The tutorial project (`GPHeadTurn.blend`, Blender 2.83 legacy Grease Pencil)
masks `Shade`, `Mouth`, `Cheeks`, `Eye crease` and `Tint` with `Base colour` or
`Colour`, one mask each, all flags off.

## Combining several masks

Blender's masks multiply the masked layer's alpha, so a pixel shows only where
every mask has content. The renderer reproduces that intersection: mask `k`
writes stencil bit `k`, and the masked layer is tested for all bits at once.
A stroke overlapping itself inside one mask still sets that mask's bit once,
so overlaps do not break the combination. Two layers masking each other is
therefore valid: each is clipped by the other, and a layer with no content at
the frame hides its partner.

## Rendering

The canvas requests an EGL config with 8 stencil bits
(`setEGLConfigChooser(8, 8, 8, 8, 24, 8)`). For a masked layer the renderer:

1. enables the stencil test and clears stencil to 0;
2. for each enabled mask, draws its fills and strokes for the current frame
   with `glColorMask(false, false, false, false)`, a per-mask stencil write mask
   and stencil op `REPLACE` on pass. An inverted mask first fills its bit with a
   canvas-covering quad, then clears the bit where the mask draws;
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
would need an offscreen buffer pass instead.

## UI

The Layer tab has a **Masks** section under Blend:

- a list box with one row per mask: the layer name, `Inv` (invert), `On/Off`
  (enabled) and `×` (remove);
- `Add Mask` opens a picker of the other non-reference layers (already added
  ones are checked);
- `Clear` empties the list.

Every change is one undo step.
