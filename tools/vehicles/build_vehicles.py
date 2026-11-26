"""Low-poly Vehicles Kit: ten cars and trucks with separate wheels, built from nothing.

Every vertex comes from the code below. No downloads, scans or AI meshes. CC0.

  /Applications/Blender.app/Contents/MacOS/Blender -b --factory-startup \
      -P kits/lowpoly-vehicles/build_vehicles.py -- OUT_DIR [--no-render]

Blender is Z-up, metres. Each vehicle is a root empty named after it, with children:
  Body                 the whole body, one mesh; material slot "Paint" is the body colour
  Wheel_FL, Wheel_FR,  one mesh each, origin at the wheel centre and axle along the local
  Wheel_RL, Wheel_RR   X axis, so a game can spin and steer them (6 wheels on the truck/bus: + Wheel_ML/MR)
The nose points along Blender -Y, which lands on +Z (forward) in Unity and in glTF.
Left/right are the driver's: left is Blender +X.

Writes fbx/<id>.fbx, glb/<id>.glb, obj/<id>.obj (+ .mtl, wheels included as separate
objects), thumbs/<id>.jpg, previews/*.jpg and manifest.json.
"""
import bpy
import bmesh
import json
import math
import os
import sys

from mathutils import Vector

ARGS = sys.argv[sys.argv.index('--') + 1:] if '--' in sys.argv else []
OUT = os.path.abspath(ARGS[0] if ARGS and not ARGS[0].startswith('--') else 'out')
RENDER = '--no-render' not in ARGS

PALETTE = {
    'Glass': '#2E3B47', 'Tyre': '#26282B', 'Hub': '#A7ADB4', 'Trim': '#3A3D42', 'Chrome': '#C9CED4',
    'Headlight': '#F4EBC8', 'Taillight': '#C8322E', 'Indicator': '#E8962F', 'Interior': '#4A4038',
    'LightRed': '#E0312B', 'LightBlue': '#2E62E0', 'Sign': '#F3D046', 'Cargo': '#E8E6E1', 'Wood': '#9C7248',
}


def hexcol(h):
    h = h.lstrip('#')
    srgb = [int(h[i:i + 2], 16) / 255 for i in (0, 2, 4)]
    return (*[c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4 for c in srgb], 1.0)


_MATS = {}


def material(name, colour=None, rough=0.6, metal=0.0):
    key = (name, colour)
    if key not in _MATS:
        # Paint comes in one colour per vehicle; export() names the one being written plain "Paint".
        m = bpy.data.materials.new(f'{name}__{colour}' if name == 'Paint' else name)
        m.use_nodes = True
        b = next(n for n in m.node_tree.nodes if n.type == 'BSDF_PRINCIPLED')
        rgba = hexcol(colour or PALETTE[name])
        b.inputs['Base Color'].default_value = rgba
        b.inputs['Roughness'].default_value = 0.15 if name == 'Glass' else rough
        b.inputs['Metallic'].default_value = 0.6 if name in ('Hub', 'Chrome') else metal
        m.diffuse_color = rgba
        _MATS[key] = m
    return _MATS[key]


