# 0016: Project save, autosave and Gallery

## Why

The Cosmos prototype is used to rebuild the reference `GPHeadTurn.blend`
character step by step. Work must survive closing the app, installing a new
debug APK, and comparing passes against the reference file. Internal Android
storage is used (no storage permission, no file picker needed).

## File format

- One project is a UTF-8 JSON file with extension `.cosmos` in
  `filesDir/projects/<id>.cosmos`.
- Root object: `format = "cosmos-project"`, `version = 2`, `name`, `savedAt`
  (epoch ms), and `document`.
- `document` stores the complete immutable `Document`: ordered objects (each
  owning ordered layers with strokes, drawing keys, opacity keys, masks,
  blend mode, reference image, plus its own flags, collection and material
  slots), materials and nested collections. Version 1 files with global layers
  and layer groups migrate on load (see spec 0018). Stroke geometry stores
  stroke points, settings, holes, smooth flag and editable curve data, so
  loading restores the exact editable document, not a flattened image.
- The codec (`ProjectCodec` in `core`) is self-contained: no Android or
  third-party JSON dependency, so round-trips are covered by JVM unit tests.
  Unknown keys are ignored, missing optional keys use data-class defaults, and
  unknown enum names fall back to the enum default. Malformed JSON, wrong
  field types, wrong format or a newer version fail with a readable error.

## Editor behaviour

- `EditorState` tracks `projectName`, `projectId`, and the document snapshot
  last written (`isDirty` is pointer inequality against that snapshot).
- **File → Save Project** writes to the current project id; an unsaved project
  opens **Save As** first. **Save As** overwrites an existing file with the
  same name or creates a new one.
- Before saving, an open curve or uncommitted shape tweak is committed so the
  file matches what is on screen. In-progress interpolation previews are
  cancelled.
- **File → Open Gallery…** shows saved projects as cards with a vector
  thumbnail drawn from the saved strokes/materials, name, timestamp, layer /
  material / stroke counts. Card actions: Open, Rename, Delete. Opening when
  the current document has unsaved changes asks before discarding them.
- Loading resets undo/redo, transient edit state, selection and tool; id
  counters are advanced past every loaded stroke, weld, object, layer and
  material id so newly drawn items never collide.
- Header shows the project name and `*` while there are unsaved changes.

## Last-session autosave

- A separate hidden session file (`filesDir/session/session.cosmos` plus a
  tiny meta file with dirty flag and project id) stores the working state.
- It is written on app pause and, debounced by 1.2 s, while the document is
  dirty. It is not listed in the Gallery.
- On launch the session is restored (including unsaved-changes state), so an
  APK update or process death keeps the character in progress. Explicitly
  saved projects remain available in the Gallery.
- Reference image bitmaps copied via **Import Reference Image** live in
  `filesDir/reference/`; saved paths remain valid for files on the same
  install.
