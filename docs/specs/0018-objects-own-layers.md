# Spec 0018 — Blender-style Objects own Layers, slots and Collection membership

Status: implemented

Source of behaviour: Blender's Object → Layers hierarchy and Outliner, as
described in the public manual and the Sketchy Squirrel tutorial. No Blender
code, assets or icons are reused.

## Model

The scene is `Document.objects`, bottom-to-top:

- `GpObject(id, name, layers, visible, locked, collectionIds, materialIds,
  location, rotation, scale)` is one Grease Pencil object. It owns an ordered
  `layers` list, an ordered list of shared-material slots (`materialIds`) and a
  live object transform (`location` in world units, `rotation` in degrees,
  `scale`). It has its own visibility and lock flags and may belong to
  multiple Outliner Collections. `collapsed` is no longer stored on the object;
  it is UI-only state in `EditorState.collapsedIds`.
- `Layer` owns its strokes, drawing keys, opacity keys, masks, blend mode,
  visibility and lock. A layer belongs to exactly one object. Mask entries may
  reference any other layer in the document (own object or another object).
  It no longer stores group/collection/material-slot fields.
- `LayerCollection` is an Outliner folder that contains objects and nested
  child collections only. It never owns layers, slots or materials. It has no
  `collapsed` field; collapse is UI-only state in `EditorState.collapsedIds`.
- `Document.layers` is a derived flattened view (objects in order, layers in
  order inside each object) so the renderer, timeline, Gallery and drawing
  tools keep working unchanged.
- Objects and layers can be added, removed and reordered; an object keeps at
  least one layer and a document keeps at least one object. The reference
  image import creates a bottom reference object holding one reference layer.
- `Document.collectionChainsOf(obj)`, `collectionsOf(obj)`, `isObjectInCollection`,
  `objectCountInCollection` and `layerCountInCollection` support multi-collection
  membership. `ancestorCollectionsOf(obj)` gathers every ancestor collection
  across all of an object's memberships.
- `isObjectVisible(obj)` / `isLayerVisible(layer)` require the object/layer and
  every ancestor collection to show. `isObjectLocked` / `isLayerLocked` block
  when any ancestor collection locks.
- `Document.materialIdFor(layer, stroke)` resolves `stroke.materialSlot` through
  its owning object's ordered `materialIds`, falling back to slot 0 when the
  slot is missing or out of range. `Document.materialFor(layer, stroke)` returns
  the resolved `Material`, or the document's first material when no slot
  resolves. `objectUsesMaterial(obj, materialId)` reports whether any stroke in
  the object resolves to that material through its slots.

## Object transform

Transforms are **live**: they are applied in rendering and interaction math
instead of being baked into stored stroke points.

- `Document.objectBounds(id)` measures all drawing layers/keys of one object in
  local (un-transformed) space, skipping reference bitmap layers. Used by the
  transform UI as the object's intrinsic reference.
- `Document.objectModelMatrix(obj)` builds the column-major model matrix:
  scale, then rotate around the object origin in degrees, then translate by
  `location`. The renderer applies it per layer, so object location/rotation/
  scale never alter stored stroke points.
- `Document.localToWorld(obj, p)` / `Document.worldToLocal(obj, p)` convert
  between local and world space using the live transform.
- `removeMaterial(materialId)` strips the material from every object's slots
  and remaps strokes that pointed at it. `removeMaterialSlot(objectId, index)`
  removes one ordered slot and remaps the object's strokes so geometry never
  points at a gap.

## Materials and slots

- `Stroke.materialSlot: Int` indexes the owning object's ordered `materialIds`.
  Slot 0 is the first slot; the default object guarantees `materialIds =
  listOf(1L)` so a valid slot always exists.
- The active object's ordered slots are edited directly: `addActiveMaterialSlot`,
  `removeActiveMaterialSlot` (blocks when strokes use the slot; remaps them on
  removal), and `moveActiveMaterialSlot`. The Materials tab shows one shared
  material data-block per row plus the active object's ordered slot rows with
  circular preview dots. The old `MaterialScope`/`MaterialSlotObject` collection
  roll-up is removed — materials are document-global and slots are per-object.
- `activeMaterialSlot()` returns the active material's slot index on the active
  object (or 0 when it is not a slot), so new strokes are created with the
  correct slot.

## Project format and migration

Project codec version is 3. `document.objects` stores each object with nested
`layers`, `visible`, `locked`, `collectionIds`, `materialIds` and the live
transform fields (`locationX/Y`, `rotation`, `scaleX/Y`); materials and
collections remain top-level. Stale/duplicate slot ids are dropped on load.
Collections no longer store `collapsed`; strokes store `materialSlot` instead
of `materialId`.

Version 1 files with global `layers` and optional `layerGroups` migrate on
load:

- each old layer group becomes a `GpObject` owning its member layers in order;
  its visibility, lock, collection and slots move to the object;
- each old loose layer becomes its own one-layer `GpObject`; its old
  visibility, lock, collection and slots move to the object and its layer
  flags reset to defaults;
- empty old groups stay as empty objects at the end so named items do not
  disappear.

Version 2 files store `materialId` directly on strokes; loading converts to
slot 0 (safe default) until the owning object's slots are known.

## Editor state and UI

- `EditorState.activeObjectId` selects the active object; `activeLayer()`
  only returns a layer inside the active object. Layer operations are scoped
  to that object. Loading/undo validates both object and layer references.
- New object creates `Group N` with one `Layer N`; new layer creates `Layer N`
  in the active object. Default names stay `Layer N`, `Group N`,
  `Collection N`, `Material N`; each row has a pencil rename dialog.
- Properties panel gains an **Object** tab with a collection/object/layer
  tree, New Object/Delete/Up/Down, New Collection/Child/Delete Collection,
  visibility/lock, collection picker and object Position/Scale/Rotate/Flip.
- **Layer** tab lists only the active object's layers and its layer
  properties/masks/animation/reference controls. Mask candidates include every
  non-reference layer in the document, labelled with its owning object.
- **Material** tab shows shared materials plus the active object's ordered
  slots. Material rows and slot rows show a small circular preview dot.

## Not included

- Collections are organisation-only (no own transform or materials).
- Object transforms are live (no baked matrix, no pivot handle).
- No shortcut keys — UI uses `CosmosDropdown` / `MenuRow` / property rows.