class Mesh:
    """A bmesh that parts are added to, one material per part."""

    def __init__(self):
        self.bm = bmesh.new()
        self.mats = []  # (name, colour)

    def _mi(self, mat):
        if mat not in self.mats:
            self.mats.append(mat)
        return self.mats.index(mat)

    def _tag(self, n0, mat):
        self.bm.faces.ensure_lookup_table()
        new = list(self.bm.faces[n0:])
        for f in new:
            f.material_index = self._mi(mat)
        bmesh.ops.recalc_face_normals(self.bm, faces=new)
        return new

    def prism(self, profile, x0, x1, cap_mat, edge_mats):
        """Extrude a side profile [(y, z), ...] (counter-clockwise seen from +X) across x0..x1.
        cap_mat colours the two side faces; edge_mats[i] the face across profile edge i."""
        bm = self.bm
        n0 = len(bm.faces)
        a = [bm.verts.new((x0, y, z)) for y, z in profile]
        b = [bm.verts.new((x1, y, z)) for y, z in profile]
        n = len(profile)
        caps = [bm.faces.new(a[::-1]), bm.faces.new(b)]
        edges = [bm.faces.new((a[i], a[(i + 1) % n], b[(i + 1) % n], b[i])) for i in range(n)]
        bmesh.ops.recalc_face_normals(bm, faces=caps + edges)
        for f in caps:
            f.material_index = self._mi(cap_mat)
        for i, f in enumerate(edges):
            f.material_index = self._mi(edge_mats[i] if isinstance(edge_mats, list) else edge_mats)
        return caps, edges

    def box(self, centre, size, mat):
        bm = self.bm
        n0 = len(bm.faces)
        res = bmesh.ops.create_cube(bm, size=1.0)
        for v in res['verts']:
            v.co = Vector(centre) + Vector((v.co.x * size[0], v.co.y * size[1], v.co.z * size[2]))
        return self._tag(n0, mat)

    def cylinder_x(self, centre, radius, width, sides, mat, cap_mat=None):
        """A cylinder with its axis along X."""
        bm = self.bm
        n0 = len(bm.faces)
        c = Vector(centre)
        # Start at the bottom, so a tyre has a vertex exactly on the ground.
        ang = lambda k: -math.pi / 2 + 2 * math.pi * k / sides
        ring = lambda dx: [bm.verts.new(c + Vector((dx, radius * math.cos(ang(k)), radius * math.sin(ang(k))))) for k in range(sides)]
        a, b = ring(-width / 2), ring(width / 2)
        side = [bm.faces.new((a[k], a[(k + 1) % sides], b[(k + 1) % sides], b[k])) for k in range(sides)]
        caps = [bm.faces.new(a[::-1]), bm.faces.new(b)]
        bmesh.ops.recalc_face_normals(bm, faces=side + caps)
        for f in side:
            f.material_index = self._mi(mat)
        for f in caps:
            f.material_index = self._mi(cap_mat or mat)
        return side, caps

    def to_object(self, name, origin=(0, 0, 0)):
        o = Vector(origin)
        for v in self.bm.verts:
            v.co -= o
        bmesh.ops.triangulate(self.bm, faces=self.bm.faces[:])
        me = bpy.data.meshes.new(name)
        self.bm.to_mesh(me)
        tris = len(self.bm.faces)
        holes = sum(1 for e in self.bm.edges if len(e.link_faces) != 2)
        self.bm.free()
        for nm, col in self.mats:
            me.materials.append(material(nm, col))
        ob = bpy.data.objects.new(name, me)
        ob.location = o
        bpy.context.scene.collection.objects.link(ob)
        return ob, tris, holes


# ---- the vehicles --------------------------------------------------------------
# Lengths along Y (front at -L/2), widths along X, heights along Z. All in metres.

def lights(m, L, W, z_front, z_rear, front_y=None, rear_y=None):
    fy = -L / 2 if front_y is None else front_y
    ry = L / 2 if rear_y is None else rear_y
    for s in (-1, 1):
        m.box((s * (W / 2 - 0.22), fy - 0.005, z_front), (0.32, 0.03, 0.12), ('Headlight', None))
        m.box((s * (W / 2 - 0.2), ry + 0.005, z_rear), (0.28, 0.03, 0.12), ('Taillight', None))


def bumpers(m, L, W, z):
    m.box((0, -L / 2 - 0.03, z), (W * 0.96, 0.1, 0.16), ('Trim', None))
    m.box((0, L / 2 + 0.03, z), (W * 0.96, 0.1, 0.16), ('Trim', None))


def mirrors(m, W, y, z):
    for s in (-1, 1):
        m.box((s * (W / 2 + 0.08), y, z), (0.14, 0.06, 0.09), ('Trim', None))


