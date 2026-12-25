# Cosmos

A 2.5D drawing and rigging studio for Android, built on the behaviour of Blender's
Grease Pencil workflow — strokes that live in 3D, deform under an armature, and stay
realtime because geometry is transformed, never redrawn.

## Rules of this repository

1. **Clean room.** No code, shader, asset or add-on from Blender, Moho, Spine or any
   other GPL/commercial app is copied. Behaviour comes from public manuals and
   first-principles maths. See [docs/clean-room.md](docs/clean-room.md).
2. **Spec before code.** Every feature gets a behaviour spec in `docs/specs/` that
   cites its source. No guessing.
3. **Measured, not claimed.** Frame-cost and correctness claims must come from a test
   or a profiler number.

## Layout

```
core/         pure Kotlin: stroke model, tessellation, skinning maths, camera maths
render-gles/  OpenGL ES 3.0 renderer (cache geometry, deform on GPU)
app/          Compose shell + canvas surface + input
docs/         specs, decisions, research
```

## Build

CI builds a debug APK on every push to `main`: see the **cosmos-debug-apk** artifact on
the Actions run.

Locally (needs JDK 17+ and Android SDK):

```
gradle :core:test
gradle :app:assembleDebug
```

## Status

- [x] Stroke model, ribbon tessellation, skinning maths (unit tested)
- [x] GLES 3.0 renderer with cached meshes and analytic edge antialiasing
- [x] Pressure-aware stylus drawing, pan/zoom, undo/redo
- [x] Blender 5.3 Material Surface: Stroke/Fill Solid/Gradient/Texture, Color Ramp, mapping, holdout, clipping, randomize, pass index, per-slot overrides, Specials and isolate
- [x] Shared materials with per-object ordered slots and collection Materials roll-up
- [x] Closed-loop fills and Blender 5.3 Fill tool (click/drag multi-region, Delaunay/Pixel, inverted, gaps, guides, dilate/contract, viewport limit)
- [x] Blender-style chrome, tool rail, properties panel and dope sheet
- [x] 17 canvas tools: Cursor, Select (4), Brush, Erase, Fill, Trim, Carver, Shape (5), Eyedropper, Interpolate
- [x] Layer drawing keys and dope-sheet keys (filled diamonds, breakdowns as outlines)
- [x] Tool properties tab: Trim (flat caps, threshold), Carver (active layer), Interpolate (layer/all, flip, smooth, iterations, only-selected, exclude-breakdowns)
- [x] Layer opacity keyframes and timeline playback
- [x] JSON project save/load, last-session autosave and Gallery with previews
- [x] Blender-style Objects owning ordered Layers, material slots and Collection membership
- [x] Properties Object tab, Outliner tree, nested collections and pencil rename for layers/objects/collections/materials
- [ ] Bones and weight painting
- [ ] Driven head-turn rig
- [ ] Export

Latest debug APK: [cosmos-0.2.1-debug.apk](https://github.com/abhiproooo/cosmos/releases/download/v0.2.1/cosmos-0.2.1-debug.apk)
