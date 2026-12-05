"""Small original world-space meshes for practical props and set dressing."""
from functools import lru_cache
import math
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFont

from glscene import ARRAY_BUFFER, B, FLOAT, I, P, U, Program
from stagekit import rgb, transform

VERTEX = '''
attribute vec3 aPos, aNormal;
attribute vec2 aTex;
uniform mat4 uVP, uModel;
uniform mat3 uNormal;
varying highp vec3 p,n,q;
varying mediump vec2 uv;
void main(){
    vec4 world=uModel*vec4(aPos,1.);
    p=world.xyz;n=normalize(uNormal*aNormal);q=aPos;uv=aTex;
    gl_Position=uVP*world;
}'''

FRAGMENT = '''
precision mediump float;
uniform vec3 uColor,uEye,uLight,uSun;
uniform vec4 uSurface;
uniform sampler2D uInk;
varying highp vec3 p,n,q;
varying mediump vec2 uv;
void main(){
    if(uSurface.w==2.){
        float distance=length(2.*uv-1.);
        gl_FragColor=vec4(.095,.103,.12,uSurface.z*(1.-smoothstep(.10,1.,distance)));
        return;
    }
    if(uSurface.w==3.){
        vec2 here=2.*uv-1.;
        float density=1.-smoothstep(.03,1.,length(here));
        density*=.78+.22*sin(5.2*here.x+4.3*here.y)*cos(7.9*here.y);
        gl_FragColor=vec4(uColor,uSurface.z*density);
        return;
    }
    vec3 normal=normalize(n),view=normalize(uEye-p);
    vec3 sun=normalize(uSun);
    float lit=.52+.41*max(dot(normal,sun),0.)+.16*max(normal.y,0.);
    float glint=pow(max(dot(normal,normalize(sun+view)),0.),26.);
    vec4 ink=uSurface.w==1.?texture2D(uInk,uv):vec4(1.);
    float coarse=sin(dot(q,vec3(277.2,146.1,91.1)))*sin(dot(q,vec3(55.7,271.6,135.9)));
    vec3 base=uColor*ink.rgb;
    if(uSurface.w==4.){
        float hollow=1.-smoothstep(.42,.80,uv.x);
        base*=mix(vec3(1.),vec3(.77,.58,.55),hollow);
    }
    vec3 color=(base*(lit+.020*coarse)+uSurface.x*glint*.38)*uLight+base*uSurface.y;
    gl_FragColor=vec4(clamp(color,0.,1.),uSurface.z*ink.a);
}'''


def _flat_quad(rows, points, normal):
    uv = ((0., 0.), (0., 1.), (1., 1.), (1., 0.))
    rows.extend((*points[i], *normal, *uv[i]) for i in (0, 1, 2, 0, 2, 3))


def _profile(rows, rings, slices=28):
    for (r0, y0, n0r, n0y), (r1, y1, n1r, n1y) in zip(rings, rings[1:]):
        for i in range(slices):
            for radius, y, nr, ny, angle, v in (
                (r0, y0, n0r, n0y, i, 0), (r1, y1, n1r, n1y, i, 1), (r1, y1, n1r, n1y, i+1, 1),
                (r0, y0, n0r, n0y, i, 0), (r1, y1, n1r, n1y, i+1, 1), (r0, y0, n0r, n0y, i+1, 0),
            ):
                a = math.tau * angle / slices
                c, s = math.cos(a), math.sin(a)
                rows.append((radius*c, y, radius*s, nr*c, ny, nr*s, angle / slices, v))


def _ear_point(radius, angle, back=False):
    height = radius*math.sin(angle)
    width = radius*math.cos(angle)
    x = .5 * width*(.79+.21*height) + .07*height
    if back:
        z = .28 - .23*radius*radius
    else:
        ridge = math.exp(-((radius-.76)/.16)**2)
        z = .135*(1.-radius) - .39*ridge + .03*height*radius
    return np.array([x, .5*height, z])


def _ear(rows):
    slices = 32
    profile = (0.,.24,.44,.61,.72,.80,.88,1.)
    for back in (False, True):
        for r0, r1 in zip(profile, profile[1:]):
            for i in range(slices):
                for r, a in ((r0,i),(r1,i),(r1,i+1),(r0,i),(r1,i+1),(r0,i+1)):
                    angle = a * math.tau/slices
                    point = _ear_point(r,angle,back)
                    edge = _ear_point(r+.003,angle,back)-point
                    across = _ear_point(max(r,.01),angle+.003,back)-_ear_point(max(r,.01),angle,back)
                    normal = np.cross(edge,across)
                    normal *= (1. if back else -1.) / np.linalg.norm(normal)
                    rows.append((*point,*normal,r,a/slices))


