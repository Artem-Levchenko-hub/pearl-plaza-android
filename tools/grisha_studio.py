"""Open the exact Grisha game meshes as a lit, editable Blender character."""
from argparse import ArgumentParser
import math
from pathlib import Path
import struct
import sys

import bpy
from mathutils import Vector


VERTEX = struct.Struct("<3f3b5B")
BONES = (
    ("Корпус", None, (0, .875, 0), (0, 1.44, 0)),
    ("Бедро.L", 0, (-.089, .875, 0), (-.089, .485, 0)),
    ("Голень.L", 1, (-.089, .485, 0), (-.089, .112, 0)),
    ("Стопа.L", 2, (-.089, .112, 0), (-.089, .035, -.135)),
    ("Бедро.R", 0, (.089, .875, 0), (.089, .485, 0)),
    ("Голень.R", 4, (.089, .485, 0), (.089, .112, 0)),
    ("Стопа.R", 5, (.089, .112, 0), (.089, .035, -.135)),
    ("Плечо.L", 0, (-.183, 1.395, 0), (-.183, 1.112, 0)),
    ("Предплечье.L", 7, (-.183, 1.112, 0), (-.183, .85, 0)),
    ("Плечо.R", 0, (.183, 1.395, 0), (.183, 1.112, 0)),
    ("Предплечье.R", 9, (.183, 1.112, 0), (.183, .85, 0)),
    ("Голова", 0, (0, 1.44, .014), (0, 1.75, .014)),
)
SWATCHES = ((32, 33, 36), (53, 59, 70), (211, 169, 145), (35, 30, 29))


def blender_axis(x, y, z):
    return x, -z, y


def read_mesh(path, expected):
    data = path.read_bytes()
    magic, vertices, indices = struct.unpack_from("<4sII", data)
    start = 12 + vertices * VERTEX.size
    if magic != expected or len(data) != start + 2 * indices or indices % 3:
        raise ValueError(f"Invalid mesh {path}")
    return (list(VERTEX.iter_unpack(data[12:start])),
            list(struct.iter_unpack("<3H", data[start:])))


def srgb(value):
    value /= 255.
    return value / 12.92 if value <= .04045 else ((value + .055) / 1.055) ** 2.4


def material(name, tint, roughness, metal=0.):
    mat = bpy.data.materials.new(name)
    mat.use_nodes = True
    mat.diffuse_color = (*tint, 1.)
    shader = mat.node_tree.nodes.get("Principled BSDF")
    shader.inputs["Base Color"].default_value = (*tint, 1.)
    shader.inputs["Roughness"].default_value = roughness
    shader.inputs["Metallic"].default_value = metal
    return mat, shader


def colored(name, tint, roughness, metal=0.):
    mat, shader = material(name, tint, roughness, metal)
    nodes = mat.node_tree.nodes
    color = nodes.new("ShaderNodeVertexColor")
    color.layer_name = "Цвет"
    mat.node_tree.links.new(color.outputs["Color"], shader.inputs["Base Color"])
    return mat, shader


def skin_scattering(shader):
    shader.inputs["Subsurface Weight"].default_value = .075
    shader.inputs["Subsurface Radius"].default_value = (1., .44, .24)
    shader.inputs["Subsurface Scale"].default_value = .006


