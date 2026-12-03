#!/usr/bin/env python3
"""Author the Plaza resident's editable Blender actions and bake the game's NDA1 track bank."""

import argparse
import math
from pathlib import Path
import struct
import sys
from tempfile import NamedTemporaryFile

import bpy
from mathutils import Vector


ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "app/src/main/assets"
RATE = 30
HIP, KNEE, ANKLE = .875, .485, .112
SHOULDER, ELBOW, PALM = 1.395, 1.112, .850
SHOULDER_X, HIP_X, PALM_DEPTH = .196, .089, .018
CHANNELS = (
    "hip_drop", "torso_pitch", "left_foot_forward", "right_foot_forward",
    "left_foot_lift", "right_foot_lift", "left_shoulder", "left_forearm",
    "right_shoulder", "right_forearm", "head_pitch", "head_yaw",
    "right_arm_yaw", "prop_grip", "prop_tilt", "root_forward",
)
RELAXED = (-.04, .14)
CLIPS = (
    ("COFFEE_PICKUP", "Coffee pickup", 1.2),
    ("COFFEE_SIP", "Coffee sip", 2.8),
    ("BENCH_SIT", "Bench sit", 1.2),
    ("BENCH_REST", "Bench rest", 3.4),
    ("BENCH_RISE", "Bench rise", 1.1),
    ("PHONE", "Phone", 3.4),
    ("STRETCH", "Stretch", 3.2),
    ("NEIGHBOR_WAVE", "Neighbor wave", 1.6),
    ("READ_SIGN", "Read sign", 2.6),
)
CUP_STATION = (.290, .475, 1.073)


def clamp(value, low, high):
    return max(low, min(high, value))


def reach_hand(target, root, drop, torso):
    """Invert the game shoulder/torso transforms to put the right palm on a world target."""
    x, y, z = target
    z -= HIP - drop
    y -= root
    local_y = math.cos(torso) * y + math.sin(torso) * z
    local_z = math.cos(torso) * z - math.sin(torso) * y + HIP
    side = x - SHOULDER_X
    yaw = math.atan2(side, local_y)
    forward, down = math.hypot(side, local_y), SHOULDER - local_z
    upper = SHOULDER - ELBOW
    lower = math.hypot(ELBOW - PALM, PALM_DEPTH)
    distance = clamp(math.hypot(forward, down), .002, upper + lower)
    axis = math.atan2(forward, down)
    upper_bend = math.acos(clamp((upper**2 + distance**2 - lower**2) / (2 * upper * distance), -1, 1))
    lower_bend = math.acos(clamp((lower**2 + distance**2 - upper**2) / (2 * lower * distance), -1, 1))
    forearm = axis + lower_bend + math.atan2(PALM_DEPTH, ELBOW - PALM)
    return (axis - upper_bend, forearm), yaw


def pose(*, drop=0., torso=0., feet=(0., 0.), lift=(0., 0.), left=RELAXED, right=RELAXED,
         head=(0., 0.), yaw=0., grip=0., tilt=0., root=0., palm=None):
    # Author planted footprints in world space. The game targets them relative to the moved pelvis.
    if palm is not None:
        right, yaw = reach_hand(palm, root, drop, torso)
    return (drop, torso, feet[0] - root, feet[1] - root, *lift, *left, *right, *head, yaw, grip, tilt, root)


