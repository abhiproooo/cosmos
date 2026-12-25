# Spec 0012 — Fill tool: preview, region solving and gap closure

Status: implemented (v0.5, Blender 5.3 Fill parity)

Source of behaviour: Blender 5.3 Manual — Grease Pencil Draw mode Fill tool,
https://docs.blender.org/manual/en/5.3/grease_pencil/modes/draw/tools/fill.html
and Material Properties, https://docs.blender.org/manual/en/5.3/grease_pencil/materials/properties.html.
No Blender code, assets or icons are reused.

## Click and drag behaviour

- **Tap**: fills the enclosed region under the cursor.
- **Drag**: the gesture path supplies one seed per region crossed. Every
  seeded region is filled in a single undo step. Adjacent seeded regions are
  combined into one fill shape: the internal walls between them are removed,
  so there are no borders inside the combined fill.
- Release or cancel clears the drag path and preview. The live overlay shows
  every preview region outer ring and its holes, plus the drag path and fill
  guides. `EditorState.fillAtPath` is the single source of truth for both tap
  and commit (a tap is a one-point path).
- Identical fill objects are refused with "Region already filled".
- If the document has no material yet, Fill creates a fill-enabled material
  first. If the active material has fill disabled, Fill refuses with an
  explicit notice.

## Fill tool settings (Tool tab)

| Setting | Values | Behaviour |
|---|---|---|
| Direction | Normal / Inverted | Inverted fills outside boundaries: the padded raster rectangle minus the enclosed interiors (holes). |
| Solver | Delaunay / Pixel | Pixel rasterises and snaps centreline rings; Delaunay builds a planar graph of boundary segments, walks faces, selects seeded faces, and traces their union boundary (with nested holes). |
| Size / Size Unit | View px / Scene | Delaunay brush size, stored and clamped (1..2000). |
| Precision | 64..1024 px | Pixel solver cells across the drawing extent. |
| Dilate / Contract | -20..20 px | Grows or shrinks the pixel mask; dilated/contracted rings are kept off-centreline instead of being snapped back. |
| Thickness | 0.1..10 px | Pixel barrier thickness multiplier. |
| Simplify | 0..1 px | Increases the ring simplification epsilon. |
| Boundary | All / Strokes / Edit Lines | All uses strokes and Fill Guides; Strokes ignores Fill Guides; Edit Lines uses only Fill Guides. |
| Show Lines | on/off | Stored display toggle for boundary preview. |
| Layers | Visible / Active / Layer Above / Layer Below / All Above / All Below | Selects which visible layers of the active object contribute boundary strokes from the current frame. All Above/All Below exclude the active layer. |
| Ignore Transparent | on/off + threshold 0..1 | Skips boundary strokes whose effective stroke alpha is below the threshold. |
| Limit to Viewport | on/off | Clips resulting fill geometry to the world rectangle of the viewport captured at gesture start. |
| Auto-Remove Fill Guides | on/off | Removes guide strokes after a successful fill. |
| Internal Gaps | on/off | Allows gap bridging between interior open ends. |
| Detection Factor | 0.1..4 | Scales the effective gap threshold (higher detects smaller gaps). |
| Gap Close | 0..500 px | Maximum distance for gap closure. |
| Mode | Radius / Extend | Radius joins nearby open endpoints; Extend extends open ends along their tangent until they hit another stroke or reach the distance. |
| Visual Aids | on/off | Shows temporary dashed bridge/extension lines in the overlay. |
| Strokes Collision | on/off | Prevents Extend bridges from crossing existing strokes incorrectly. |

## Fill Guides (touch equivalent of Alt-LMB)

Fill Guide mode in the Tool tab makes the next Fill gesture add an auxiliary
boundary stroke instead of filling. Guides are stored as `Stroke.fillGuide`
strokes on the active layer, are persisted by the codec, are shown only as
dashed auxiliary overlay lines (never as regular rendered artwork, onion
ghosts, masks or Gallery thumbnails), can be removed with "Remove Guides",
and are optionally auto-removed after filling.

## Region solving and clean rings

`RegionFill` rasterises boundary segments as thin centreline barriers, floods
from all seeds simultaneously with a union-find over labels, discards
exterior components that reach the padded raster edge, and optionally merges
adjacent seeded masks by clearing their shared wall. Traced crack boundaries
are snapped back to authored stroke centrelines and corners, then simplified
so fill rings sit under the stroke centreline without visible steps. Carved
`Stroke.holes` become holes. Carved hole rings and nested outlines are
supported. `GeometricFill` provides the exact Delaunay planar-face solver
with the same seed, merge, hole and inverted contracts.

## Gap closure

With a non-zero gap, open stroke ends are bridged according to Mode before
solving; bridges only seal detection and never modify artwork. `gapBridges`
exposes the temporary helper lines for Visual Aids. Visual guides work on
the live overlay only. At gap 0 an open outline leaks to the exterior and is
refused.

## Tests

`RegionFillTest` covers separate/outside seeds, exact centreline square fills
and curved/concave rings, nested holes and carved holes, and a broken square
ring requiring gap closure. `Blender53ParityTest` covers multi-seed merged
drag fills, Delaunay faces and merge, inverted outer fill with holes, Radius
and Extend gap modes with Detection Factor, dilate/contract/thickness/simplify,
gap visual bridge generation and settings clamping. `FillTessellatorTest`
and `Blender53ParityTest` cover gradient vertex colours.
