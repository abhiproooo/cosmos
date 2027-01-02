# Tutorial tracker - Sketchy Squirrel "Blender Grease Pencil Head-Turn"

Source: the YouTube series, followed in order. Only Video 1 is tracked here.

Video 1: "Blender Grease Pencil Head-Turn Part 1: Drawing"
(https://youtu.be/tgy2j3yy9B4, 11:42)

**Transcript status: extracted.** The English captions were downloaded with
`yt-dlp` and the steps below are taken directly from the transcript
(timestamps are video time). The reference project is `GPHeadTurn.blend`.

Status key: **done** = in Cosmos, **partial** = some options or the Blender
equivalent is missing, **remaining** = not built, **n/a** = not meaningful in a
flat 2D canvas.

## What Video 1 actually covers

A four-part series (sketch -> model -> rig -> animation). Video 1 is the
drawing stage only: building the face parts as Grease Pencil objects, each with
its own layers, materials, masking and placement in front of or behind the
head. It does not cover rigging, bones, armatures, lattices or constraints -
those start in Video 2.

### Step-by-step from the transcript

| Time | What the tutorial does | Cosmos status |
|---|---|---|
| 01:18 | Adds a **Mirror modifier** so each stroke is copied to the other side while sketching and drawing the final art | **done** - object Mirror is now a live X modifier: new strokes and source-point edits show reflected copies immediately, while the source document keeps one editable stroke. Toggling off/Apply bakes the reflected copies into real strokes |
| 01:49 | Uses **proportional editing** (`O` in Edit Mode) to move the eyebrows down smoothly, giving a bigger forehead | **done** - proportional falloff on Edit Mode point drags via the Edit bar "Prop" toggle (smoothstep, radius default 96 units) |
| 02:07 | **Applies the Mirror modifier** to stop reflecting and add asymmetric parts | **done** - Object → Mirror → Apply Mirror (or the Edit-bar Apply M button) bakes the live reflected copies into ordinary strokes and clears the modifier, so asymmetric parts can be added after |
| 02:34 | Stays organised: names objects and uses **collections** in the Outliner (`sketch` collection, Grease Pencil collection) | **done** - nested Outliner collections, Objects owning layers and pencil-button rename for layers/objects/collections |
| 02:58 | Creates a Grease Pencil object `Head base` | **done** - Cosmos Objects own their layers, visibility, lock, slots and transform |
| 03:09 | Creates material **Line**; picks brush **Ink Pen Rough** for irregular line width; sets muddy brown line colour | **partial** - materials, colour and 4 brush presets exist (Pencil, Ink, Bleeding Ink, Marker); no brush asset library/"Ink Pen Rough", though Bleeding Ink has roughness |
| 03:26 | Scales the sketch/reference to take more screen space | **done** - reference image layer has X/Y/width/height controls |
| 03:37 | Adds separate **Line** and **colour** layers; traces sketch to make the face base | **done** - layers + freehand brush; line/fill materials per stroke |
| 03:56 | Flips the drawing by scaling X by -1 to check symmetry, then undoes | **done** - object Scale X may now be negative (scale X by -1 flips the object); Flip Horizontal/Vertical buttons also exist |
| 04:16 | Creates a new **Skin** material and fills the face lines on the colour layer | **done** - material creation, Fill with live preview, assign to selection |
| 04:30 | Adds a **Mouth** layer; draws smile lines extending past the nose/face edges | **done** |
| 04:52 | Turns on the layer's **Mask** option and picks the Base colour layer, clipping the mouth to the face | **done** - per-layer mask list, soft alpha masks, hide/invert per mask |
| 05:01 | Keeps drawing multiple things on the same layer with different materials (mouth line + mouth fill) | **done** - each stroke stores its own material reference |
| 05:09 | Adds a new **object** (Nose), assigns existing materials, moves it in front of the head along Y, adds Line + colour layers | **done** - Object tab, object Position, layer order and Assign to Selection cover this |
| 05:46 | Hides the main face object (`H`, `Alt+H` to unhide) to see what is behind while colouring | **done** - per-layer eye visibility toggle; no isolate/hide-others shortcut |
| 06:05 | Creates a new **Hair** material for the eyebrows | **done** |
| 06:05 | Creates a new **Hair** material for the eyebrows | **done** |
| 06:18 | Duplicates an eyebrow, flips it, applies scale (`Ctrl+A`), flips vertically in Edit Mode and reshapes with proportional editing | **done** - stroke duplicate/flip, object Apply Transform, negative scale flip, and proportional point editing all exist |
| 06:49 | Creates a separate **Eye** material even though it matches Hair, so hair colour can change independently | **done** - materials are separate shared data-blocks; Duplicate button exists |
| 07:05 | Adds eye bags on a new layer of the head base | **done** |
| 07:22 | Creates a **Tint** blush-pink material, uses a softer thicker brush on cheeks/nose/ears, moves the layer below the line layers | **partial** - material, size/strength and layer reorder work; softer/rounder brush presets and custom brush settings are limited |
| 07:57 | Adds a **Shade** layer above the colour layer, draws dark transparent blue under the eyes and past the face edge, masks it to the Base colour layer | **done** - layer order, materials with alpha, Fill and masks |
| 08:31 | Repeats for each part: new object, place in front or behind, add materials/layers, draw | **done** - Objects, object transforms and layer order |
| 08:56 | Hides the base head to see the covered part of the ear; flips the ear; deletes the tint in Edit Mode and redraws it | **partial** - hide layer, Edit Mode delete and redraw work; object flip now works; stroke duplicate still missing |
| 09:59 | Draws hair behind the head, then the right side and another object on top | **done** - separate Objects ordered above/below |
| 10:41 | Finishes with ear revision and **glabellar/forehead lines** on the head base | **done** - freehand drawing and layer editing |
| 11:01 | Teaser: next video uses an armature, lattices and basic constraints to build the rig | **not tracked / out of scope** - do not jump to rigging |

### Feature checklist for Video 1

#### Drawing setup and objects
- [x] Grease Pencil object holds multiple layers - **done** (Objects own layers: own visibility, lock, slots, transform)
- [x] Multiple objects per character arranged front/back - **done** (Objects tab + layer order)
- [x] Collections / outliner organisation - **done** (nested collections holding Objects)
- [x] Reference sketch placed and scaled on screen - **done**
- [x] Hide an object/layer to see behind it - **done** (object eye + layer eye; no isolate)
- [x] Mirror modifier (live mirrored strokes, then apply) - **done** (Object → Mirror → Live Mirror reflects in-progress and committed strokes without duplicating source data; Apply Mirror bakes real copies)
- [x] Move/place a whole object in front/behind - **done** (object Position + layer order)
- [x] Apply scale after flipping an object - **done** (Apply Transform bakes location/rotation/scale into stroke points)

#### Layers
- [x] Add, reorder, hide, lock, rename layers - **done** (pencil button on each row)
- [x] Objects collapse for space - **done** (Object tab tree collapse)
- [x] Move a layer below/above another (Tint, Shade) - **done**
- [x] Layer mask sourced from another layer - **done**
- [x] Multiple materials on one layer - **done**

#### Materials and brushes
- [x] Create/duplicate/delete materials - **done**
- [x] Assign an existing material to a new part or selected strokes - **done**
- [x] Per-object material slots and collection Materials roll-up - **done** (Materials tab: shared materials sorted by object/collection; slots Up/Down/Add/Remove)
- [x] Separate Eye/Hair materials changed independently - **done**
- [x] Stroke vs fill colour and enabled/disabled - **done**
- [x] Colour picker and colour tweaking - **done**
- [x] Ink/brown line, skin fill, tint, transparent shade - **done**
- [x] Brush size/strength and several presets - **partial** (presets include Pencil, Ink, Bleeding Ink, Marker, Ink Pen Rough, Soft Tint)
- [ ] Brush asset library and Ink Pen Rough-style brush preset - **partial** ("Ink Pen Rough" preset added; no asset library)
- [x] Softer/thicker textured tint brush controls - **done** ("Soft Tint" preset: larger size, lower strength, no roughness/bleed)

#### Drawing, filling and editing
- [x] Freehand drawing with automatic simplification - **done**
- [x] Fill enclosed or open outlines with gap closure - **done**
- [x] Freehand loop fill (dotted temporary boundary, region inside filled on release) - **done**
- [x] Erase/delete strokes in Edit Mode and redraw - **done**
- [x] Edit Mode point/segment/stroke selection and transforms - **partial**
- [x] Flip drawing/scale X by -1 to check symmetry - **done** (negative scale X allowed; Flip Horizontal/Vertical buttons)
- [x] Duplicate and flip a stroke (eyebrow/ear) - **done** (Edit bar Duplicate / Flip H / Flip V on selected strokes)
- [x] Mirror modifier applied after symmetric sketching - **done** (Apply Mirror creates the reflected strokes as real geometry in one undoable step)
- [x] Proportional editing on points/strokes (eyebrow reshape) - **done** (Edit bar "Prop" toggle, smoothstep falloff)
- [ ] Clean up / merge by distance - **partial** (Merge by Distance exists; broader clean-up options missing)
- [ ] Transform box covers move/rotate/scale - **done** (no numeric/negative scale yet)

### Also in `GPHeadTurn.blend` but not explained in Video 1
These are present in the file/Blender panel and already tracked in `draw.md`:
- Onion skinning, blend modes (Regular/Add/Multiply/Screen/Subtract), layer opacity keys,
  line/fill opacity, multiple masks with invert/hide, additional fill/edit/transform options.
- Missing from that broader list: layer transform (move/rotate/scale a whole layer), Overlay/Hue/
  Saturation/Value/Color blend modes, opacity-key diamond in the layer row, mask expansion,
  custom onion-skin colours, fill gradient/texture.

## Limitations / Known gaps (to fix later)

These are the things that are still missing or only partly match Blender. They
are collected here so they can be picked up later without hunting through the
step table.

### Object / collection limits
- **Collections are organisation-only** - nested Outliner collections hold
  Objects and child collections and carry visibility and lock, but have no own
  transform, opacity, blend mode, masks or owned materials. Collection order
  is fixed by creation order. Their Materials view is a derived roll-up
  grouped by object, not a separate material list on the collection.
- **Object transforms are baked** - Position, Size, Rotate and Flip change the
  stored stroke points of every layer/key in the object. There is no live
  object matrix, transform origin/pivot handle, or "reset transform" button;
  only Undo steps back.
- **Rotation is 90 degree steps only** - Rotate Left/Right and Horizontal/
  Vertical Flip work, but free-angle rotation and flip/rotate around a movable
  pivot are missing.
- **Object transforms skip reference images** - bitmap reference layers are
  ignored by object bounds and transforms; they still use their own Position/
  Size fields (no rotation).
- **No object duplicate** - objects are auto-named `Group N` and can be
  renamed from the row pencil, but there is no duplicate control. Deleting an
  object removes it with its layers; the document keeps at least one object.
- **Object visibility is canvas-only** - the object eye hides all its layers
  on the canvas, but the timeline's layer eye icons still show each layer's
  own flag (`Timeline.kt` was not modified).
- **No object-level opacity, blend mode, masks or tint** - these remain per
  layer; the object provides visibility, lock, transforms, slots and
  organisation.
- **Material slots are list-based** - each Object owns an ordered slot list
  shown in the Materials tab and collection roll-up, but reordering uses
  Up/Down buttons (no drag), slots cannot be empty placeholders, and a
  material still used by strokes cannot be removed from the object's list.
  Materials remain one shared data-block project-wide; collections only derive
  their Materials view and never own copies.

### Video 1 drawing/editing limits
- **Mirror modifier** - fixed for Video 1 parity: enabling Object → Mirror → Live Mirror derives reflected display copies from source strokes, including the in-progress brush stroke. Editing source points/strokes updates the reflected side automatically. Apply Mirror bakes the derived copies into real strokes and clears the modifier. A separate Edit Mode Mirror *operator* (which duplicates selected strokes and flips the selection) is still missing; the live modifier covers symmetric sketching and point editing.
- **No proportional editing on Grease Pencil strokes** - now available via the Edit bar "Prop" toggle (smoothstep falloff, radius default 96 units). `O`-key parity is not meaningful on Android (menu-driven).
- **No numeric/negative scale flip** - fixed: object Scale X may now be negative, so scale X by -1 flips the object; Flip Horizontal/Vertical buttons also exist.
- **No stroke duplicate / flip / apply scale** - fixed: Edit bar Duplicate / Flip H / Flip V on selected strokes, and Apply Transform bakes location/rotation/scale into stroke points (Ctrl+A equivalent).
- **Brush assets are limited** - only 6 built-in presets (Pencil, Ink, Bleeding Ink, Marker, Ink Pen Rough, Soft Tint); no brush library.
- **No one-tap isolate / hide others** - hiding is per layer or per group eye; Blender's `H` / `Alt+H` workflow is manual here.
- **No name search or bulk rename** - layers, objects, collections and materials can be renamed one at a time (pencil button), but the auto names (`Layer N`, `Group N`, `Collection N`) remain the defaults and there is no Outliner search.

### Broader Blender panel gaps (also tracked in `draw.md`)
- Layer transform (move/rotate/scale a whole layer) and layer tint colour/factor.
- Blend modes Overlay, Hue, Saturation, Value, Color (Regular, Add, Multiply,
  Screen, Subtract exist).
- Opacity keyframe diamond directly in the layer row (keys exist on timeline).
- Mask expansion (grow/shrink before clipping) - **done** (Expand N field per
  mask entry in the Layer tab; dilation/erosion applied per mask entry).
- Onion-skin extras: custom ghost colours, loop, frame-range mode.
- Fill gradient and fill texture.
- Separate Edit Mode Mirror operator, Split, broader Clean Up, Set Start Point (live object Mirror already covers symmetric drawing and source-point edits).
- Rigging features (armature, lattices, constraints) are **intentionally not
  started** - they belong to Video 2, not a bug in Video 1 work.

## Next videos

Not tracked yet. Video 2 starts the rig (armature, lattices, constraints). The series is
followed in order, so rigging is deliberately not started until its video is tracked.

## How to update this file

When a new video's transcript is available, add a "Video N" section with the same
timestamp table and feature checklist.
