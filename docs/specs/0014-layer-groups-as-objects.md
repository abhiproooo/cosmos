# Spec 0014 — Layer groups behave like Grease Pencil objects

Status: superseded by [0018](0018-objects-own-layers.md) (originally implemented v0.4)

Source of behaviour: Blender Grease Pencil objects are containers for layers
with their own visibility, lock and transform. No Blender code or assets are
reused.

## Model

`LayerGroup` is no longer only a panel folder:

- `visible: Boolean = true` — hides/shows every layer in the group while
  leaving each layer's own visibility flag untouched.
- `locked: Boolean = false` — blocks drawing and editing in every layer in the
  group while leaving each layer's own lock flag untouched.

`Document.isLayerVisible(layer)` and `Document.isLayerLocked(layer)` combine
the layer's own flag with its group's flag, so existing single-layer behaviour
is unchanged for ungrouped layers. The GL renderer skips layers whose group is
hidden.

## Transform

A group exposes one object-style transform that applies to all its layers and
all their drawing keys in one undo step:

- Position: move the group's content bounds centre to X/Y.
- Size: scale the group around its bounds centre to the requested width/height.
- Rotate: rotate the whole group 90° left or right around its bounds centre.
- Flip: mirror the group horizontally or vertically around its bounds centre.

`Document.groupBounds(groupId)` measures every stroke in every drawing of the
group's drawing layers (reference bitmap layers are skipped).
`Document.transformGroup(...)` applies scale/rotation around the origin, then
translation, to every stroke of every layer in the group. Transforms are baked
into the stored geometry, so all existing editing, masks, onion skins, fills
and hit-testing keep working without a parallel transform layer. A locked
group blocks transforms.

## UI

The existing Layers tab gains, without a new panel:

- Group row: eye toggle (show/hide whole group), lock toggle, collapse, count
  and delete.
- `Object / Group` section for the active layer's group: Visible, Locked,
  Position, Size, Rotate (90° Left / 90° Right) and Flip (Horizontal /
  Vertical).

Deleting a group still ungroups its layers and keeps the artwork.