def car(L, W, wr, body_top, hood_z, cabin, paint, extra=None, rear_drop=0.06, nose_drop=0.1):
    """Sedan-like body: a lower body plus a cabin. cabin = (rear_y, rear_top_y, front_top_y, front_y, roof_z)."""
    def build(m):
        zc = wr * 0.95                                  # bottom of the body
        P = ('Paint', paint)
        # Lower body profile, seen from +X, counter-clockwise: rear bottom, front bottom, nose, hood, rear deck.
        prof = [(L / 2, zc), (-L / 2, zc), (-L / 2, hood_z - nose_drop), (-L / 2 + 0.28, hood_z),
                (L / 2 - 0.2, body_top), (L / 2, body_top - rear_drop)]
        m.prism(prof, -W / 2, W / 2, P, P)
        ry, rty, fty, fy, rz = cabin
        cw = W * 0.88
        # Cabin: windows all round, roof in paint. Profile: rear base, front base, front roof, rear roof.
        base = body_top - 0.01
        cprof = [(ry, base), (fy, base), (fty, rz), (rty, rz)]
        m.prism(cprof, -cw / 2, cw / 2, ('Glass', None), [('Paint', paint), ('Glass', None), P, ('Glass', None)])
        # Pillars between side windows, so the cabin doesn't read as one glass block.
        mid = (fty + rty) / 2
        m.box((0, mid, (base + rz) / 2), (cw + 0.02, 0.08, rz - base), P)
        lights(m, L, W, hood_z - nose_drop - 0.06, body_top - rear_drop - 0.08)
        bumpers(m, L, W, zc + 0.1)
        mirrors(m, cw, fy + 0.15, base + 0.12)
        m.box((0, -L / 2 - 0.004, hood_z - nose_drop - 0.17), (W * 0.42, 0.02, 0.12), ('Trim', None))  # grille
        if extra:
            extra(m, L, W, rz)
    return build


def police_bar(m, L, W, rz):
    m.box((0, 0.05, rz + 0.06), (W * 0.62, 0.22, 0.1), ('Trim', None))
    m.box((-W * 0.17, 0.05, rz + 0.12), (W * 0.26, 0.2, 0.08), ('LightBlue', None))
    m.box((W * 0.17, 0.05, rz + 0.12), (W * 0.26, 0.2, 0.08), ('LightRed', None))


def taxi_sign(m, L, W, rz):
    m.box((0, 0.1, rz + 0.1), (0.62, 0.22, 0.2), ('Sign', None))


def spoiler(m, L, W, rz):
    for s in (-1, 1):
        m.box((s * W * 0.32, L / 2 - 0.22, 1.02), (0.06, 0.1, 0.18), ('Trim', None))
    m.box((0, L / 2 - 0.2, 1.12), (W * 0.92, 0.3, 0.04), ('Trim', None))


def pickup(paint):
    def build(m):
        L, W, wr = 5.3, 1.95, 0.38
        zc = wr * 0.95
        P = ('Paint', paint)
        prof = [(L / 2, zc), (-L / 2, zc), (-L / 2, 1.0), (-L / 2 + 0.3, 1.12), (L / 2, 1.12)]
        m.prism(prof, -W / 2, W / 2, P, P)
        cw = W * 0.9
        cprof = [(0.15, 1.11), (-1.25, 1.11), (-0.95, 1.85), (0.1, 1.85)]
        m.prism(cprof, -cw / 2, cw / 2, ('Glass', None), [P, ('Glass', None), P, ('Glass', None)])
        m.box((0, -0.42, 1.48), (cw + 0.02, 0.08, 0.74), P)
        # The bed: open box behind the cab.
        for s in (-1, 1):
            m.box((s * (W / 2 - 0.05), 1.45, 1.32), (0.1, 2.1, 0.4), P)
        m.box((0, L / 2 - 0.05, 1.32), (W, 0.1, 0.4), P)
        m.box((0, 0.42, 1.32), (W, 0.1, 0.4), P)
        m.box((0, 1.45, 1.13), (W - 0.2, 2.0, 0.02), ('Trim', None))
        lights(m, L, W, 0.92, 1.25)
        bumpers(m, L, W, zc + 0.12)
        mirrors(m, cw, -1.0, 1.35)
    return build, dict(L=5.3, W=1.95, wr=0.38, axles=(-1.65, 1.6))


def van(paint):
    def build(m):
        L, W, wr = 5.0, 1.95, 0.36
        zc = wr * 0.95
        P = ('Paint', paint)
        prof = [(L / 2, zc), (-L / 2, zc), (-L / 2, 1.05), (-L / 2 + 0.55, 1.25), (-L / 2 + 1.1, 2.15),
                (L / 2, 2.15)]
        m.prism(prof, -W / 2, W / 2, P, P)
        # Windscreen and the two front side windows as panels just outside the body.
        m.box((0, -L / 2 + 0.83, 1.7), (W * 0.86, 0.02, 0.78), ('Glass', None))
        for s in (-1, 1):
            m.box((s * (W / 2 + 0.005), -L / 2 + 1.35, 1.68), (0.02, 0.85, 0.55), ('Glass', None))
        m.box((0, -L / 2 + 0.83, 1.7), (W * 0.86, 0.02, 0.78), ('Glass', None))
        lights(m, L, W, 0.95, 1.7)
        bumpers(m, L, W, zc + 0.1)
        mirrors(m, W, -L / 2 + 0.95, 1.45)
    return build, dict(L=5.0, W=1.95, wr=0.36, axles=(-1.6, 1.55))