def surface_materials(image):
    skin, skin_bsdf = colored("Кожа · уши, кисти", (.42, .23, .16), .46)
    skin_scattering(skin_bsdf)
    portrait, face = material("Кожа · портрет", (.42, .23, .16), .43)
    hair, hair_bsdf = material("Волосы · пряди", (.055, .034, .021), .65)
    skin_scattering(face)
    hair_bsdf.inputs["Anisotropic"].default_value = .28
    hair_bsdf.inputs["Specular IOR Level"].default_value = .28
    for mat, shader, strength, height in ((portrait, face, .32, .00025),
                                          (hair, hair_bsdf, .39, .00044)):
        nodes, links = mat.node_tree.nodes, mat.node_tree.links
        texture = nodes.new("ShaderNodeTexImage")
        texture.image = image
        bump = nodes.new("ShaderNodeBump")
        bump.inputs["Strength"].default_value = strength
        bump.inputs["Distance"].default_value = height
        links.new(texture.outputs["Color"], shader.inputs["Base Color"])
        links.new(texture.outputs["Alpha"], bump.inputs["Height"])
        links.new(bump.outputs["Normal"], shader.inputs["Normal"])
    cloth, _ = colored("Трикотаж и деним", (.038, .041, .05), .83)
    soles, _ = colored("Обувь", (.026, .028, .031), .67)
    metal, metal_bsdf = colored("Тонкая металлическая оправа", (.13, .14, .15), .24, .74)
    # Blackened wire catches a readable narrow reflection in the portrait light.
    metal_bsdf.inputs["Coat Weight"].default_value = .38
    eye, eye_bsdf = colored("Слёзная плёнка и радужка", (.15, .18, .20), .19)
    eye_bsdf.inputs["Coat Weight"].default_value = .57
    eye_bsdf.inputs["Coat Roughness"].default_value = .10
    plastic, plastic_bsdf = colored("Белый пластик", (.72, .72, .69), .29)
    plastic_bsdf.inputs["Coat Weight"].default_value = .32
    lens, lens_bsdf = material("Прозрачные линзы", (.97, .986, 1.), .085, 1.)
    nodes, links = lens.node_tree.nodes, lens.node_tree.links
    clear = nodes.new("ShaderNodeBsdfTransparent")
    fresnel = nodes.new("ShaderNodeFresnel")
    fresnel.inputs["IOR"].default_value = 1.44
    coating = nodes.new("ShaderNodeMath")
    coating.operation = "MULTIPLY"
    coating.inputs[1].default_value = .52
    blend = nodes.new("ShaderNodeMixShader")
    links.new(fresnel.outputs["Fac"], coating.inputs[0])
    links.new(coating.outputs[0], blend.inputs[0])
    links.new(clear.outputs[0], blend.inputs[1])
    links.new(lens_bsdf.outputs[0], blend.inputs[2])
    links.new(blend.outputs[0], nodes.get("Material Output").inputs["Surface"])
    return [skin, portrait, hair, cloth, soles, metal, eye, plastic, lens]


def face_material(triangle, head):
    mode = triangle[0][10]
    if mode == 6:
        return 8
    if mode == 5:
        return 2 if triangle[0][8] >= 128 else 1
    x = abs(sum(row[0] for row in triangle) / 3)
    y = sum(row[1] for row in triangle) / 3
    z = sum(row[2] for row in triangle) / 3
    r, g, b = (sum(row[index] for row in triangle) / 3 for index in range(7, 10))
    if not head:
        if triangle[0][6] in (3, 6):
            return 4
        return 0 if r > 130 and r - g > 13 else 3
    if x < .06 and 1.613 < y < 1.644 and z < -.062:
        return 6
    if min(r, g, b) > 180 and r - b < 20:
        return 7
    if max(r, g, b) < 112:
        return 5 if 1.57 < y < 1.668 and z < .025 else 3
    return 0


def make_rig():
    armature = bpy.data.armatures.new("Скелет Гриши")
    rig = bpy.data.objects.new("Гриша", armature)
    bpy.context.collection.objects.link(rig)
    bpy.context.view_layer.objects.active = rig
    rig.select_set(True)
    bpy.ops.object.mode_set(mode="EDIT")
    for name, parent, base, tip in BONES:
        bone = armature.edit_bones.new(name)
        bone.head = blender_axis(*base)
        bone.tail = blender_axis(*tip)
        if parent is not None:
            bone.parent = armature.edit_bones[BONES[parent][0]]
    bpy.ops.object.mode_set(mode="OBJECT")
    rig.select_set(False)
    rig.show_in_front = False
    return rig


