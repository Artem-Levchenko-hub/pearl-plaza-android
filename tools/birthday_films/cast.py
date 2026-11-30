"""The shipped hero and NPC renderers driven by continuous storyboard poses."""
from dataclasses import dataclass
from ctypes import c_ssize_t
import math
import struct

import numpy as np
from PIL import Image

from artem_cloth import Jacket, deform
from seryoga_model import build_seryoga
from glscene import ARRAY_BUFFER, BYTE, ELEMENT_ARRAY_BUFFER, FLOAT, P, UNSIGNED_BYTE, U, GameMesh, Program
from stagekit import Prop, clamp, local, mix, rgb, smooth


@dataclass(frozen=True)
class Style:
    palette: tuple
    height: float = 1.
    width: float = 1.
    mesh: str = 'human'
    hair: str = ''


CAST = {
    'vlad': Style(('3f728a','364354','b9856f','322c27')),
    'mark': Style(('667c58','494944','815d4e','302e2c'), 1.04, 1.02),
    'mark_costume': Style(('78624f','53473b','815d4e','302e2c'), 1.04, 1.02, 'human', 'dog'),
    'seryoga': Style(('d3c7d6','343238','ca9d85','422c24'), .98, .95),
    'artem': Style(('5d7d8a','353b47','c29c83','403238'), 1., 1.19, 'human', 'chest'),
    'liza': Style(('76524a','303a42','d5a98f','694638'), .93, .91, 'human', 'bun'),
    'grisha': Style(('202124','353b46','d3a991','231e1d'), mesh='grisha'),
    'woman': Style(('8e414a','252932','d5a48e','382729'), .96, .85, 'human', 'long'),
    'woman1': Style(('8e414a','252932','d5a48e','382729'), .96, .85, 'human', 'long'),
    'woman2': Style(('947146','3d414c','b78870','3d3129'), .92, .87, 'human', 'long'),
    'woman3': Style(('4b746b','424851','d2ad99','583e30'), .96, .88, 'human', 'long'),
    'woman4': Style(('6d596f','3a3a51','ba8f7b','352e28'), 1., .83, 'human', 'bun'),
    'woman5': Style(('a65355','3c4d60','c29c86','574136'), .95, .89, 'human', 'long'),
    'elder': Style(('8a8882','4c4a43','c3a28b','777473'), .91, .92, 'human', 'scarf'),
    'man': Style(('6a6261','424650','a78570','3e3b36'), 1.025, 1.02),
    'fisher': Style(('616552','3b4038','c2a492','403d36'), .99, 1.04, 'human', 'beanie'),
    'nurse': Style(('ccd8d7','487a84','c49879','3c2c26'), .99, .90, 'human', 'bun'),
    'child': Style(('ca9d45','5b6e77','d6ab8e','695648'), .98, .85, 'human', 'beanie'),
    'pale': Style(('aaa9a1','424759','d7b198','5b4332')),
}


def style_for(name):
    try:
        return CAST[name]
    except KeyError:
        raise ValueError(f'Unknown camera cast member {name!r}') from None


def _rotation(angle):
    return math.cos(angle), math.sin(angle)


def _rotate(a, b, angle):
    c, s = _rotation(angle)
    return c*a - s*b, s*a + c*b


def _leg_ik(forward, vertical, upper=.39, lower=.373):
    distance = clamp(math.hypot(forward, vertical), .01, upper + lower)
    axis = math.atan2(forward, vertical)
    knee = math.acos(clamp((upper*upper + distance*distance - lower*lower) / (2*upper*distance), -1., 1.))
    shin = math.acos(clamp((lower*lower + distance*distance - upper*upper) / (2*lower*distance), -1., 1.))
    return axis + knee, axis - shin


def _npc_step(phase, running, power, drop):
    phase = phase % 1.
    stance = .55 - .075*running
    reach = (.252 + .10*running)*power
    if phase < stance:
        forward, lift = reach*(1. - 2*phase/stance), 0.
    else:
        flight = (phase - stance)/(1. - stance)
        forward = reach*(-1. + 2*flight*flight*(3. - 2*flight))
        lift = (.12 + .09*running)*power*math.sin(math.pi*flight)
    return _leg_ik(forward, .763 - drop - lift)