def choreography():
    neutral = pose()
    carry = pose(torso=-.025, left=(-.08, .12), head=(-.05, .02),
                 palm=(.183, .255, 1.184), grip=1.)
    seat = pose(drop=.420, torso=-.065, feet=(.11, .04), left=(.36, .72),
                right=(.42, .83), head=(.03, -.045), root=-.24)
    sip = pose(drop=.012, torso=.055, head=(-.05, -.02), left=(-.13, .10),
               palm=(.046, .172, 1.501), grip=1., tilt=.86)
    phone = pose(drop=.013, torso=-.062, head=(-.22, -.10), left=(-.04, .23),
                 palm=(.107, .274, 1.166), grip=1., tilt=.36)
    reached = dict(drop=.05, torso=-.22, feet=(.04, .0), left=(-.20, .13),
                   head=(-.12, .12), palm=CUP_STATION, root=.082)
    return {
        "COFFEE_PICKUP": [
            (0., neutral),
            (.19, pose(drop=.018, torso=-.08, feet=(.021, .0), lift=(.025, 0.),
                       left=(-.12, .11), head=(-.11, .07), palm=(.27, .24, 1.026), root=.015)),
            (.40, pose(**reached)),
            (.53, pose(**reached, grip=1.)),
            (.75, pose(drop=.039, torso=-.14, feet=(.04, .0), left=(-.17, .13),
                       head=(-.13, .05), palm=(.276, .365, 1.192), grip=1., root=.055)),
            (1.02, pose(drop=.012, torso=-.054, feet=(.013, .0), lift=(.018, 0.),
                        left=(-.09, .08), head=(-.073, .02), palm=(.190, .269, 1.185), grip=1., root=.018)),
            (1.2, carry),
        ],
        "COFFEE_SIP": [
            (0., carry), (.37, carry),
            (.66, pose(drop=.009, torso=.014, head=(-.11, .02), left=(-.10, .14),
                       palm=(.102, .218, 1.365), grip=1., tilt=.27)),
            (.96, sip), (1.23, sip),
            (1.40, pose(drop=.010, torso=.043, head=(-.061, .01), left=(-.11, .13),
                        palm=(.052, .181, 1.491), grip=1., tilt=.72)),
            (1.87, carry), (2.12, carry),
            (2.46, pose(drop=.009, torso=-.04, head=(-.075, .04), left=(-.085, .13),
                        palm=(.235, .153, .988), grip=1., tilt=.12)),
            (2.59, pose(drop=.006, torso=-.02, right=(.23, .47), head=(-.048, .017), grip=.28)),
            (2.8, neutral),
        ],
        "BENCH_SIT": [
            (0., neutral),
            (.17, pose(drop=.026, torso=-.09, feet=(.055, .0), lift=(.038, .0),
                       left=(.12, .37), right=(.10, .32), head=(.03, .10), root=-.012)),
            (.31, pose(drop=.084, torso=-.24, feet=(.11, .022), lift=(.0, .026),
                       left=(.32, .76), right=(.35, .78), head=(.10, .13), root=-.045)),
            (.55, pose(drop=.223, torso=-.39, feet=(.11, .04), left=(.51, .91),
                       right=(.59, .96), head=(.16, .05), root=-.133)),
            (.81, pose(drop=.400, torso=-.22, feet=(.11, .04), left=(.48, .79),
                       right=(.51, .87), head=(.08, -.05), root=-.224)),
            (1.04, pose(drop=.430, torso=-.055, feet=(.11, .04), left=(.35, .69),
                        right=(.41, .81), head=(.02, -.049), root=-.247)),
            (1.2, seat),
        ],
        "BENCH_REST": [
            (0., seat),
            (.55, pose(drop=.424, torso=-.043, feet=(.11, .04), left=(.33, .69),
                       right=(.39, .81), head=(.052, -.08), root=-.24)),
            (1.20, pose(drop=.416, torso=-.011, feet=(.11, .04), left=(.32, .66),
                        right=(.42, .86), head=(.035, -.24), root=-.24)),
            (1.91, pose(drop=.421, torso=-.034, feet=(.11, .04), left=(.34, .69),
                        right=(.41, .83), head=(.01, -.12), root=-.24)),
            (2.66, pose(drop=.424, torso=-.087, feet=(.11, .04), left=(.36, .72),
                        right=(.43, .83), head=(-.036, .094), root=-.24)),
            (3.4, seat),
        ],
        "BENCH_RISE": [
            (0., seat),
            (.18, pose(drop=.424, torso=-.29, feet=(.11, .04), left=(.35, .63),
                       right=(.38, .66), head=(.12, -.02), root=-.217)),
            (.41, pose(drop=.278, torso=-.43, feet=(.11, .04), left=(.33, .50),
                       right=(.40, .58), head=(.15, .02), root=-.105)),
            (.66, pose(drop=.094, torso=-.20, feet=(.11, .04), left=(.13, .34),
                       right=(.16, .40), head=(.10, .005), root=-.010)),
            (.81, pose(drop=.042, torso=-.095, feet=(.055, .04), lift=(.028, 0.),
                       left=(-.03, .17), right=(.08, .26), head=(.035, .01), root=.013)),
            (.96, pose(drop=.017, torso=-.038, feet=(0., .016), lift=(0., .018),
                       left=(-.04, .14), right=(.015, .19), head=(.016, 0.), root=.006)),
            (1.1, neutral),
        ],
        "PHONE": [
            (0., neutral),
            (.22, pose(drop=.012, torso=-.022, right=(.24, .96), head=(-.09, .09), yaw=.12)),
            (.42, pose(drop=.022, torso=-.07, palm=(.256, .075, .961), grip=1.,
                       head=(-.12, .08), tilt=.18)),
            (.81, phone), (1.10, phone),
            (1.33, pose(drop=.014, torso=-.067, head=(-.25, -.087), left=(-.01, .30),
                        palm=(.093, .267, 1.177), grip=.91, tilt=.29)),
            (1.53, phone),
            (1.86, pose(drop=.013, torso=-.051, head=(-.19, -.11), left=(.03, .37),
                        palm=(.104, .285, 1.194), grip=.83, tilt=.49)),
            (2.22, phone),
            (2.81, pose(drop=.015, torso=-.051, head=(-.14, .024),
                        palm=(.228, .171, 1.086), grip=1., tilt=.16)),
            (3.09, pose(drop=.01, torso=-.025, right=(.20, .85), head=(-.07, .043), yaw=.12, grip=.23)),
            (3.4, neutral),
        ],
        "STRETCH": [
            (0., neutral),
            (.34, pose(drop=.037, torso=-.09, feet=(.06, -.021), lift=(.027, 0.),
                       left=(-.18, .28), right=(-.21, .30), head=(-.08, -.03), root=-.017)),
            (.69, pose(drop=.039, torso=-.026, feet=(.086, -.035), left=(.78, 1.78),
                       right=(1.02, 1.94), head=(.02, -.072), yaw=.30, root=-.012)),
            (1.06, pose(drop=.020, torso=.090, feet=(.086, -.035), left=(2.55, 2.89),
                        right=(2.81, 3.06), head=(.10, -.035), yaw=.24, root=.011)),
            (1.49, pose(drop=.014, torso=.142, feet=(.086, -.035), left=(2.82, 3.08),
                        right=(2.93, 3.17), head=(.035, .07), yaw=.19, root=.029)),
            (1.95, pose(drop=.026, torso=.11, feet=(.086, -.035), left=(2.69, 2.89),
                        right=(2.87, 3.22), head=(-.024, .10), yaw=.26, root=.018)),
            (2.36, pose(drop=.039, torso=.026, feet=(.086, -.035), left=(1.95, 2.14),
                        right=(2.24, 2.33), head=(-.04, .05), yaw=.36, root=.006)),
            (2.76, pose(drop=.031, torso=-.041, feet=(.04, -.020), lift=(.025, 0.),
                        left=(.35, .64), right=(.55, .91), head=(-.015, .013), yaw=.13, root=-.005)),
            (3.2, neutral),
        ],
        "NEIGHBOR_WAVE": [
            (0., neutral),
            (.22, pose(drop=.017, torso=-.028, feet=(.025, -.045), lift=(0., .014),
                       left=(-.10, .11), right=(.55, 1.71), head=(.035, .22), yaw=.42)),
            (.45, pose(drop=.018, torso=.028, feet=(.031, -.055), left=(-.12, .15),
                       right=(1.23, 2.83), head=(.06, .27), yaw=.90, root=.011)),
            (.63, pose(drop=.015, torso=.035, feet=(.031, -.055), left=(-.12, .14),
                       right=(1.21, 2.47), head=(.073, .26), yaw=.94, root=.014)),
            (.81, pose(drop=.018, torso=.021, feet=(.031, -.055), left=(-.11, .15),
                       right=(1.26, 3.03), head=(.01, .245), yaw=.70, root=.011)),
            (.99, pose(drop=.015, torso=.023, feet=(.031, -.055), left=(-.09, .15),
                       right=(1.18, 2.56), head=(-.022, .22), yaw=.90, root=.014)),
            (1.21, pose(drop=.016, torso=-.014, feet=(.031, -.055), left=(-.06, .13),
                        right=(.89, 2.32), head=(.005, .17), yaw=.55, root=.010)),
            (1.42, pose(drop=.012, torso=-.026, feet=(.02, -.015), lift=(0., .011),
                        left=(-.055, .15), right=(.28, .83), head=(.021, .09), yaw=.20)),
            (1.6, neutral),
        ],
        "READ_SIGN": [
            (0., neutral),
            (.27, pose(drop=.018, torso=-.095, feet=(.037, -.017), lift=(.028, 0.),
                       left=(.06, .24), right=(-.11, .16), head=(.07, -.19), root=.013)),
            (.64, pose(drop=.029, torso=-.20, feet=(.074, -.026), left=(.17, .42),
                       right=(-.13, .16), head=(.22, -.28), root=.041)),
            (1.12, pose(drop=.029, torso=-.193, feet=(.074, -.026), left=(.13, .36),
                        right=(-.14, .16), head=(.15, -.11), root=.041)),
            (1.55, pose(drop=.036, torso=-.22, feet=(.074, -.026), left=(.09, .29),
                        right=(-.10, .15), head=(.095, .20), root=.052)),
            (1.92, pose(drop=.033, torso=-.19, feet=(.074, -.026), left=(.06, .21),
                        right=(-.08, .15), head=(.14, .23), root=.043)),
            (2.26, pose(drop=.022, torso=-.094, feet=(.039, -.015), lift=(.027, 0.),
                        left=(.025, .19), right=(-.03, .155), head=(.085, .095), root=.026)),
            (2.6, neutral),
        ],
    }


