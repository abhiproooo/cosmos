# Spec 0012 — Fill preview, clean region rings and gap closure

Status: implemented (v0.4)

Source of behaviour: Blender Manual — Grease Pencil Fill tool (pixel solver,
gap closure). No Blender code, assets or icons are reused.

## Live preview

The Fill tool has a dashed live overlay shaped by the current gesture:

- Dragging a free loop draws the loop under the finger as a dashed path.
  CanvasView publishes each update as an immutable point snapshot
  (`toList()`), so Compose sees a new state value and the preview never stalls
  midway. Release with three or more dragged points creates a fill object from
  the loop; a tap falls back to filling the region under the cursor.
- `EditorState.fillTargetAt` is the single source of truth for the tap/commit
  target, and `previewFillAt` exposes the same target outline for callers that
  preview the region under the cursor. Releasing or cancelling a gesture clears
  both the loop and preview state.

`fillTargetAt` first looks for a closed outline under the seed (reusing that
exact outline for a direct single-shape fill), skipping seeds that fall inside
a carved hole; it forwards the outline's holes to the fill object. Otherwise
`RegionFill.findRegions` supplies the outer ring and any hole rings. Identical
fill objects are refused with "Region already filled".

## Clean region rings

`RegionFill` rasterises visible boundary strokes and carved hole rings as thin
centreline barriers, flood-fills from the seed and traces the enclosed mask
boundary. For a normal fill, reaching the padded raster edge means the seed is
in the unbounded exterior and yields no region.

The traced crack boundary is a stair-stepped grid ring, so every corner is
projected back onto the nearest stroke centreline segment, deliberate sharp
corners snap to the authored corner point, and collinear seam points are
dropped after simplification. The resulting fill ring sits on the outline's
centreline (hidden under the stroke, not inset inside the brush width) and has
no visible grid steps. Carved inner rings become true holes in the region.
Interactive fills solve at 320 cells across the drawing extent.

## Gap closure

The Fill tool exposes **Gap Close** (0–40 px, world units) in the Tool tab.
With a non-zero gap, open stroke ends are bridged by virtual segments to the
nearest centreline point within the gap distance before rasterising. Those
bridges only seal detection; they do not alter the artwork. With gap 0 an open
outline leaks to the exterior and is refused. Closed outlines continue to use
the direct outline path for an exact fill.

## Tests

`RegionFillTest` covers: separate and outside seeds; a square fill matching the
exact centreline ring with no inset or extra seam step; curved fill vertices
lying on the stroke centreline; a concave L shape keeping its authored corners;
nested loops producing an outer region plus real holes and filling a hole from
its own seed; multiple inner loops and carved `Stroke.holes` rings; and a square
ring with an 8-unit break producing no region at gap 0 and one full region at
gap 12. `StrokeRenderModeTest` covers the shared fill/outline predicates used
by the renderer, live preview and Gallery.