def _poses(actor, time):
    phase, weight = actor.phase, actor.power
    sway = math.sin(phase)
    lean = -.015 - .014*math.sin(time*2.08) - actor.lean
    drop = actor.drop
    arms = (-.03, .13, -.03, .13)
    legs = (0., 0., 0., 0.)
    if actor.motion in ('walk', 'run'):
        run = float(actor.motion == 'run')
        drop += weight*(.063 - .018*math.cos(2*phase))
        lean -= (.04 + .13*run)*weight
        cycle = phase / math.tau
        legs = (*_npc_step(cycle, run, weight, drop), *_npc_step(cycle + .5, run, weight, drop))
        arm = weight * (.34 + .24*run) * math.cos(phase)
        arms = (-arm, .18-arm+.30*run, arm, .18+arm+.30*run)
    elif actor.motion == 'dance':
        drop += .06*weight*(1. + math.cos(2*phase))
        lean += .13*sway*weight
        legs = (*_leg_ik(.12*sway, .763-drop), *_leg_ik(-.12*sway, .763-drop))
        arms = tuple(x * weight for x in (.72-.76*sway, 1.43-.67*sway, .57+.81*sway, 1.36+.78*sway))
    elif actor.motion in ('sit', 'crouch'):
        drop += (.34 if actor.motion == 'sit' else .19)*weight if actor.drop == 0 else 0.
        lean -= .21*weight
        leg = (1.36, -.26) if actor.motion == 'sit' else _leg_ik(.04, .763-drop)
        legs = (*leg, *leg)
        arms = (.41, .94, .47, 1.01)
    elif actor.motion == 'sleep':
        arms = (-.21, -.02, -.27, -.04)
    elif actor.motion == 'point':
        arms = (.22, .82, 1.12, 1.63)
    elif actor.motion == 'air':
        arms = (.79, 1.29, .68, 1.33)
        legs = (.36, -.48, .55, -.26)
    elif drop:
        legs = (*_leg_ik(0., .763-drop),) * 2
    return drop, lean, actor.legs or legs, actor.arms or arms


def _npc_pose(actor, style, time):
    drop, lean, legs, arms = _poses(actor, time)
    w, h = actor.scale*actor.width*style.width, actor.scale*style.height
    c, s = _rotation(actor.yaw)
    pose = [*actor.at, c, s, drop, *_rotation(lean)]
    for rotation in (*legs, *arms):
        pose.extend(_rotation(rotation))
    pose.extend((s, -c, *_rotation(actor.pitch), w, h, *_rotation(actor.gaze)))
    return pose


def actor_point(actor, xyz, time, *, head=False):
    style = style_for(actor.name)
    x, y, z = xyz
    drop, lean, _, _ = _poses(actor, time)
    if head:
        y, z = _rotate(y-1.52, z+.014, actor.head_pitch)
        y, z = y+1.52, z-.014
        z -= actor.head_lift*smooth(y,1.462,1.531)
        x, z = _rotate(x, z+.014, actor.gaze)
        z -= .014
    y, z = _rotate(y-.875, z, lean)
    y += .875-drop
    x, y, z = x*style.width*actor.width*actor.scale, y*style.height*actor.scale, z*style.width*actor.width*actor.scale
    x, y = _rotate(x, y, actor.roll)
    y, z = _rotate(y, z, -actor.pitch)
    y += .19*math.sin(actor.pitch)*actor.scale
    return local(actor.at, actor.yaw, x, y, z)