def group(name):
    value = bpy.data.collections.new(name)
    bpy.context.scene.collection.children.link(value)
    return value


def add_object(collection, obj):
    for old in tuple(obj.users_collection):
        old.objects.unlink(obj)
    collection.objects.link(obj)
    return obj


def make_rig(collection):
    rig = bpy.data.objects.new("Plaza resident rig", bpy.data.armatures.new("NPC game skeleton"))
    collection.objects.link(rig)
    bpy.context.view_layer.objects.active = rig
    rig.select_set(True)
    bpy.ops.object.mode_set(mode="EDIT")

    def bone(name, start, end, parent=None, use_deform=True):
        joint = rig.data.edit_bones.new(name)
        joint.head, joint.tail = start, end
        joint.roll = 0.
        joint.use_deform = use_deform
        if parent:
            joint.parent = rig.data.edit_bones[parent]

    bone("Root", (0, 0, 0), (0, .15, 0), use_deform=False)
    bone("Pelvis", (0, 0, HIP), (0, .14, HIP), "Root", False)
    bone("Torso", (0, 0, HIP), (0, 0, SHOULDER), "Pelvis")
    pivot = (0, .014, 1.52)
    bone("Head turn", pivot, (0, .075, 1.52), "Torso", False)
    bone("Head", pivot, (0, .014, 1.68), "Head turn")
    bone("Right shoulder turn", (SHOULDER_X, 0, SHOULDER), (SHOULDER_X, .10, SHOULDER), "Torso", False)
    for side, sign in (("L", -1), ("R", 1)):
        leg_x, arm_x = sign * HIP_X, sign * SHOULDER_X
        bone(f"Thigh.{side}", (leg_x, 0, HIP), (leg_x, 0, KNEE), "Pelvis")
        bone(f"Shin.{side}", (leg_x, 0, KNEE), (leg_x, 0, ANKLE), f"Thigh.{side}")
        bone(f"Foot.{side}", (leg_x, 0, ANKLE), (leg_x, .12, ANKLE), f"Shin.{side}")
        arm_parent = "Torso" if side == "L" else "Right shoulder turn"
        bone(f"Upper arm.{side}", (arm_x, 0, SHOULDER), (arm_x, 0, ELBOW), arm_parent)
        bone(f"Forearm.{side}", (arm_x, 0, ELBOW), (arm_x, 0, PALM), f"Upper arm.{side}")
    bone("Right prop grip", (SHOULDER_X, -PALM_DEPTH, PALM),
         (SHOULDER_X, -PALM_DEPTH, PALM - .10), "Forearm.R", False)
    bpy.ops.object.mode_set(mode="OBJECT")
    rig.data.display_type = "STICK"
    for part in rig.pose.bones:
        part.rotation_mode = "XYZ"
    for name, value in zip(CHANNELS, pose()):
        rig[name] = value
        rig.id_properties_ui(name).update(
            description=name.replace("_", " "),
            soft_min=-1. if name != "prop_grip" else 0.,
            soft_max=3.25 if "arm" in name or "shoulder" in name else 1.,
            precision=3,
        )
    return rig


