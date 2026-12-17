# Spec 0005 — Curve tool

Status: implemented (v0.3), primitives and radius added after first review

Source of behaviour: Blender Manual — Curves (`https://docs.blender.org/manual/en/5.3/modeling/curves/`)
and Grease Pencil draw tools. No Blender code is used; only the documented
behaviour and the standard cubic-arc mathematics.

## Model

A curve is a list of control points plus four settings:

| Field | Meaning |
|---|---|
| `kind` | `BEZIER`, `NURBS` or `POLY` |
| `resolution` | samples per segment, 2..128, default 12 |
| `order` | NURBS order (degree + 1), 2..8 |
| `cyclic` | the last point joins the first |
| `fill` | `NONE`, `FRONT`, `BACK`, `BOTH`; anything but `NONE` closes the curve |

A control point stores an absolute position, two absolute Bezier handles, a
handle type, a NURBS weight, a radius and a tilt. Handles are absolute so that
dragging one never requires walking a relative chain.

`radius` scales thickness at that point; `tilt` is stored for the future bevel
work. A flat ribbon has no profile to rotate, so tilt has no editor control yet
— it exists now so save/load and undo never need a migration.

## Evaluation

- **Bezier** — cubic segments between consecutive points, control polygon
  `a.position, a.right, b.left, b.position`. Cyclic repeats the first segment.
- **NURBS** — rational B-spline evaluated with De Boor. Open curves are
  clamped, so they start and end on their first and last control point; cyclic
  curves repeat the first `order - 1` controls and use uniform knots.
- **Poly** — the control polygon itself.
- Radius is blended along with position: linearly inside a Bezier segment, and
  as a homogeneous component inside De Boor, so a NURBS thickness varies exactly
  as its geometry does.

### Auto handles

`AUTO` is recomputed from the neighbours, not stored:

```
dir   = normalize(next.position − prev.position)
len_L = |point.position − prev.position| / 3
len_R = |next.position − point.position| / 3
left  = point.position − dir · len_L
right = point.position + dir · len_R
```

Endpoints use their single neighbour; cyclic curves wrap. This is what keeps a
hand-drawn run smooth instead of wobbly at every anchor.

`AUTO_CLAMPED` is the default. It follows the same chord rule but, when a point
is a local minimum or maximum on an axis (`(p − prev)` and `(p − next)` have the
same sign on that axis), that axis component is removed from the handle
direction. The segment then leaves the extremum flat instead of overshooting
it.

`VECTOR` aims each handle at its neighbour at a third of the distance.
`ALIGNED` mirrors the opposite handle's direction while keeping its own length.

Handle types appear in Blender's menu order: Free, Vector, Aligned, Auto, Auto
Clamped. Dragging a derived handle (`AUTO`, `AUTO_CLAMPED` or `VECTOR`) keeps
the point smooth by promoting it to `ALIGNED`, so the opposite handle follows
and the join does not develop a kink. Only a `FREE` point stays `FREE`.

### Split

Long-pressing a segment inserts a point with De Casteljau at the nearest `t`;
with Add mode on, tapping the curve does the same using a finger-sized insert
radius. The nearest point is found by a coarse 16-step scan of each segment
followed by a ternary refinement inside the best bracket, so the split is
accurate even on a long segment whose length dwarfs the tap radius. The
replacement handles (`p01`, `p23`) are written back to the neighbouring
points, so the sampled shape is unchanged by the insertion. This is covered by
a unit test that compares the two halves against the original curve.

## Primitives

Inserted at the viewport centre, replacing the curve being edited (one undo
step restores the previous one).

| Primitive | Points | Kind | Closed |
|---|---|---|---|
| Bezier Circle | 4 on the axes, aligned handles | Bezier | yes |
| Bezier Path | 5, auto handles, horizontal S | Bezier | no |
| NURBS Circle | 8 at 45° | NURBS, order 4 | yes |
| NURBS Path | 5, order 4, horizontal S | NURBS, order 4 | no |

The Bezier circle is the standard four-arc approximation. With `R` the radius
and `k = (4/3)·tan(π/8)·R ≈ 0.5523·R`, each point at angle `θ` gets

```
position = centre + R·(cos θ, sin θ)
tangent  = k·(−sin θ, cos θ)      // counter-clockwise
right    = position + tangent     // handle leaving towards the next point
left     = position − tangent     // handle arriving from the previous point
```

Four 90° arcs then meet with matching tangents and a maximum radial error of
about 0.03 % of `R` — a circle for every practical purpose. A unit test samples
the result and asserts every sample is within 0.1 % of `R`.

Note the sign: `left = position − tangent` given a counter-clockwise point
order. Assigning the tangent to `left` instead makes each segment bulge outside
the circle, because `left` is the *incoming* handle.