def npc_hand(actor, time, *, right):
    """Locate a hand center using the same segmented rig as the NPC shader."""
    _, _, _, arms = _poses(actor, time)
    side = 1 if right else -1
    upper, forearm = arms[2:4] if right else arms[0:2]
    dy0,dz0 = _rotate(1.112-1.395, 0., upper)
    dy1,dz1 = _rotate(.866-1.112,-.005,forearm)
    x,y = _rotate(0.,dy0+dy1,actor.spread*side)
    return actor_point(actor,(x+.196*side,y+1.395,dz0+dz1),time)


def artem_jacket_grasp(actor, time):
    """Follow the deformed forward fabric at the visible side of the chest."""
    point, = deform(((.137,1.272,-.068),),*actor.jacket,abs(math.sin(actor.pitch)))
    return actor_point(actor, (point[0]+.014,point[1],point[2]-.013), time)


def accessories(actor, time):
    if actor.name == 'denis':
        return ()
    style = style_for(actor.name)
    hair = style.hair
    if not hair:
        return ()
    shade = style.palette[3]
    s = actor.scale
    rotation = dict(yaw=actor.yaw + actor.gaze, pitch=actor.head_pitch - actor.pitch, roll=actor.roll)
    def fitted(kind, local_point, dimensions, color, *, head=True, **kwargs):
        dest = actor_point(actor, local_point, time, head=head)
        size = tuple(axis*s for axis in dimensions)
        return Prop(kind, dest, size, color, **(rotation | kwargs))
    if hair == 'long':
        return tuple(fitted('capsule', (x, y, z), dimensions, shade, roll=r + actor.roll) for x,y,z,dimensions,r in (
            (0.,1.662,.048,(.194,.221,.151),0.), (.078,1.545,.043,(.074,.255,.105),-.15),
            (-.078,1.529,.046,(.075,.278,.107),.13)))
    if hair == 'bun':
        return (fitted('sphere', (0.,1.72,.035), (.199,.127,.173), shade),
                fitted('sphere', (-.033,1.758,.111), (.122,.123,.130), shade))
    if hair == 'beanie':
        color = '#494b3c' if actor.name == 'fisher' else '#536a76'
        return (fitted('sphere', (0.,1.722,.010), (.208,.144,.230), color),
                fitted('torus', (0.,1.684,.013), (.213,.041,.224), color))
    if hair == 'scarf':
        return (fitted('sphere', (0.,1.688,.05), (.199,.208,.171), '#6d575d'),
                fitted('torus', (0.,1.48,.015), (.183,.105,.169), '#745958'))
    if hair == 'dog':
        return (fitted('sphere', (0.,1.643,.015), (.238,.258,.236), '#82664f'),
                fitted('sphere', (0.,1.565,-.105), (.120,.084,.132), '#a38869'),
                fitted('sphere', (0.,1.580,-.168), (.060,.043,.041), '#3a2c26'),
                fitted('capsule', (-.107,1.690,.024), (.074,.224,.106), '#604638', roll=-.33),
                fitted('capsule', (.107,1.690,.024), (.074,.224,.106), '#604638', roll=.33))
    if hair == 'chest':
        if actor.jacket is not None:
            return ()
        return tuple(fitted('sphere', (x,1.304,-.082), (.180,.252,.264), style.palette[0], head=False,
                            yaw=actor.yaw, pitch=-actor.pitch, shine=.025) for x in (-.093,.093))
    return ()