def mesh_object(name, rows, triangles, materials, rig, head, glass=False, portrait=None):
    triangles = [triangle for triangle in triangles if (rows[triangle[0]][10] == 6) == glass]
    used = sorted({index for triangle in triangles for index in triangle})
    mapping = {source: target for target, source in enumerate(used)}
    rows = [rows[index] for index in used]
    triangles = [tuple(mapping[index] for index in triangle) for triangle in triangles]
    mesh = bpy.data.meshes.new(name)
    mesh.from_pydata([blender_axis(*row[:3]) for row in rows], [], triangles)
    for mat in materials:
        mesh.materials.append(mat)
    colors = mesh.color_attributes.new(name="Цвет", type="FLOAT_COLOR", domain="POINT")
    uv = mesh.uv_layers.new(name="Атлас")
    for index, row in enumerate(rows):
        r, g, b = row[7:10]
        if row[10] < 4:
            swatch = SWATCHES[row[10]]
            r, g, b = (int(raw * base / 255.) for raw, base in zip((r, g, b), swatch))
        colors.data[index].color = (srgb(r), srgb(g), srgb(b), 1.)
    for polygon in mesh.polygons:
        polygon.use_smooth = True
        polygon.material_index = face_material([rows[index] for index in polygon.vertices], head)
        for loop in polygon.loop_indices:
            r, g, b = rows[mesh.loops[loop].vertex_index][7:10]
            uv.data[loop].uv = ((r * 16 + (b >> 4)) / 4095, 1. - (g * 16 + (b & 15)) / 4095)
    mesh.normals_split_custom_set_from_vertices([
        Vector(blender_axis(*row[3:6])).normalized() for row in rows
    ])
    obj = bpy.data.objects.new(name, mesh)
    bpy.context.collection.objects.link(obj)
    for part, (bone, _, _, _) in enumerate(BONES):
        vertices = [index for index, row in enumerate(rows) if min(row[6], len(BONES) - 1) == part]
        if vertices:
            obj.vertex_groups.new(name=bone).add(vertices, 1., "REPLACE")
    obj.parent = rig
    obj.modifiers.new("Скелет", "ARMATURE").object = rig
    if portrait is not None:
        obj.shape_key_add(name="Большие уши")
        reference = obj.shape_key_add(name="Портретный размер ушей")
        for data, index in zip(reference.data, used, strict=True):
            data.co = blender_axis(*portrait[index][:3])
        reference.value = 1.
    if glass:
        obj.modifiers.new("Толщина линзы", "SOLIDIFY").thickness = .0012
    return obj


def aim(obj, target):
    obj.rotation_euler = (Vector(target) - obj.location).to_track_quat("-Z", "Y").to_euler()


def camera(name, at, target, lens, aperture):
    data = bpy.data.cameras.new(name)
    obj = bpy.data.objects.new(name, data)
    bpy.context.collection.objects.link(obj)
    obj.location = at
    aim(obj, target)
    data.lens = lens
    data.dof.use_dof = True
    data.dof.focus_distance = (obj.location - Vector(target)).length
    data.dof.aperture_fstop = aperture
    return obj


def area(name, at, target, power, size, color):
    data = bpy.data.lights.new(name, "AREA")
    data.energy = power
    data.shape = "DISK"
    data.size = size
    data.color = color
    obj = bpy.data.objects.new(name, data)
    bpy.context.collection.objects.link(obj)
    obj.location = at
    aim(obj, target)


def backdrop():
    matte, _ = material("Матовый студийный фон", (.075, .092, .119), .94)
    curve = [(6., 0.)] + [(-1.45 - .70 * math.sin(i * math.pi / 24),
                           .70 * (1. - math.cos(i * math.pi / 24))) for i in range(13)]
    curve.append((-2.15, 5.))
    vertices = [(x, y, z) for y, z in curve for x in (-5., 5.)]
    faces = [(i, i+1, i+3, i+2) for i in range(0, len(vertices)-2, 2)]
    mesh = bpy.data.meshes.new("Студийная циклорама")
    mesh.from_pydata(vertices, [], faces)
    for face in mesh.polygons:
        face.use_smooth = True
    obj = bpy.data.objects.new("Студийная циклорама", mesh)
    bpy.context.collection.objects.link(obj)
    mesh.materials.append(matte)


