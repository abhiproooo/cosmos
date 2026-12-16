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
| `resolution` | samples per segment, 2..128 |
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

`VECTOR` aims each handle at its neighbour at a third of the distance.
`ALIGNED` mirrors the opposite handle's direction while keeping its own length.
Dragging an `AUTO` or `VECTOR` handle demotes the point to `FREE`, because the
user has overridden the derived value.

### Split

Long-pressing a segment inserts a point with De Casteljau at the nearest `t`.
The replacement handles (`p01`, `p23`) are written back to the neighbouring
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

| Gesture | Result |
|---|---|
| Tap empty canvas | add a point there and start dragging it |
| Drag a point | move it, with the rest of the selection |
| Drag a handle | reshape that side; `ALIGNED` mirrors the other side |
| Long-press a handle | cycle Free → Aligned → Vector → Auto |
| Long-press a segment | insert a point without changing the shape |
| Double-tap a point | delete it |
| Box mode + drag | rectangular multi-select; a tap selects one point |
| Two fingers | pan and zoom, without adding a stray point |

Snap to grid rounds the dragged point to `gridSpacing`. Proportional editing
moves unselected points within `proportionalRadius` with a smooth falloff
instead of a hard edge.

The curve editor owns a 60-step undo stack, independent of the document undo, so
undoing a point move never touches the timeline.

## Commit

`Done` samples the curve, appends the first sample when the curve is closed, and
adds one stroke to the active layer. `Fill = Back` commits it as a fill-only
stroke. `Cancel` discards. Switching tools commits.

Per-point radius becomes stroke thickness through the existing taper path: the
widest sample carries `StrokeSettings.width`, and each other sample becomes the
proportional pressure with `minPressureScale = 0`. The renderer therefore needs
no second width channel, and a radius of 1 for every point reproduces the plain
brush width exactly.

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
| `settings` | fixed by the builder: `width = 2 × brush width`, `minPressureScale = 0` |

Rules, in order of importance:

1. **Only the Curve tool writes `curve`**, and it writes `curve`, `points` and
   `settings` together as one immutable snapshot. There is no incremental
   "update the curve, patch the points" path to get wrong.
2. **The radius mapping is stateless.** Pressure is `radius / 2` and width is
   `2 × brush width`, so re-sampling depends on nothing outside the stroke.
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
7. **Undo is per document snapshot.** A stroke is replaced whole, so curve and
   points can never be undone separately. The curve editor's own 60-step stack
   holds only the edit in progress.