def _wing(rows, cover):
    # Positive X is span. Convex coverts overlap the base of exposed primaries.
    def surface(a,b,c,d):
        for w in ((a,b,c,d),(d,c,b,a)):
            p,q,r = map(np.asarray,w[:3])
            normal = np.cross(q-p,r-p)
            length = np.linalg.norm(normal)
            if length > 1e-6:
                _flat_quad(rows,w,normal/length)

    if cover:
        keys = ((0.,.07,.04,.39),(.29,.16,.01,.46),(.58,.13,.12,.54),(.87,.035,.28,.49),(.98,0.,.41,.46))
        for (x,y,head,tail),(u,v,top,bottom) in zip(keys,keys[1:]):
            surface((x,y,head),(u,v,top),(u,v+.08,(top+bottom)*.5),(x,y+.08,(head+tail)*.5))
            surface((x,y+.08,(head+tail)*.5),(u,v+.08,(top+bottom)*.5),(u,v-.025,bottom),(x,y-.025,tail))
        return
    for x0,x1,y,lead,end in (
            (.07,.21,.055,.31,.65),(.17,.32,.095,.29,.71),(.27,.43,.104,.28,.76),
            (.39,.55,.10,.29,.79),(.50,.68,.092,.30,.81),(.61,.80,.07,.32,.78),
            (.70,.88,.049,.35,.75),(.78,.95,.026,.37,.70),(.85,1.01,.007,.39,.64),
            (.91,1.052,-.013,.40,.56),(.95,1.08,-.027,.41,.49)):
        shoulder=(x0,y,lead)
        crown=((x0+x1)*.5+.020,y+.028,(lead+end)*.5)
        tip=(x1,y-.042,end)
        high=(x1+.049,y-.008,end-.040)
        low=(x1-.066,y-.020,end-.022)
        surface(shoulder,(x0+.078,y-.013,lead-.055),high,crown)
        surface(crown,high,tip,low)
        surface(shoulder,crown,low,(x0-.058,y-.014,lead+.097))


@lru_cache(maxsize=None)
def shape(kind):
    a, rows = .5, []
    if kind == 'box':
        for points, normal in (
            (((-a,a,-a),(-a,-a,-a),(a,-a,-a),(a,a,-a)),(0,0,-1)),
            (((a,a,a),(a,-a,a),(-a,-a,a),(-a,a,a)),(0,0,1)),
            (((-a,a,a),(-a,-a,a),(-a,-a,-a),(-a,a,-a)),(-1,0,0)),
            (((a,a,-a),(a,-a,-a),(a,-a,a),(a,a,a)),(1,0,0)),
            (((-a,a,a),(-a,a,-a),(a,a,-a),(a,a,a)),(0,1,0)),
            (((-a,-a,-a),(-a,-a,a),(a,-a,a),(a,-a,-a)),(0,-1,0)),
        ):
            _flat_quad(rows, points, normal)
    elif kind == 'sign':
        _flat_quad(rows, ((a,a,0),(a,-a,0),(-a,-a,0),(-a,a,0)), (0,0,-1))
    elif kind in ('plane', 'smoke'):
        _flat_quad(rows, ((-a,a,0),(-a,-a,0),(a,-a,0),(a,a,0)), (0,0,-1))
    elif kind == 'shadow':
        _flat_quad(rows, ((-a,0,a),(-a,0,-a),(a,0,-a),(a,0,a)), (0,1,0))
    elif kind in ('sphere', 'capsule'):
        profile = []
        for i in range(17):
            p = math.pi * i / 16 - math.pi / 2
            y = .5*math.sin(p) if kind == 'sphere' else .27*math.sin(p) + math.copysign(.23, p)
            profile.append((.5*math.cos(p), y, math.cos(p), math.sin(p)))
        if kind == 'capsule':
            profile.insert(8, (.5, -.23, 1., 0.))
        _profile(rows, profile, slices=24)
    elif kind in ('cylinder', 'disc'):
        for caps in ((((0.,-.5,0.,-1.),(.5,-.5,0.,-1.))),
                     (((.5,-.5,1.,0.),(.5,.5,1.,0.))),
                     (((.5,.5,0.,1.),(0.,.5,0.,1.)))):
            _profile(rows, caps)
    elif kind == 'cone':
        _profile(rows, ((0.,-.5,0.,-1.),(.5,-.5,0.,-1.)))
        _profile(rows, ((.5,-.5,1.,.5),(0.,.5,1.,.5)))
    elif kind == 'torus':
        profile = []
        for i in range(17):
            p = math.tau * i / 16
            profile.append((.386+.114*math.cos(p), .5*math.sin(p), math.cos(p), .23*math.sin(p)))
        _profile(rows, profile, slices=36)
    elif kind in ('bowl', 'cup'):
        profile = ((0.,-.5,0.,-1.),(.37,-.5,0.,-1.),(.42,-.44,.8,-.4),
                   (.50,.39,1.,-.1),(.495,.5,.4,.5),(.435,.5,-.4,.5),
                   (.41,.37,-1.,0.),(.34,-.34,-.7,.4),(0.,-.34,0.,1.))
        _profile(rows, profile, slices=40)
    elif kind == 'ear':
        _ear(rows)
    elif kind in ('wing', 'wing_cover', 'wing_left', 'wing_cover_left'):
        _wing(rows, 'cover' in kind)
        if kind.endswith('_left'):
            rows = [(-x,y,z,-nx,ny,nz,u,v) for x,y,z,nx,ny,nz,u,v in rows]
    else:
        raise ValueError(f'Unknown prop kind {kind!r}')
    return np.ascontiguousarray(rows, dtype=np.float32)


