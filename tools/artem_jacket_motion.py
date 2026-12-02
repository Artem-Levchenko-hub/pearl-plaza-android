"""Build the editable jacket rig from ExportCast and bake its Blender response action.

    blender --background --python tools/artem_jacket_motion.py -- \
      --cast /path/to/exported/cast --blend tools/art/artem-jacket-motion.blend \
      --response app/src/main/assets/artem-jacket-motion.bin

Use --rebake with an edited .blend to update the packaged response.
"""
import argparse
from pathlib import Path
from struct import Struct, pack, unpack_from
import sys

import bpy
from mathutils import Vector


VERTEX = Struct('<3f3b5B')
HZ = 60
LIFT = .063
COAT_WIDTH = 1.19
CONTROLLER = 'Jacket response'
RESPONSE = 'Unit impulse'
LEFT, RIGHT = 'Left cloth panel', 'Right cloth panel'
KEYS = ((1, 0.), (4, .58), (7, 1.), (10, .36), (15, -.57), (19, -.23),
        (23, .25), (27, .11), (30, -.06), (34, 0.))
PALETTE = ((.365, .490, .541), (.208, .231, .278), (.761, .612, .514), (.251, .196, .220))


def smooth(x, a, b):
    t = max(0., min(1., (x - a) / (b - a)))
    return t * t * (3. - 2. * t)


def panel_weights(x, y, z, part):
    if part != 0:
        return 0., 0.
    # The game applies this same local envelope to the coat fabric and zipper together.
    front = smooth(-z, .057, .151)
    band = smooth(y, 1.035, 1.181) * (1. - smooth(y, 1.325, 1.447))
    rim = 1. - smooth(abs(x), .134, .184)
    right = smooth(x, -.074, .074)
    return front * band * rim * (1. - right), front * band * rim * right


def imported_mesh(cast):
    last = (cast / 'ranges.txt').read_text().splitlines()[-1]
    count, offset = (int(value) for value in last.split())
    indices = unpack_from('<' + 'H' * count, (cast / 'indices.bin').read_bytes(), offset)
    vertices = (cast / 'vertices.bin').read_bytes()
    used = sorted(set(indices))
    lookup = {old: slot for slot, old in enumerate(used)}
    rows = [VERTEX.unpack_from(vertices, index * VERTEX.size) for index in used]
    points = [(COAT_WIDTH * row[0], -row[2], row[1]) for row in rows]
    faces = [tuple(lookup[old] for old in indices[i:i + 3]) for i in range(0, len(indices), 3)]
    mesh = bpy.data.meshes.new('Artem game geometry')
    mesh.from_pydata(points, [], faces)
    mesh.update()
    return mesh, rows


def materials(mesh, rows, portrait):
    coat = bpy.data.materials.new('Game fabric and seams')
    coat.diffuse_color = (.18, .33, .42, 1.)
    coat.use_nodes = True
    nodes = coat.node_tree.nodes
    vertex_color = nodes.new('ShaderNodeVertexColor')
    vertex_color.layer_name = 'Game paint'
    coat_shader = nodes.get('Principled BSDF')
    coat_shader.inputs['Roughness'].default_value = .72
    coat.node_tree.links.new(vertex_color.outputs['Color'], coat_shader.inputs['Base Color'])
    head = bpy.data.materials.new('Portrait atlas')
    head.use_nodes = True
    nodes = head.node_tree.nodes
    atlas = nodes.new('ShaderNodeTexImage')
    atlas.image = bpy.data.images.load(str(portrait), check_existing=True)
    atlas.image.pack()
    head.node_tree.links.new(atlas.outputs['Color'], nodes.get('Principled BSDF').inputs['Base Color'])
    mesh.materials.append(coat)
    mesh.materials.append(head)
    color = mesh.color_attributes.new('Game paint', 'FLOAT_COLOR', 'POINT')
    uv = mesh.uv_layers.new(name='Game UV')
    for i, row in enumerate(rows):
        red, green, blue, kind = row[7:]
        tint = PALETTE[kind] if kind < len(PALETTE) else (1., 1., 1.)
        channels = tuple((value / 255. * multiplier) ** 2.2 for value, multiplier in zip((red, green, blue), tint))
        color.data[i].color = (*channels, 1.)
    for face in mesh.polygons:
        face.use_smooth = True
        face.material_index = int(rows[face.vertices[0]][10] == 5)
        for index in face.loop_indices:
            red, green, blue, _ = rows[mesh.loops[index].vertex_index][7:]
            uv.data[index].uv = ((red * 16 + (blue >> 4)) / 4095., 1. - (green * 16 + (blue & 15)) / 4095.)


