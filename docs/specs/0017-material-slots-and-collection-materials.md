# 0017: Object material slots and collection Materials roll-up

Status: implemented

Source of behaviour: Blender's Grease Pencil material slots, shared material
data-blocks and collection/object organisation as described in the public
manual. No Blender code, assets or icons are reused.

## Model

- `LayerGroup` (an object) and an ungrouped `Layer` own an ordered
  `materialIds: List<Long>` slot list. Layers inside a group share the group's
  slots; their own `materialIds` are unused.
- Materials stay single project-wide shared data-blocks in
  `Document.materials`. Slots store material ids only, never copies, so an Eye
  material used by several objects is one material and edits once.
- `Document.effectiveMaterialSlots(layer)` returns the object's slots in
  order: valid, distinct explicit slots first, followed by any material used
  by strokes in any of the object's drawings. Used materials therefore never
  disappear from the roll-up.
- `Document.objectLayersOf(layer)` returns the group's layers or the layer
  itself; `Document.objectUsesMaterial(layer, id)` drives removal refusal.
- `Document.materialScope(collectionId)` is a derived roll-up:
  - non-null collection id includes objects in that collection and in every
    nested child collection;
  - null includes objects outside all collections;
  - each object appears once, in layer order, as
    `MaterialSlotObject(id, isGroup, name, collectionName, materialIds)`.
- Deleting a material strips its id from every group/layer slot list. The
  codec persists `materialIds` on groups and layers; on load, missing and
  duplicate slot ids are dropped (empty slots skipped).
- Slot ownership follows object changes: creating a group transfers the
  layer's slots to the group; deleting/ungrouping copies the group's slots to
  each member layer; moving a loose layer into an empty group carries its
  slots into that group.

## Editor state

- `EditorState.materialScope` is `All`, `Uncollected`, or `Collection(id)`;
  `chooseMaterialScope` validates the collection. It resets to `All` for a new
  or loaded project and when the selected collection is deleted.
- `activeMaterialSlots()` and `activeMaterialObjectName()` describe the
  active layer's object. `selectMaterialObject(slotObject)` selects its first
  layer.
- `addActiveMaterialSlot`, `removeActiveMaterialSlot` and
  `moveActiveMaterialSlot` are single undo steps. Adding a duplicate is a
  no-op with a notice; removing a slot whose material is used by strokes is
  refused; reordering a used material writes the effective list into the
  explicit slot list so its place is kept.

## UI

- Materials tab gains a **View** dropdown: All Materials, Uncollected Objects,
  and every collection with nesting indent. The dropdown label shows the
  collection path.
- All Materials keeps the flat shared-material list. Collection/Uncollected
  views show object rows (`GP` for a group, `L` for a loose layer, name, child
  collection name, slot count); tapping an object selects it. Its slots are
  indented `MaterialRow`s with the same global eye, lock and pencil rename
  controls. Selecting a slot selects both the object and its shared material.
- **Slots** section for the active object: Add Slot picker (already present
  materials disabled), slot rows with colour dot, Up/Down and remove controls.
  Slots are only palette ordering; material properties, stroke/fill editing
  and Assign to Selection remain below.

## Not included

- Collections do not own or copy materials; their Materials view is a
  derived roll-up only. Collection order is creation order.
- No drag reorder for slots, no placeholder empty slots, and no bulk cleanup
  of unused global materials beyond dropping stale slot ids on load.
