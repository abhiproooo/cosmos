# Spec 0012 — Fill live preview and gap closure

Status: implemented (v0.4)

Source of behaviour: Blender Manual — Grease Pencil Fill tool (pixel solver,
gap closure). No Blender code, assets or icons are reused.

## Live preview

While the Fill tool is held, the region under the finger is solved and its
outline is drawn on the canvas as a dashed accent ring. Releasing fills it.
Moving less than 4 screen px does not re-solve, so dragging stays cheap.

`EditorState.fillTargetAt` is the single source of truth for both the preview
and the commit:

- a point inside a closed stroke reuses that stroke's outline (the fast path
  for closed shapes);
- otherwise `RegionFill` rasterises the visible boundary, floods from the
  seed and traces the enclosed ring (with holes).

`previewFillAt` stores the outer ring in `fillPreview` (world space); the
overlay converts it with the camera. `fillAt` builds the same `fillOnly` stroke
it did before, now from the shared target.

## Gap closure

`RegionFill` already supported a `gap` radius when rasterising boundaries;
the Fill tool now exposes it as **Gap Close** (0–40 px, world units) in the
Tool tab. Walls are thickened by half the gap on each side, so breaks up to
about the gap distance are bridged and an open outline can enclose a region.
With gap 0 the behaviour is unchanged: open outlines leak to the border and
are refused.

Closed outlines keep the superior flood-fill path: their fill is the exact
outline, not a rasterised approximation.

## Tests

`RegionFillTest` gains a case: a square ring with an 8-unit break finds no
region at gap 0 but one interior region with gap 12.
