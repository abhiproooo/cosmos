# ADR 0001 — Renderer: OpenGL ES 3.0

- Status: accepted
- Date: 2026-12-11

## Context

The app deforms artwork with bones at 60 fps on phones and tablets. A previous
prototype re-rasterised the drawing every frame and saturated the CPU. The fix is
architectural: tessellate once, cache on the GPU, deform in the vertex shader.

Three candidate APIs: OpenGL ES 3.0, Vulkan, Skia (`SkMesh`).

## Decision

Use **OpenGL ES 3.0**, behind a renderer interface, for the live canvas.

Reasons:

1. The workload is a handful of draw calls over large vertex buffers. Vulkan's
   advantage is CPU-side submission overhead, which is not the bottleneck here.
2. GLES 3.0 is available on ~99% of Android devices back to 2012 (3.0 = API 18).
   Driver quality is mature; Vulkan driver variance is the main source of
   device-specific rendering bugs.
3. Tile-based GPUs make MSAA cheap, and ES 3.0 has everything needed: UBOs,
   instancing, `fwidth`, integer attributes for bone indices.
4. A Vulkan backend can be added later behind the same `Renderer` contract without
   touching the editor.

## Consequences

- Fills, masks and blending must be implemented by us (stencil-based fill).
- Analytic edge antialiasing is done in the fragment shader using `fwidth`, so no
  MSAA configuration is required for v1.
- Skia will be used later only for export and document thumbnails, not the live canvas.

## Notes

The renderer never rebuilds committed geometry. Each stroke is tessellated once and
cached by id; only the in-progress stroke is rebuilt per frame.
