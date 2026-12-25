0. Role & Context
You are extending the Materials tool of Cosmos, a Blender-inspired 2D drawing app (Kotlin, Jetpack Compose UI, GLES renderer). The existing materials system is already documented (data model in core/Material.kt, slots in Document.kt/EditorState.kt, render rules in core/Stroke.kt, renderer in render-gles/CanvasRenderer.kt, UI in DatablockHeader, MaterialPopup, MaterialRow, MaterialSlotRow, MaterialTab, Gallery.kt). Read that spec first; this prompt assumes it.

Your job has two parts:

1. Correct inconsistencies, gaps, and latent bugs in the current material design.
2. Add the missing features listed in Section B, implemented to production quality with the same architectural philosophy: materials are shared document-level data-blocks; strokes hold only a slot index; one edit updates every consumer; renderer, preview, onion skin, mask, and Gallery agree via shared predicates.

Follow all existing conventions: undo via mutate, live edits via snapshot + endColorEdit, user-facing notice(...) strings, Blender.* theme tokens, 1-line ellipsized labels, icon toggles with Glyph.*.

---

A. Corrections (fix these before adding features)

A1. setActiveMaterial must not bypass the mutation pipeline silently

Problem: setActiveMaterial(id) mutates document directly (appends slot, clears redo stack, bumps revision) and is deliberately non-undoable. But when it appends a slot to the active object, that is a real document mutation that silently loses redo and is not recorded.

Fix:

· Split into two paths:
  · selectMaterial(id) — pure selection change. No document mutation. Clears redo stack (selection invalidates redo), bumps revision, no undo entry.
  · ensureSlotOnActiveObject(id) — if the active object lacks id in materialIds, append it inside mutate (undoable), with notice "Added ${material.name} to ${object.name}". Call this only when the user actively assigns/uses a material on that object (e.g., from "Add Slot", or when a new stroke is about to be created — see A2).
· setActiveMaterial(id) = selectMaterial(id) then, if the active object lacks the slot and the caller is an assignment action, ensureSlotOnActiveObject(id).
· Update the undo table in the spec accordingly (selection = no; slot append = yes).

A2. New strokes can resolve to a material not in the active object's slots

Problem: strokeSettings() and stroke-creation sites use activeMaterialSlot(), which coerceAtLeast(0)s a missing slot to 0. So if activeMaterialId points at a material the active object doesn't own, new strokes silently get slot 0's material, not the active material — violating "new strokes use the active material."

Fix:

· Introduce EditorState.prepareActiveMaterialForNewStroke(): Int that:
  1. Resolves activeMaterialId.
  2. If the active object's materialIds does not contain it, appends it via ensureSlotOnActiveObject (undoable) before the stroke is created.
  3. Returns the resulting slot index.
· Every stroke-creation site in Section 10 of the original spec (commitFreehand, brush preview, shape box/circle/line, polyline, curve primitive, fillAt, createFillLoop) must call this instead of activeMaterialSlot().
· activeMaterialSlot() remains for UI display only and must return -1 (not 0) when the active material is absent from the active object; callers must handle -1 explicitly. Remove the silent coerceAtLeast(0).

A3. activeMaterialSlot() fallback is wrong for rendering/UI truth

Problem: coerceAtLeast(0) hides a missing slot, so "which slot is selected" and "which material do new strokes get" can disagree with the dropdown label.

Fix: As in A2, return -1 when absent. MaterialTab slot list highlights nothing (or shows an "Add to object" affordance) when -1. DatablockHeader material button still shows activeMaterial().name.

A4. Slot-removal remap is under-specified for materialSlot == 0

Problem: "slot == removedIndex → slot 0 (or removedIndex-1)" is ambiguous when removedIndex == 0: there is no removedIndex-1, and remapping to 0 points at the new slot 0 (a different material).

Fix: Define exact remap:

· slot == removedIndex → 0 (documented as "nearest surviving slot"; when removing slot 0, strokes move to the new slot 0 and the user is warned via notice "Strokes using ${removed.name} were reassigned to ${newSlot0.name}").
· slot > removedIndex → slot - 1.
· slot < removedIndex → unchanged.
· If the object has no slots left after removal (last slot removed), every stroke that referenced it is set to 0 and resolution falls back to document.materials.firstOrNull(); notice warns the user. Better: refuse removing the last slot of an object that has strokes ("Cannot remove the last slot — strokes would lose their material. Reassign them first.").

A5. removeMaterial vs removeMaterialSlot duplication