def bus(paint):
    def build(m):
        L, W, wr = 11.0, 2.5, 0.5
        zc = wr * 0.9
        P = ('Paint', paint)
        prof = [(L / 2, zc), (-L / 2, zc), (-L / 2, 2.9), (-L / 2 + 0.15, 3.1), (L / 2, 3.1)]
        m.prism(prof, -W / 2, W / 2, P, P)
        m.box((0, -L / 2 - 0.005, 2.05), (W * 0.9, 0.02, 1.4), ('Glass', None))
        for s in (-1, 1):
            for i in range(8):
                y = -L / 2 + 1.4 + i * 1.15
                m.box((s * (W / 2 + 0.005), y, 2.15), (0.02, 1.0, 0.95), ('Glass', None))
        m.box((W / 2 + 0.006, -L / 2 + 0.75, 1.5), (0.02, 0.9, 2.0), ('Glass', None))  # door, right side
        lights(m, L, W, 0.9, 1.0)
        bumpers(m, L, W, zc + 0.15)
        mirrors(m, W, -L / 2 + 0.2, 2.5)
    return build, dict(L=11.0, W=2.5, wr=0.5, axles=(-3.5, 3.2))


def truck(paint):
    def build(m):
        L, W, wr = 7.4, 2.4, 0.5
        zc = wr * 0.9
        P = ('Paint', paint)
        # Cab at the front.
        cab = [(-L / 2 + 2.1, zc), (-L / 2, zc), (-L / 2, 1.6), (-L / 2 + 0.25, 2.75), (-L / 2 + 2.1, 2.75)]
        m.prism(cab, -W / 2, W / 2, P, P)
        m.box((0, -L / 2 + 0.13, 2.2), (W * 0.86, 0.02, 0.9), ('Glass', None))
        for s in (-1, 1):
            m.box((s * (W / 2 + 0.005), -L / 2 + 1.0, 2.15), (0.02, 0.9, 0.8), ('Glass', None))
        # Chassis and the cargo box.
        m.box((0, 0.6, zc + 0.15), (W * 0.8, L - 1.2, 0.3), ('Trim', None))
        m.box((0, 1.15, 2.05), (W * 1.02, 5.1, 2.6), ('Cargo', None))
        lights(m, L, W, 1.05, 0.95)
        bumpers(m, L, W, zc + 0.1)
        mirrors(m, W, -L / 2 + 0.5, 2.3)
    return build, dict(L=7.4, W=2.4, wr=0.5, axles=(-2.55, 1.9, 3.05))


def car_spec(build, L, W, wr, axles):
    return build, dict(L=L, W=W, wr=wr, axles=axles)


VEHICLES = [
    # id, label, (builder, dims), default paint
    ('sedan', 'Sedan', car_spec(car(4.6, 1.8, 0.33, 0.98, 0.9, (1.25, 0.85, -0.55, -1.0, 1.45), '#3B6FB6'), 4.6, 1.8, 0.33, (-1.4, 1.35))),
    ('hatchback', 'Hatchback', car_spec(car(3.9, 1.75, 0.32, 0.95, 0.88, (1.95, 1.75, -0.35, -0.85, 1.48), '#D2452F', rear_drop=0.02), 3.9, 1.75, 0.32, (-1.25, 1.2))),
    ('suv', 'SUV', car_spec(car(4.75, 1.95, 0.38, 1.18, 1.08, (2.37, 2.2, -0.5, -0.98, 1.82), '#4F6A4A', rear_drop=0.02), 4.75, 1.95, 0.38, (-1.45, 1.45))),
    ('sports_car', 'Sports car', car_spec(car(4.5, 1.92, 0.33, 0.82, 0.72, (1.2, 0.85, -0.25, -0.75, 1.2), '#E4C42F', nose_drop=0.12), 4.5, 1.92, 0.33, (-1.4, 1.35))),
    ('race_car', 'Race car', car_spec(car(4.5, 1.92, 0.33, 0.82, 0.72, (1.2, 0.85, -0.25, -0.75, 1.2), '#C8322E', extra=spoiler, nose_drop=0.12), 4.5, 1.92, 0.33, (-1.4, 1.35))),
    ('police_car', 'Police car', car_spec(car(4.7, 1.82, 0.33, 0.98, 0.9, (1.25, 0.85, -0.55, -1.0, 1.45), '#EEF0F2', extra=police_bar), 4.7, 1.82, 0.33, (-1.42, 1.37))),
    ('taxi', 'Taxi', car_spec(car(4.6, 1.8, 0.33, 0.98, 0.9, (1.25, 0.85, -0.55, -1.0, 1.45), '#F2C230', extra=taxi_sign), 4.6, 1.8, 0.33, (-1.4, 1.35))),
    ('pickup', 'Pickup truck', pickup('#8A3B2E')),
    ('van', 'Van', van('#E6E8EA')),
    ('bus', 'Bus', bus('#E7A532')),
    ('box_truck', 'Box truck', truck('#2F62C8')),
]