def driver(owner, path, rig, expression, variables, index=None):
    curve = owner.driver_add(path) if index is None else owner.driver_add(path, index)
    curve.driver.type = "SCRIPTED"
    for alias, channel in variables.items():
        variable = curve.driver.variables.new()
        variable.name = alias
        variable.type = "SINGLE_PROP"
        variable.targets[0].id = rig
        variable.targets[0].data_path = f'["{channel}"]'
    curve.driver.expression = expression


def connect_rig(rig):
    bones = rig.pose.bones
    driver(bones["Root"], "location", rig, "f", {"f": "root_forward"}, 1)
    driver(bones["Pelvis"], "location", rig, "-d", {"d": "hip_drop"}, 2)
    driver(bones["Torso"], "rotation_euler", rig, "p", {"p": "torso_pitch"}, 0)
    driver(bones["Head"], "rotation_euler", rig, "p", {"p": "head_pitch"}, 0)
    driver(bones["Head turn"], "rotation_euler", rig, "-y", {"y": "head_yaw"}, 2)
    driver(bones["Right shoulder turn"], "rotation_euler", rig, "-y", {"y": "right_arm_yaw"}, 2)
    thigh, shin = HIP - KNEE, KNEE - ANKLE
    # Keep to Blender's simple expression operators so the saved rig works with script auto-run off.
    vertical = f"({HIP-ANKLE:.6f}-d-l)"
    squared = f"max(.000001,min({(thigh+shin)**2:.9f},f*f+{vertical}*{vertical}))"
    length = f"sqrt({squared})"
    axis = f"atan2(f,{vertical})"
    knee = f"-acos(max(-1,min(1,({squared}-{thigh**2+shin**2:.9f})/{2*thigh*shin:.6f})))"
    for short, side in (("L", "left"), ("R", "right")):
        driver(bones[f"Upper arm.{short}"], "rotation_euler", rig, "u", {"u": f"{side}_shoulder"}, 0)
        driver(bones[f"Forearm.{short}"], "rotation_euler", rig, "f-u",
               {"f": f"{side}_forearm", "u": f"{side}_shoulder"}, 0)
        variables = {"f": f"{side}_foot_forward", "l": f"{side}_foot_lift", "d": "hip_drop"}
        bends = []
        for first, other in ((thigh, shin), (shin, thigh)):
            bends.append(f"acos(max(-1,min(1,({first**2-other**2:.9f}+{squared})/({2*first:.6f}*{length}))))")
        driver(bones[f"Thigh.{short}"], "rotation_euler", rig, f"{axis}+{bends[0]}", variables, 0)
        driver(bones[f"Shin.{short}"], "rotation_euler", rig, knee, variables, 0)
        driver(bones[f"Foot.{short}"], "rotation_euler", rig, f"-{axis}+{bends[1]}", variables, 0)