Problem: Two removal paths both remap; the interaction when a material is deleted while it is also a slot on many objects is described loosely.

Fix: Specify Document.removeMaterial(id) as the single source of truth:

1. For every object, for every index i where materialIds[i] == id, remove that slot and remap strokes with the A4 rule. (Handle multiple occurrences — slots should be distinct(), so at most one per object; assert this invariant.)
2. Remove the material from document.materials.
3. If it was activeMaterialId, set active to materials.firstOrNull().
4. If any object would end with zero slots but has strokes, still allow material deletion (document must keep ≥1 material) but re-add the fallback material to those objects' slots first, or explicitly document that their strokes fall back to materials.firstOrNull(). Choose: re-add materials.firstOrNull() (after removal) to affected objects' slots at index 0 so objects never have zero slots while holding strokes.

A6. objectUsesMaterial must be slot-aware and recursive over all layers

Problem: Statement says "any stroke in the object resolves to that material," but resolution goes through materialFor(layer, stroke) → slot → material, with fallback to materials.firstOrNull() when slots are empty. The fallback means an object with no slots "uses" materials.firstOrNull().

Fix: Define objectUsesMaterial(obj, materialId):

· For every layer of obj, for every stroke: resolve via the same materialIdFor chain used by materialFor; if resolved id == materialId or (resolution fell back and materialId == materials.firstOrNull()?.id), return true.
· Use this consistently to block removeMaterialSlot and to warn on removeMaterial (notice "${material.name} is used by N stroke(s) in M object(s) — deleting will reassign them").

A7. Cache key (geometryHash) must include every material-driven field

Problem: Spec lists "stroke.closed, points, width, colour, material.lineType, etc." — "etc." hides bugs.

Fix: geometryHash must include, at minimum: stroke.closed, stroke.fillOnly, stroke.outlineOnly, stroke.materialSlot and the resolved material's strokeColorArgb, fillColorArgb, strokeEnabled, fillEnabled, lineType, visible (or exclude invisible strokes), stroke.mode (StrokeMode), holes, stroke.settings.{width, opacity, roughness, bleed}, minPressureScale, layer fillOpacity/lineOpacity. Add a unit test that mutates each field and asserts hash changes.

A8. Locked-material guards are scattered; centralize

Problem: A list of operations "refuse to touch strokes whose resolved material is locked," but the guard is repeated ad hoc.

Fix: Add Document.guardMaterialUnlocked(layer, strokes): GuardResult (or Throwable/sealed result) returning the first locked material name; every mutating op calls it and shows the notice. Also guard assignActiveMaterialToSelected (assigning away from a locked material is blocked; assigning to a locked material is allowed — define this and test it). Document the exact allow/deny matrix in KDoc.

A9. updateActiveMaterialColor snapshot semantics

Problem: "Snapshots the document on first change, applies immediately each drag, and endColorEdit() commits the whole drag as a single undo step." Needs exact contract for cancellation and for switching materials mid-drag.

Fix: Specify:

· beginColorEdit() captures document.snapshot() lazily on the first updateActiveMaterialColor call.
· Each call applies the field change to the live document and bumps revision (no undo push).
· endColorEdit() pushes one undo entry if the snapshot differs from current; otherwise discards. Clears snapshot.
· Switching activeMaterialId, closing the popup, or losing pointer focus must call endColorEdit() (commit, not cancel).
· Provide cancelColorEdit() to restore the snapshot (used on back-button dismissal).
· Unit test: drag 50 steps → exactly one undo entry; undo restores pre-drag colours.

A10. renameMaterial validation

Problem: Trims to 64 chars, refuses empty/no-op. Missing: duplicate names, control chars, whitespace-only.

Fix: Trim; collapse internal whitespace; strip control chars; refuse empty/whitespace-only ("Name cannot be empty"); refuse duplicate (case-insensitive) within document.materials ("A material named X already exists"); truncate to 64 chars with notice; no-op if unchanged.

A11. Default materials' name localization / stability

Problem: Defaults are seeded by id 1–4 with fixed names. If a loaded project has a material named "Solid Stroke" with a different id, rename/duplicate logic must not assume id↔name.

Fix: Never key on names; only on id. nextMaterialId on load = max(existing ids) + 1 (already stated) — add assertion that no loaded id < 1 or duplicates. Document that default seeds are only for newDocument().

A12. drawsFill/drawsOutline predicate completeness

