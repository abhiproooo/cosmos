# Spec 0011 — HSV colour wheel picker

Status: implemented (v0.4)

Source of behaviour: Blender's colour picker (hue/saturation wheel with a value
bar). No Blender code, assets or icons are reused; the implementation is
Cosmos's own.

## UI

`ColorField` (stroke and fill colour rows in the material panels and the top
bar) opens an inline picker when its swatch is tapped:

- **Wheel** (140 dp): hue runs around the disc, saturation from the white
  centre to the rim, and the current value darkens it. Tap or drag anywhere to
  pick live; a ring marks the current hue/saturation.
- **Value bar**: horizontal black-to-hue gradient; tap or drag to set value.
- **Quick palette**: the previous 11 swatches remain under it.

Alpha is preserved from the current colour because stroke opacity is a
separate brush control.

## Colour math

`argbToHsv` / `hsvToArgb` live in core (`ColorHsv.kt`) and are unit tested:
hue 0/120/240 for red/green/blue, zero saturation for grey, round trips within
one 8-bit step, alpha preserved and hue wrapping.

## Undo

A wheel drag changes the material on every motion event, so it must not push
one undo step per pixel. `EditorState.updateActiveMaterialColor` snapshots the
document on the first change and `endColorEdit` (called when the gesture or a
palette tap finishes) pushes the single undo step.
