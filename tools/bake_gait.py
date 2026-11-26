#!/usr/bin/env python3
"""Bake the shipped gait from authentic CMU ASF/AMC and C3D captures.

Requires Python 3.10+ and NumPy. Run from any directory:
    python tools/bake_gait.py

The binary has no header: walk then run, 64 frames per clip, 18 float32 LE
channels. See tools/mocap/PROVENANCE.md and assets/gait.json. No hand-authored
joint oscillators are used. C3D heel/toe tracks determine shoe orientation;
ASF/AMC forward kinematics supplies anatomical joints and body motion.
"""
from pathlib import Path
import argparse
import hashlib
import json
import math
import re
import struct
import numpy as np

TOOLS = Path(__file__).resolve().parent
SOURCE = TOOLS / 'mocap' / 'cmu'
ASSETS = TOOLS.parent / 'app' / 'src' / 'main' / 'assets'
METRES = 0.0254 / 0.45
FRAMES = 64
TARGET_HIP_Y = .90
TARGET_ANKLE_Y = .108
TARGET_THIGH = .400031
TARGET_SHIN = .392128

CHANNELS = [
    'leftAnkleZ', 'leftAnkleY', 'leftFootPitch', 'leftShoulderSwing', 'leftElbowFlex',
    'rightAnkleZ', 'rightAnkleY', 'rightFootPitch', 'rightShoulderSwing', 'rightElbowFlex',
    'pelvisYDelta', 'pelvisXSway', 'torsoLean', 'torsoYaw', 'torsoRoll',
    'leftStanceWeight', 'rightStanceWeight', 'pelvisYaw',
]

def rotation_xyz(degrees):
    """Active XYZ Euler: Rz @ Ry @ Rx, for column vectors (ASF convention)."""
    radians = np.deg2rad(np.asarray(degrees, dtype=float))
    x, y, z = np.moveaxis(radians, -1, 0)
    cx, cy, cz = np.cos(x), np.cos(y), np.cos(z)
    sx, sy, sz = np.sin(x), np.sin(y), np.sin(z)
    out = np.zeros(radians.shape[:-1] + (3, 3))
    out[..., 0, 0] = cz * cy
    out[..., 0, 1] = cz * sy * sx - sz * cx
    out[..., 0, 2] = cz * sy * cx + sz * sx
    out[..., 1, 0] = sz * cy
    out[..., 1, 1] = sz * sy * sx + cz * cx
    out[..., 1, 2] = sz * sy * cx - cz * sx
    out[..., 2, 0] = -sy
    out[..., 2, 1] = cy * sx
    out[..., 2, 2] = cy * cx
    return out

def read_asf(path):
    text = path.read_text(encoding='ascii').split(':bonedata', 1)[1]
    bones = {}
    for block in re.findall(r'\bbegin\b(.*?)\bend\b', text.split(':hierarchy')[0], re.S):
        fields = {}
        for line in block.splitlines():
            values = line.split()
            if values:
                fields[values[0]] = values[1:]
        bones[fields['name'][0]] = {
            'direction': np.array(fields['direction'], dtype=float),
            'length': float(fields['length'][0]) * METRES,
            'axis': rotation_xyz(np.array(fields['axis'][:3], dtype=float)),
            'dof': fields.get('dof', []),
        }
    hierarchy = []
    for line in text.split(':hierarchy')[1].splitlines():
        values = line.split()
        if values and values[0] not in ('begin', 'end'):
            hierarchy.extend((child, values[0]) for child in values[1:])
    return bones, hierarchy

def read_amc(path):
    frames = []
    for line in path.read_text(encoding='ascii').splitlines():
        values = line.split()
        if not values or values[0].startswith(('#', ':')):
            continue
        if values[0].isdigit():
            frames.append({})
        else:
            frames[-1][values[0]] = np.array(values[1:], dtype=float)
    return frames

def forward_kinematics(bones, hierarchy, frames):
    root = np.array([frame['root'] for frame in frames])
    positions = {'root': root[:, :3] * METRES}
    rotations = {'root': rotation_xyz(root[:, 3:])}
    for name, parent in hierarchy:
        bone = bones[name]
        angles = np.zeros((len(frames), 3))
        for i, axis in enumerate(bone['dof']):
            angles[:, 'xyz'.index(axis[-1])] = [frame[name][i] for frame in frames]
        c = bone['axis']
        rotations[name] = rotations[parent] @ c @ rotation_xyz(angles) @ c.T
        positions[name] = positions[parent] + np.einsum(
            'nij,j->ni', rotations[name], bone['direction'] * bone['length'])
    return positions