def material(name, color, roughness=.5, metallic=0.):
    value = bpy.data.materials.new(name)
    value.diffuse_color = (*color, 1.)
    value.use_nodes = True
    shader = value.node_tree.nodes.get("Principled BSDF")
    shader.inputs["Base Color"].default_value = (*color, 1.)
    shader.inputs["Roughness"].default_value = roughness
    shader.inputs["Metallic"].default_value = metallic
    return value


def resident_mesh(collection, rig, bank):
    payload = bank.read_bytes()
    if payload[:5] != b"NPC1\x06":
        raise ValueError("Expected the shipped six-model NPC1 pedestrian mesh bank")
    # The second shipped model is Mira's default render skin.
    count, index_count = struct.unpack_from("<II", payload, 5)
    start = 13 + 20 * count + 2 * index_count
    count, index_count = struct.unpack_from("<II", payload, start)
    start += 8
    positions, normals, parts, colors = [], [], [], []
    linear = [(v / 255 / 12.92 if v <= 10 else ((v / 255 + .055) / 1.055)**2.4) for v in range(256)]
    for i in range(count):
        x, y, z, nx, ny, nz, part, r, g, b, _ = struct.unpack_from("<fffbbbBBBBB", payload, start + 20 * i)
        positions.append((x, -z, y))
        normals.append(Vector((nx, -nz, ny)).normalized())
        parts.append(part)
        colors.append((linear[r], linear[g], linear[b], 1.))
    indices = struct.unpack_from(f"<{index_count}H", payload, start + 20 * count)
    mesh = bpy.data.meshes.new("Mira | shipped resident mesh")
    mesh.from_pydata(positions, [], list(zip(indices[::3], indices[1::3], indices[2::3])))
    mesh.update()
    for polygon in mesh.polygons:
        polygon.use_smooth = True
    mesh.normals_split_custom_set_from_vertices(normals)
    data = mesh.color_attributes.new(name="Baked NPC color", type="FLOAT_COLOR", domain="POINT")
    data.data.foreach_set("color", [value for sample in colors for value in sample])
    obj = bpy.data.objects.new("Mira | editable skinned mesh", mesh)
    collection.objects.link(obj)
    obj.parent = rig
    shader = material("NPC bank colors", (.46, .41, .36), .72)
    paint = shader.node_tree.nodes.new("ShaderNodeVertexColor")
    paint.layer_name = data.name
    shader.node_tree.links.new(paint.outputs["Color"], shader.node_tree.nodes.get("Principled BSDF").inputs["Base Color"])
    obj.data.materials.append(shader)
    parts_by_name = ("Torso", "Thigh.L", "Shin.L", "Foot.L", "Thigh.R", "Shin.R", "Foot.R",
                     "Upper arm.L", "Forearm.L", "Upper arm.R", "Forearm.R", "Head")
    for part, name in enumerate(parts_by_name):
        weights = obj.vertex_groups.new(name=name)
        weights.add([i for i, p in enumerate(parts) if p == part], 1., "REPLACE")
    skin = obj.modifiers.new("Game-part skinning", "ARMATURE")
    skin.object = rig


