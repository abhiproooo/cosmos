# Spec 0015 — Outliner collections and renaming

Status: implemented (v0.4); updated for object-first model in [0018](0018-objects-own-layers.md)

Source of behaviour: Blender's Outliner organises objects into collections and
lets the user rename data-blocks. No Blender code or assets are reused.

## Model

- `LayerCollection(id, name, parentId, collapsed, visible, locked)` is a
  phone-friendly folder in the Outliner tree. `parentId` nests collections;
  chains are resolved safely against missing parents and cycles.
- A `GpObject` stores `collectionId`; layers inherit their object's
  collection and never store collection ids themselves.
- `Document.collectionOf(obj/layer)` and `Document.collectionChainOf(obj/layer)`
  find the collection and ancestor chain from root to leaf.
- `Document.isObjectVisible/objectLocked` and `isLayerVisible/isLayerLocked`
  combine layer, object and ancestor collection flags.
- `Document.objectCountInCollection(id)` and `layerCountInCollection(id)`
  count objects and their layers in a collection and its descendants.

## Editor state

- Collections: `addCollection(parentId)`, `removeCollection(id)` (objects and
  child collections move to the parent), toggle collapsed/visible/locked, and
  `setActiveObjectCollection(id)`.
- Objects are created directly as `Group N`; layers are added inside the
  active object. Rename: `renameLayer`, `renameObject`, `renameCollection`,
  `renameMaterial`. Names are trimmed, capped at 64 characters, reject empty
  input and coalesce into one undo step.

## UI

- Object tab shows the tree: collections (nested), then objects, then the
  layers of expanded objects. Rows indent by depth and keep their
  eye/lock/collapse/delete controls.
- Every layer, object, collection and material row has a pencil button that
  opens a rename dialog. The Object properties expose a Collection picker.
- Object tab actions: `New Object`, `Delete`, `Up`, `Down`, `New Collection`,
  `Child` (nest under the active object's collection) and `Del Collection`.