def with_artem_head(vertices, indices, human_range, head):
    """Append an articulated Artem draw using the human body and a GRP1 head."""
    if len(head) < 12 or head[:4] != b'GRP1':
        raise ValueError('Artem head must be a GRP1 mesh')
    total, count = struct.unpack_from('<2I', head, 4)
    cutoff = 12 + 20*total
    offset = len(vertices)//20
    if not total or not count or count % 3 or cutoff+count*2 != len(head) or total+offset > 65536:
        raise ValueError('Invalid Artem mesh bounds')
    parts = np.frombuffer(head, dtype=np.uint8, count=20*total, offset=12).reshape(-1,20)
    order = np.frombuffer(head, dtype='<u2', offset=cutoff)
    if np.any(parts[:,15] != 11) or np.any((parts[:,19] < 4) | (parts[:,19] > 5)) or np.any(order >= total):
        raise ValueError('Artem requires valid opaque head-part triangles')
    human_count, human_offset = human_range
    human_triangles = np.frombuffer(indices, dtype='<u2', offset=human_offset,
                                    count=human_count).reshape(-1,3)
    body_parts = np.frombuffer(vertices, dtype=np.uint8).reshape(-1,20)[:,15]
    materials = np.frombuffer(vertices, dtype=np.uint8).reshape(-1,20)[:,19]
    covered = (body_parts == 11) | ((body_parts == 0) & (materials == 2))
    unchanged_body = human_triangles[~np.any(covered[human_triangles], axis=1)]
    dispatch = np.concatenate((unchanged_body.ravel(), order.astype(np.uint32) + offset)).astype('<u2')
    return vertices+head[12:cutoff], indices+dispatch.tobytes(), (dispatch.size, len(indices))


