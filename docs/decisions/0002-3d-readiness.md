# ADR 0002 — Keep the document 3D-ready without building 3D yet

- Status: proposed
- Date: 2026-12-16

## Context

Grease Pencil artwork is genuinely 3D: every stroke point has an `x`, `y` and
`z`, layers can be offset in depth, and the whole object can be rotated, moved
by a camera or deformed by bones. The 2D feel comes from the *workflow* — drawing
onto a plane facing the view — not from flat data.

Cosmos already stores `Vec3` points and the renderer already multiplies vertices
by a full 4×4 `viewProj` plus a bone matrix, so the GPU path is not the obstacle.
What is 2D today is the rest of the pipeline:

| Part | Today | Needed for orbit |
|---|---|---|
| `Camera` | pan + zoom | orbit (yaw, pitch, distance) |
| `Mat4.screenOrtho` | discards the view direction | ortho/perspective from a view matrix |
| `RibbonTessellator` | width expanded with miter joins in world XY (equal to view space under the uniform ortho camera) | expand after the model-view transform |
| Fill, Trim/Carver, hit tests | `Vec2` | run in the drawing plane's local basis |
| Layer ordering | list order | depth offset + depth test |

Doing all of that at once would touch every tool's input path. Doing none of it
risks baking more 2D assumptions into tools that are about to be written.

## Decision

Keep the seam, not the rewrite:

1. New tools define their input as **a point on a drawing plane in 3D**, even
   when the plane is the screen plane. A tool that takes `Vec2` must be one that
   is genuinely 2D-only (UI, panels, export).
2. Any new geometry carries `z` and a per-point radius/tilt from the start, so
   the bevel/extrude work later is additive.
3. The camera stays 2D until the curve tool's primitives, auto handles, radius
   and export are finished; then `Ortho2D` and `Orbit3D` become two
   implementations of one camera interface, with 2D as the default so nothing
   regresses.
4. Screen-space ribbon expansion is the first 3D renderer change, since without
   it strokes vanish edge-on the moment the view rotates.

## Consequences

- Today's 2D tools keep working unchanged; they simply live on the default
  screen-aligned plane.
- Fills and booleans will eventually need a plane-local path. That is the most
  expensive part of 3D and the reason it is sequenced last, not first.
- Depth offsets per layer are cheap and can ship before any camera work, giving
  parallax-like layering with the existing 2D view.