def action_name(clip):
    return "NDA1 | " + clip


def create_actions(rig, scene):
    animation = rig.animation_data_create()
    keys = choreography()
    for clip, _, _ in CLIPS:
        action = bpy.data.actions.new(action_name(clip))
        action.use_fake_user = True
        animation.action = action
        for seconds, sample in keys[clip]:
            for channel, value in zip(CHANNELS, sample):
                rig[channel] = value
                rig.keyframe_insert(data_path=f'["{channel}"]', frame=1 + seconds * RATE,
                                    group="Feet and weight" if channel in CHANNELS[:6] or channel == "root_forward"
                                    else "Hands and gaze")
        for curve in action.fcurves:
            for point in curve.keyframe_points:
                point.interpolation = "BEZIER"
                point.handle_left_type = point.handle_right_type = "AUTO_CLAMPED"
        animation.action = None
    track = animation.nla_tracks.new()
    track.name = "Preview timeline | original actions"
    frame = 1
    starts = {}
    for clip, label, seconds in CLIPS:
        starts[clip] = frame
        strip = track.strips.new(label, frame, bpy.data.actions[action_name(clip)])
        strip.extrapolation = "NOTHING"
        scene.timeline_markers.new(label, frame=frame)
        frame += round(seconds * RATE) + (0 if clip in ("COFFEE_PICKUP", "BENCH_SIT", "BENCH_REST") else 12)
    scene.frame_start, scene.frame_end = 1, frame - 12
    return starts


def export_actions(path):
    payload = bytearray(struct.pack(">4sB", b"NDA1", len(CLIPS)))
    for ordinal, (clip, _, duration) in enumerate(CLIPS, 1):
        action = bpy.data.actions[action_name(clip)]
        curves = [action.fcurves.find(f'["{channel}"]') for channel in CHANNELS]
        count = round(duration * RATE) + 1
        payload.extend(struct.pack(">BHf", ordinal, count, duration))
        for frame in range(1, count + 1):
            payload.extend(struct.pack(">16f", *(curve.evaluate(frame) for curve in curves)))
    path.parent.mkdir(parents=True, exist_ok=True)
    if not path.exists() or path.read_bytes() != payload:
        temporary = NamedTemporaryFile(dir=path.parent, prefix=path.name + ".", delete=False)
        pending = Path(temporary.name)
        try:
            with temporary:
                temporary.write(payload)
            pending.replace(path)
        finally:
            pending.unlink(missing_ok=True)
    print(f"Exported {len(CLIPS)} editable Blender actions at {RATE} Hz to {path} ({len(payload)} bytes)")


def box(collection, name, location, size, surface, bevel=.008, parent=None):
    bpy.ops.mesh.primitive_cube_add(size=1., location=location)
    obj = add_object(collection, bpy.context.object)
    obj.name = name
    obj.scale = size
    bpy.ops.object.transform_apply(location=False, rotation=False, scale=True)
    obj.data.materials.append(surface)
    if bevel > 0.:
        edge = obj.modifiers.new("Rounded edges", "BEVEL")
        edge.width, edge.segments = bevel, 3
        obj.modifiers.new("Weighted surface normals", "WEIGHTED_NORMAL")
    obj.parent = parent
    return obj


def cup(collection, name, location, paper, lid):
    holder = bpy.data.objects.new(name, None)
    collection.objects.link(holder)
    holder.location = location
    for label, bottom, top, depth, z, surface in (
        ("Paper cup", .032, .043, .112, .0, paper), ("Dark lid", .045, .044, .012, .061, lid),
    ):
        bpy.ops.mesh.primitive_cone_add(vertices=32, radius1=bottom, radius2=top, depth=depth, location=(0, 0, z))
        item = add_object(collection, bpy.context.object)
        item.name = label
        item.parent = holder
        item.data.materials.append(surface)
        for polygon in item.data.polygons:
            polygon.use_smooth = len(polygon.vertices) == 4
    return holder


def attach_to_hand(obj, rig):
    follow = obj.constraints.new("COPY_LOCATION")
    follow.target = rig
    follow.subtarget = "Right prop grip"
    driver(obj, "rotation_euler", rig, "tilt", {"tilt": "prop_tilt"}, 0)