def wheel(name, centre, r, w, sides=14):
    m = Mesh()
    m.cylinder_x(centre, r, w, sides, ('Tyre', None))
    m.cylinder_x(centre, r * 0.55, w + 0.02, sides, ('Hub', None))
    return m.to_object(name, origin=centre)


def build_vehicle(vid, spec):
    build, d = spec
    root = bpy.data.objects.new(vid, None)
    bpy.context.scene.collection.objects.link(root)
    m = Mesh()
    build(m)
    # Built under prefixed names (all vehicles share one scene); export() gives them the clean names.
    body, tris, holes = m.to_object(f'{vid}__Body')
    body.parent = root
    parts = [body]
    tw = 0.24 if d['wr'] < 0.45 else 0.32
    x = d['W'] / 2 - tw / 2 + 0.03
    axles = d['axles']
    names = ['F'] + (['M'] if len(axles) == 3 else []) + ['R']
    wheels = {}
    for ax, nm in zip(axles, names):
        for side, sx in (('L', 1), ('R', -1)):          # driver's left is Blender +X
            ob, t, h = wheel(f'{vid}__Wheel_{nm}{side}', (sx * x, ax, d['wr']), d['wr'], tw)
            ob.parent = root
            parts.append(ob)
            tris += t
            holes += h
            wheels[f'Wheel_{nm}{side}'] = [round(sx * x, 3), round(ax, 3), round(d['wr'], 3)]
    return root, parts, tris, holes, wheels


def select_only(objs):
    bpy.ops.object.select_all(action='DESELECT')
    for o in objs:
        o.select_set(True)
    bpy.context.view_layer.objects.active = objs[0]


def bounds(objs):
    bpy.context.view_layer.update()
    pts = [o.matrix_world @ v.co for o in objs if o.type == 'MESH' for v in o.data.vertices]
    return Vector((min(p.x for p in pts), min(p.y for p in pts), min(p.z for p in pts))), Vector((max(p.x for p in pts), max(p.y for p in pts), max(p.z for p in pts)))


def export(vid, root, parts):
    for d in ('fbx', 'glb', 'obj'):
        os.makedirs(os.path.join(OUT, d), exist_ok=True)
    for o in parts:
        o.name = o.name.split('__', 1)[1]          # Body, Wheel_FL...: free, every other part is prefixed
        assert '.' not in o.name, o.name
    paint = [m for m in parts[0].data.materials if m.name.startswith('Paint__')]
    for m in paint:
        m.name = 'Paint'
    select_only([root, *parts])
    bpy.ops.export_scene.fbx(
        filepath=os.path.join(OUT, 'fbx', f'{vid}.fbx'), use_selection=True,
        apply_unit_scale=True, global_scale=1.0, apply_scale_options='FBX_SCALE_NONE',
        axis_forward='-Z', axis_up='Y', bake_space_transform=True,
        object_types={'MESH', 'EMPTY'}, mesh_smooth_type='FACE', add_leaf_bones=False,
        bake_anim=False, path_mode='STRIP')
    bpy.ops.export_scene.gltf(filepath=os.path.join(OUT, 'glb', f'{vid}.glb'), export_format='GLB',
                              use_selection=True, export_yup=True, export_apply=True)
    bpy.ops.wm.obj_export(filepath=os.path.join(OUT, 'obj', f'{vid}.obj'), export_selected_objects=True,
                          export_materials=True, export_uv=False, export_normals=True,
                          forward_axis='NEGATIVE_Z', up_axis='Y', path_mode='STRIP')
    for o in parts:
        o.name = f'{vid}__{o.name}'
    for m in paint:
        m.name = f'Paint__{vid}'
    names = {m.name for o in parts for m in o.data.materials}
    assert not any('.' in n for n in names - {f'Paint__{vid}'}), names