def find_font(bold=False):
    family = 'DejaVuSans-Bold.ttf' if bold else 'DejaVuSans.ttf'
    candidates = (Path('/usr/share/fonts/truetype/dejavu') / family,
                  Path('/usr/share/fonts/dejavu') / family, Path(family))
    for path in candidates:
        try:
            ImageFont.truetype(str(path), 16)
            return str(path)
        except OSError:
            pass
    raise RuntimeError(f'The render needs the {family} font for Cyrillic titles')


def _ink(text, aspect):
    width = 512
    height = max(64, min(512, round(width / aspect)))
    image = Image.new('RGBA', (width, height), (255, 255, 255, 0))
    painter = ImageDraw.Draw(image)
    font_path = find_font(True)
    for size in range(min(130, height), 5, -2):
        font = ImageFont.truetype(font_path, size)
        box = painter.multiline_textbbox((0, 0), text, font=font, spacing=2)
        if box[2] - box[0] < width * .92 and box[3] - box[1] < height * .84:
            break
    painter.multiline_text(((width-box[2]-box[0])*.5,(height-box[3]-box[1])*.5), text,
                           font=font, fill='white', align='center', spacing=2)
    return image


class PropModels:
    def __init__(self, gl):
        self.gl = gl
        self.program = Program(gl, VERTEX, FRAGMENT, 'physical props', ('aPos', 'aNormal', 'aTex'))
        self.program.use()
        self.program.integer('uInk', 0)
        self.buffers, self.inks = {}, {}

    def set_camera(self, matrix, eye, light, sun):
        self.program.use()
        self.program.matrix('uVP', matrix)
        self.program.floats('uEye', *eye)
        self.program.floats('uLight', *light)
        self.program.floats('uSun', *sun)

    def draw(self, props, *, transparent=False):
        gl = self.gl
        draw = gl.fn('glBindBuffer', None, U, U)
        transparent_props = lambda prop: prop.alpha < .999 or prop.kind in ('sign','shadow','smoke') or bool(prop.text)
        previous = ''
        for prop in props:
            if transparent_props(prop) != transparent or min(prop.size) <= 0 or prop.alpha <= 0:
                continue
            data = self.buffers.get(prop.kind)
            if data is None:
                mesh = shape(prop.kind)
                data = gl.buffer(ARRAY_BUFFER, mesh.tobytes()), len(mesh)
                self.buffers[prop.kind] = data
            if prop.kind != previous:
                draw(ARRAY_BUFFER, data[0])
                gl.attribute(0, 3, FLOAT, 0, 32, 0)
                gl.attribute(1, 3, FLOAT, 0, 32, 12)
                gl.attribute(2, 2, FLOAT, 0, 32, 24)
                previous = prop.kind
            matrix = transform(prop)
            normal = matrix[:3,:3] / np.square(prop.size)
            normal = np.ascontiguousarray(normal.T, dtype=np.float32)
            self.program.matrix('uModel', matrix)
            gl.fn('glUniformMatrix3fv', None, I, I, B, P)(
                self.program.location('uNormal'), 1, 0, normal.ctypes.data)
            self.program.floats('uColor', *rgb(prop.color))
            material = {'shadow': 2., 'smoke': 3., 'ear': 4.}.get(prop.kind, 1. if prop.text else 0.)
            self.program.floats('uSurface', prop.shine, prop.glow, prop.alpha, material)
            if prop.text:
                key = prop.text, round(prop.size[0]/prop.size[1], 2)
                if key not in self.inks:
                    self.inks[key] = gl.texture(_ink(*key), 0)
                gl.bind_texture(0, self.inks[key])
            gl.arrays(data[1])
