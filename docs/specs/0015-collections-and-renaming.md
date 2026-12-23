# Spec 0015 — Outliner collections and renaming

Status: implemented (v0.4)

Source of behaviour: Blender's Outliner organises objects into collections and
lets the user rename data-blocks. No Blender code or assets are reused.

## Model

- `LayerCollection(id, name, parentId, collapsed, visible, locked)` is a
  phone-friendly folder in the Outliner tree. `parentId` nests collections;
  chains are resolved safely against missing parents and cycles.
- An object-like `LayerGroup` stores `collectionId`; an ungrouped `Layer`
  stores `collectionId`. Grouped layers use their group's collection.
- `Document.collectionOf(layer)` and `Document.collectionChainOf(layer)` find
  the layer's collection and ancestor chain from root to leaf.
- `Document.isLayerVisible(layer)` now requires the layer, its group and every
  ancestor collection to be visible. `Document.isLayerLocked(layer)` combines
  layer, group and ancestor collection locks.
- `Document.layerCountInCollection(id)` counts layers in a collection and its
  descendants.

## Editor state

- Collections: `addCollection(parentId)`, `removeCollection(id)` (children and
  objects move to the parent), toggle collapsed/visible/locked, and
  `setActiveLayerCollection(id)`.
- New groups created from an object inside a collection stay in that
  collection; deleting a group returns its layers to the group's collection.
  Newly added layers start ungrouped at the root.
- Rename: `renameLayer`, `renameLayerGroup`, `renameCollection`,
  `renameMaterial`. Names are trimmed, capped at 64 characters, reject empty
  input and coalesce into one undo step.

## UI

- Layers tab shows the tree: collections (nested), then object groups, then
  layers. Rows indent by depth and keep their eye/lock/collapse/delete
  controls.
- Every layer, group, collection and material row has a pencil button that
  opens a rename dialog. The Layer properties also expose a Collection picker.
- Layer tab actions: `New Collection`, `Child` (nest under the active
  layer/object's collection) and `Del Collection`.