A NURBS circle passes inside its control polygon (about 10 % inside for 8
controls), which is normal NURBS behaviour rather than a bug.

## Interaction

Adding a point is explicit. The `Add` bar button toggles Add mode; while it is
on, tapping the curve inserts an anchor exactly on it (shape-preserving split),
and tapping away from the curve appends an anchor at the touch, which the same
press can drag. Points and handles keep priority: pressing one drags it instead
of inserting. Add mode and Box mode are mutually exclusive.

| Gesture | Result |
|---|---|
| Tap a point | select it |
| Drag a point | move it, with the rest of the selection |
| Drag a handle | reshape that side; `ALIGNED` mirrors the other side |
| Long-press a handle | cycle Free → Vector → Aligned → Auto → Auto Clamped |
| Long-press a segment | insert a point without changing the shape |
| Double-tap a selected, unmoved point | delete it |
| Add mode + tap the curve | insert a point on the curve without changing the shape |
| Add mode + tap/drag away from the curve | append an anchor at the touch and optionally drag it |
| Tap empty canvas (Add off) | clear the selection |
| Box mode + drag | rectangular multi-select; a tap selects one point (empty clears) |
| Two fingers | pan and zoom, without adding a stray point |

Hit radii are separate: points `16 px / zoom`, handles `12 px / zoom`, and the
curve line `8 px / zoom`. A double-tap only deletes when the first tap selected
the point and did not move it; dragging a point and lifting never arms a
delete.

Snap to grid rounds the dragged point to `gridSpacing`. Proportional editing
moves unselected points within `proportionalRadius` with a smooth falloff
instead of a hard edge.

While a curve is being edited there is one undo context: the Curve bar's
undo/redo buttons and the Edit menu's Undo/Redo all drive the curve editor's
60-step stack, so undoing a point move never touches the timeline. With no
curve being edited they drive the document stack instead. Committing the curve
clears the curve stack and records the replaced stroke as one document undo
step.

## Commit

`Done` samples the curve, appends the first sample when the curve is closed, and
adds one stroke to the active layer. `Fill = Back` commits it as a fill-only
stroke. `Cancel` discards. Switching tools commits.

Per-point radius becomes stroke thickness through the existing taper path, and
the mapping is stateless: `pressure = radius / 8` and
`width = 8 × brush width`, with `minPressureScale = 0`. A sample's half width is
therefore `radius × brush width / 2`, so a radius of 1 everywhere reproduces
the plain brush width exactly and editing one point's radius never rescales the
other points. The renderer needs no second width channel.

## Open questions

1. Export/import. JSON first (it is also the natural undo/autosave format), then
   SVG path, then PNG. Schema must include `radius` and `tilt` from day one.
2. Tilt needs a profile to rotate; expose it with the bevel work, not before.
3. Extrude and bevel depth are what turn this into a modelling tool and are the
   natural bridge to the 3D work in ADR 0002.

## Curve object and cache contract

A committed curve is a `Stroke` with `curve != null`. Both representations exist
and their relationship is fixed:

| Field | Role |
|---|---|
| `curve` | source of truth for editing |
| `points` | render and hit-test cache, always exactly `CurveStroke.of(curve.samples(), settings)` |
| `settings` | fixed by the builder: `width = 8 × brush width`, `minPressureScale = 0` |

Rules, in order of importance:

1. **Only curve-aware commits write `curve`**: the Curve tool, and the Circle
   shape tool when its post-draw tweak is confirmed. They write `curve`,
   `points` and `settings` together as one immutable snapshot. There is no
   incremental "update the curve, patch the points" path to get wrong.
   - Circle commits as `CurvePrimitives.bezierEllipse` (4 aligned anchors on
     the ellipse's axes, cyclic).
   - Box, Line and Polyline stay plain polylines, so their point editing is
     unchanged. (The Arc tool was removed.)
2. **The radius mapping is stateless.** Pressure is `radius / 8` and width is
   `8 × brush width`, so re-sampling depends on nothing outside the stroke.
   Changing one point's radius cannot silently resize every other point — which
   the earlier `radius / maxRadius` mapping did.
3. **Point editing never touches a curve stroke.** Tapping one in Tweak opens
   the Curve tool with that stroke loaded, so a 4-anchor circle is edited as
   four anchors, not 97 samples.
4. **Topology changes drop the curve.** Trim, Carver, erase, point insert,
   point delete and interpolation set `curve = null`; the stroke continues as a
   polyline. A stale curve that no longer matches its points must never survive.
5. **Whole-stroke transforms move the curve too.** Translate/scale move control
   points and handles with the sampled points.
6. **The renderer never reads `curve`.** `geometryHash`/`fillHash` are built
   from `points`, `closed` and holes, and every curve edit produces a new
   snapshot with new points, so the existing cache keys invalidate by
   themselves. This is why the contract is enforceable: there is exactly one
   invalidation trigger, the stroke snapshot itself.
7. **The live preview watches the curve revision.** `CurveEditor` replaces the
   whole `CurveData` value on every mutation (control points, handles, handle
   type, kind, cyclic, resolution, order, fill, radius, tilt) and bumps a
   revision. The canvas re-samples `CurveStroke.of` whenever that revision
   differs, so property-panel edits cannot leave a stale preview even though
   they have no canvas touch to trigger a refresh.
8. **Undo has one active context.** While a curve is being edited, Undo/Redo
   act on the curve editor's stack; committing clears it and records one
   document snapshot replacing the whole stroke, so curve and points can never
   be undone separately.
9. **The edited stroke is hidden while its preview is live.** While the Curve
   tool holds a loaded stroke (`editingStrokeId != null`), `displayDocument`
   removes that stroke from the shown document, so the committed shape is not
   drawn underneath its live preview. Without this the old shape stayed on
   screen and read as an onion-skin ghost whenever an anchor moved. The hidden
   copy is cached per document snapshot and edited stroke id, and only the
   display view is changed — the document and undo stack keep the stroke until
   Done replaces it or X discards the edit.

## Closing and welding actions

Editing exposes two contextual actions on the bottom Edit bar, shown only when
they can apply:

- **Close.** Closes one open stroke: the point-edited stroke, the single
  selected stroke, or the curve open in the Curve tool. If its two free ends
  are within the snap tolerance they merge first (plain ends at their midpoint;
  Bezier ends by folding the last anchor into the first, keeping the incoming
  tangent); otherwise the closing segment is simply added. The result is
  `closed` (plain) or `cyclic` (curve). At least three points/anchors are
  required. One undo step.
- **Weld.** One context-aware action. With two or more points picked in the
  point editor, they merge into the active/last picked point (see Plain-stroke
  point welding). With two or more whole strokes selected, they join end to end
  (see Welding strokes below). With no usable selection it shows a notice
  telling the user what to pick.

In Edit Mode drag-to-weld is always active; there is no toggle or header menu.
**Merge by Distance** is a secondary cleanup action under Edit → Cleanup.

## Welding strokes

The Edit bar's **Weld** action joins the selected open strokes end to end into
one stroke, in one document undo step. It is the bridge from two separately
drawn arcs to a closed, fillable shape.

- **Input rules.** At least two open strokes on the active drawing: no closed
  or fill-only strokes, no locked layer/material, no NURBS curves. Bezier
  curves, Poly curves and plain strokes (freehand, Line, Polyline, Box left
  open) are accepted.
- **Proximity rule.** Every weld must place two endpoints within the tolerance
  passed in (the canvas uses 24 px at the current zoom, so ends that look like
  they touch on screen weld at any zoom). If a remaining stroke has no endpoint
  within tolerance of either end of the growing chain, the whole operation is
  refused with a notice: welding never invents a bridge segment.
- **Chaining.** Starting from the first selected stroke, repeatedly pick the
  remaining stroke and orientation (natural or reversed) whose endpoint is
  nearest either free end of the chain. Reversing a Bezier path swaps each
  anchor's left/right handles. Prepend at the start works symmetrically.
- **Welding two anchors.** Merging averages the two positions and shifts each
  side's handle to the merged point, keeping the incoming stroke's left handle
  and the outgoing stroke's right handle. Handle type: Vector + Vector stays
  Vector (straight), Auto family + Auto family becomes Auto Clamped (smooth
  recomputed join), otherwise Aligned (stored handles preserved, so two arcs
  drawn with their own handles keep their exact shape up to the weld). Radius
  and tilt are averaged.
- **Closing.** If the finished chain has at least three anchors and its two
  free ends are within tolerance, they are welded too and the curve becomes
  cyclic (closed). Two arcs welded at both ends therefore become a two-anchor
  cyclic Bezier curve, which is valid and fills. Two arcs welded at one end
  stay an open three-anchor curve.
- **Representation of the result.** If no selected stroke was curve-backed, the
  result stays a plain polyline (points merged, `closed` set when it closed),
  so Tweak point editing is unchanged. If any selected stroke was curve-backed,
  the result is a Bezier `CurveData` with `curve` set, sampled through
  `CurveStroke.of`; plain inputs become Vector-handle anchors so straight
  segments stay straight. Each stroke's radius is rescaled from its own brush
  width to the first selected stroke's brush width, so welding strokes of
  different widths keeps their drawn thickness. The result keeps the first
  selected stroke's material and style, replaces all inputs in the drawing and
  stays selected.
- **Failure is atomic.** Validation and chaining run before any document edit;
  a rejected weld pushes no undo step and changes nothing.

## Automatic welding

Curve strokes on one drawing (Bezier and Poly curve kinds only) carry automatic
weld topology. A weld is a **shared point**: two or more anchors sit at the same
position and share a non-null `CurvePoint.weldId`, while the curves themselves
stay separate editable strokes. Moving one welded anchor moves every anchor with
the same id on the drawing.

- **When it runs.** On curve commit (new curve, Done on an edited curve,
  curve-backed shape commit), after whole-stroke Tweak drags, after deletion,
  after manual Weld or Close, and when a free end is dragged near a snap target
  (live preview only; the id is stored on commit). NURBS curves, fill-only
  strokes, locked materials and plain strokes are never rewritten and never act
  as snap targets.
- **Snapshot resolution.** Every automatic weld step re-resolves the drawing’s
  curve strokes from their current geometry. It is idempotent: resolving a
  drawing that is already resolved changes nothing.
- **Self-closure.** An open curve with at least three anchors whose two free
  ends are within tolerance closes by folding its last anchor into its first
  and setting `cyclic` (a Bezier close keeps the incoming end handle as the
  first anchor’s left handle).
- **Endpoint snap.** A free end of an open curve within tolerance of any anchor
  of another curve snaps to that anchor’s position (handles shift rigidly) and
  joins its weld group. Snap distance is screen-consistent: the canvas passes a
  world tolerance derived from dp / zoom, matching the 16 dp snap distance.
- **Crossings split both curves.** Every transversal intersection between
  segments of two curve strokes splits both segments at the exact intersection
  using Newton refinement of the cubic intersection (initially seeded from a
  flattened polyline). Bezier segments split with De Casteljau and derived
  (Auto, Auto Clamped, Vector) neighbour and inserted anchors are materialised
  to Aligned with their current handles before the split, so the shape is
  preserved. Poly segments split by linear interpolation and stay straight.
  The two new anchors receive one shared `weldId`. An intersection that already
  lands on an anchor reuses that anchor instead of adding a duplicate, and
  intersections where three or more curves meet end up in one weld group.
- **Group placement.** Anchors connected to one weld group are placed at their
  average position (a no-op when already identical). Existing weld ids are
  preserved where possible; groups without a stored id receive a new unique
  positive id. Anchors that no longer belong to a group of two or more lose
  their `weldId`.
- **No automatic proximity merge.** Interior anchors are never merged just for
  being near each other, and anchors of the same stroke are never merged with
  each other by proximity. Only explicit free ends and actual crossings weld.
  Overlapping duplicate strands (hair, fur, beards) stay independent.
- **Manual Merge by Distance.** Edit → Cleanup → Merge by Distance clusters anchors
  of *different* curve strokes on the active drawing that lie within the snap
  tolerance, places each cluster at its average position, and gives it one
  shared weld id. It is one undo step and reports the number of weld points
  created; nothing merged shows the notice “Nothing within the weld distance to
  merge”. Same-stroke anchors are never clustered.
- **Live editing.** While a single anchor is dragged in the curve tool, its weld
  peers inside the same curve move with it, and a dragged free end within snap
  tolerance of another curve’s anchor (or of its own opposite free end when the
  curve has at least three anchors) sticks to that position and shows a ring.
  On commit, the edited curve’s stored weld ids place their peer anchors on
  other strokes at the edited positions before the drawing is re-resolved, so
  moving a welded anchor moves every attached curve.

## Plain-stroke point welding

Plain strokes (Box, Line, Polyline and freehand) have no curve topology, so
welding them is explicit in Edit Mode:

- **Drag to weld.** Always active in Edit Mode. Dragging a point and dropping
  it within the screen-consistent 10 dp snap tolerance of another plain-stroke
  point welds them; a ring marks the target while dragging. Dropping outside
  tolerance leaves the points alone.
- **Across strokes.** The dragged point snaps onto the target and both carry a
  shared `StrokePoint.weldId`; the strokes stay separate. Dragging any welded
  point later moves every peer with the same id live, and welding unions
  existing groups under one id.
- **On one stroke.** The dragged point merges into the target and is removed.
  Target indices shift accordingly, and a stroke left with fewer than two points
  is removed.
- **Weld button.** Tapping points in Edit Mode picks them (tapping another adds
  it to the pick; None clears the pick). With two or more picked points the
  Edit bar's **Weld** merges them into the active/last picked point and removes
  the others, in one undo step; existing weld groups touched by the pick stay
  attached. A stroke left with fewer than two points is removed. Whole-stroke
  **Weld** uses the curve/stroke join rules in Welding strokes above.
- **Scope.** Curve-backed, NURBS, locked-material and locked-layer strokes are
  not sources or targets. Curve welding keeps using automatic topology above.