def visibility(objects, interval):
    first, last = interval
    for obj in objects:
        for frame, hidden in ((1, first > 1), (first, False), (last + 1, True)):
            obj.hide_render = obj.hide_viewport = hidden
            obj.keyframe_insert(data_path="hide_render", frame=frame)
            obj.keyframe_insert(data_path="hide_viewport", frame=frame)


def preview_objects(collection, rig, starts):
    concrete = material("Warm paving", (.39, .39, .36), .68)
    timber = material("Bench larch", (.38, .21, .105), .54)
    frame = material("Graphite steel", (.067, .080, .083), .39, .30)
    paper = material("Coffee cup terracotta", (.47, .13, .064), .64)
    enamel = material("Counter enamel", (.105, .215, .216), .48)
    sign = material("Sign ivory", (.70, .74, .65), .48)
    glass = material("Phone glass", (.08, .17, .24), .23)
    box(collection, "Paving", (0, 0, -.05), (60, 60, .09), concrete, 0.)

    coffee_group = [
        box(collection, "Counter cabinet", (.426, .61, .50), (.47, .40, .98), enamel),
        box(collection, "Counter top", (.426, .61, .991), (.54, .47, .052), frame),
    ]
    parking_cup = cup(collection, "Cup at counter", CUP_STATION, paper, frame)
    held_cup = cup(collection, "Cup in palm", (0, 0, 0), paper, frame)
    attach_to_hand(held_cup, rig)
    pickup, sip = starts["COFFEE_PICKUP"], starts["COFFEE_SIP"]
    visibility(coffee_group, (pickup, sip + round(2.8 * RATE)))
    visibility(parking_cup.children, (pickup, pickup + round(.47 * RATE)))
    visibility(held_cup.children, (pickup + round(.47 * RATE) + 1, sip + round(2.52 * RATE)))

    bench = []
    for i in range(4):
        bench.append(box(collection, f"Seat slat {i + 1}", (0, -.418 + i * .075, .397),
                         (1.16, .065, .044), timber))
    for i in range(3):
        bench.append(box(collection, f"Back slat {i + 1}", (0, -.467, .547 + i * .076),
                         (1.16, .04, .061), timber))
    for i, x in enumerate((-.45, .45), 1):
        bench.append(box(collection, f"Bench post {i}", (x, -.47, .364), (.042, .051, .72), frame))
        bench.append(box(collection, f"Bench foot {i}", (x, -.226, .190), (.042, .049, .37), frame))
        bench.append(box(collection, f"Bench rail {i}", (x, -.345, .366), (.045, .31, .038), frame))
    visibility(bench, (starts["BENCH_SIT"], starts["BENCH_RISE"] + round(1.1 * RATE)))

    handset = bpy.data.objects.new("Phone in palm", None)
    collection.objects.link(handset)
    attach_to_hand(handset, rig)
    phone = [
        box(collection, "Phone case", (0., .004, .026), (.073, .014, .145), frame, .006, handset),
        box(collection, "Phone screen", (0., -.004, .027), (.063, .003, .133), glass, .005, handset),
    ]
    visibility(phone, (starts["PHONE"] + round(.33 * RATE), starts["PHONE"] + round(2.98 * RATE)))

    board = [
        box(collection, "District directory post", (0., .89, .68), (.055, .052, 1.36), frame),
        box(collection, "District directory", (0., .89, 1.52), (.51, .045, .37), enamel),
    ]
    for side, y, turn in (("Resident side", .865, 0.), ("Walkway side", .915, math.pi)):
        offset = -.006 if turn == 0. else .006
        board.append(box(collection, f"{side} | directory panel", (0., y, 1.474), (.43, .007, .186), sign, .004))
        for label, z, size, surface in (("PLAZA", 1.61, .071, sign), ("SOUTH ENTRY", 1.494, .036, enamel),
                                         ("MATISOV CANAL", 1.429, .036, enamel)):
            text = bpy.data.curves.new(label, "FONT")
            text.body, text.align_x, text.size = label, "CENTER", size
            caption = bpy.data.objects.new(f"{side} | {label}", text)
            collection.objects.link(caption)
            caption.location, caption.rotation_euler = (0., y + offset, z), (math.pi / 2, 0., turn)
            caption.data.materials.append(surface)
            board.append(caption)
    visibility(board, (starts["READ_SIGN"], starts["READ_SIGN"] + round(2.6 * RATE)))


