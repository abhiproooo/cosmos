# Cosmos — Blender Grease Pencil drawing feature tracker

Source: Blender 5.3 Grease Pencil manual (public docs). Clean room: behaviour from manuals, own implementation.

Status values:
- **built** — implemented and wired end-to-end
- **partial** — core works, some Blender options missing
- **remaining** — not implemented

## 1. Draw Mode tools

| Blender feature | Status | Notes |
|---|---|---|
| Brush tool — freehand drawing, Draw brush presets | partial | Basic Brush + 4 presets (Pencil, Ink, Bleeding Ink, Marker); custom assets missing |
| Erase tool — soft/hard dissolve, point eraser, stroke eraser | partial | Sample/point radius erase only |
| Fill tool — fill enclosed areas | partial | Closed-outline fill + centerline RegionFill with hole handling, clean projected rings, gap closure and live loop overlay; **freehand loop fill** (dotted drag preview encloses a temporary boundary and fills inside on release without keeping the boundary stroke); other Blender fill options remaining |
| Trim tool — delete points between intersections, flat caps, threshold | built | Implemented |
| Carver tool — lasso cut, holes, separate fill islands | partial | Active-layer option works; missing Keep Caps |
| Eyedropper — sample to material, palette, brush | partial | Adopts existing material only |
| Line tool — straight line, snap, center mode, subdivisions, thickness profile, manipulators, extrude | partial | Line + snap only |
| Polyline tool — chained straight lines | partial | Polyline + snap only |
| Arc tool — simple arc, tweak handle, flip, center, extrude | remaining | Removed earlier |
| Curve tool — Bézier curve, two handles, single handle, center, extrude | partial | Curve editor with Bezier/NURBS + point editing |
| Box tool — rectangle/square, center, manipulators, subdivisions, thickness profile | partial | Box + snap only |
| Circle tool — oval/circle, center, manipulators, subdivisions, thickness profile | partial | Circle + snap only |
| Interpolate tool — breakdown keyframe, layers, flip, smooth, iterations | built | Implemented |
| Tint brush — paint color attributes on stroke points | remaining | Not implemented |
| Selection in Draw Mode — Tweak/Box/Circle/Lasso, All/None/Invert | partial | Four tools + All/Deselect; missing By Stroke Type / Select Fill |
| Erase Lasso / Box Erase operators | remaining | Not implemented |

## 2. Draw brush settings

| Blender feature | Status | Notes |
|---|---|---|
| Material selector + Pin Material | partial | Selector exists; pinning remaining |
| Size — pixels, pressure toggle, custom pressure curve | partial | Size + pressure toggle; pressure curve remaining |
| Strength — max effect/opacity, pressure toggle/curve | partial | Basic strength only |
| Stroke Mode — Stroke / Fill / Both | built | Implemented; wired to all stroke-creation sites, committed/onion/mask rendering, live preview and Gallery |
| Stabilize Stroke — radius, factor, toggle | built | Implemented; delays and corrects point locations while drawing |
| Cyclic — connect stroke start/end | built | Draw brush Cyclic toggle closes freehand via StrokeClose; Curve cyclic exists |
| Caps Type — Round / Flat | partial | Flat/square caps only; round caps remaining |
| Spacing — min point spacing % of brush size | remaining | Not implemented |
| Active Smooth — smoothing iterations while drawing | remaining | Not implemented |
| Angle + Factor — directional thickness/thinning | remaining | Not implemented |
| Hardness, Aspect X/Y — alpha gradient for Dot/Box | remaining | Not implemented |
| Post-processing — Smooth, Subdivisions, Simplify, Trim Strokes End, Outline, Curve Type | partial | Automatic Simplify runs on freehand release (and legacy strokes on first edit): straight lines 3–5 anchors, curves keep interior anchors, sharp tips stay one corner anchor; other post-processing options remaining |
| Randomize — radius, strength, UV, hue/saturation/value, jitter | partial | Bleeding Ink adds deterministic width roughness + bleed halo; remaining options missing |
| Cursor — show fill color while drawing, cursor toggle | partial | Cursor exists; options remaining |
| Brush Asset management — clone/add/reset/custom icon/fake user | remaining | 4 built-in presets only |

## 3. Color and material options while drawing

