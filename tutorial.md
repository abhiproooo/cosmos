# Tutorial tracker - Sketchy Squirrel "Blender Grease Pencil Head-Turn"

Source: the YouTube series, followed in order. Only Video 1 material is tracked
here for now. The reference project is `GPHeadTurn.blend`.

Video 1: "Blender Grease Pencil Head-Turn Part 1: Drawing"
(https://youtu.be/tgy2j3yy9B4)

**Transcript status: not extracted.** I can't watch videos, and YouTube's
caption endpoint returns empty data from this machine (the caption tracks are
listed, but the timed-text download is blocked), so I can't pull the transcript
myself. Paste the transcript text (YouTube: "...more" -> Show transcript) and
every step below can be checked against it and marked precisely.

What we do know comes from inspecting `GPHeadTurn.blend` (Blender 2.83 legacy
Grease Pencil) and the Blender layer-panel screenshots.

Status key: **done** = in Cosmos, **partial** = some options missing,
**remaining** = not built, **n/a** = not meaningful in a flat 2D canvas.

## Video 1 - head base and face setup

### Objects and layers
- [x] Grease Pencil object holds layers - **done** (Cosmos layers + groups)
- [x] Layer list with visibility and lock - **done**
- [x] Layer reorder - **done**
- [x] Collapsible layer groups - **done**
- [ ] Layer transform (move/rotate/scale a whole layer) - **remaining**
- [ ] Layer tint colour + factor - **remaining**

### Layer settings
- [x] Blend mode - **partial** (Regular, Add, Multiply, Screen, Subtract;
      Overlay/Hue/Saturation/Value/Color remaining)
- [x] Layer opacity - **done**
- [ ] Opacity keyframe diamond in the layer row - **remaining** (keys exist on
      the timeline)
- [x] Line opacity / fill opacity - **done**
- [ ] Use Lights - **n/a** (flat 2D canvas)

### Masks (Shade masked by Base colour in the file)
- [x] Mask list per layer, several masks - **done**
- [x] Invert / hide per mask - **done**
- [ ] Mask expansion - **remaining**

### Onion skinning
- [x] Show onion skin, before/after keys - **done**
- [x] Ghost opacity, red/green tints - **done**
- [ ] Custom ghost colours, loop, frame-range mode - **remaining**

### Materials and colour
- [x] Shared materials referenced per stroke - **done**
- [x] Material slots (Line, Skin, Shade, Tint, Teeth...) - **done**
- [x] Assign material to selected strokes - **done**
- [x] HSV colour wheel with value bar - **done**
- [x] Line type Line / Dots / Squares - **done**

### Drawing and filling
- [x] Freehand brush with adaptive simplification - **done**
- [x] Fill tool with live region preview - **done**
- [x] Gap closure for open outlines - **done**
- [x] Fill from a closed outline - **done**
- [ ] Fill gradient / fill texture - **remaining**

### Edit Mode
- [x] Points / Strokes / Segments select modes - **done**
- [x] Point, segment and whole-stroke editing - **done**
- [x] Weld, Close - **done**
- [x] Transform box (scale/rotate/move) - **done**
- [ ] Mirror, duplicate, split, clean up, set start point - **remaining**

### Animation
- [x] Drawing keys, breakdowns, dope sheet - **done**
- [x] Onion skinning while animating - **done**

## Next videos

Not tracked yet. The series is followed in order, and bone/armature work is
deliberately not jumped to.

## How to update this file

When a transcript or a new video screenshot arrives, mark each line above and
add a "Video N" section with the same structure.
