# Measured locomotion data

The playable avatar uses real motion captured by the Carnegie Mellon University
Graphics Lab, rather than hand-authored gait oscillators. The source recordings
are [CMU subject 16](http://mocap.cs.cmu.edu/search.php?subjectnumber=16), motions
16_15 (walk) and 16_45 (run/jog), acquired directly from the official server on
2026-11-26. Original files and their official URLs and SHA-256 hashes are in
`cmu/manifest.json`.

The data used in this project was obtained from mocap.cs.cmu.edu. The database
was created with funding from NSF EIA-0196217.

## Reproduce

Run `python tools/bake_gait.py` with Python 3.10+ and NumPy. This reads the original
`16.asf`, `16_15.amc`, `16_45.amc`, and their C3D files offline, verifies every
source hash, checks the forward kinematics against independent C3D modeled joint
coordinates, and writes `app/src/main/assets/gait.bin` and `gait.json`. No network
or proprietary mocap conversion software is required.

The original C3Ds use DEC/VAX header floats and integer point samples. The bake
decodes their header and point data directly. `POINT:LABELS` marker indices were
independently verified using the Python c3d 0.6.0 reader. These two files have no
analog channels; their obsolete analog-rate metadata is irrelevant to the point
coordinates. The direct decoder and independent reader agree to below 0.3 µm.

## Kinematics and calibration

ASF axis offsets and AMC joint rotations are applied as column-vector matrices:

```
C_j = Rz(axis.z) Ry(axis.y) Rx(axis.x)
M_j = Rz(amc.rz) Ry(amc.ry) Rx(amc.rx)
R_j = R_parent C_j M_j C_j^-1
p_j = p_parent + R_j (direction_j * bone_length_j)
```

The [official CMU FAQ](http://mocap.cs.cmu.edu/faqs.php) gives the length conversion
`(1/0.45)*2.54/100` metres per ASF unit. The source is 120 Hz. C3D coordinates are
converted from millimetres with axes `(forward, left, up)` into the ASF axes
`(left, up, forward)`. Across both recordings, the reconstructed root, hip, knee,
ankle and clavicle joints, and the running elbow/wrist joints, match the original
modeled C3D points within 0.200 mm. Individual errors are saved in `gait.json`.

The source average thigh+shin length is 0.836212309 m. The target is 0.792159 m;
uniform spatial scale is 0.947318033. Heel-to-toe orientation comes from the
original measured `LHEE/LTOE/RHEE/RTOE` tracks. Stable flat walking contact supplies
one shared shoe-neutral calibration for both clips. Elbow flex comes from the
measured upper-arm/forearm vectors. Shoulder swing is relative to the torso.

Contact phases were identified from heel/toe height and speed. The 16_15 cycle
uses source frames 134–274 (right heel strike at 201). A slight phase remap places
the opposite heel strike at exactly 0.5. The 16_45 cycle uses frames 16–100, with
the opposite touchdown at 58. This run is mirrored so its recorded right foot
becomes the game's phase-zero left foot. Its foot lands at the forefoot; calling
that event a heel strike would be inaccurate. The run contains genuine flight
intervals with neither foot supported.

Cycle-to-cycle endpoint drift is removed before resampling to 64 periodic poses.
Ankle contact height is retargeted to the actual rigid game shoe. The pelvis can
move down by the small amount needed to accommodate the target leg/shoe ratio;
the support legs never stretch to reach the floor.

| Clip | Full-cycle travel | Duration | Natural target speed | Steps/minute |
|---|---:|---:|---:|---:|
| Walk | 1.2268167 m | 1.1666667 s | 1.05156 m/s | 102.857 |
| Run | 2.6736674 m | 0.7000000 s | 3.81952 m/s | 171.429 |

Walk support lasts 0.6438356 cycles on the left and 0.6567164 on the right. Run
support lasts 0.2857143 cycles on each side. Strikes are at 0 and 0.5. Contact
weights use a smooth ramp extending 1/128 cycle either side of each event.
Faster game movement is distance-driven playback scaling, not a claim that CMU
recorded this performer at the game's maximum speed. At 5.8 m/s without stride
extension, this run would play 1.519 times faster than the measured capture.

## Binary format

Exactly 9216 bytes; no header. Two clips (walk then run), each 64 frames, each
18 little-endian IEEE-754 float32 channels. Units are metres and radians.
`gait.json` lists the exact order, ranges, timing and integrity hash.

Each side has ankle Z, ankle Y, foot pitch, shoulder swing, elbow flex. Remaining
channels are pelvis Y delta, pelvis X sway, torso lean, torso yaw, torso roll,
left contact, right contact, pelvis yaw. Positive X is character-left; negative
Z is forward. Ankle Y is absolute above the ground, with idle at 0.108 m. Pelvis
Y is a delta from the standing hip height of 0.90 m. Positive foot pitch lifts the
toe; positive shoulder swing moves the arm forward; positive elbow flex bends it
forward. Torso lean is positive toward the back. Torso and pelvis yaw are both
absolute relative to travel direction; chest-local yaw is their difference.

## Terms

See [CMU's official terms](http://mocap.cs.cmu.edu/) and `cmu/LICENSE.txt`. CMU
permits research and inclusion in commercial products. The motion data itself
may not be resold, including converted data. These original and baked tracks are
included as components of the game/source project; they are not offered for sale
as an animation data product. The original CMU terms continue to apply.
