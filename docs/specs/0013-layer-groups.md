# Spec 0013 — Layer groups

Status: superseded by [0018](0018-objects-own-layers.md) (originally implemented v0.4)

Source of behaviour: Blender's layer/collection hierarchy (an object holding
layers, collections holding objects). No Blender code, assets or icons are
reused.

## Model

Rather than a second nesting level of Grease Pencil objects, Cosmos adds
folders to the existing layer list:

- `LayerGroup(id, name, collapsed)` in core, stored on
  `Document.layerGroups`.
- `Layer.groupId: Long?` points into that list.

Groups are purely organizational: draw order is still the order of
`Document.layers`, so grouping never changes what is drawn on top. A layer can
be in at most one group, and a group can be collapsed to hide its rows in the
panel - the phone-friendly part, since a long layer list is the expensive UI on
a small screen.

Deleting a group keeps its layers and just ungroups them; stale ids are
ignored (`Document.layerGroup` returns null and the layer renders ungrouped).

## UI

The Layers tab renders the reversed layer list and emits a group header the
first time a layer of that group appears:

- header row: collapse chevron, group name, member count, `×` delete;
- member rows are indented while the group is expanded and skipped while it
  is collapsed;
- `New Group` creates a folder and moves the active layer into it;
- the Layer settings gain a **Group** dropdown (None + every group) for the
  active layer.

All group changes are one undo step each and are saved with the document.