class NPCs:
    def __init__(self, gl, directory, assets, *, artem_head=None, artem_portrait=None):
        self.gl = gl
        directory = directory if directory else assets / 'birthday-cast'
        source = (directory / 'shader.vert').read_text()
        if 'vec2 loweredHip=' not in source or 'vec3 scale=uPose[7].xyx' not in source:
            raise ValueError('NPC shader does not have the expected production skinning interface')
        source = 'uniform vec4 uFilmPose;\nuniform float uFilmHeadLift;\n' + source
        source = source.replace('vec2 neck=', '''vec2 tilt=vec2(cos(uFilmPose.y),sin(uFilmPose.y));
      p.yz=vec2(1.52,-.014)+rot(p.yz-vec2(1.52,-.014),tilt);n.yz=rot(n.yz,tilt);
      p.z-=uFilmHeadLift*smoothstep(1.462,1.531,p.y);
      vec2 neck=''')
        source = source.replace('    p.yz=loweredHip+', '''    if(part>=7.&&part<11.){
      float side=part<=8.?-1.:1.;
      vec2 joint=vec2(side*.196,shoulder);
      vec2 outward=vec2(cos(uFilmPose.x),side*sin(uFilmPose.x));
      p.xy=joint+rot(p.xy-joint,outward);n.xy=rot(n.xy,outward);
    }
    p.yz=loweredHip+''')
        source = source.replace('  vec2 yaw=', '''  vec2 roll=vec2(cos(uFilmPose.z),sin(uFilmPose.z));
  p.xy=rot(p.xy,roll);n.xy=rot(n.xy,roll);
  vec2 yaw=''')
        source = source.replace('+.19*r.y;', '+.19*r.y*uFilmPose.w;')
        self.program = Program(gl, source, (directory / 'shader.frag').read_bytes(), 'game NPC skin')
        vertices = (directory / 'vertices.bin').read_bytes()
        indices = (directory / 'indices.bin').read_bytes()
        self.ranges = [tuple(int(x) for x in row.split()) for row in (directory / 'ranges.txt').read_text().splitlines() if row.strip()]
        if len(self.ranges) not in (4,5):
            raise ValueError('Expected four game NPC index ranges and optional Artem range')
        self.artem_range = None
        self.artem_texture = 0
        if len(self.ranges) == 5 and artem_head is None:
            self.artem_range = self.ranges[4]
            artem_portrait = directory / 'artem-portrait.webp'
            if not artem_portrait.is_file():
                artem_portrait = assets / artem_portrait.name
        else:
            artem_head = artem_head or assets / 'artem-head.bin'
            artem_portrait = artem_portrait or assets / 'artem-portrait.webp'
            if artem_head.is_file() or artem_portrait.is_file():
                body_range = self.ranges[-1] if len(self.ranges) == 5 else self.ranges[0]
                vertices,indices,self.artem_range = with_artem_head(vertices,indices,body_range,artem_head.read_bytes())
        if self.artem_range is not None:
            with Image.open(artem_portrait) as image:
                self.artem_texture = gl.texture(image, 2)
        vertices,indices,self.seryoga_range = build_seryoga(vertices,indices)
        self.jacket = Jacket(vertices,indices,self.artem_range or self.ranges[0])
        self.vertex = gl.buffer(ARRAY_BUFFER, self.jacket.vertices)
        self.index = gl.buffer(ELEMENT_ARRAY_BUFFER, self.jacket.indices)
        portrait = directory / 'grisha-portrait.webp'
        if not portrait.is_file():
            portrait = assets / portrait.name
        with Image.open(portrait) as image:
            self.portrait = gl.texture(image, 2)
        self.program.use()
        self.program.integer('uPortrait', 2)

    def draw(self, actors, matrix, eye, sun, lighting, indoor, time, *, glasses=False):
        if not actors:
            return
        gl, program = self.gl, self.program
        program.use()
        program.matrix('uVP', matrix)
        program.floats('uEye', *eye)
        program.floats('uSun', *sun)
        night, twilight = lighting[:2]
        if indoor:
            light = (.99-.03*night, .95-.06*night, .88-.11*night)
        else:
            light = ((1-.69*night)*(1+.16*twilight), (1-.62*night)*(1-.08*twilight),
                     (1-.46*night)*(1-.17*twilight))
        program.floats('uLighting', *light)
        gl.bind_texture(2, self.portrait)
        active_texture = self.portrait
        gl.fn('glBindBuffer', None, U, U)(ARRAY_BUFFER, self.vertex)
        gl.fn('glBindBuffer', None, U, U)(ELEMENT_ARRAY_BUFFER, self.index)
        gl.attribute(0, 3, FLOAT, 0, 20, 0)
        gl.attribute(1, 4, BYTE, 1, 20, 12)
        gl.attribute(2, 4, UNSIGNED_BYTE, 1, 20, 16)
        for actor in actors:
            if actor.scale <= 0:
                continue
            style = style_for(actor.name)
            i = {'human':0, 'rival':1, 'grisha':2}[style.mesh]
            if glasses and i != 2:
                continue
            if actor.name == 'seryoga':
                count, offset = self.seryoga_range
                texture = self.portrait
            elif actor.name == 'artem' and self.artem_range is not None:
                count, offset = self.artem_range
                texture = self.artem_texture
            else:
                count, offset = self.ranges[3 if glasses else i]
                texture = self.portrait
            if texture != active_texture:
                gl.bind_texture(2, texture)
                active_texture = texture
            if actor.name == 'artem' and actor.jacket is not None:
                cloth = self.jacket.pose(*actor.jacket,abs(math.sin(actor.pitch)))
                gl.fn('glBufferSubData', None, U, c_ssize_t, c_ssize_t, P)(
                    ARRAY_BUFFER,self.jacket.byte_offset,len(cloth),cloth)
                count,offset = self.jacket.draw_range
            program.vectors('uPose[0]', 4, _npc_pose(actor, style, time))
            program.vectors('uPalette[0]', 3, [rgb(x) for x in style.palette])
            spread = actor.spread + (.38*actor.power + .20*math.sin(actor.phase) if actor.motion == 'dance' else 0.)
            program.floats('uFilmPose', spread, actor.head_pitch, actor.roll, actor.scale)
            program.floats('uFilmHeadLift', actor.head_lift)
            gl.elements(count, offset)


