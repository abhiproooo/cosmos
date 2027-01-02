# Tutorial tracker - Sketchy Squirrel "Blender Grease Pencil Head-Turn"

Source: the YouTube series, followed in order. All four parts are tracked here:

- Video 1: "Blender Grease Pencil Head-Turn Part 1: Drawing" (https://youtu.be/tgy2j3yy9B4, 11:42)
- Video 2: "Blender Grease Pencil Head-Turn Part 2: Rigging" (https://youtu.be/dXLs5lVX0ys, 28:00)
- Video 3: "Blender Grease Pencil Head-Turn Part 3: Actions" (https://youtu.be/LMcxxbzr7vo, 16:51)
- Video 4: "Blender Grease Pencil Head-Turn Part 4: Animation & Lip Sync" (https://youtu.be/8LqqdrXpUaE, 15:51)

**Transcript status: extracted for all four videos.** The English captions were
downloaded with `yt-dlp`; the steps below are paraphrased from them (timestamps are
video time). Caption files are kept out of the repository. The reference project is
`GPHeadTurn.blend`.

Status key: **done** = in Cosmos, **partial** = some options or the Blender
equivalent is missing, **remaining** = not built, **n/a** = not meaningful in a
flat 2D canvas.

## What Video 1 actually covers

A four-part series (sketch -> model -> rig -> animation). Video 1 is the
drawing stage only: building the face parts as Grease Pencil objects, each with
its own layers, materials, masking and placement in front of or behind the
head. It does not cover rigging, bones, armatures, lattices or constraints -
those start in Video 2.

### Step-by-step from the transcript

| Time | What the tutorial does | Cosmos status |
|---|---|---|
| 01:18 | Adds a **Mirror modifier** so each stroke is copied to the other side while sketching and drawing the final art | **done** - object Mirror is now a live X modifier: new strokes and source-point edits show reflected copies immediately, while the source document keeps one editable stroke. Toggling off/Apply bakes the reflected copies into real strokes |
| 01:49 | Uses **proportional editing** (`O` in Edit Mode) to move the eyebrows down smoothly, giving a bigger forehead | **done** - proportional falloff on Edit Mode point drags via the Edit bar "Prop" toggle (smoothstep, radius default 96 units) |
| 02:07 | **Applies the Mirror modifier** to stop reflecting and add asymmetric parts | **done** - Object → Mirror → Apply Mirror (or the Edit-bar Apply M button) bakes the live reflected copies into ordinary strokes and clears the modifier, so asymmetric parts can be added after |
| 02:34 | Stays organised: names objects and uses **collections** in the Outliner (`sketch` collection, Grease Pencil collection) | **done** - nested Outliner collections, Objects owning layers and pencil-button rename for layers/objects/collections |
| 02:58 | Creates a Grease Pencil object `Head base` | **done** - Cosmos Objects own their layers, visibility, lock, slots and transform |
| 03:09 | Creates material **Line**; picks brush **Ink Pen Rough** for irregular line width; sets muddy brown line colour | **partial** - materials, colour and 4 brush presets exist (Pencil, Ink, Bleeding Ink, Marker); no brush asset library/"Ink Pen Rough", though Bleeding Ink has roughness |
| 03:26 | Scales the sketch/reference to take more screen space | **done** - reference image layer has X/Y/width/height controls |
| 03:37 | Adds separate **Line** and **colour** layers; traces sketch to make the face base | **done** - layers + freehand brush; line/fill materials per stroke |
| 03:56 | Flips the drawing by scaling X by -1 to check symmetry, then undoes | **done** - object Scale X may now be negative (scale X by -1 flips the object); Flip Horizontal/Vertical buttons also exist |
| 04:16 | Creates a new **Skin** material and fills the face lines on the colour layer | **done** - material creation, Fill with live preview, assign to selection |
| 04:30 | Adds a **Mouth** layer; draws smile lines extending past the nose/face edges | **done** |
| 04:52 | Turns on the layer's **Mask** option and picks the Base colour layer, clipping the mouth to the face | **done** - per-layer mask list, soft alpha masks, hide/invert per mask |
| 05:01 | Keeps drawing multiple things on the same layer with different materials (mouth line + mouth fill) | **done** - each stroke stores its own material reference |
| 05:09 | Adds a new **object** (Nose), assigns existing materials, moves it in front of the head along Y, adds Line + colour layers | **done** - Object tab, object Position, layer order and Assign to Selection cover this |
| 05:46 | Hides the main face object (`H`, `Alt+H` to unhide) to see what is behind while colouring | **done** - per-layer eye visibility toggle; no isolate/hide-others shortcut |
| 06:05 | Creates a new **Hair** material for the eyebrows | **done** |
| 06:05 | Creates a new **Hair** material for the eyebrows | **done** |
| 06:18 | Duplicates an eyebrow, flips it, applies scale (`Ctrl+A`), flips vertically in Edit Mode and reshapes with proportional editing | **done** - stroke duplicate/flip, object Apply Transform, negative scale flip, and proportional point editing all exist |
| 06:49 | Creates a separate **Eye** material even though it matches Hair, so hair colour can change independently | **done** - materials are separate shared data-blocks; Duplicate button exists |
| 07:05 | Adds eye bags on a new layer of the head base | **done** |
| 07:22 | Creates a **Tint** blush-pink material, uses a softer thicker brush on cheeks/nose/ears, moves the layer below the line layers | **partial** - material, size/strength and layer reorder work; softer/rounder brush presets and custom brush settings are limited |
| 07:57 | Adds a **Shade** layer above the colour layer, draws dark transparent blue under the eyes and past the face edge, masks it to the Base colour layer | **done** - layer order, materials with alpha, Fill and masks |
| 08:31 | Repeats for each part: new object, place in front or behind, add materials/layers, draw | **done** - Objects, object transforms and layer order |
| 08:56 | Hides the base head to see the covered part of the ear; flips the ear; deletes the tint in Edit Mode and redraws it | **partial** - hide layer, Edit Mode delete and redraw work; object flip now works; stroke duplicate still missing |
| 09:59 | Draws hair behind the head, then the right side and another object on top | **done** - separate Objects ordered above/below |
| 10:41 | Finishes with ear revision and **glabellar/forehead lines** on the head base | **done** - freehand drawing and layer editing |
| 11:01 | Teaser: next video uses an armature, lattices and basic constraints to build the rig | **not tracked / out of scope** - do not jump to rigging |

### Feature checklist for Video 1

#### Drawing setup and objects
- [x] Grease Pencil object holds multiple layers - **done** (Objects own layers: own visibility, lock, slots, transform)
- [x] Multiple objects per character arranged front/back - **done** (Objects tab + layer order)
- [x] Collections / outliner organisation - **done** (nested collections holding Objects)
- [x] Reference sketch placed and scaled on screen - **done**
- [x] Hide an object/layer to see behind it - **done** (object eye + layer eye; no isolate)
- [x] Mirror modifier (live mirrored strokes, then apply) - **done** (Object → Mirror → Live Mirror reflects in-progress and committed strokes without duplicating source data; Apply Mirror bakes real copies)
- [x] Move/place a whole object in front/behind - **done** (object Position + layer order)
- [x] Apply scale after flipping an object - **done** (Apply Transform bakes location/rotation/scale into stroke points)

#### Layers
- [x] Add, reorder, hide, lock, rename layers - **done** (pencil button on each row)
- [x] Objects collapse for space - **done** (Object tab tree collapse)
- [x] Move a layer below/above another (Tint, Shade) - **done**
- [x] Layer mask sourced from another layer - **done**
- [x] Multiple materials on one layer - **done**

#### Materials and brushes
- [x] Create/duplicate/delete materials - **done**
- [x] Assign an existing material to a new part or selected strokes - **done**
- [x] Per-object material slots and collection Materials roll-up - **done** (Materials tab: shared materials sorted by object/collection; slots Up/Down/Add/Remove)
- [x] Separate Eye/Hair materials changed independently - **done**
- [x] Stroke vs fill colour and enabled/disabled - **done**
- [x] Colour picker and colour tweaking - **done**
- [x] Ink/brown line, skin fill, tint, transparent shade - **done**
- [x] Brush size/strength and several presets - **partial** (presets include Pencil, Ink, Bleeding Ink, Marker, Ink Pen Rough, Soft Tint)
- [ ] Brush asset library and Ink Pen Rough-style brush preset - **partial** ("Ink Pen Rough" preset added; no asset library)
- [x] Softer/thicker textured tint brush controls - **done** ("Soft Tint" preset: larger size, lower strength, no roughness/bleed)

#### Drawing, filling and editing
- [x] Freehand drawing with automatic simplification - **done**
- [x] Fill enclosed or open outlines with gap closure - **done**
- [x] Freehand loop fill (dotted temporary boundary, region inside filled on release) - **done**
- [x] Erase/delete strokes in Edit Mode and redraw - **done**
- [x] Edit Mode point/segment/stroke selection and transforms - **partial**
- [x] Flip drawing/scale X by -1 to check symmetry - **done** (negative scale X allowed; Flip Horizontal/Vertical buttons)
- [x] Duplicate and flip a stroke (eyebrow/ear) - **done** (Edit bar Duplicate / Flip H / Flip V on selected strokes)
- [x] Mirror modifier applied after symmetric sketching - **done** (Apply Mirror creates the reflected strokes as real geometry in one undoable step)
- [x] Proportional editing on points/strokes (eyebrow reshape) - **done** (Edit bar "Prop" toggle, smoothstep falloff)
- [ ] Clean up / merge by distance - **partial** (Merge by Distance exists; broader clean-up options missing)
- [ ] Transform box covers move/rotate/scale - **done** (no numeric/negative scale yet)

### Also in `GPHeadTurn.blend` but not explained in Video 1
These are present in the file/Blender panel and already tracked in `draw.md`:
- Onion skinning, blend modes (Regular/Add/Multiply/Screen/Subtract), layer opacity keys,
  line/fill opacity, multiple masks with invert/hide, additional fill/edit/transform options.
- Missing from that broader list: layer transform (move/rotate/scale a whole layer), Overlay/Hue/
  Saturation/Value/Color blend modes, opacity-key diamond in the layer row, mask expansion,
  custom onion-skin colours, fill gradient/texture.

## Video 2 — Blender Grease Pencil Head-Turn Part 2: Rigging

**Video:** [Part 2: Rigging](https://youtu.be/dXLs5lVX0ys) · **Duration:** 28:00 · **Audited against:** commit `07c7f73`

English auto-captions were downloaded with `yt-dlp`, reviewed, and paraphrased below. The caption files live outside the repository and are not committed.

### Code baseline for the rigging audit

- Cosmos has **no Armature, Bone, Pose, Lattice, VertexGroup, Driver, or bone-constraint data model**. The only constraint-like code is the drawing-tool axis snap (`Tool.kt`, `EditorState.kt`).
- A low-level CPU skinning helper already exists at `core/src/main/kotlin/com/abhiproooo/cosmos/core/Skinning.kt`, and the stroke vertex/shader layout reserves bone indices/weights (`RibbonTessellator.kt`, `StrokeMesh.kt`, `CanvasRenderer.kt`), but the renderer uploads a single identity bone matrix (`uBones` gets one identity entry). Nothing in the document model or UI feeds those slots.
- `GpObject` has only static position, rotation, scale, and the live X Mirror flag (`Document.kt`). Objects own layers; there is no bone/object parent graph.
- The only live modifier is the object Mirror modifier (`MirrorModifier.kt`).

| Time | What the tutorial does | Cosmos status |
|---|---|---|
| 01:26 | Adds a lattice for each deforming part: head, nose, eyebrows, glabella/frown lines, and top hair. Each lattice must contain its whole object and have enough resolution. | **Remaining** — no lattice document type, grid points, resolution setting, or lattice deformation. |
| 02:14 | Keeps all lattices in their own separate collection. | **Partial** — Objects and collections exist for organisation, but there is no lattice object type to place in a rig collection. |
| 02:48 | Adds a Lattice modifier to each object and points it at the matching lattice. | **Remaining** — no modifier stack or Lattice modifier; Mirror is the only live modifier. |
| 03:50 | Adds a head vertex group containing only the outer line and base-colour vertices, so the mouth and inner face details stay out of the head lattice deformation. | **Remaining** — no vertex groups or per-vertex weights in the document model. |
| 04:48 | Adds an Armature, enables Viewport Display → In Front so bones show through artwork, and sets Display As → Stick so bones draw as lines. | **Remaining** — no armature object, bone overlay, or pose mode. |
| 05:10 | Adds a non-animated root bone for initial character position and scale, and names it carefully. | **Remaining** — no bone hierarchy or naming rules. |
| 05:29 | Adds a head base bone parented to root. Introduces `DEF-` deformation bones, `MCH-` mechanism bones, and `CTRL-` control bones, and puts each type on its own bone layer. | **Remaining** — no bone categories, prefixes, layers, or parenting. |
| 05:59 | Adds deformation bones on the first layer for all moving parts: two for top hair (overall position and tip bend), ears, two per eyebrow, and four for the glabella lines. | **Remaining** — no bones or deformation chains. |
| 06:34 | Mirrors bones across X with Ctrl+M → X and renames the copied bones by hand. | **Remaining** — object/stroke X mirror exists, but no bone mirror or automatic naming. |
| 07:13 | Adds an Armature modifier to each lattice, creates vertex groups named exactly like the target bones, and assigns all vertices to their groups. | **Remaining** — no Armature modifier, bone-name group binding, or weight assignment. |
| 07:55 | Sets lattice interpolation to Linear on all three axes, then sets Bendy Bone segments to 16 on the four eyebrow bones (and later the glabella bones) so bends are smooth. | **Remaining** — no lattice interpolation mode or Bendy Bone segment model. |
| 09:15 | Adds a facial-features bone beside the face, then puts an Armature modifier directly on the head Grease Pencil object and assigns all face vertices not handled by the lattice modifier to that bone. | **Remaining** — Grease Pencil strokes cannot currently be deformed by bones; the dormant skinning path is not connected. |
| 10:04 | Weights mouth vertices to a dedicated mouth bone, a child of the face bone (which is a child of the head bone); notes afterwards that using the existing face bone might have been simpler. | **Remaining** — no bone parenting or mouth-bone binding. |
| 10:35 | Adds eye deformation bones with `.L`/`.R` naming and uses F3 → Symmetrize to create and correctly name the mirrored side. | **Remaining** — no eye bones or symmetrize operator. |
| 11:04 | Adds Armature modifiers directly to the hair and ear Grease Pencil objects, creates correctly named vertex groups, and assigns their vertices. | **Remaining** — direct GP object armature deformation is not wired. |
| 11:50 | Adds two nose deformation bones, binds the nose lattice with an Armature modifier and matching vertex groups, hides the overlapping head bone to parent the nose bones to it, then smooths sharp nose bends with Bendy Bone segments. | **Remaining** — no nose bones, bone hide/parent workflow, or Bendy Bone smoothing. |
| 13:39 | For top hair, assigns graded lattice weights: the hair-position bone gets the bottom rows at 1, next row 0.5, next 0.25, top 0; the hair-bend bone uses the reverse gradient. | **Remaining** — no weight painting, gradient weighting, or weighted lattice deformation. |
| 15:04 | Introduces mechanism bones: they do not deform objects directly and the animator does not key them directly. For each glabella line, extrudes `MCH-` bones above the deformation bones and moves them to a mechanism bone layer. | **Remaining** — no mechanism bones or bone layers. |
| 16:27 | Parents the far-left glabella deformation bone to its mechanism bone, adds Stretch To constraints along the chain, parents mechanism bones to the head base bone, and sets Volume to Z on each deformation bone so glabella lines do not stretch vertically. | **Remaining** — no constraint stack, Stretch To, or constraint volume/axis options. |
| 17:22 | Creates eyebrow control bones by extruding upward from the eyebrow points, names them `CTRL-`, moves them to a control layer, parents each eyebrow chain root to its control, adds Stretch To constraints, and shifts controls/deformation bones forward in Y to line up with the artwork. | **Remaining** — no control bones, pose-mode parenting, or constraint evaluation. |
| 19:27 | Adds Copy Location constraints from glabella mechanism bones to eyebrow control bones in Local Space. Middle mechanism bones get two constraints at 0.5 influence (one per neighbouring control). X and Z axes are unchecked so the glabella lines move vertically only. | **Remaining** — no Copy Location constraint, influence, space, or axis filtering. |
| 21:22 | Duplicates all mechanism bones and moves the copies up: the bottom row keeps the eyebrow-driven Copy Location constraints, while the top row is reserved for the next video's head-turn action. | **Remaining** — no bone duplication or action-driven second row. |
| 22:02 | Adds three eye mechanism bones off to the side, parents the middle one to the head bone, parents each eye deformation bone to the matching side mechanism bone, and parents both side bones to the centre bone. | **Remaining** — no eye mechanism chain. |
| 22:57 | Builds three eye-control sets (left, right, both) so each eye can move independently or together; each control bone is parented to its base bone. | **Remaining** — no eye controls or control/base hierarchy. |
| 24:00 | Adds Copy Location constraints from the left and right eye controls to the middle control with Offset enabled, then adds Copy Location constraints on the eye deformation bones targeting their corresponding controls in Local Space. | **Remaining** — no constraint evaluation. |
| 25:10 | Adds Limit Distance constraints from each of the three eye control bones to its base bone, capping how far the eyes can travel. | **Remaining** — no Limit Distance constraint. |
| 26:04 | Duplicates the head and nose deformation bones onto the control layer as `CTRL-` bones, then adds Copy Transforms constraints on the original deformation bones targeting those controls. | **Remaining** — no Copy Transforms constraint or control/deformation split. |
| 26:52 | Checks parenting and tests the rig; notices the ears became unparented and fixes them by reassigning vertices to their vertex groups. | **Remaining** — requires the full rig, weight, and constraint stack first. |

---

## Video 3 — Blender Grease Pencil Head-Turn Part 3: Actions

**Video:** [Part 3: Actions](https://youtu.be/LMcxxbzr7vo) · **Duration:** 16:51 · **Audited against:** commit `07c7f73`

### Code baseline for actions and mouth frames

- Cosmos has **drawing keys** (`DrawingKey(frame, strokes, breakdown)`) and layer **opacity keys**, with hold-key evaluation, scrubbing, onion skin, and a one-shot Interpolate/breakdown tool (`Document.kt`, `Timeline.kt`, `StrokeInterpolator.kt`).
- Playback is a fixed ~24 fps coroutine in `CosmosApp.kt`; frame range and current frame are not project-persisted.
- There is **no Action/Action Editor/F-curve/channel system**, no object-transform or bone keyframes, no easing types, no drivers, and no action constraints.
- Mouth artwork can be drawn manually on separate drawing frames, but there is no named pose registry, Time Offset modifier, or frame driver.

| Time | What the tutorial does | Cosmos status |
|---|---|---|
| 01:29 | Creates a new Action named `blink` in the Dope Sheet's Action Editor mode. On the eye deformation bones at frame 0, inserts Scale keyframes. | **Remaining** — no Action data-block or bone scale channels; drawing keys exist but cannot key bone scale. |
| 01:48 | At frame 50, scales the eyes far down on Z and slightly in X, then inserts another Scale keyframe. | **Remaining** — no Action keyframes. |
| 02:23 | Selects all keyframes and sets interpolation to Linear so eye scaling runs at constant speed; repeats for the other eye. | **Partial** — opacity keys interpolate linearly and the Interpolate tool creates geometry breakdowns, but there are no Action channels or interpolation modes. |
| 02:40 | Selects all keyframes and shifts them 50 frames right, then scales the eyes on frame 0 to an extreme wide-open pose. The action now runs wide open (0) → rest (50) → blink (100). | **Remaining** — no Action timeline, key selection/move, or pose key channels. |
| 03:19 | Adds two blink control bones plus a base bone on the control layer and names them. | **Remaining** — no bones or control rig. |
| 03:40 | Adds a Limit Location constraint to each blink control: all axes limited, Y minimum −0.5 and maximum 0.5, X/Z zero, Local Space. Copies the constraint to the other blink bone via F3 → Copy Constraints to Selected Bones. | **Remaining** — no Limit Location constraint or constraint copy. |
| 04:42 | Adds an Action Constraint to an eye deformation bone targeting the matching blink control: Action = `blink`, driven by the control's local Y, target range −0.5..0.5 mapped to action range 0..100. Repeats for the other eye. | **Remaining** — no Action Constraint, target channel, or range remapping. |
| 05:58 | Creates a head-turn base bone and a target control bone, and adds a Limit Distance constraint from the control to the base with distance 0.5. | **Remaining** — no head-turn control rig or Limit Distance. |
| 06:22 | Creates an Action `head_turn.L`, then animates the head turning left with Linear interpolation. Leaves auto-key off while authoring actions for organisation. | **Remaining** — no Action clips, pose keying, or bone animation. |
| 07:08 | Enables Offset on glabella Copy Location constraints so they can be animated inside the action; later works around conflicts by adding a second set of bones. | **Remaining** — no Copy Location constraints or action animation. |
| 07:31 | Animates mechanism bones (not deformation/control bones) inside the action, including the eyes. Uses middle keyframes so the left ear moves right until mid-action then back, and offsets hair/ear Y to sell the turn. | **Remaining** — no mechanism bones; frame-by-frame drawings can imitate this manually but cannot drive the rig. |
| 08:12 | Adds an Action Constraint on the top nose bone targeting the control's local X, copies it to all animated bones with F3 → Copy Constraints to Selected Bones, and for bones with other constraints duplicates the bone and splits constraints between original and copy (used for glabella and eyes). | **Remaining** — no Action Constraint or constraint splitting workflow. |
| 09:39 | Finishes all four directional actions — left, right, up, down — then applies all Action Constraints to the nose bone and copies them across. | **Remaining** — no Action library or constraint copying. |
| 10:14 | Adds four nostril deformation bones and matching vertex groups on the nose lattice: each side's bottom two vertices go to the bottom nostril bone and the side-most third-from-bottom vertex to the top nostril bone. Tests widening the nose sides and sharpening nostril corners, then adjusts lattice resolution/scale and reassigns weights. | **Remaining** — no nostril bones, lattice groups/weights, or lattice resolution editing. |
| 11:45 | Animates nostril detail in the head-turn actions and assigns Action Constraints. | **Remaining** — no nostril rig or actions. |
| 12:12 | Fixes the glabella setup: deletes glabella animation from the actions, removes the old Action Constraints, duplicates the glabella bones above the originals, and assigns Action Constraints to the copies. | **Remaining** — no constraint stack, bone duplication, or actions. |
| 12:39 | Adds a chin bone, creates a matching vertex group on the head lattice, assigns vertices, animates the chin in the head-turn actions, and copies Action Constraints. | **Remaining** — no chin bone or weighted head lattice. |
| 13:17 | Adds mouth materials on the head base object: dark red for the inside of the mouth, lighter red for the tongue, and off-white for the teeth. | **Done** — shared materials, per-stroke material slots, fill/outline materials exist; the reference asset already has mouth, teeth, and tongue layers. |
| 13:29 | Opens Grease Pencil mode in the Dope Sheet, then draws at least the ten English mouth shapes on separate frames in back-to-front order (tongue, teeth, lines), either on separate layers or all on one layer. | **Partial** — drawing keys, layers, onion skin, and frame scrubbing support manual mouth frames, but there is no viseme naming, pose registry, or Rhubarb mapping. |
| 14:04 | Adds a Time Offset modifier to the head base object, sets Mode to Fixed Frame, and drags the Frame value to preview each mouth shape. | **Remaining** — no Time Offset modifier or Fixed Frame evaluation; users can only scrub the timeline. |
| 14:16 | Adds a mouth control bone off to the side with a Limit Location constraint like the blink controls. | **Remaining** — no rig controls or constraints. |
| 14:40 | Right-clicks Time Offset Frame → Add Driver, sets the variable to the armature's mouth control bone local X location, and changes the expression from `var` to `var * 10` (scale-dependent) so a shorter control movement cycles all mouth frames. | **Remaining** — no drivers, expressions, or modifier property animation. |

---

## Video 4 — Blender Grease Pencil Head-Turn Part 4: Animation & Lip Sync

**Video:** [Part 4: Animation & Lip Sync](https://youtu.be/8LqqdrXpUaE) · **Duration:** 15:51 · **Audited against:** commit `07c7f73`

### Code baseline for animation and audio

- No audio playback, MediaPlayer/ExoPlayer/Media3, waveform, Rhubarb, phoneme, viseme, or lip-sync code exists in Kotlin, C++, Gradle dependencies, manifest permissions, or assets.
- Animation playback is drawing-key only. There is no video/frame-sequence encoder or audio muxer; single-frame PNG export is the only export path.
- Onion skin, drawing keys, playback, and manual frame scrubbing are the available frame-by-frame animation foundation.

| Time | What the tutorial does | Cosmos status |
|---|---|---|
| 00:31 | Installs the Rhubarb lip-sync Blender add-on (version 3.0.1 bundles Rhubarb Lip Sync). | **Remaining** — no Rhubarb integration or audio-analysis dependency. |
| 01:08 | Installs the add-on zip in Blender Preferences → Add-ons, enables it, and opens its preferences. | **Remaining** — no add-on or speech pipeline. |
| 01:41 | Keeps PocketSphinx for English speech recognition or switches to phonetic mode for other languages, then saves preferences. | **Remaining** — no speech/phoneme analysis pipeline. |
| 02:23 | Reviews the Rhubarb pose library: rest; labiodental F/V; bilabial M/B/P; rounded W/Q; lateral L; catch-all `etc` for K/S/Z and similar; U; E (also a transition); O; and wide A/I. | **Partial** — mouth drawings can be stored as drawing keys, but the viseme names and pose library do not exist. |
| 04:00 | In the Rhubarb panel, maps each pose to its mouth drawing, assigns the sound file, and optionally assigns a transcription file for better results. | **Remaining** — no pose registry, audio asset type, or transcript storage. |
| 04:39 | Adds the sound to the Video Sequence Editor, positions it where speech starts, and enables Display Waveform to align timing. | **Remaining** — no audio track, waveform, or VSE equivalent (drawing-key timeline only). |
| 05:04 | Sets Rhubarb Start Frame to the audio's start frame (frame 55 in the example), selects all mouth-affecting bones (one mouth bone here), and runs Rhubarb lip sync to generate keyframes. | **Remaining** — no generated lip-sync keys or bone-key channels. |
| 05:35 | Selects the generated keyframes and sets interpolation to Constant so mouth poses switch without in-betweens. | **Partial** — drawing keys behave as held frames, but generated control-bone keyframes and per-channel interpolation are absent. |
| 06:10 | Turns on Auto Keyframe, then moves, rotates, and scales bones at different timeline points with G/R/S so keys insert automatically. | **Remaining** — no transform/bone keyframes or auto-key; only frame-by-frame drawing keys work. |
| 06:39 | Chooses a sentence or short audio section and animates the intro action before speech begins, polishing each section before moving on. | **Workflow guidance** — needs the rig and action keyframes. |
| 07:04 | Blocks the action one or two bones at a time, starting with main bones (head base, head turn) and adding details in later passes. | **Workflow guidance** — manual blocking is possible with drawing keys, but bone channels do not exist. |
| 07:26 | Offsets keys for lead and follow-through: one eyebrow trails the other by a couple frames, and the eyes look before the head follows. | **Partial** — drawing-key timing can be changed by inserting/deleting keys, but there is no key-offset or dope-sheet editing for bones. |
| 08:09 | Enables Audio Scrubbing from the playback menu to hear audio while dragging the timeline. | **Remaining** — no audio playback or scrub engine. |
| 08:30 | Scales the head base bone for stretch and squash while keeping head volume consistent; resets scale with Alt+S (and location/rotation with Alt+G/Alt+R). | **Partial** — object position/rotation/scale and Apply Transform exist, but are static and not keyframable; no reset shortcuts on Android. |
| 08:59 | Adds blinks when the head turns plus semi-random periodic blinks. | **Remaining** — the blink action/rig from Part 3 is absent; frame-by-frame eye drawings are possible. |
| 09:31 | Animation advice: start simple (bouncing ball), focus on one aspect at a time, and develop a sense of rhythm. | **Workflow guidance** — no code dependency. |
| 10:22 | Uses references (videos, observation, acting) and notices small cues: raised eyebrow, chin tilt, sideways glance, nod. | **Workflow guidance** — implementation needs the rig/action systems. |
| 11:08 | Uses exaggeration for the floating head while keeping motion fluid; stretch/squash and the eyebrow rig carry intention, and exaggeration amount is adjustable. | **Workflow guidance** — 2D drawing keys and onion skin support manual exaggeration. |
| 13:09 | Keeps the rig minimal and automates repetitive motion (as with the glabella lines) so the animator is less likely to miss controls. | **Design guidance** — informs the dependency order below. |
| 14:58 | Shows the render of the final animated talking scene. | **Partial** — PNG export and timeline playback exist, but there is no video export, audio mix, or muxing. |

---

## Feature build order (all parts, dependency order)

1. **Rig document model:** Armature/Bone hierarchy, rest/pose matrices, bone categories (`DEF-`/`MCH-`/`CTRL-`), bone layers, parent relations, and serialization.
2. **Rig interaction:** viewport bone overlay (in-front, stick display), edit/pose selection and transforms, bone hide/unhide, bone mirror/symmetrize with naming.
3. **Weights and skinning:** vertex groups, per-point/per-vertex weights and gradients, feeding the existing reserved bone slots and `Skinning`/shader palette (currently identity), plus the Armature modifier for GP objects and lattices.
4. **Lattices:** lattice geometry/resolution editing, weighted lattice deformation, and the Lattice modifier.
5. **Constraints:** constraint stack with influence, space, axis filtering, volume; Stretch To, Copy Location (with offset), Copy Transforms, Limit Distance, Limit Location, plus copy-constraints and bone-duplication workflows.
6. **Bendy bones and rig template:** Bendy Bone segment smoothing, mechanism/control/deformation chains, and the reusable head rig with brow, glabella, eye, nose, mouth, ear, and hair chains.
7. **Animation channels and actions:** keyframes for bone/object transforms, interpolation/easing (especially linear and constant), key selection/move/duplicate/offset, Action data-blocks, and an Action Editor/Dope Sheet mode.
8. **Pose and constraint animation:** auto-key, pose library, Action Constraint (channel/target range/action range), drivers/expressions, and Time Offset modifier with Fixed Frame.
9. **Mouth system:** named mouth/viseme poses on drawing frames, mouth control bone, and driver mapping control X to mouth frame.
10. **Audio system:** audio import/storage, synchronized playback and scrubbing, waveform display, and optional transcript storage.
11. **Lip sync:** phoneme/viseme analysis (Rhubarb-equivalent), pose mapping, and generated constant-interpolation mouth keyframes.
12. **Export:** video/frame-sequence rendering with the audio track mixed in.

## Video 1 limitations / known gaps (to fix later)

These are the things that are still missing or only partly match Blender. They
are collected here so they can be picked up later without hunting through the
step table.

### Object / collection limits
- **Collections are organisation-only** - nested Outliner collections hold
  Objects and child collections and carry visibility and lock, but have no own
  transform, opacity, blend mode, masks or owned materials. Collection order
  is fixed by creation order. Their Materials view is a derived roll-up
  grouped by object, not a separate material list on the collection.
- **Object transforms are baked** - Position, Size, Rotate and Flip change the
  stored stroke points of every layer/key in the object. There is no live
  object matrix, transform origin/pivot handle, or "reset transform" button;
  only Undo steps back.
- **Rotation is 90 degree steps only** - Rotate Left/Right and Horizontal/
  Vertical Flip work, but free-angle rotation and flip/rotate around a movable
  pivot are missing.
- **Object transforms skip reference images** - bitmap reference layers are
  ignored by object bounds and transforms; they still use their own Position/
  Size fields (no rotation).
- **No object duplicate** - objects are auto-named `Group N` and can be
  renamed from the row pencil, but there is no duplicate control. Deleting an
  object removes it with its layers; the document keeps at least one object.
- **Object visibility is canvas-only** - the object eye hides all its layers
  on the canvas, but the timeline's layer eye icons still show each layer's
  own flag (`Timeline.kt` was not modified).
- **No object-level opacity, blend mode, masks or tint** - these remain per
  layer; the object provides visibility, lock, transforms, slots and
  organisation.
- **Material slots are list-based** - each Object owns an ordered slot list
  shown in the Materials tab and collection roll-up, but reordering uses
  Up/Down buttons (no drag), slots cannot be empty placeholders, and a
  material still used by strokes cannot be removed from the object's list.
  Materials remain one shared data-block project-wide; collections only derive
  their Materials view and never own copies.

### Video 1 drawing/editing limits
- **Mirror modifier** - fixed for Video 1 parity: enabling Object → Mirror → Live Mirror derives reflected display copies from source strokes, including the in-progress brush stroke. Editing source points/strokes updates the reflected side automatically. Apply Mirror bakes the derived copies into real strokes and clears the modifier. A separate Edit Mode Mirror *operator* (which duplicates selected strokes and flips the selection) is still missing; the live modifier covers symmetric sketching and point editing.
- **No proportional editing on Grease Pencil strokes** - now available via the Edit bar "Prop" toggle (smoothstep falloff, radius default 96 units). `O`-key parity is not meaningful on Android (menu-driven).
- **No numeric/negative scale flip** - fixed: object Scale X may now be negative, so scale X by -1 flips the object; Flip Horizontal/Vertical buttons also exist.
- **No stroke duplicate / flip / apply scale** - fixed: Edit bar Duplicate / Flip H / Flip V on selected strokes, and Apply Transform bakes location/rotation/scale into stroke points (Ctrl+A equivalent).
- **Brush assets are limited** - only 6 built-in presets (Pencil, Ink, Bleeding Ink, Marker, Ink Pen Rough, Soft Tint); no brush library.
- **No one-tap isolate / hide others** - hiding is per layer or per group eye; Blender's `H` / `Alt+H` workflow is manual here.
- **No name search or bulk rename** - layers, objects, collections and materials can be renamed one at a time (pencil button), but the auto names (`Layer N`, `Group N`, `Collection N`) remain the defaults and there is no Outliner search.

### Broader Blender panel gaps (also tracked in `draw.md`)
- Layer transform (move/rotate/scale a whole layer) and layer tint colour/factor.
- Blend modes Overlay, Hue, Saturation, Value, Color (Regular, Add, Multiply,
  Screen, Subtract exist).
- Opacity keyframe diamond directly in the layer row (keys exist on timeline).
- Mask expansion (grow/shrink before clipping) - **done** (Expand N field per
  mask entry in the Layer tab; dilation/erosion applied per mask entry).
- Onion-skin extras: custom ghost colours, loop, frame-range mode.
- Fill gradient and fill texture.
- Separate Edit Mode Mirror operator, Split, broader Clean Up, Set Start Point (live object Mirror already covers symmetric drawing and source-point edits).
- Rigging features (armature, lattices, constraints) were **not started** during
  Video 1 work - Video 2's rigging status is tracked above.

## Next steps

All four videos are now tracked. Implementation follows the dependency order in
"Feature build order" above: rig document model and bone interaction first, then
weights/skinning, lattices, constraints, bendy bones and the head rig template,
animation channels/actions, pose and constraint animation, the mouth system, audio,
lip sync, and video export.

## How to update this file

When a new video's transcript is available, add a "Video N" section with the same
timestamp table and feature checklist.