Problem: drawsFill requires closed || fillOnly and mode != STROKE; drawsOutline requires !fillOnly and mode != FILL. Missing: material.visible is checked outside the predicate in the renderer/Gallery, so callers can forget.

Fix: Fold material.visible into both predicates (or add materialDrawsAnything(material)); update renderer, preview, onion skin, masks, Gallery to rely on the single source. Add a truth-table unit test over the Cartesian product of {visible, strokeEnabled, fillEnabled} × {closed, fillOnly, outlineOnly} × {STROKE, FILL, BOTH}.

A13. lineType rendering contract missing

Problem: LINE | DOTS | SQUARES affects geometryHash but the render rules for DOTS/SQUARES (spacing, size, width interpretation, interaction with roughness/bleed) are undocumented.

Fix: Document and implement:

· LINE: current stroked polyline; roughness/bleed apply.
· DOTS: place circular dots along the path at spacing = max(width * 1.5, 2px world), radius = width / 2; roughness jitters spacing ±roughness*width; bleed expands radius. Ignore lineOpacity scaling? No — same alpha.
· SQUARES: axis-aligned (or path-tangent-rotated — choose one and document) squares of side width, spacing width * 1.4; same roughness/bleed rules.
· DOTS/SQUARES only affect outline; fill unaffected.
· Preview mesh uses same generator.

A14. Gallery/live preview must use the same slot resolution as renderer

Fix: Extract fun resolveMaterial(document, object, stroke): Material? and fun resolveStrokeStyle(document, object, stroke, layer): StrokeStyle into core/ and call from renderer, preview, onion skin, mask, Gallery. Delete duplicate resolution code. Add a test that Gallery and renderer produce identical resolved colours for a fixture document.

A15. Slot invariant: materialIds distinct & valid

Fix: Enforce materialIds.filter { document.material(it) != null }.distinct() on every write path (addActiveMaterialSlot, removeMaterial, load, undo/redo apply). On load, silently drop invalid/duplicate slots and remap strokes (notice once).

---

B. Missing Features to Add

Implement each with the same undo/notice/theme conventions. Each feature gets: data-model delta (if any), EditorState API, render behavior, UI surface, and acceptance test.

B1. Material blending mode

· enum class MaterialBlend { NORMAL, MULTIPLY, SCREEN, OVERLAY, ERASE } on Material (default NORMAL).
· Renderer: fill and outline passes use blend state per material; ERASE uses destination-out.
· Cache key includes blend.
· UI: dropdown in MaterialTab → Stroke/Fill or a new "Blend" row; also in MaterialPopup advanced section.
· Undo: field edit via updateActiveMaterial.
· Test: two overlapping fills with MULTIPLY composite as expected (pixel test).

B2. Material opacity (separate from brush strength)

· Material.fillAlpha: Float = 1f, Material.strokeAlpha: Float = 1f in [0,1].
· Effective alpha = existing layerAlpha * layer.{fill,line}Opacity * stroke.settings.opacity * material.{fill,stroke}Alpha. Document precedence.
· UI: sliders in MaterialTab Stroke/Fill sections; live edit via updateActiveMaterialColor-style drag with endColorEdit.
· Cache key includes alphas.
· Test: alpha clamping and multiplication.

B3. Line type parameters

· Material.lineTypeParams: LineTypeParams with dotSize, spacing, squareRotation (degrees), defaults per line type.
· UI: shown only when lineType != LINE; sliders + live edit.
· Renderer + preview honor them; cache key includes.
· Test: parameter change rebuilds mesh; values clamp to sane ranges.

B4. Material groups / folders (asset-style organization)

· MaterialGroup(id, name) document-level; Material.groupId: Long?.
· MaterialPopup and MaterialTab render collapsible groups; "Ungrouped" first; drag-or-menu move between groups; create/rename/delete group.
· Deleting a group ungroups its materials (undoable).
· moveMaterial reorders within group; cross-group move via menu.
· Undo for all group ops; notices.
· Test: group delete ungroups; reorder stays within group.

B5. Material tags & search

· Material.tags: Set<String> (lowercased, trimmed, ≤16 chars, ≤8 tags).
· Search field in MaterialPopup and MaterialTab filters by name/tags (case-insensitive substring); empty state "No materials match".
· Tag editor in rename dialog or a small tag row in MaterialRow (overflow hidden).
· Undo for tag edits.
· Test: filter matches tags; tag normalization.

B6. Material library import/export (Blender .blend-style, but Cosmos-native .cosmat JSON)

