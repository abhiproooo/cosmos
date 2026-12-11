# Device inspection — "Blender Lite" APK

Date: 2026-12-11. Device: MediaTek MT6833 (Dimensity 700), Mali GPU, GLES 3.2.
Package: `org.blender.blender`, `base.apk` = 203 MB, `arm64-v8a` only.

## Method

Linkage metadata and strings only (`pm path`, `readelf -d`, `grep -a`). No code was
read, decompiled or copied — this is identification for architecture decisions, and
the binary is GPL, so it must not feed the clean room.

## Findings

| Check | Result |
|---|---|
| `DT_NEEDED` | `libvulkan.so`, `libandroid.so`, `liblog.so`, `libembree4.so`, `libpython3.13.so`, OpenImageIO / OpenEXR / OpenColorIO / MaterialX / TBB |
| `libGLESv2.so` / `libEGL.so` | **absent** |
| `gl*` / `egl*` symbol names | **0 matches** |
| `vkCreateInstance`, `vkCreateAndroidSurfaceKHR`, `VK_KHR_android_surface` | present |
| `libskia` | **absent** (the `Skia SkSL` strings are the glslang shader translator's SPIR-V profiles, not a Skia canvas) |
| Embedded Python | CPython 3.13 (`libpython3.13.so`, numpy, USD bindings) |

## Conclusion

The app is a **full Blender build for Android, rendering with Vulkan only**. It is not
a Skia canvas app and not GLES. The entire UI is drawn by Blender's own GPU backend
through a Vulkan surface; `libblender.so` is 85.9 MB and Python, USD and Embree are
shipped inside it.

## What this means for Cosmos

1. **Vulkan is proven on this device.** The hardware and drivers run Blender's Vulkan
   backend, so a Vulkan path is viable here if we ever need it.
2. **It is not a model to imitate in size or stack.** 203 MB, desktop UI, embedded
   interpreter. Cosmos stays mobile-first: small APK, touch/stylus input, no Python
   in the frame loop.
3. **GLES 3.0 remains the right first backend** (see ADR 0001): Vulkan buys CPU
   submission overhead we do not need at our draw-call count.
4. **A GPU backend abstraction is validated.** Blender switches GL/Vulkan/Metal behind
   one interface; Cosmos should do the same in C++ so a Vulkan backend can be added
   without touching the editor.
