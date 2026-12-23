# 0017: Object material slots and collection Materials roll-up

Status: implemented; updated for object-first model in [0018](0018-objects-own-layers.md)

Source of behaviour: Blender's Grease Pencil material slots, shared material
data-blocks and collection/object organisation as described in the public
manual. No Blender code, assets or icons are reused.

## Model

- Each `GpObject` owns an ordered `materialIds: List<Long>` slot list. All
  layers in the object share those slots; layers no longer store slots.
- Materials stay single project-wide shared data-blocks in
  `Document.materials`. Slots store material ids only, never copies, so an Eye
  material used by several objects is one material and edits once.
- `Document.effectiveMaterialSlots(obj/layer)` returns the object's slots in
  order: valid, distinct explicit slots first, followed by any material used
  by strokes in any of the object's drawings. Used materials therefore never
  disappear from the roll-up.
- `Document.objectLayersOf(layer)` returns the owning object's layers;
  `Document.objectUsesMaterial(obj/layer, id)` drives removal refusal.
- `Document.materialScope(collectionId)` is a derived roll-up:
  - non-null collection id includes objects in that collection and in every
    nested child collection;
  - null includes objects outside all collections;
  - each object appears once, in object order, as
    `MaterialSlotObject(id, name, collectionName, materialIds)`.
- Deleting a material strips its id from every object's slot list. The codec
  persists `materialIds` on objects; on load, missing and duplicate slot ids
  are dropped (empty slots skipped). Version 1 layer/group slots migrate onto
  the resulting objects.
- Slot ownership stays with the object; layers inherit it through their
  owning object.

## Editor state

- `EditorState.materialScope` is `All`, `Uncollected`, or `Collection(id)`;
  `chooseMaterialScope` validates the collection. It resets to `All` for a new
  or loaded project and when the selected collection is deleted.
- `activeMaterialSlots()` and `activeMaterialObjectName()` describe the
  active object. `selectMaterialObject(slotObject)` selects that object and
  its top layer.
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
