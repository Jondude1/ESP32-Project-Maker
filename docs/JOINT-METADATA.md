# Joint metadata + model import (Project view)

A project may carry an **assembly** (named joints driven by servos) and **model attachments** (STL meshes).
Fletcher's built-in arm is defined through exactly this structure (`FletcherProject.ASSEMBLY`), so a SolidCraft-modelled
arm drops into the same pipeline.

## Workflow
1. In SolidCraft, model the parts and export each as **STL** (millimetres, X forward, Z up).
2. The same job writes a **joint-metadata JSON** (below) next to the STLs.
3. In the app: open the project → **Project view** → **Attach model…**, pick the `.stl` and (optionally) the `.json`
   together. The files are copied into the app's model store (`filesDir/models/<projectId>/`), the SHA-256 is recorded,
   the assembly (if the JSON has one) replaces the project's, and the attachment is listed under "Attached models".
   An attachment with no `jointId` renders as a static, flat-shaded side-view backdrop behind the arm schematic.

## File format
```json
{
  "format": "esp32-project-maker/joint-metadata",
  "version": 1,
  "assembly": {
    "viewScaleMm": 260,
    "joints": [
      { "jointId": "shoulder", "name": "Shoulder", "benchId": "body", "servoInstanceId": "servo-shoulder",
        "parentJointId": "base", "linkLengthMm": 110, "neutralServoDeg": 90,
        "restDirectionDeg": -90, "sign": -1, "yawAxis": false }
    ]
  },
  "attachments": [
    { "benchId": "body", "partInstanceId": "servo-shoulder", "fileName": "upper-arm.stl",
      "offsetXmm": 0, "offsetYmm": 0, "offsetZmm": 0, "rotXDeg": 0, "rotYDeg": 0, "rotZDeg": 0,
      "scale": 1, "jointId": "shoulder" }
  ]
}
```
Decoding checks `format` and `version`, unique `jointId`s, that every `parentJointId` exists, and that every
attachment `jointId` (when set) exists in the assembly.

## Joint semantics
Side view, screen coordinates, **y down**: 0° points right (+x / forward), +90° points down, −90° points up;
positive angles rotate clockwise.

* `restDirectionDeg` — the ABSOLUTE drawn direction of the segment when every servo is at its neutral angle.
* Drawn direction = `restDirectionDeg + Σ (servoDeg − neutralServoDeg) × sign`, summed over the joint itself and all its
  ancestors. A joint with `yawAxis = true` contributes nothing (it turns about the vertical axis) and is drawn as a
  top-view dial.
* Positions: the root starts at the origin; a joint's tip = start + direction × `linkLengthMm`; children start at the
  parent's tip.
* `servoInstanceId` is the part instance on bench `benchId` whose live bus angle drives the joint. A missing angle is
  treated as neutral and the joint is drawn grey.
* A joint with `linkLengthMm = 0` at the end of a chain (e.g. head roll) is drawn as a tick on the head circle.

## Attachments
`offset*`/`rot*`/`scale` position the mesh (scale, then rotate X→Y→Z, then offset). v0.6.0 renders the side-view
projection only, flat-shaded and painter-sorted; meshes with a `jointId` are recorded but not yet animated with the
joint. STL limit: 2,000,000 triangles; binary and ASCII STL are supported.