def setup_render():
    sc = bpy.context.scene
    for eng in ('BLENDER_EEVEE_NEXT', 'BLENDER_EEVEE', 'CYCLES'):
        try:
            sc.render.engine = eng
            break
        except TypeError:
            continue
    w = bpy.data.worlds.new('Sky')
    sc.world = w
    w.use_nodes = True
    next(n for n in w.node_tree.nodes if n.type == 'BACKGROUND').inputs[0].default_value = hexcol('#B7DBE0')
    for name, energy, rot in (('Key', 3.6, (math.radians(50), 0, math.radians(35))), ('Fill', 0.7, (math.radians(70), 0, math.radians(215)))):
        ld = bpy.data.lights.new(name, 'SUN')
        ld.energy = energy
        ld.angle = math.radians(3)
        lo = bpy.data.objects.new(name, ld)
        lo.rotation_euler = rot
        sc.collection.objects.link(lo)
    gm = bpy.data.materials.new('Ground')
    gm.use_nodes = True
    next(n for n in gm.node_tree.nodes if n.type == 'BSDF_PRINCIPLED').inputs['Base Color'].default_value = hexcol('#9AA3A0')
    bpy.ops.mesh.primitive_plane_add(size=400)
    g = bpy.context.active_object
    g.name = 'Ground'
    g.data.materials.append(gm)
    cam = bpy.data.objects.new('Cam', bpy.data.cameras.new('Cam'))
    sc.collection.objects.link(cam)
    sc.camera = cam
    try:
        sc.view_settings.view_transform = 'Standard'
    except TypeError:
        pass
    try:
        sc.eevee.taa_render_samples = 32
    except AttributeError:
        pass
    return cam


def aim(cam, objs, w, h, direction, lens=50, pad=1.1):
    lo, hi = bounds(objs)
    cam.data.lens = lens
    c = (lo + hi) / 2
    fov = 2 * math.atan(cam.data.sensor_width / 2 / lens)
    d = Vector(direction).normalized()
    # Fit the larger of the width across the view and the height (scaled to the frame's aspect).
    across = abs(d.y) * (hi.x - lo.x) + abs(d.x) * (hi.y - lo.y)
    span = max(across, (hi.z - lo.z) * w / h, 0.5) * pad
    depth = abs(d.x) * (hi.x - lo.x) + abs(d.y) * (hi.y - lo.y)
    dist = span / 2 / math.tan(fov / 2) + depth / 2
    cam.location = c + d * dist
    cam.rotation_euler = (-d).to_track_quat('-Z', 'Y').to_euler()


def shoot(path, w, h):
    sc = bpy.context.scene
    sc.render.resolution_x, sc.render.resolution_y = w, h
    sc.render.image_settings.file_format = 'JPEG'
    sc.render.image_settings.quality = 90
    os.makedirs(os.path.dirname(path), exist_ok=True)
    sc.render.filepath = path
    bpy.ops.render.render(write_still=True)


def show(objs):
    keep = set(objs)
    for o in bpy.context.scene.objects:
        if o.type == 'MESH' and o.name != 'Ground':
            o.hide_render = o not in keep