· MaterialLibraryIO.export(materials, groups, file): Result writes JSON (schemaVersion, materials, groups, nextMaterialId not exported).
· import(file, mode = APPEND | REPLACE | MERGE_BY_NAME): ImportResult with conflict resolution; new ids assigned on append; slots on objects untouched (materials are document-level; import only adds to document.materials/groups, then user assigns via slots).
· UI: MaterialPopup overflow menu → "Import Materials…" / "Export Materials…"; SAF file picker; notices with counts.
· Undo: import is one mutate (single undo step); export no-op.
· Test: round-trip equality; id collision avoidance; merge-by-name updates fields.

B7. Material presets (built-in starter palette)

· Ship a read-only preset library (clean-room colours): Metal, Wood, Paper, Ink, Neon, Watercolor — each a Material template.
· addMaterialFromPreset(preset): creates material (new id) + appends slot in one mutate; notice "Added ${name} preset".
· UI: "New ▾" split button in MaterialPopup / MaterialTab → presets submenu.
· Test: preset adds slot; undo removes both.

B8. Per-slot overrides (optional, Blender "object-linked" slot style)

· GpObject.slotOverrides: Map<Int, MaterialOverride> where override can pin visible=false, locked=true, or blend for this object only without changing the shared datablock.
· Resolution: shared material → apply override at slot index before predicates/renderer.
· UI: context menu on MaterialSlotRow → "Override for this object…" (visibility/lock/blend); badge on slot row when overridden; "Clear override".
· Undo for override edits.
· Renderer/Gallery use resolved override; cache key includes override.
· Test: override hides on one object only; shared visibility unaffected.

B9. Material usage inspector

· In MaterialTab, per material row: usage count (strokes and objects). Click → dialog listing objects/layers with counts, and "Select strokes using this material" (switches to Edit Mode with selection) and "Reassign to…" (dropdown of other materials) — both undoable.
· Document.materialUsage(id): UsageReport.
· Test: counts match fixture; reassign remaps slots correctly (may add slot if target not present).

B10. Assign material to selected strokes via drag-and-drop

· Drag a MaterialRow or MaterialSlotRow onto the canvas → assign to selected strokes (or the point-edited stroke) on active layer; refuses locked layers/reference layers/locked materials.
· Uses assignActiveMaterialToSelected logic generalized to assignMaterialToSelected(materialId).
· Notice "Assigned X to N stroke(s)"; one undo step.
· Test: drag assigns; locked guards.

B11. Material-aware fill tool behavior

· fillAt / createFillLoop currently refuse if material.locked; extend: if fillEnabled == false, refuse with notice "Enable fill on ${material.name} first" (or auto-enable? Choose refuse + notice, documented).
· If active material has strokeEnabled=false && fillEnabled=false, refuse any new stroke with "${material.name} draws nothing — enable stroke or fill".
· Test: both refusals.

B12. Eyedropper for materials

· Tool (or Alt-click in canvas) samples the resolved material under cursor and calls selectMaterial(id); if the sampled material isn't on the active object, ensureSlotOnActiveObject (undoable) + notice.
· Works in stroke select mode; respects visibility (skips invisible materials unless Alt held).
· Test: sample picks topmost visible stroke's material.

B13. Material rename inline in MaterialRow

· Double-click name → inline BasicTextField with the same validation as renameMaterial; Enter commits, Esc cancels; one undo.
· Keep pencil icon → RenameDialog as fallback (accessibility).
· Test: Enter commits, Esc restores.

B14. Undo/redo for slot reorder + multi-select slot operations

· moveActiveMaterialSlot already undoable; add multi-select in MaterialTab slots (checkbox or long-press) with bulk "Remove selected" (guarded), "Move up/down", "Assign to selection".
· Each bulk op = one undo step; notices.
· Test: bulk remove refuses if any in use; bulk assign one undo.

B15. Material change history / "recently used"

· Per-document (not persisted? persist in project file) recentMaterialIds: List<Long> capped at 8; updated on selectMaterial.
· MaterialPopup shows "Recent" section on top.
· No undo (selection metadata); persisted in project JSON.
· Test: recents update and cap; load restores.

B16. Accessibility & tooltips

· Every icon toggle (Glyph.BRUSH, FILL, EYE, LOCK, EDIT, up/down) has contentDescription and tooltip; MaterialRow exposes selected state semantics; color swatches have contentDescription = "${name} stroke/fill colour".
· Keyboard: Tab order through MaterialPopup; Enter selects; Space toggles visible; L toggles lock; arrow keys move selection.
· Test: semantics assertions.

