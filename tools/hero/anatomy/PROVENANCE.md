# Anatomical face topology

`canonical_face_model.obj` is the MediaPipe canonical face model, downloaded from
https://raw.githubusercontent.com/google-ai-edge/mediapipe/master/mediapipe/modules/face_geometry/data/canonical_face_model.obj
on 2026-11-26. The upstream repository is https://github.com/google-ai-edge/mediapipe.
Its Apache License 2.0 is retained as `LICENSE-MediaPipe.txt`.

The original topology is fitted to the project's portrait registration in
`../face-landmarks.json`, given a continuous custom skull, subdivided, and provided
with ocular globes, ears, inner mouth and neck by `../../photohead.py`.
The photos are project inputs and are not supplied by MediaPipe.
