# Spec 0010 — Layer masks

Status: implemented (v0.4)

Source of behaviour: Blender Manual — Grease Pencil Layers, masks
(`https://docs.blender.org/manual/en/latest/grease_pencil/properties/layers.html`),
and Moho's layer masking model (a group-scoped mask built from mask layers,
with add/subtract entries, `exclude_lines_from_mask` and mask expansion).
No Blender or Moho code, assets or icons are reused; the implementation is
Cosmos's own.

## Model

`Layer` gains `masks: List<LayerMask>` (default empty). `LayerMask` is one
entry of the mask list:

- `layerId` — another layer on the same document whose drawn content clips
  this layer (Blender: any layer can mask any other; Moho: the mask lives in
  the same group).
- `invert` — the mask passes outside the mask layer's artwork instead of
  inside it (Blender's Invert icon).
- `enabled` — the entry takes part in masking (Blender's Hide icon; here it
  disables the mask entry, not the mask layer's own visibility).

`Document.masksOf(layer)` resolves the list: self references and stale ids are
dropped, duplicates removed and the list capped to `MAX_LAYER_MASKS` (8). A
mask layer's own visibility only controls whether it is also drawn normally;
its content masks even when hidden.

The tutorial project (`GPHeadTurn.blend`, Blender 2.83 legacy Grease Pencil)
masks `Shade`, `Mouth`, `Cheeks`, `Eye crease` and `Tint` with `Base colour` or
`Colour`, one mask each, all flags off.

## Combining several masks

Blender's masks multiply the masked layer's alpha, so a pixel shows only where
every mask has content. Cosmos reproduces that: the mask target starts at
alpha 1 and each enabled mask multiplies its rendered alpha in. Two layers
masking each other is therefore valid — each is clipped by the other, and a
layer with no content at the frame hides its partner.

## Rendering

`CanvasRenderer` keeps one offscreen RGBA target at viewport size (created on
demand, recreated when the surface resizes, released with the renderer). For a
masked layer:

1. bind the target and clear its alpha to 1;
2. for every enabled mask, draw its fills and strokes for the current frame
   with colour writes limited to alpha and a multiplicative blend
   (`src * dst`); an inverted mask uses reverse subtract (`dst * (1 - src)`);
3. bind the default framebuffer and draw the masked layer normally, with the
   fragment shader sampling the mask alpha at `gl_FragCoord / uViewport` and
   multiplying it into the stroke's alpha;
4. stop sampling for the next layers.

So the clip is per-pixel and soft: anti-aliased mask edges fade the masked art
instead of cutting it. The shader samples the mask only while a masked layer
draws; every other pass (ghosts, references, in-progress stroke, cursor) is
unchanged. Masks are one level deep (a mask layer's own mask list is ignored)
and reference image layers are not offered as masks.

Cost is one viewport-sized RGBA texture and one extra draw pass per mask layer
(the mask geometry is already cached).

## UI

The Layer tab has a **Masks** section under Blend:

- a list box with one row per mask: the layer name, `Inv` (invert), `On/Off`
  (enabled), `Expand N` (mask expansion in pixels) and `×` (remove);
- `Add Mask` opens a picker of the other non-reference layers (already added
  ones are checked);
- `Clear` empties the list.

Every change is one undo step.

## Mask expansion

Each mask entry carries an `expansion` value in pixels. Positive grows the
mask boundary outward, negative shrinks it inward. The renderer applies a
morphological dilation (expand) or erosion (contract) to the mask alpha after
each mask entry is drawn into the offscreen target, before the next mask
combines. This matches Blender's per-mask expansion.

## Limits

No per-mask H/V flip and no separate masking of lines vs fills inside one
mask entry. Overlapping strokes inside a single mask layer multiply their
alpha rather than taking the maximum, slightly darkening the
mask where they cross.
