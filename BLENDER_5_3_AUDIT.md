# Cosmos — Blender 5.3 Systematic Audit

Source: Blender 5.3 Grease Pencil manual (public docs).
Clean room: behaviour from manuals, own implementation. No Blender code/assets.

Status values:
- **done** — implemented and wired end-to-end, matches Blender 5.3 behaviour
- **partial** — core works, some Blender options missing
- **remaining** — not implemented

---

## 1. Draw Mode tools

| Blender 5.3 feature | Status | Cosmos implementation |
|---|---|---|
| Brush tool — freehand drawing, Draw brush presets | partial | Brush + 6 presets (Pencil, Ink, Bleeding Ink, Marker, Ink Pen Rough, Soft Tint); no brush asset library |
| Erase tool — soft/hard dissolve, point eraser, stroke eraser | partial | Sample/point radius erase only |
| Fill tool — fill enclosed areas | done | Closed-outline fill + RegionFill centerline with hole handling; **gap closure enabled by default (gapSize=10px)** so open strokes can be filled; **freehand loop fill** (drag path closes on itself as a temporary dotted boundary, fills enclosed region on release, boundary not kept); live preview; multi-seed drag fill |
| Trim tool — delete points between intersections | built | Implemented |
| Carver tool — lasso cut, holes | partial | Active-layer option works; missing Keep Caps |
| Eyedropper — sample to material | partial | Adopts existing material only |
| Line tool | partial | Line + snap only |
| Polyline tool | partial | Polyline + snap only |
| Arc tool | remaining | Removed earlier |
| Curve tool | partial | Bézier/NURBS curve editor with point editing |
| Box tool | partial | Box + snap only |
| Circle tool | partial | Circle + snap only |
| Interpolate tool | built | Breakdown keyframe, layers, flip, smooth, iterations |
| Tint brush | remaining | Not implemented |
| Selection in Draw Mode | partial | Tweak/Box/Circle/Lasso + All/Deselect; missing By Stroke Type / Select Fill |
| Erase Lasso / Box Erase | remaining | Not implemented |

---

## 2. Draw brush settings

| Blender 5.3 feature | Status | Notes |
|---|---|---|
| Material selector + Pin Material | partial | Selector exists; pinning remaining |
| Size — pixels, pressure toggle | partial | Size + pressure toggle; pressure curve remaining |
| Strength | partial | Basic strength only |
| Stroke Mode — Stroke / Fill / Both | done | Wired to stroke creation, committed/onion/mask rendering, Gallery |
| Stabilize Stroke | done | Delays and corrects point locations |
| Cyclic | done | Draw brush Cyclic closes freehand |
| Caps Type — Round / Flat | partial | Flat/square caps; round caps remaining |
| Spacing | remaining | Not implemented |
| Active Smooth | remaining | Not implemented |
| Angle + Factor | remaining | Not implemented |
| Hardness, Aspect X/Y | remaining | Not implemented |
| Post-processing — Simplify | partial | Automatic simplify on release; other options remaining |
| Randomize | partial | Bleeding Ink roughness/bleed; remaining options missing |
| Cursor | partial | Cursor exists; options remaining |
| Brush Asset management | remaining | 4 built-in + 2 new presets only |

---

## 3. Color and material options while drawing

| Blender 5.3 feature | Status | Notes |
|---|---|---|
| Paint Mode — color source, picker | partial | HSV colour wheel + value bar; primary/secondary, mix factor, palette remaining |
| Material slots | done | Per-object ordered slots; Assign to Selection; Up/Down; Add/Remove |
| Material visibility/lock | partial | Basic visibility/lock; bulk/isolate remaining |
| Stroke appearance — Line / Dots / Squares | done | LineType enum implemented |
| Stroke Solid color | done | Material strokeColorArgb |
| Stroke Texture | remaining | Not implemented |
| Dots/Squares placement | remaining | Not implemented |
| Dots/Squares alignment, rotation | remaining | Not implemented |
| Dots/Squares randomize | remaining | Not implemented |
| Stroke/Fill Holdout | remaining | Not implemented |
| Fill Solid color | done | Material fillColorArgb |
| Fill Gradient | remaining | Not implemented |
| Fill Texture | remaining | Not implemented |

---

## 4. Drawing options and 3D placement

| Blender 5.3 feature | Status | Notes |
|---|---|---|
| Multiframe drawing | remaining | Not implemented |
| Additive Drawing | remaining | Not implemented |
| AutoMerge | remaining | Not implemented |
| Draw on Back | remaining | Not implemented |
| Stroke Placement | remaining | Not implemented |
| Drawing Planes | remaining | Not implemented |
| Auto Keyframing / drawing keys | done | Insert/delete keys, breakdowns, dope sheet |
| Onion skinning | done | Before/after ghosts, tinted, faded |

---

## 5. Draw Mode menu operations

| Blender 5.3 feature | Status | Notes |
|---|---|---|
| Draw → Active Layer | done | Active layer switching |
| Draw → Show/Hide | remaining | Not implemented |
| Draw → Clean Up | partial | Merge by Distance under Edit → Cleanup |
| Stroke → Mirror | remaining | Not implemented |
| Stroke → Duplicate | done | Edit bar "Duplicate" on selected strokes |
| Stroke → Split | remaining | Not implemented |
| Stroke → Delete | done | Delete selected |
| Edit → Close / Weld / Merge by Distance | done | Simplified workflow implemented |

---