class Hero:
    def __init__(self, gl, packs, assets):
        self.gl = gl
        vertex = (assets / 'world.vert').read_text()
        # Scale the game rig after pose solving so film shots can use the same
        # textured model for small or seated compositions.
        self.scale_uniform = 'uStoryScale' if 'uniform vec2 uStoryScale;' in vertex else 'uFilmScale'
        if self.scale_uniform == 'uFilmScale':
            vertex = 'uniform vec2 uFilmScale;\n' + vertex.replace(
                'p.y+=max(0.,.13*sin(uPose.x)-.10)+.065*sin(uPose.x)*(1.-guard)+uActor.w;',
                'p*=vec3(uFilmScale.x,uFilmScale.y,uFilmScale.x);\n'
                '        p.y+=max(0.,.13*sin(uPose.x)-.10)+.065*sin(uPose.x)*(1.-guard)+uActor.w;')
        self.program = Program(gl, vertex, b'#define ACTOR_PASS\n' + (assets / 'world.frag').read_bytes(), 'game hero skin')
        self.mesh = GameMesh(gl, packs / 'hero.pmesh', assets / 'hero.bin')
        pocket = assets / 'seryoga-pocket.pmesh'
        self.pocket = GameMesh(gl, pocket, pocket) if pocket.is_file() else None
        self.gait = np.fromfile(assets / 'gait.bin', dtype='<f4').reshape((2,64,18))
        self.neutral_lean = self.gait[0,:,12].mean()
        self.program.use()
        self.program.integer('uFace', 2)
        self.program.integer('uDaylight', 4)
        self.program.floats('uActorCoverage', 1.)

    def _skeleton(self, actor, time):
        index = int(actor.motion == 'run')
        gait_weight = actor.power if actor.motion in ('walk', 'run') else 0.
        phase = (actor.phase / math.tau) % 1. * 64
        frame = int(phase)
        pose = mix(self.gait[index,frame], self.gait[index,(frame+1)%64], phase-frame)
        uniform = np.zeros(32, np.float32)
        drop, lean, legs, arms = _poses(actor, time)
        if gait_weight:
            uniform[8] = pose[11]*gait_weight
            uniform[9] = pose[10]*gait_weight - actor.drop
            uniform[11] = pose[17]*gait_weight
            uniform[12] = (pose[12] - self.neutral_lean)*gait_weight - actor.lean
            uniform[13] = pose[13]*gait_weight
            uniform[14] = pose[14]*gait_weight + actor.roll
            uniform[15] = gait_weight
            uniform[28] = -.42*uniform[14]
        else:
            uniform[9], uniform[12], uniform[14] = -drop, lean, actor.roll
        for side, at, ch in ((1, 0, 0), (-1, 4, 5)):
            pitch = pose[ch+2]*gait_weight
            ankle = (side*.114 - uniform[8]*.22, mix(.108, pose[ch+1], gait_weight), mix(.005, pose[ch], gait_weight), pitch)
            if actor.legs is not None or actor.motion in ('sit', 'crouch', 'air'):
                upper, lower = legs[at//2:at//2+2]
                ankle = (side*.114, .90 - drop - .40*math.cos(upper)-.392*math.cos(lower),
                         -.40*math.sin(upper)-.392*math.sin(lower), 0.)
            uniform[at:at+4] = ankle
            arm = 16 + at
            if actor.arms is None and gait_weight:
                uniform[arm:arm+3] = (pose[ch+3]*gait_weight, mix(.12, pose[ch+4], gait_weight), side*(.025+.07*index))
            else:
                upper, lower = arms[at//2:at//2+2]
                uniform[arm:arm+3] = upper, lower-upper, side*actor.spread
        uniform[19], uniform[23] = actor.gaze - .67*uniform[13], -.64*uniform[14]
        uniform[29] = actor.head_pitch - .42*uniform[12]
        return uniform

    def draw(self, actor, matrix, eye, lighting, time):
        program = self.program
        program.use()
        program.matrix('uVP', matrix)
        program.floats('uEye', *eye)
        program.floats('uActor', actor.at[0], actor.at[2], actor.yaw, actor.at[1])
        program.floats(self.scale_uniform, actor.width*actor.scale, actor.scale)
        program.floats('uDayCycle', *lighting)
        program.floats('uTime', time)
        program.floats('uPose', -actor.pitch, 0., actor.at[1])
        program.vectors('uSkeleton[0]', 4, self._skeleton(actor, time))
        program.vectors('uClimbHands[0]', 4, actor.hands or (0.,)*8)
        self.mesh.draw()
        if actor.pocket_seryoga and self.pocket is not None:
            self.pocket.draw()
