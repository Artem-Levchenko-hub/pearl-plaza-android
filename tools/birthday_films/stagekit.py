"""World-space types and interpolation helpers shared by birthday shots."""
from dataclasses import dataclass
import math
from typing import Optional, Sequence, Tuple, TYPE_CHECKING, Union

import numpy as np

if TYPE_CHECKING:
    from mark_dog import DogActor

Vec3 = Tuple[float, float, float]
Angles = Tuple[float, float, float, float]
Color = Union[str, Tuple[int, int, int]]


@dataclass(frozen=True)
class Camera:
    eye: Vec3
    target: Vec3
    fov: float = 48
    roll: float = 0
    near: float = .055
    far: float = 350


@dataclass(frozen=True)
class Actor:
    name: str
    at: Vec3
    yaw: float = 0
    scale: float = 1
    motion: str = 'idle'
    power: float = 1
    phase: float = 0
    gaze: float = 0
    lean: float = 0
    arms: Optional[Angles] = None
    legs: Optional[Angles] = None
    pitch: float = 0
    drop: float = 0
    width: float = 1
    spread: float = 0
    shadow: bool = True
    head_pitch: float = 0
    roll: float = 0
    hands: Optional[Tuple[Angles, Angles]] = None
    jacket: Optional[Tuple[float, float]] = None
    head_lift: float = 0.
    ear_flap: float = 0.
    pocket_seryoga: bool = False


@dataclass(frozen=True)
class Prop:
    kind: str
    at: Vec3
    size: Vec3
    color: Color
    yaw: float = 0
    pitch: float = 0
    roll: float = 0
    shine: float = .1
    glow: float = 0
    alpha: float = 1
    text: str = ''
    axis: Optional[Vec3] = None


@dataclass(frozen=True)
class Frame:
    camera: Camera
    actors: Sequence[Actor] = ()
    props: Sequence[Prop] = ()
    world: bool = True
    night: float = 0
    dusk: float = 0
    subtitle: str = ''
    tag: str = ''
    checklist: Optional[int] = None
    cutout: Optional[Tuple[Vec3, Vec3]] = None
    sun: Optional[Tuple[float, float]] = None
    dogs: Sequence['DogActor'] = ()


def clamp(value, low=0., high=1.):
    return min(high, max(low, value))


def mix(a, b, t):
    """Interpolate scalars or equal-length point tuples."""
    if isinstance(a, (tuple, list, np.ndarray)):
        return tuple(x + (y - x) * t for x, y in zip(a, b))
    return a + (b - a) * t


def progress(t, a, b):
    return clamp((t - a) / (b - a))


def smooth(t, a=0., b=1.):
    u = progress(t, a, b)
    return u * u * (3 - 2 * u)


def facing(a, b):
    """Heading in radians, where zero faces -Z and +pi/2 faces +X."""
    return math.atan2(b[0] - a[0], a[2] - b[2])


def local(origin, yaw, x=0., y=0., z=0.):
    """Translate an actor-local XYZ offset to the game world."""
    c, s = math.cos(yaw), math.sin(yaw)
    return origin[0] + x*c - z*s, origin[1] + y, origin[2] + x*s + z*c


def rgb(color):
    if isinstance(color, str):
        value = int(color.removeprefix('#'), 16)
        color = (value >> 16, value >> 8 & 255, value & 255)
    return tuple(v / 255 for v in color)


def transform(prop):
    """World transform for a centered, unit-size prop primitive."""
    if prop.axis is None:
        cy, sy = math.cos(prop.yaw), math.sin(prop.yaw)
        cp, sp = math.cos(prop.pitch), math.sin(prop.pitch)
        cr, sr = math.cos(prop.roll), math.sin(prop.roll)
        yaw = np.array([[cy, 0, -sy], [0, 1, 0], [sy, 0, cy]])
        pitch = np.array([[1, 0, 0], [0, cp, -sp], [0, sp, cp]])
        roll = np.array([[cr, -sr, 0], [sr, cr, 0], [0, 0, 1]])
        basis = yaw @ pitch @ roll
    else:
        up = np.asarray(prop.axis)
        up = up / np.linalg.norm(up)
        reference = [0, 0, 1] if abs(up[2]) < .98 else [1, 0, 0]
        right = np.cross(up, reference)
        right = right / np.linalg.norm(right)
        basis = np.column_stack([right, up, np.cross(right, up)])
    matrix = np.eye(4, dtype=np.float32)
    matrix[:3, :3] = basis * prop.size
    matrix[:3, 3] = prop.at
    return matrix


def beam(a, b, width, color, kind='cylinder', **kwargs):
    """Build a primitive with its Y axis connecting the two endpoints."""
    direction = tuple(y - x for x, y in zip(a, b))
    length = math.hypot(*direction)
    if length == 0.:
        raise ValueError('Beam endpoints must be different')
    sx, sz = (width, width) if isinstance(width, (float, int)) else width
    return Prop(kind, mix(a, b, .5), (sx, length, sz), color, axis=direction, **kwargs)