def read_c3d(path, description):
    """Read selected original DEC/VAX integer C3Ds, without third-party code.

    These files contain no analogue channels. Marker indices are the verified
    POINT:LABELS indices recorded in manifest.json. Their old VAX header stores
    float halfwords swapped, with an exponent two greater than IEEE-754.
    """
    data = path.read_bytes()
    point_count, analog_count, first, last = struct.unpack_from('<4H', data, 2)
    parameter_block = data[0]
    processor = data[(parameter_block - 1) * 512 + 3]
    assert data[1] == 80 and processor == 85, 'Expected original DEC/VAX C3D'
    assert analog_count == 0 and point_count == description['point_count']
    def vax_float(offset):
        return struct.unpack('<f', data[offset + 2:offset + 4] + data[offset:offset + 2])[0] / 4
    scale_mm = vax_float(12)
    fps = vax_float(20)
    assert scale_mm > 0 and fps == description['fps']
    offset = (struct.unpack_from('<H', data, 16)[0] - 1) * 512
    count = last - first + 1
    raw = np.frombuffer(data, dtype='<i2', count=count * point_count * 4, offset=offset)
    raw = raw.reshape(count, point_count, 4)
    points = raw[..., :3].astype(float) * scale_mm / 1000
    markers = {}
    for name, index in description['marker_indices'].items():
        assert np.all(raw[:, index, 3] >= 0), f'Missing C3D marker {name}'
        # C3D (forward X, left Y, up Z) -> ASF (left X, up Y, forward Z).
        markers[name] = points[:, index, [1, 2, 0]]
    return markers, {'firstCaptureFrame': first, 'lastCaptureFrame': last,
                     'quantizationMetres': scale_mm / 1000, 'fps': fps}

def smoothstep(a, b, x):
    t = np.clip((x - a) / (b - a), 0, 1)
    return t * t * (3 - 2 * t)

def contact_weight(phase, start, duration, ramp=1/128):
    # Centred ramps: the 0.5 crossing is the measured strike or toe-off instant.
    t = (phase - start + .5) % 1 - .5
    result = np.zeros_like(phase)
    for shift in (-1, 0, 1):
        q = t + shift
        result = np.maximum(result, smoothstep(-ramp, ramp, q) *
                            (1 - smoothstep(duration-ramp, duration+ramp, q)))
    return result

def shoe_ankle_height(pitch):
    """Lowest sole corner on ground for the actual shoe, rotating about ankle.

    At rest sole=.006, ankle=.108, toe Z=-.168, heel Z=.054.
    rotate2(y,z,a) uses y'=cos(a)y-sin(a)z, so positive pitch lifts toe.
    """
    return .006 + .102*np.cos(pitch) + np.maximum(.054*np.sin(pitch), -.168*np.sin(pitch))

def body_channels(pos, markers, start, end, scale, vertical_offset, pitch_neutral):
    hip = (pos['lhipjoint'] + pos['rhipjoint']) * .5
    forward = hip[end] - hip[start]
    forward[1] = 0
    forward /= np.linalg.norm(forward)
    left = np.array([forward[2], 0., -forward[0]])
    torso_up = (pos['lclavicle'] + pos['rclavicle']) * .5 - hip
    lean = np.unwrap(np.arctan2(-(torso_up @ forward), torso_up[:, 1]))
    torso_left = pos['lclavicle'] - pos['rclavicle']
    pelvis_left = pos['lhipjoint'] - pos['rhipjoint']
    torso_yaw = np.unwrap(np.arctan2(-(torso_left @ forward), torso_left @ left))
    pelvis_yaw = np.unwrap(np.arctan2(-(pelvis_left @ forward), pelvis_left @ left))
    roll = -np.arctan2(torso_up @ left, torso_up[:, 1])
    phase_line = np.arange(len(hip)) / (end - start) - start / (end - start)
    lateral = hip @ left
    trend = lateral[start] + (lateral[end] - lateral[start]) * phase_line
    sway = (lateral - trend) * scale
    sway -= np.mean(sway[start:end])
    columns = []
    for side in ('l', 'r'):
        ankle = pos[side + 'tibia']
        foot_vector = markers[side.upper() + 'TOE'] - markers[side.upper() + 'HEE']
        pitch = np.unwrap(np.arctan2(foot_vector[:, 1], foot_vector @ forward)) - pitch_neutral[side]
        upper = pos[side+'humerus'] - pos[side+'clavicle']
        lower = pos[side+'radius'] - pos[side+'humerus']
        shoulder = np.unwrap(np.arctan2(upper @ forward, -upper[:, 1])) - lean
        cosine = np.sum(upper * lower, axis=1) / (np.linalg.norm(upper, axis=1)*np.linalg.norm(lower, axis=1))
        elbow = np.arccos(np.clip(cosine, -1, 1))
        columns.extend([-(ankle-hip) @ forward * scale,
                        ankle[:, 1]*scale + vertical_offset,
                        pitch, shoulder, elbow])
    columns.extend([hip[:,1]*scale + vertical_offset - TARGET_HIP_Y,
                    sway, lean, torso_yaw, roll, np.zeros(len(hip)), np.zeros(len(hip)), pelvis_yaw])
    return np.array(columns).T, hip