def shapes(scene, actor, rows, controller):
    rest = actor.shape_key_add(name='Basis')
    left, right = actor.shape_key_add(name=LEFT), actor.shape_key_add(name=RIGHT)
    for i, row in enumerate(rows):
        x, y, z = row[:3]
        for shape, weight in zip((left, right), panel_weights(x, y, z, row[6])):
            shape.data[i].co = rest.data[i].co + Vector((0., .56 * LIFT * weight, LIFT * weight))
    for key, scale in ((left, .78), (right, -.32 * .78)):
        key.slider_min = -1.
        key.slider_max = 1.
        driver = key.driver_add('value').driver
        source = driver.variables.new()
        source.name = 'impulse'
        source.targets[0].id = controller
        source.targets[0].data_path = f'["{RESPONSE}"]'
        driver.expression = f'{scale} * impulse'
    for frame, value in KEYS:
        controller[RESPONSE] = value
        controller.keyframe_insert(data_path=f'["{RESPONSE}"]', frame=frame)
    action = controller.animation_data.action
    action.name = 'Jacket impulse'
    for curve in action.fcurves:
        for key in curve.keyframe_points:
            key.handle_left_type = key.handle_right_type = 'AUTO_CLAMPED'
    scene.frame_set(1)


def preview_setup(scene):
    scene.render.engine = 'CYCLES'
    scene.cycles.samples = 16
    scene.cycles.use_denoising = False
    scene.render.resolution_x = 720
    scene.render.resolution_y = 720
    scene.render.resolution_percentage = 100
    scene.view_settings.view_transform = 'Standard'
    scene.world = bpy.data.worlds.new('Studio')
    scene.world.color = (.19, .20, .23)

    def place(kind, name, point, aim):
        item = bpy.data.objects.new(name, kind)
        scene.collection.objects.link(item)
        item.location = point
        item.rotation_euler = (Vector(aim) - item.location).to_track_quat('-Z', 'Y').to_euler()
        return item

    camera = bpy.data.cameras.new('Jacket close-up')
    camera.lens = 55.
    scene.camera = place(camera, camera.name, (1.23, 2.34, 1.54), (0., .015, 1.28))
    for name, point, energy, size, color in (
        ('Soft key', (1.1, 2.2, 3.3), 335., 2.2, (1., .93, .85)),
        ('Fill', (-2., 1.15, 1.49), 145., 2.1, (.76, .87, 1.)),
        ('Rim', (.3, -1.8, 2.67), 260., 1.7, (.88, .94, 1.)),
    ):
        light = bpy.data.lights.new(name, 'AREA')
        light.energy, light.size, light.color = energy, size, color
        place(light, name, point, (0., 0., 1.26))


def new_rig(cast, portrait):
    bpy.ops.wm.read_factory_settings(use_empty=True)
    scene = bpy.context.scene
    scene.name = 'Artem jacket motion'
    scene.render.fps = HZ
    scene.frame_start, scene.frame_end = KEYS[0][0], KEYS[-1][0]
    mesh, rows = imported_mesh(cast)
    materials(mesh, rows, portrait)
    actor = bpy.data.objects.new('Artem in his jacket', mesh)
    scene.collection.objects.link(actor)
    controller = bpy.data.objects.new(CONTROLLER, None)
    scene.collection.objects.link(controller)
    controller.location = (.38, 0., 1.23)
    controller.empty_display_size = .10
    shapes(scene, actor, rows, controller)
    preview_setup(scene)
    bpy.context.view_layer.objects.active = actor
    actor.select_set(True)
    return scene


def bake(scene, path):
    controller = scene.objects[CONTROLLER]
    if scene.render.fps != HZ or scene.render.fps_base != 1.:
        raise ValueError('Jacket response action must use 60 fps')
    values = []
    for frame in range(scene.frame_start, scene.frame_end + 1):
        scene.frame_set(frame)
        values.append(round(max(-1., min(1., controller[RESPONSE])) * 32767))
    if len(values) < 3 or len(values) > 2 * HZ or values[0] != 0 or values[-1] != 0:
        raise ValueError('The response must start and end at rest within two seconds')
    path.write_bytes(b'ACM1' + bytes((HZ, len(values))) + pack('>' + 'h' * len(values), *values))
    scene.frame_set(scene.frame_start)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--cast', type=Path)
    parser.add_argument('--portrait', type=Path)
    parser.add_argument('--blend', type=Path, required=True)
    parser.add_argument('--response', type=Path, required=True)
    parser.add_argument('--rebake', action='store_true')
    args = parser.parse_args(sys.argv[sys.argv.index('--') + 1:])
    if args.rebake:
        bpy.ops.wm.open_mainfile(filepath=str(args.blend.resolve()))
        scene = bpy.context.scene
    else:
        if args.cast is None:
            parser.error('--cast is required when creating a rig')
        scene = new_rig(args.cast, args.portrait or args.cast / 'artem-portrait.webp')
        bpy.ops.wm.save_as_mainfile(filepath=str(args.blend.resolve()), compress=True)
    bake(scene, args.response)


if __name__ == '__main__':
    main()