B17. Performance: material edit batching

· When a material field changes and N strokes use it across layers, rebuild only affected meshes: index materialId → Set<GeometryKey> maintained by Document; on material edit, invalidate those keys only.
· Add Document.materialMeshInvalidation(materialId): Set<GeometryKey>; renderer consumes.
· Benchmark test: 10k strokes, edit one material → only its meshes rebuild.

B18. Material export to glTF-compatible color metadata (optional, light)

· When exporting project to a format with color metadata, map strokeColorArgb/fillColorArgb/alphas to base colour; document unsupported fields (lineType, blend) as extensions or ignored.
· Test: export includes colors; unsupported fields reported in export log.

---

C. Required Contracts & Files

C1. core/Material.kt additions

enum class MaterialBlend { NORMAL, MULTIPLY, SCREEN, OVERLAY, ERASE }
data class LineTypeParams(val dotSize: Float = 1f, val spacing: Float = 1.5f, val squareRotationDeg: Float = 0f)
data class Material(
    val id: Long, val name: String,
    val strokeColorArgb: Int, val fillColorArgb: Int,
    val strokeEnabled: Boolean = true, val fillEnabled: Boolean = false,
    val lineType: LineType = LineType.LINE,
    val lineTypeParams: LineTypeParams = LineTypeParams(),
    val visible: Boolean = true, val locked: Boolean = false,
    val blend: MaterialBlend = MaterialBlend.NORMAL,
    val strokeAlpha: Float = 1f, val fillAlpha: Float = 1f,
    val groupId: Long? = null,
    val tags: Set<String> = emptySet(),
)
data class MaterialGroup(val id: Long, val name: String)

Add Material.copyWith helpers; keep id/name validation in one place.

C2. core/MaterialResolution.kt (new)
fun resolveMaterial(document: Document, obj: GpObject, stroke: Stroke): Material?
fun resolveStrokeStyle(document: Document, obj: GpObject, stroke: Stroke, layer: Layer): StrokeStyle
fun drawsFill(material: Material?, stroke: Stroke, mode: StrokeMode): Boolean
fun drawsOutline(material: Material?, stroke: Stroke, mode: StrokeMode): Boolean
fun materialDrawsAnything(material: Material?, stroke: Stroke, mode: StrokeMode): Boolean

All renderer/preview/onion/mask/Gallery call these only.

C3. Document.kt API (complete list)

· material(id): Material?, materials: List<Material>, materialGroups: List<MaterialGroup>
· materialFor(layer, stroke): Material? (delegates to resolveMaterial)
· materialIdFor(layer, stroke): Long?
· objectUsesMaterial(obj, materialId): Boolean (A6 semantics)
· materialLocked(stroke): Boolean
· materialUsage(id): UsageReport
· updateMaterial(id, block): Boolean
· removeMaterial(id): RemoveResult (A5 semantics)
· addMaterial(copyFrom: Material?): Material
· moveMaterial(id, delta): Boolean
· renameMaterial(id, name): RenameResult
· addMaterialGroup(name): MaterialGroup, renameMaterialGroup, deleteMaterialGroup
· setMaterialGroup(materialId, groupId?)
· setMaterialTags(materialId, tags)
· materialMeshInvalidation(materialId): Set<GeometryKey>
· guardMaterialUnlocked(layer, strokes): GuardResult
· objectSlotInvariant(obj) (A15)

C4. EditorState.kt API (complete list)

· Selection: selectMaterial(id), cycleMaterial(delta), activeMaterialId, activeMaterial(), activeMaterialSlot(): Int (-1 if absent)
· Slot ensure: ensureSlotOnActiveObject(id), prepareActiveMaterialForNewStroke(): Int
· Edit: updateActiveMaterial(block), beginColorEdit(), updateActiveMaterialColor(block), endColorEdit(), cancelColorEdit()
· CRUD: addMaterial(), addMaterialFromPreset(preset), removeActiveMaterial(), moveMaterial(delta), renameMaterial(id, name)
· Slots: addActiveMaterialSlot(id), removeActiveMaterialSlot(id), moveActiveMaterialSlot(id, delta), bulk variants
· Assign: assignActiveMaterialToSelected(), assignMaterialToSelected(id)
· Groups/tags: addMaterialGroup(name), renameMaterialGroup, deleteMaterialGroup, setMaterialGroup, setMaterialTags
· Library: importMaterials(file, mode), exportMaterials(file)
· Overrides: setSlotOverride(objId, slotIndex, override?), clearSlotOverride
· Inspector: materialUsage(id), selectStrokesUsingMaterial(id), reassignStrokesUsingMaterial(id, targetId)
· Eyedropper: sampleMaterialAt(worldPos): Material?
· Recents: recentMaterialIds, recordRecentMaterial(id)