def bake_clip(raw, hip, spec, scale):
    start, middle, end = spec['framesZeroBased']
    # Map opposite foot strike to exactly half phase. This only changes the
    # small measured left/right step-duration difference, not any joint path.
    phase = np.arange(FRAMES) / FRAMES
    time = np.interp(phase, [0, .5, 1], [start, middle, end])
    data = np.column_stack([np.interp(time, np.arange(len(raw)), column) for column in raw.T])
    # Remove cycle-to-cycle drift so the loop is continuous. Interpolation at
    # runtime is periodic; the duplicate final pose is deliberately not stored.
    data -= phase[:, None] * (raw[end] - raw[start])
    if spec['mirror']:
        data[:, :5], data[:, 5:10] = data[:, 5:10].copy(), data[:, :5].copy()
        data[:, [11, 13, 14, 17]] *= -1
    for side, offset in enumerate([0, 5]):
        duty = spec['stanceDurations'][side]
        weight = contact_weight(phase, side * .5, duty)
        data[:, 15+side] = weight
        floor_height = shoe_ankle_height(data[:, offset+2])
        # Retarget contact to this character's rigid shoe geometry. During
        # flight the measured anatomical ankle height is retained.
        y = data[:, offset+1]
        data[:, offset+1] = np.maximum(floor_height, y*(1-weight) + floor_height*weight)
    # A different shoe/leg ratio changes the support geometry. Preserve the
    # measured ankle paths and lower the retargeted pelvis just enough that
    # neither anatomical leg can stretch. Reserve 2 mm for lateral ankle offset.
    hip_y = TARGET_HIP_Y + data[:, 10]
    reachable = np.minimum(
        data[:,1]+np.sqrt(np.maximum(.790**2-data[:,0]**2,0)),
        data[:,6]+np.sqrt(np.maximum(.790**2-data[:,5]**2,0)))
    corrected_hip_y = np.minimum(hip_y, reachable)
    pelvis_correction = float(np.max(hip_y-corrected_hip_y))
    data[:,10] = corrected_hip_y-TARGET_HIP_Y
    distance = float(np.linalg.norm((hip[end]-hip[start])[[0,2]]) * scale)
    duration = (end-start) / 120
    summary = {**spec, 'frames': FRAMES, 'cycleDistanceMetres': distance,
               'cycleDurationSeconds': duration, 'naturalSpeedMetresPerSecond': distance/duration,
               'stepsPerMinute': 120/duration,
               'maxPelvisReachCorrectionMetres': pelvis_correction,
               'channelMin': dict(zip(CHANNELS, np.min(data,axis=0).tolist())),
               'channelMax': dict(zip(CHANNELS, np.max(data,axis=0).tolist()))}
    return data, summary

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--output', type=Path, default=ASSETS/'gait.bin')
    args = parser.parse_args()
    manifest = json.loads((SOURCE/'manifest.json').read_text())
    for filename, description in manifest['files'].items():
        actual = hashlib.sha256((SOURCE/filename).read_bytes()).hexdigest()
        assert actual == description['sha256'], f'Source integrity: {filename}'
    bones, hierarchy = read_asf(SOURCE/'16.asf')
    source_leg = sum(bones[n]['length'] for n in ('lfemur','ltibia','rfemur','rtibia')) / 2
    scale = (TARGET_THIGH + TARGET_SHIN) / source_leg
    source = {}
    fk_errors = {}
    for name in ('16_15','16_45'):
        pos = forward_kinematics(bones,hierarchy,read_amc(SOURCE/(name+'.amc')))
        markers, c3d = read_c3d(SOURCE/(name+'.c3d'),manifest['clips'][name])
        assert len(pos['root']) == len(markers['PEL0'])
        pairs = {'root':'PEL0','lhipjoint':'LHJ0','rhipjoint':'RHJ0',
                 'lfemur':'LFE0','rfemur':'RFE0','ltibia':'LTI0','rtibia':'RTI0',
                 'lclavicle':'LCL0','rclavicle':'RCL0'}
        if name=='16_45':
            pairs.update(lhumerus='LHU0',rhumerus='RHU0',lradius='LRA0',rradius='RRA0')
        errors = {key:float(np.max(np.linalg.norm(pos[key]-markers[value],axis=1))) for key,value in pairs.items()}
        assert max(errors.values()) < .0003, f'FK/C3D mismatch: {errors}'
        fk_errors[name] = errors
        source[name] = (pos, markers, c3d)
    # Same performer and marker attachments in both clips. Walking flat stance
    # supplies anatomical ankle/sole calibration, retained unchanged for running.
    walk_pos, walk_markers, _ = source['16_15']
    neutral, flat_y = {}, []
    for side in ('l','r'):
        heel, toe = walk_markers[side.upper()+'HEE'], walk_markers[side.upper()+'TOE']
        hv = np.linalg.norm(np.gradient(heel,axis=0)*120,axis=1)
        tv = np.linalg.norm(np.gradient(toe,axis=0)*120,axis=1)
        foot = toe-heel
        pitch = np.arctan2(foot[:,1],foot[:,2])
        flat = (hv<.2)&(tv<.2)&(toe[:,1]<.05)&(pitch>math.radians(-10))&(pitch<math.radians(5))
        neutral[side] = float(np.median(pitch[flat]))
        flat_y.append(float(np.median(walk_pos[side+'tibia'][flat,1])))
    vertical_offset = TARGET_ANKLE_Y - np.mean(flat_y)*scale
    specs = [
        {'name':'walk','source':'16_15','framesZeroBased':[133,200,273],'mirror':False,
         'stanceDurations':[.5+.5*(221-200)/(273-200), .5+.5*(154-133)/(200-133)],
         'strikeSourceFramesOneBased':[134,201,274], 'toeOffSourceFramesOneBased':[222,155],
         'phaseDescription':'left heel strike 0, right heel strike .5'},
        {'name':'run','source':'16_45','framesZeroBased':[15,57,99],'mirror':True,
         'stanceDurations':[24/84,24/84],
         'strikeSourceFramesOneBased':[16,58,100], 'toeOffSourceFramesOneBased':[40,82],
         'phaseDescription':'left foot touchdown 0, right foot touchdown .5; forefoot runner'},
    ]
    clips, descriptions = [], []
    for spec in specs:
        pos, markers, c3d = source[spec['source']]
        raw, hip = body_channels(pos,markers,spec['framesZeroBased'][0],spec['framesZeroBased'][2],
                                 scale,vertical_offset,neutral)
        clip, description = bake_clip(raw,hip,spec,scale)
        description['capture'] = c3d
        clips.append(clip)
        descriptions.append(description)
    data = np.array(clips,dtype='<f4')
    assert data.shape==(2,64,18) and np.isfinite(data).all()
    args.output.parent.mkdir(parents=True,exist_ok=True)
    args.output.write_bytes(data.tobytes())
    assert args.output.stat().st_size == 9216
    metadata = {'format':'float32 little endian; no header; clip, frame, channel',
                'clips':descriptions,'channels':CHANNELS,
                'coordinates':'metres/radians; +X character left; -Z forward; +Y up',
                'yawConvention':'torsoYaw and pelvisYaw absolute relative travel; chest local yaw is their difference',
                'ankleYConvention':'actual joint above ground, grounded for rigid shoe; idle .108',
                'pelvisYConvention':'actual hip height minus standing .90',
                'retargetScale':scale,'sourceLegLengthMetres':source_leg,
                'soleNeutralPitchRadians':neutral,'verticalOffsetMetres':float(vertical_offset),
                'fkC3dMaxJointErrorMetres':fk_errors,
                'sha256':hashlib.sha256(data.tobytes()).hexdigest(),
                'sourceTerms':'http://mocap.cs.cmu.edu/'}
    args.output.with_suffix('.json').write_text(json.dumps(metadata,indent=2)+'\n',encoding='utf-8')
    for clip in descriptions:
        print(f"{clip['name']}: {clip['cycleDistanceMetres']:.7f}m/cycle, {clip['cycleDurationSeconds']:.7f}s, "
              f"{clip['naturalSpeedMetresPerSecond']:.5f}m/s; stance {clip['stanceDurations']}")
    print(f"Wrote {args.output} ({args.output.stat().st_size} bytes), verified FK against original C3D")

if __name__=='__main__':
    main()