def light(collection, name, position, power, color, size):
    data = bpy.data.lights.new(name, "AREA")
    data.energy, data.color, data.shape, data.size = power, color, "DISK", size
    obj = bpy.data.objects.new(name, data)
    collection.objects.link(obj)
    obj.location = position
    obj.rotation_euler = (Vector((0., .1, 1.)) - obj.location).to_track_quat("-Z", "Y").to_euler()


def preview_camera(collection, scene):
    def camera(name, position, target):
        obj = bpy.data.objects.new(name, bpy.data.cameras.new(name))
        collection.objects.link(obj)
        obj.location = position
        obj.rotation_euler = (Vector(target) - obj.location).to_track_quat("-Z", "Y").to_euler()
        obj.data.type, obj.data.ortho_scale = "ORTHO", 2.50
        return obj

    scene.camera = camera("Action study camera", (-1.7, 4., 1.82), (0., .08, 1.08))
    scene.timeline_markers["Coffee pickup"].camera = scene.camera
    scene.timeline_markers["Read sign"].camera = camera("Directory side camera", (-2.8, 3.2, 1.82), (0., .23, 1.08))
    light(collection, "Soft sun", (-2.8, 2.1, 4.4), 450, (1., .89, .77), 3.1)
    light(collection, "Pavement fill", (2., 2.2, 2.6), 185, (.82, .9, 1.), 2.6)
    light(collection, "Courtyard reflection", (.9, -2.4, 3.3), 320, (1., .92, .83), 2.2)
    scene.world.use_nodes = True
    scene.world.node_tree.nodes.get("Background").inputs["Color"].default_value = (.45, .48, .48, 1.)
    scene.world.node_tree.nodes.get("Background").inputs["Strength"].default_value = .34


def build(blend, bank):
    # This is a new standalone scene. Call the exporter directly when revising the saved actions.
    bpy.ops.wm.read_factory_settings(use_empty=True)
    scene = bpy.context.scene
    scene.name = "Pearl Plaza | resident actions"
    scene.world = bpy.data.worlds.new("Plaza study world")
    scene.unit_settings.system = "METRIC"
    scene.render.fps, scene.render.fps_base = RATE, 1.
    scene.render.engine = "CYCLES"
    scene.cycles.samples = 64
    scene.cycles.use_denoising = False
    scene.render.resolution_x, scene.render.resolution_y = 648, 720
    scene.render.resolution_percentage = 100
    scene.render.image_settings.file_format = "PNG"
    cast = group("Resident rig and mesh")
    stage = group("Preview scenery and hand props")
    lights = group("Preview camera and lighting")
    rig = make_rig(cast)
    connect_rig(rig)
    resident_mesh(cast, rig, bank)
    starts = create_actions(rig, scene)
    preview_objects(stage, rig, starts)
    preview_camera(lights, scene)
    notes = bpy.data.texts.new("Editing and exporting")
    notes.write(
        "Plaza resident actions at 30 frames per second\n"
        "The Nonlinear Animation editor shows the preview sequence. You can edit each clip in the Action\n"
        "Editor. The selected rig's keyed Custom Properties drive the body and the hand props.\n"
        "The skin is Mira's shipped game mesh. Blender forward is +Y, game forward is −Z.\n"
        "Foot offsets in the baked tracks are relative to the animated root.\n\n"
        "From the project root, re-export edited keys with\n"
        "blender -b Pearl-Plaza-NPC-Animations.blend --python tools/npc_daily_clips.py -- --export-only\n"
    )
    scene.frame_set(starts["COFFEE_SIP"] + RATE)
    bpy.ops.object.select_all(action="DESELECT")
    rig.select_set(True)
    bpy.context.view_layer.objects.active = rig
    for screen in bpy.data.screens:
        for area in screen.areas:
            if area.type == "VIEW_3D":
                area.spaces.active.region_3d.view_perspective = "CAMERA"
    blend.parent.mkdir(parents=True, exist_ok=True)
    bpy.context.preferences.filepaths.save_version = 0
    bpy.ops.wm.save_as_mainfile(filepath=str(blend), compress=True)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--blend", type=Path, default=ROOT / "tools/art/npc-daily-actions.blend")
    parser.add_argument("--export", type=Path, default=ASSETS / "npc-daily-clips.bin")
    parser.add_argument("--bank", type=Path, default=ASSETS / "pedestrians.bin")
    parser.add_argument("--export-only", action="store_true")
    args = parser.parse_args(sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else [])
    if not args.export_only:
        build(args.blend.resolve(), args.bank.resolve())
    export_actions(args.export.resolve())


if __name__ == "__main__":
    main()