C5. Renderer contract

· Single StrokeStyle struct consumed by committed strokes, preview, onion, mask.
· Blend state per material.
· geometryHash per A7 (+ blend, alphas, lineTypeParams, override).
· Invalidation via materialMeshInvalidation.

C6. UI contract (all surfaces)

· DatablockHeader: material button, Stroke/Fill/Visibility toggles (now also show lock badge if active material locked), brush size.
· MaterialPopup: Recents, groups (collapsible), search, rows with select/visible/lock/rename/up-down, footer (Stroke Color, Fill Color, New ▾ [blank/preset/duplicate], Delete, count badge, overflow Import/Export).
· MaterialTab: Materials list header (New ▾ / Delete / Up / Down / Search / Group filter), rows with usage count badge + context menu (Reassign, Select strokes, Override…, Move to group, Edit tags), info text, Slots section with multi-select + Add Slot dropdown + override badge, Assign to Selection, Stroke section (toggle, Line Type + params, color, alpha, blend), Fill section (toggle, color, alpha, blend), tags editor, rename dialog.
· MaterialRow: selected tint, swatch, name (inline edit), usage badge, visible, lock, rename, drag handle (for DnD assign), context menu.
· MaterialSlotRow: 25.dp, selected tint, swatch, name, up/down (disabled at edges), remove, override badge, context menu.
· All controls have semantics/tooltips (B16).

---

D. Acceptance Criteria (definition of done)

1. No silent fallbacks: activeMaterialSlot() returns -1 when absent; new strokes always resolve to the active material (A2 test).
2. Undo table updated and every entry has a unit test; live colour drag = one undo; selection = zero.
3. Slot remap matrix (A4) covered by parameterized tests for remove index 0 / middle / last, on objects with 1..N slots, with and without strokes.
4. Shared predicates truth table (A12) passes over full Cartesian product; renderer/preview/onion/mask/Gallery each have a test asserting they call the shared predicate (or a spy).
5. geometryHash field-coverage test (A7): mutate each field → hash changes.
6. Material resolution parity test (A14): Gallery thumbnail colour == renderer output colour for a fixture with slots, fallback, invisible, overrides.
7. All B-features implemented with UI, undo, notice, and tests listed in each section.
8. Lock matrix documented and tested: which ops refuse on locked material (erase, trim, carve, weld, merge-by-distance, point edit, interpolate, fillAt, createFillLoop, assign-away, slot remove in use, drag-assign).
9. Import/export round-trip equality (B6) and id-collision tests.
10. Performance: 10k-stroke edit-one-material benchmark rebuilds only affected meshes (B17).
11. Accessibility: semantics tests pass; keyboard flow through MaterialPopup works.
12. No regressions: existing default materials, nextMaterialId=5L seed, and Gallery count string unchanged for a new document.

---

E. Deliverables

· Patch set touching: core/Material.kt, core/MaterialResolution.kt (new), core/Document.kt, core/Stroke.kt, EditorState.kt, render-gles/CanvasRenderer.kt, Gallery.kt, ui/DatablockHeader.kt, ui/MaterialPopup.kt, ui/MaterialRow.kt, ui/MaterialSlotRow.kt, ui/PropertiesPanel.kt (MaterialTab), plus new io/MaterialLibraryIO.kt, core/MaterialPresets.kt, core/MaterialUsage.kt.
· Unit test files for every contract in Section D.
· A short MATERIALS.md update documenting: data model, resolution chain, predicates, undo table, lock matrix, line-type rendering, blend modes, override semantics, library format schema v1.
· A migration note: project file schema bump for new Material fields (defaults for missing fields; nextMaterialId preserved; invalid slots dropped per A15).

---

F. Remaining Work (not yet implemented)

The following items from Sections A and B have data-model / EditorState foundations in place but are missing renderer integration, UI surfaces, or acceptance tests. They are tracked here so nothing is lost.