def main():
    parser = ArgumentParser(description=__doc__)
    parser.add_argument("assets", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--portrait-head", type=Path, help="Optional bake with natural ears and identical topology")
    parser.add_argument("--resolution", type=int, default=1000)
    parser.add_argument("--samples", type=int, default=96)
    parser.add_argument("--portrait-only", action="store_true")
    parser.add_argument("--save-only", action="store_true", help="Write the editable scene without rendering")
    args = parser.parse_args(sys.argv[sys.argv.index("--") + 1:])
    args.output.mkdir(parents=True, exist_ok=True)
    bpy.ops.wm.read_factory_settings(use_empty=True)
    scene = bpy.context.scene
    image = bpy.data.images.load(str(args.assets / "grisha-portrait.webp"))
    image.pack()
    materials = surface_materials(image)
    rig = make_rig()
    head, face = read_mesh(args.assets / "grisha-head.bin", b"GRP1")
    body, clothes = read_mesh(args.assets / "grisha-body.bin", b"GRB1")
    alternate = None
    if args.portrait_head:
        alternate, provided = read_mesh(args.portrait_head, b"GRP1")
        if provided != face or len(alternate) != len(head):
            raise ValueError("The portrait ear variant must match the game topology")
    sculpture = mesh_object("Голова и оправа", head, face, materials, rig, True, portrait=alternate)
    mesh_object("Линзы", head, face, materials, rig, True, glass=True)
    mesh_object("Одежда и руки", body, clothes, materials, rig, False)

    scene.world = bpy.data.worlds.new("Рассеянный свет")
    scene.world.use_nodes = True
    background = scene.world.node_tree.nodes.get("Background")
    background.inputs["Color"].default_value = (.22, .27, .36, 1.)
    background.inputs["Strength"].default_value = .23
    backdrop()
    area("Ключевой софтбокс", (-1.44, 1.18, 2.65), (0, 0, 1.54), 82, 1.24, (1., .952, .91))
    area("Заполняющий софтбокс", (1.72, 1.26, 2.07), (0, 0, 1.44), 35, 1.72, (.89, .94, 1.))
    area("Контур волос", (.18, -1.37, 2.52), (0, 0, 1.54), 26, 1.40, (1., .96, .91))
    portrait = camera("Портрет", (.085, 1.00, 1.653), (0, 0, 1.606), 82, 6.3)
    figure = camera("Полный рост", (.88, 3.68, 1.34), (0, 0, .92), 60, 8)
    scene.camera = portrait
    scene.render.engine = "CYCLES"
    scene.cycles.samples = args.samples
    scene.cycles.use_denoising = False
    scene.cycles.adaptive_threshold = .034
    scene.cycles.max_bounces = 8
    scene.cycles.transmission_bounces = 6
    scene.render.resolution_x = args.resolution
    scene.render.resolution_y = int(args.resolution * 1.12)
    scene.render.resolution_percentage = 100
    scene.render.image_settings.file_format = "PNG"
    scene.view_settings.view_transform = "AgX"
    scene.render.threads_mode = "FIXED"
    scene.render.threads = 2
    scene.render.filepath = str(args.output / "Grisha-Portrait.png")
    bpy.ops.wm.save_as_mainfile(filepath=str(args.output / "Grisha.blend"), compress=True)
    if args.save_only:
        return
    bpy.ops.render.render(write_still=True)
    if not args.portrait_only:
        if alternate is not None:
            sculpture.data.shape_keys.key_blocks["Портретный размер ушей"].value = 0.
        scene.camera = figure
        scene.render.filepath = str(args.output / "Grisha-Full-Body.png")
        bpy.ops.render.render(write_still=True)


if __name__ == "__main__":
    main()
