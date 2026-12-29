# Spec 0010 — Layer masks

Status: implemented (v0.4)

Source of behaviour: Blender Manual — Grease Pencil Layers, masks
(`https://docs.blender.org/manual/en/latest/grease_pencil/properties/layers.html`)
and Masks
(`https://docs.blender.org/manual/en/3.6/grease_pencil/properties/masks.html`),
plus Moho's layer masking model (a group-scoped mask built from mask layers,
with add/subtract entries, `exclude_lines_from_mask` and mask expansion).
No Blender or Moho code, assets or icons are reused; the implementation is
Cosmos's own.

## Model

`Layer` gains `masks: List<LayerMask>` (default empty) and `useMasks: Boolean`
(default true). `useMasks` is Blender's layer-level **Use Mask** toggle: when
off, the layer keeps its mask list but none of its masks clip it.

`LayerMask` is one entry of the mask list:

- `layerId` — any other layer in the document whose drawn content clips this
  layer (Blender: any layer can mask any other within its object; Cosmos also
  allows another object's layer so art can be dragged across a mask shape).
- `invert` — the mask passes outside the mask layer's artwork instead of
  inside it (Blender's Invert icon).
- `enabled` — the entry takes part in masking (Blender's per-mask Hide icon;
  it disables the mask entry, not the mask layer's own visibility).

`Document.masksOf(layer)` resolves the effective list: it is empty when
`useMasks` is false, and otherwise drops self references and stale ids,
removes duplicates and caps the list to `MAX_LAYER_MASKS` (8).

Mask coverage comes from the mask layer's stroke and fill artwork alpha. Its
own layer opacity, line/fill opacity and blend mode belong to its normal
appearance, not to the mask coverage — matching Blender's manual statement
that mask layers use blend modes and opacity like any other layer, and its
tip that setting the mask layer's opacity to 0 makes the masking layer fully
transparent while it still masks. A hidden mask layer (layer visibility off)
or a disabled mask entry does not mask.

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

`CanvasRenderer` keeps offscreen RGBA targets at viewport size, one per
nesting depth (created on demand, recreated when the surface resizes, released
with the renderer). Depth 0 accumulates the masked layer's mask factors.
For a masked layer:

1. bind the depth-0 accumulator and clear its alpha to 1;
2. for every enabled mask on a visible mask layer, clear a depth-1 target's
   alpha to 0, draw the mask layer's fills and strokes for the current frame
   with colour writes limited to alpha and source-over blending, so coverage is
   0 outside its artwork and 1 inside it; the mask layer's own model matrix and
   artwork alpha are applied, while its layer opacity and blend mode are not;
3. combine that coverage into the depth-0 accumulator: a full-screen pass
   multiplies accumulator alpha by coverage (`dst * src`), or by `1 - src`
   for an inverted mask;
4. bind the default framebuffer and draw the masked layer normally, with the
   fragment shader sampling the depth-0 accumulator alpha at `gl_FragCoord /
   uViewport` and multiplying it into the stroke's alpha;
5. stop sampling for the next layers.

So the clip is per-pixel and soft: anti-aliased mask edges fade the masked art
instead of cutting it. The shader samples the mask only while a masked layer
draws; every other pass (ghosts, references, in-progress stroke, cursor) is
unchanged.

Masks chain transitively. Before a mask layer's coverage combines into its
dependant, the renderer applies the mask layer's own enabled masks to it
recursively at the next depth, so a chain like pupil -> cornea -> face clips
the pupil by the cornea's visible intersection with the face, not by the raw
cornea artwork. A layer already in the current chain is skipped, which keeps
mutually masking layers finite (each clips the other) and lets a masked object
move freely while its mask stays put or moves independently. Reference image
layers are not offered as masks.

Cost is one viewport-sized RGBA texture per mask nesting depth (commonly 2)
and one extra draw plus combine pass per mask entry (the mask geometry is
already cached).

## UI

The Layer tab has a **Masks** section under Blend:

- a **Use Mask** checkbox matching Blender's layer-level toggle;
- a list box with one row per mask: the layer name, `Inv` (invert), `On/Off`
  (enabled), `Expand N` (mask expansion in pixels) and `×` (remove);
- `Add Mask` opens a picker of every other non-reference layer in the document
  (already added ones are checked), labelled `Object › Layer`;
- `Clear` empties the list.

Every change is one undo step.

## Mask expansion

Each mask entry carries an `expansion` value in pixels. Positive grows the
mask boundary outward, negative shrinks it inward. The renderer applies a
morphological dilation (expand) or erosion (contract) to the mask alpha after
each mask entry is drawn into the offscreen target, before the next mask
combines. This is a Cosmos/Moho extra, not a Blender mask-panel setting.

## Limits

Mask expansion is a Cosmos extra (not present in Blender's Masks list), so
positive/negative values are implemented as a pixel dilation/erosion.
Blender masks the whole layer content (fills and outlines together), which
Cosmos matches; there is no per-mask H/V flip. Overlapping strokes inside a
single mask layer composite source over source, so their coverage is the
union up to full opacity.