Blender 5.3 Material Properties alignment (latest manual):
- `Material.showInOnion` (Show/Hide in Ghosts) and `Material.passIndex` (Settings → Pass Index) are persisted in the project codec and wired into onion-skin rendering / the Material tab.
- The Material tab is always rendered, even with zero materials, with Blender-style Materials, Material Slots (ghost / eye / lock, Specials, isolate), Surface (Stroke / Fill headers with enable checkboxes), Settings and Preview. `New` creates a shared data-block and adds it to the active object's slots; drawing on an empty document also creates the first material on demand.
- `MaterialTab` Surface supports Line Type Line/Dots/Squares, dot size, spacing, square rotation, Base Color and per-material opacity; Settings supports Pass Index.
- `LineTypeParams` now drives `StampTessellator` (spacing, dot size, square rotation), and `ProjectCodec` round-trips `lineTypeParams`, `showInOnion`, `blend`, `strokeAlpha`, `fillAlpha`, `passIndex`, `groupId` and `tags`.

Partially done A-corrections:
- B11 fill guards: `requireFillEnabled()` and `requireMaterialDrawsAnything()` exist but are NOT yet wired into `fillAt` / `createFillLoop` call sites.

B-features NOT yet implemented (data model + EditorState API exist where noted; renderer/UI/tests missing):

| Feature | Data model | EditorState API | Renderer | UI | Tests |
|---------|-----------|-----------------|----------|----|-------|
| B1 Material blending mode | ✅ `MaterialBlend`, `blend` field | N/A (field edit via `updateActiveMaterial`) | ❌ per-material blend state / ERASE destination-out | ❌ Blend dropdown in MaterialTab / MaterialPopup | ❌ pixel composite test |
| B2 Material opacity | ✅ `strokeAlpha`, `fillAlpha` | N/A (field edit via `updateActiveMaterialColor`) | ✅ effective alpha packed by `resolveStrokeStyle` | ✅ opacity fields in MaterialTab Stroke/Fill sections | ✅ alpha packing / clamping test |
| B3 Line type parameters | ✅ `LineTypeParams` | N/A (field edit via `updateActiveMaterial`) | ✅ DOTS/SQUARES spacing/dotSize/squareRotation honored in `StampTessellator` | ✅ params shown only when `lineType != LINE` | ✅ parameter / clamp / codec tests |
| B4 Material groups/folders | ✅ `MaterialGroup`, `groupId` | ✅ add/rename/delete/setMaterialGroup | ❌ N/A | ❌ collapsible groups in MaterialPopup/MaterialTab | ❌ group-delete ungroups test |
| B5 Material tags & search | ✅ `tags: Set<String>` | ✅ `setMaterialTags` | ❌ N/A | ❌ search field in MaterialPopup/MaterialTab | ❌ tag normalization test |
| B6 Library import/export | ❌ `MaterialLibraryIO` not created | ❌ `importMaterials`/`exportMaterials` | ❌ N/A | ❌ SAF file picker + Import/Export overflow menu | ❌ round-trip / id-collision tests |
| B7 Material presets | ❌ `MaterialPresets` not created | ✅ `addMaterialFromPreset` | ❌ N/A | ❌ "New ▾" split button with presets submenu | ❌ preset-add-slot / undo test |
| B8 Per-slot overrides | ✅ `MaterialOverride`, `slotOverrides` | ✅ `setSlotOverride`/`clearSlotOverride` | ❌ override applied in `resolveStrokeStyle`; cache key | ❌ context menu on MaterialSlotRow + override badge | ❌ per-object override test |
| B9 Usage inspector | ✅ `MaterialUsage` | ✅ `materialUsage`/`selectStrokesUsingMaterial`/`reassignStrokesUsingMaterial` | ❌ N/A | ❌ usage-count badge + context menu dialog | ❊ counts-match-fixture test |
| B10 Drag-and-drop assign | N/A | ✅ `assignMaterialToSelected` | ❌ N/A | ❌ canvas drag target + drag handle on rows | ❊ drag-assign / locked-guard tests |
| B11 Fill tool guards | N/A | ✅ `requireFillEnabled`/`requireMaterialDrawsAnything` | ❌ N/A | ❌ N/A | ❊ refusal-notice tests |
| B12 Material eyedropper | N/A | ✅ `sampleMaterialAt` | ❌ N/A | ❌ canvas Alt-click / stroke-select-mode sampling | ❊ topmost-visible-sample test |
| B13 Inline rename | N/A | N/A (uses `renameMaterial`) | ❌ N/A | ❊ pencil icon → RenameDialog done; inline BasicTextField missing | ❊ Enter-commits / Esc-restores test |
| B14 Multi-select slot ops | N/A | N/A (single-slot ops done) | ❌ N/A | ❊ bulk remove/move/assign in MaterialTab slots | ❊ bulk-remove-refused test |
| B15 Recently used | ✅ `recentMaterialIds` | ✅ `recordRecentMaterial` | ❌ N/A | ❊ "Recent" section in MaterialPopup | ❊ recents-cap / load-restores test |
| B16 Accessibility | N/A | N/A | ❌ N/A | ❊ contentDescription/tooltips on all icon toggles | ❊ semantics / keyboard tests |
| B17 Performance batching | ✅ `materialMeshInvalidation` | N/A | ❌ renderer does not consume invalidation set | N/A | ❊ 10k-stroke benchmark test |
| B18 glTF color metadata | ❌ not created | N/A | ❌ N/A | ❊ export-log for unsupported fields | ❊ export-includes-colors test |

