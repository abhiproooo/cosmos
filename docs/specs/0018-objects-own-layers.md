# Spec 0018 — Blender-style Objects own Layers, slots and Collection membership

Status: implemented

Source of behaviour: Blender's Object → Layers hierarchy and Outliner, as
described in the public manual and the Sketchy Squirrel tutorial. No Blender
code, assets or icons are reused.

## Model

The scene is `Document.objects`, bottom-to-top:

- `GpObject(id, name, layers, collapsed, visible, locked, collectionId, materialIds)`
  is one Grease Pencil object. It owns an ordered `layers` list and an ordered
  list of shared-material slots (`materialIds`). It has its own visibility,
  lock and collapsed state, and belongs to at most one Collection.
- `Layer` owns its strokes, drawing keys, opacity keys, masks, blend mode,
  visibility and lock. A layer belongs to exactly one object. It no longer
  stores group/collection/material-slot fields.
- `LayerCollection` is an Outliner folder that contains objects and nested
  child collections only. It never owns layers, slots or materials.
- `Document.layers` is a derived flattened view (objects in order, layers in
  order inside each object) so the renderer, timeline, Gallery and drawing
  tools keep working unchanged.
- Objects and layers can be added, removed and reordered; an object keeps at
  least one layer and a document keeps at least one object. The reference
  image import creates a bottom reference object holding one reference layer.
- `Document.collectionOf(obj/layer)`, `collectionChainOf`, `isObjectVisible`,
  `isObjectLocked`, `isLayerVisible` and `isLayerLocked` combine object,
  layer and ancestor-collection flags. `objectCountInCollection` and
  `layerCountInCollection` count objects and their layers.
- `Document.effectiveMaterialSlots(obj/layer)` returns the object's explicit
  valid slots in order followed by any materials used by its strokes.
  `materialScope(collectionId)` rolls objects up by object order, including
  nested child collections; `null` means objects outside every collection.

## Object transform

`Document.objectBounds(id)` measures all drawing layers/keys of one object,
skipping reference bitmap layers. `Document.transformObject(...)` applies
scale/rotation around an origin then translation to every stroke of every
layer and drawing key in that object in one undo step. Editor transforms check
the object's lock (including ancestor collections).

## Project format and migration

Project codec version is 2. `document.objects` stores each object with nested
`layers`, `collapsed`, `visible`, `locked`, `collectionId` and `materialIds`;
materials and collections remain top-level. Stale/duplicate slot ids are
dropped on load.

Version 1 files with global `layers` and optional `layerGroups` migrate on
load:

- each old layer group becomes a `GpObject` owning its member layers in order;
  its visibility, lock, collapse, collection and slots move to the object;
- each old loose layer becomes its own one-layer `GpObject`; its old
  visibility, lock, collection and slots move to the object and its layer
  flags reset to defaults;
- empty old groups stay as empty objects at the end so named items do not
  disappear.

## Editor state and UI

- `EditorState.activeObjectId` selects the active object; `activeLayer()`
  only returns a layer inside the active object. Layer operations are scoped
  to that object. Loading/undo validates both object and layer references.
- New object creates `Group N` with one `Layer N`; new layer creates `Layer N`
  in the active object. Default names stay `Layer N`, `Group N`,
  `Collection N`, `Material N`; each row has a pencil rename dialog.
- Properties panel gains an **Object** tab with a collection/object/layer
  tree, New Object/Delete/Up/Down, New Collection/Child/Delete Collection,
  visibility/lock, collection picker and object Position/Size/Rotate/Flip.
- **Layer** tab lists only the active object's layers and its layer
  properties/masks/animation/reference controls.
- **Material** tab keeps shared materials, the collection roll-up with object
  rows (`GP`) and the active object's ordered slots. Material rows and slot
  rows show a small circular preview dot.

## Not included

- Collections are organisation-only (no own transform or materials).
- Object transforms bake into stored strokes (no live matrix/pivot handle);
  rotation is 90° steps and reference bitmaps keep their own placement.