## 6. Edit Mode (Grease Pencil Edit Mode)

| Blender 5.3 feature | Status | Notes |
|---|---|---|
| Point select mode | done | Tap points, drag moves points, weld on drop |
| Stroke select mode | done | Tap strokes, drag moves selection |
| Segment select mode | done | Tap segments, drag moves endpoints |
| Curve editing | done | Bézier curve editor with proportional editing |
| Weld | done | Drop point on another to weld |
| Close | done | Close open strokes |
| Transform box (move/rotate/scale) | done | Scale/rotate/move in Strokes mode |
| **Proportional editing** (`O` equivalent) | done | Edit bar "Prop" toggle; smoothstep falloff; radius default 96 units |
| **Stroke duplicate** | done | Edit bar "Duplicate" on selected strokes |
| **Stroke flip H/V** | done | Edit bar "Flip H" / "Flip V" on selected strokes |
| **Apply transform** (Ctrl+A equivalent) | done | Edit bar "Apply T" bakes location/rotation/scale into points |
| **Negative scale X (-1 flip)** | done | Object Scale X may be negative; Flip Horizontal/Vertical buttons |
| Mirror modifier | partial | Object Mirror toggle duplicates strokes symmetrically; toggle off applies; no live mirror while drawing new strokes |
| Mirror (Edit Mode) | remaining | Not implemented |
| Set Start Point | remaining | Not implemented |

---

## 7. Materials (Blender 5.3 Material Properties)

| Blender 5.3 feature | Status | Notes |
|---|---|---|
| Materials are shared data-blocks | done | Strokes store only `materialSlot` |
| Material list rows | done | Shows name, color preview, visible, lock |
| **Stroke/Fill symbol on material rows** | done | SHAPE_LINE = stroke, FILL = fill; both shown when both enabled |
| Stroke enabled/disable toggle | done | `strokeEnabled` field; toggle in Material tab |
| Fill enabled/disable toggle | done | `fillEnabled` field; toggle in Material tab |
| Stroke color | done | `strokeColorArgb` |
| Fill color | done | `fillColorArgb` |
| Stroke opacity | done | `strokeAlpha` |
| Fill opacity | done | `fillAlpha` |
| Stroke line type | done | LINE / DOTS / SQUARES |
| Stroke texture | remaining | Not implemented |
| Fill gradient | remaining | Not implemented |
| Fill texture | remaining | Not implemented |
| Material blend mode | remaining | `MaterialBlend` enum exists; not wired to renderer |
| Per-slot overrides | done | `slotOverrides` visible/locked/blend/showInOnion per object |
| Material groups/folders | remaining | `groupId` field exists; no UI |
| Material tags/search | remaining | `tags` field exists; no UI |
| Material import/export | remaining | Not implemented |

---

## 8. Layers

| Blender 5.3 feature | Status | Notes |
|---|---|---|
| Add/reorder/hide/lock/rename | done | Pencil button on each row |
| Layer mask from another layer | done | Per-layer mask list with invert/hide |
| **Mask expansion (grow/shrink)** | done | `expansion` field per mask entry; dilation/erosion in renderer; Expand N field in UI |
| Multiple materials on one layer | done | Each stroke stores its own material slot |
| Layer opacity / line/fill opacity | done | `opacity`, `lineOpacity`, `fillOpacity` |
| Blend modes | partial | Regular/Add/Multiply/Screen/Subtract; Overlay/Hue/Saturation/Value/Color remaining |
| Layer tint | remaining | Not implemented |
| Layer transform | remaining | Not implemented |
| Opacity keys | done | On timeline |

---

## 9. Objects

| Blender 5.3 feature | Status | Notes |
|---|---|---|
| Object holds multiple layers | done | Each object owns its layers |
| Object visibility/lock | done | Eye toggle, lock toggle |
| Object transform (location/rotation/scale) | done | Position, Size, Rotate, Flip |
| **Negative scale X (symmetry check)** | done | Scale X may be negative |
| **Apply transform** | done | Bakes transform into stroke points |
| Object Mirror modifier | partial | Toggle duplicates strokes symmetrically |
| Object duplicate | remaining | Not implemented |

---

## 10. Collections

| Blender 5.3 feature | Status | Notes |
|---|---|---|
| Nested Outliner collections | done | Collections hold objects and child collections |
| Collection visibility/lock | done | Combines with object flags |
| Collection transform | remaining | Not implemented |

---

## Key fixes in this audit cycle

1. **Fill on open strokes**: Changed `FillToolSettings.gapSize` default from `0f` to `10f`. Gap closure is now enabled by default, so fill works on open strokes (Blender 5.3 Radius/Extend gap closure behavior). Previously fill said "No closed region under cursor" for open strokes.

2. **Material stroke/fill symbol**: Material list rows (MaterialPopup and MaterialTab) now show `SHAPE_LINE` (stroke) and `FILL` (fill) glyphs indicating whether the material draws stroke, fill, or both — matching Blender's material list visual indicator.

3. **Mask expansion**: Added `expansion` field to `LayerMask` (pixels; positive grows, negative shrinks). Renderer applies dilation/erosion per mask entry. UI shows "Expand N" field per mask entry.

4. **Edit Mode selection**: Verified working — `findStrokeAt`, `findPointAt`, `tapStrokeForMove`, `selectTweakAt` all unchanged and functional. User must select Tweak tool + Edit Mode + Strokes select mode to select whole strokes.