Key: ✅ done / ❊ partial / ❌ not done.

No shortcut keys were added anywhere; all material interactions go through `CosmosDropdown` / `MenuRow` / property rows per project policy.## F. Blender 5.3 Material/Fill parity update

The earlier Section F table is superseded by this implementation note.

Implemented and tested:

- Per-slot overrides (`MaterialOverride`: visible, locked, blend,
  showInOnion) applied by `resolveStrokeStyle`/`resolveMaterial` for renderer,
  live preview, onion skins, mask content and Gallery; shared Material data is
  never mutated by slot-row eye/lock/ghost or Specials actions. Material
  Slots UI exposes ghost/eye/lock, Slot Blend, isolate lock/visibility,
  Specials (Show All, Hide Others, Lock All, Unlock All, Lock Unselected,
  Lock Unused, Copy Material to Selected, Copy All Materials to Selected,
  Remove Unused Slots) and multi-object selection via Outliner checkboxes.
  `Document.translateStrokesAt`/guards resolve override-aware lock state.
- Codec persistence for slot overrides, fill guides and every Blender 5.3
  Material field; old projects load through existing defaults/migration.
- Material Stroke: Line Type (Line/Dots/Squares), Placement
  (Count/Radius/Density), Alignment (Path/Object/Fixed), Style
  (Solid/Texture), Image/Blend/UV Factor, Base Color, Opacity, Blend,
  Holdout, Self Overlap, Randomize (Size, Strength, Rotation, Hue,
  Saturation, Value, Noise Scale).
- Material Fill: Style (Solid/Gradient/Texture), Gradient Type
  (Linear/Radial), Base Color, Color Ramp with Add/Flip, Image, Blend,
  Opacity, Holdout, Mapping (Location X/Y, Rotation, Scale X/Y), Clip
  Image Texture. Gradient colours are baked per vertex; Texture styles are
  sampled in the GLES shader (Fill world-space mapping; Stroke path UV with
  UV Factor and tiled V; base/texture color mix via Blend; Image alpha and
  Clip discard). Textures use sampler unit 1 so masks on unit 0 are untouched
  and are cached by path.
- Material Settings: Pass Index.
- Renderer: per-material blend / Holdout ERASE layered over layer blend and
  restored after each pass; cache hashes include resolved colours, blend,
  alphas, gradient/mapping, texture path/blend/clip/UV, line placement and
  randomize fields; onion/mask use shared resolved style and showInOnion.
- Fill tool: all Blender 5.3 settings in `FillToolSettings` and Tool tab;
  direction Normal/Inverted; Delaunay/Pixel solver; drag across regions
  produces multi-seed fills merged without internal borders; tap fill;
  Fill Guides persisted and auto-removable; boundary All/Strokes/Edit Lines;
  layers Visible/Active/Above/Below/All Above/All Below; ignore transparent
  threshold; limit to viewport; gap Radius/Extend with detection factor,
  visual aids and strokes collision; dilate/contract/thickness/simplify;
  auto-create material when zero; fill-enabled guard.
- Tests: `Blender53ParityTest` plus the full core JUnit suite cover overrides,
  codec round-trips of all new fields, gradient math/tessellation, Delaunay,
  multi-seed merge, inverted fill, gap modes, dilation/contraction/simplify
  and stamp placement/alignment/randomize.

Still deliberately unimplemented from the wider Section B backlog (outside
this Blender 5.3 parity pass): material library import/export, preset palette,
usage inspector dialog, drag-and-drop assignment, inline rename, recents UI,
performance invalidation batching and glTF export metadata.

No shortcut keys were added anywhere; all material and fill interactions use
`CosmosDropdown` / `MenuRow` / property rows per project policy.