| Blender feature | Status | Notes |
|---|---|---|
| Paint Mode — color source, primary/secondary, color picker, mix factor, palette | partial | HSV colour wheel + value bar picker; primary/secondary, mix factor and palette remaining |
| Material slots — active material, stroke references material | built | Implemented; Assign to Selection gives existing strokes another material; per-object ordered slots and collection Materials roll-up added (Up/Down buttons, Add/Remove); popup rows rename with pencil and Duplicate/New are one undo step |
| Material visibility/lock + bulk Show All, Hide Others, Lock All, etc. | partial | Basic visibility/lock; bulk/isolate remaining |
| Stroke appearance — Line / Dots / Squares | built | LineType enum implemented |
| Stroke Solid color | built | Material strokeColorArgb |
| Stroke Texture — image, blend, UV factor | remaining | Not implemented |
| Dots/Squares placement — count, radius spacing, density | remaining | Not implemented |
| Dots/Squares alignment, rotation, self-overlap | remaining | Not implemented |
| Dots/Squares randomize — size, strength, rotation, hue/saturation/value | remaining | Not implemented |
| Stroke/Fill Holdout — mask underlying strokes/fills | remaining | Not implemented |
| Fill Solid color | built | Material fillColorArgb |
| Fill Gradient — linear/radial color ramp | remaining | Not implemented |
| Fill Texture — image, blend, location/rotation/scale, clip | remaining | Not implemented |

## 4. Drawing options and 3D placement

| Blender feature | Status | Notes |
|---|---|---|
| Multiframe drawing — draw/edit/fill on several keyframes, falloff curve | remaining | Not implemented |
| Additive Drawing — new frame uses previous as basis; erasing adds keyframe | remaining | Not implemented |
| AutoMerge — join new stroke to start/end of existing strokes | remaining | Not implemented |
| Add Weight Data — new strokes get current vertex-group weights | remaining | Not implemented |
| Draw on Back — new strokes below all strokes in layer | remaining | Not implemented |
| Stroke Placement — Origin, 3D Cursor, Surface, Stroke | remaining | Not implemented |
| Drawing Planes — View, Front X-Z, Side Y-Z, Top X-Y, Cursor | remaining | Not implemented |
| Auto Keyframing / drawing keys | built | Insert/delete drawing keys, breakdowns, dope sheet |
| Onion skinning | built | Before/after ghosts of drawing keys, tinted and faded, per Layers panel settings |

## 5. Draw Mode menu operations

| Blender feature | Status | Notes |
|---|---|---|
| Draw → Active Layer | built | Basic active layer switching |
| Draw → Interpolate Sequence | remaining | Only Interpolate tool for two keys |
| Draw → Show/Hide | remaining | Not implemented |
| Draw → Clean Up | partial | Merge by Distance under Edit → Cleanup |
| Draw → Sample Color | remaining | Not implemented |
| Stroke → Mirror | remaining | Not implemented |
| Stroke → Snap | remaining | Not implemented |
| Stroke → Duplicate | remaining | Not implemented |
| Stroke → Split | remaining | Not implemented |
| Stroke → Copy / Paste / Paste Active / Paste by Layer | remaining | Not implemented |
| Stroke → Delete | built | Delete selected implemented |
| Stroke → Set Uniform Thickness / Opacity | remaining | Not implemented |
| Stroke → Scale Thickness | remaining | Not implemented |
| Edit → Close / Weld / Merge by Distance | built | Simplified workflow implemented |

## 6. Adjacent drawing workflow features

| Area | Blender features | Status | Notes |
|---|---|---|---|
| Edit Mode | point/segment editing, curve editing, welding, close, smoothing, transforms, mirror, duplicate, split, clean up, set start point | partial | Points / Strokes / Segments select modes; point & segment edit, curve edit, weld, close, transform box (scale/rotate/move in Strokes mode); mirror/duplicate/split/clean up missing |
| Sculpt Mode | grab, push, smooth, thickness brushes | remaining | Not implemented |
| Vertex Paint Mode | paint color attributes on strokes/fills | remaining | Not implemented |
| Weight Paint Mode | paint weights for rigging | remaining | Not implemented |
| Object Mode | Trace Image to Grease Pencil | remaining | Not implemented |
| Layers | onion skinning, masks, blend modes, opacity, line/fill opacity, tint, transform, reference | partial | Objects own ordered layers; Object tab tree, object visibility/lock/transform, nested Outliner collections, rename for layers/objects/collections/materials, opacity keys, reference images, line/fill opacity, onion skinning, blend modes, masks exist; per-layer tint/transform remaining |
| Modifiers | thickness/noise/offset/mirror/array/shrinkwrap/time | remaining | Not implemented |
| Import/Export | SVG, PDF, images, Alembic | remaining | Not implemented |