def main():
    bpy.ops.wm.read_factory_settings(use_empty=True)
    os.makedirs(OUT, exist_ok=True)
    built, manifest = {}, []
    for vid, label, spec in VEHICLES:
        root, parts, tris, holes, wheels = build_vehicle(vid, spec)
        lo, hi = bounds(parts)
        export(vid, root, parts)
        body = parts[0]
        built[vid] = (root, parts)
        manifest.append({
            'id': vid, 'label': label, 'tris': tris, 'closed': holes == 0,
            'length_m': round(hi.y - lo.y, 2), 'width_m': round(hi.x - lo.x, 2), 'height_m': round(hi.z, 2),
            'min_z_m': round(lo.z, 3), 'front_y_m': round(lo.y, 2),
            'wheel_radius_m': spec[1]['wr'], 'wheels': wheels,
            'paint': next(col for (nm, col), mat in _MATS.items() if nm == 'Paint' and mat in list(body.data.materials)),
            'materials': sorted({mm.name.split('.')[0] for p in parts for mm in p.data.materials}),
        })
        print(f'{vid}: {tris} tris, {hi.y - lo.y:.2f} x {hi.x - lo.x:.2f} x {hi.z:.2f} m, holes {holes}')
    checks = {
        'all_closed': all(a['closed'] for a in manifest),
        'on_the_ground': all(abs(a['min_z_m']) < 0.01 for a in manifest),
        'nose_towards_minus_y': all(a['front_y_m'] < 0 for a in manifest),
        'four_or_six_wheels': all(len(a['wheels']) in (4, 6) for a in manifest),
    }
    json.dump({'name': 'Low-poly Vehicles Kit', 'version': '1.0', 'licence': 'CC0 1.0',
               'made_with': f'Blender {bpy.app.version_string}, from code (build_vehicles.py); no downloads, scans or AI meshes',
               'units': 'metres; Blender Z-up, exported Y-up; nose = Unity +Z / glTF +Z',
               'children': 'Body (material slot Paint = body colour), Wheel_FL/FR/RL/RR (+ ML/MR), wheel origins at the wheel centre, axle along local X',
               'checks': checks, 'vehicles': manifest}, open(os.path.join(OUT, 'manifest.json'), 'w'), indent=1)
    print('checks', checks)
    if not RENDER:
        return
    cam = setup_render()
    for vid, (root, parts) in built.items():
        show(parts)
        aim(cam, parts, 640, 480, (0.75, -1.0, 0.42))
        shoot(os.path.join(OUT, 'thumbs', f'{vid}.jpg'), 640, 480)
    # Two lineups, nose towards the camera's right, then the whole fleet in a car park.
    def lineup(ids, path, w, h, gap=0.8):
        x = 0.0
        objs = []
        for vid in ids:
            root, parts = built[vid]
            lo, hi = bounds(parts)
            root.rotation_euler = (0, 0, math.radians(-90))     # nose to +X
            bpy.context.view_layer.update()
            lo, hi = bounds(parts)
            root.location.x += x - lo.x
            bpy.context.view_layer.update()
            x += (hi.x - lo.x) + gap
            objs += parts
        show(objs)
        aim(cam, objs, w, h, (0.0, -1.0, 0.18), lens=50, pad=1.04)
        shoot(path, w, h)
        for vid in ids:
            built[vid][0].location = (0, 0, 0)
            built[vid][0].rotation_euler = (0, 0, 0)
    prev = os.path.join(OUT, 'previews')
    lineup(['sedan', 'hatchback', 'suv', 'sports_car', 'race_car', 'police_car'], os.path.join(prev, 'cars.jpg'), 1600, 500)
    lineup(['taxi', 'pickup', 'van', 'box_truck', 'bus'], os.path.join(prev, 'big.jpg'), 1600, 500)
    # Car park: the cars parked side by side in one row, the big vehicles facing them.
    objs = []
    cars = ['sedan', 'hatchback', 'suv', 'sports_car', 'race_car', 'police_car', 'taxi']
    bigs = ['pickup', 'van', 'box_truck', 'bus']
    for i, vid in enumerate(cars):
        root, parts = built[vid]
        root.location = ((i - (len(cars) - 1) / 2) * 2.7, -3.2, 0)
        root.rotation_euler = (0, 0, 0)                # nose towards the camera
        objs += parts
    for i, vid in enumerate(bigs):
        root, parts = built[vid]
        root.location = ((i - (len(bigs) - 1) / 2) * 3.6, 3.2 + (2.5 if vid == 'bus' else 1.2 if vid == 'box_truck' else 0), 0)
        objs += parts
    show(objs)
    # Placed by hand: a steep view needs the target nearer the front row than the box centre.
    cam.data.lens = 28
    cam.location = (5.5, -19.0, 10.5)
    cam.rotation_euler = (Vector((0.6, 1.2, 0.6)) - cam.location).to_track_quat('-Z', 'Y').to_euler()
    shoot(os.path.join(prev, 'fleet.jpg'), 1600, 900)


main()
