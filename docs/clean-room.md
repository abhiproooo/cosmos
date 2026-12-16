# Clean-room policy

Blender's source code is GPL-2.0-or-later. Linking or copying any part of it would
force this application to be GPL and would create a licensing risk for a commercial
release. So this repository is a **clean room** implementation.

## Allowed sources

| Source | Use |
|---|---|
| Blender User Manual (`docs.blender.org/manual`) | Behaviour: what a tool does, its options, its expected result |
| Khronos OpenGL ES 3.0 specification | Rendering semantics |
| Mathematics: linear blend skinning, de Casteljau, Chaikin, distance fields, spatial hashing | Implementation from the published formulation |
| Our own artwork, tests and measurements | Everything else |

## Forbidden sources

- Blender `blender/` source files, patches, add-ons, shaders
- Copying `.blend` example files or drawing assets from tutorials
- Decompiled or ported code from Moho, Spine, Krita, Procreate, Callipeg, RoughAnimator
- Copy-paste from blogs that themselves copied GPL code

## Process

1. A feature starts as a spec in `docs/specs/NNNN-name.md` with:
   - the behaviour required, stated as observable outcomes
   - the manual section it derives from (URL)
   - the maths used, if any
   - open questions for the product owner
2. Only then is code written, in our own structure and naming.
3. If a spec cannot be resolved without guessing, ask the product owner — do not invent.

## Provenance log

| Spec | Source |
|---|---|
| 0001 stroke drawing | Blender Manual — Grease Pencil drawing / Stroke menu |
| 0002 renderer | Khronos GLES 3.0 spec, maths of LBS |
| 0003 trim/carver | Blender Manual — Grease Pencil draw tools Trim, Carver |
| 0004 interpolate | Blender Manual — Grease Pencil draw tool Interpolate |
| 0005 curve tool | Blender Manual — Curves; cubic-arc constant `(4/3)·tan(π/8)` |
