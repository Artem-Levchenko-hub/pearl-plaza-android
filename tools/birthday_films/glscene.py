"""Linux EGL pbuffer, original game mesh buffers, and camera projection."""
import ctypes as c
from functools import lru_cache
import math
import os
import struct

import numpy as np
from PIL import Image

I = c.c_int
U = c.c_uint
F = c.c_float
P = c.c_void_p
B = c.c_ubyte
S = c.c_char_p

FLOAT = 0x1406
BYTE = 0x1400
UNSIGNED_BYTE = 0x1401
UNSIGNED_SHORT = 0x1403
ARRAY_BUFFER = 0x8892
ELEMENT_ARRAY_BUFFER = 0x8893
STATIC_DRAW = 0x88E4
TRIANGLES = 0x0004
TEXTURE_2D = 0x0DE1
TEXTURE0 = 0x84C0
RGBA = 0x1908
DEPTH_TEST = 0x0B71
BLEND = 0x0BE2


def projection(camera, width, height):
    eye, target = np.asarray(camera.eye, dtype=float), np.asarray(camera.target, dtype=float)
    forward = target - eye
    distance = np.linalg.norm(forward)
    if distance < 1e-6:
        raise ValueError('Camera eye and target coincide')
    forward /= distance
    right = np.cross(forward, [0., 1., 0.])
    norm = np.linalg.norm(right)
    if norm < 1e-6:
        right = np.array([1., 0., 0.])
    else:
        right /= norm
    up = np.cross(right, forward)
    cs, sn = math.cos(camera.roll), math.sin(camera.roll)
    view = np.eye(4)
    view[:3, :3] = (right * cs + up * sn, up * cs - right * sn, -forward)
    view[:3, 3] = -view[:3, :3] @ eye
    scale = 1 / math.tan(math.radians(camera.fov) / 2)
    near, far = camera.near, camera.far
    perspective = np.array([[scale * height / width, 0, 0, 0],
                            [0, scale, 0, 0],
                            [0, 0, (far + near) / (near - far), 2 * far * near / (near - far)],
                            [0, 0, -1, 0]])
    return perspective @ view


class GL:
    def __init__(self, width, height):
        os.environ.setdefault('EGL_PLATFORM', 'surfaceless')
        os.environ.setdefault('LP_NUM_THREADS', '4')
        self.egl = c.CDLL('libEGL.so.1')
        self.proc_address = self._egl('eglGetProcAddress', P, S)
        self.display = self._egl('eglGetDisplay', P, P)(None)
        self._require(self._egl('eglInitialize', U, P, P, P)(self.display, None, None), 'initialize')
        self._require(self._egl('eglBindAPI', U, U)(0x30A0), 'bind GLES')
        config, count = P(), I()
        choose = self._egl('eglChooseConfig', U, P, P, P, I, P)
        config_attrs = (I*13)(0x3033, 1, 0x3040, 4, 0x3024, 8, 0x3023, 8, 0x3022, 8, 0x3025, 24, 0x3038)
        self._require(choose(self.display, config_attrs, c.byref(config), 1, c.byref(count)) and count.value, 'choose pbuffer config')
        self.surface = self._egl('eglCreatePbufferSurface', P, P, P, P)(
            self.display, config, (I*5)(0x3057, width, 0x3056, height, 0x3038))
        self.context = self._egl('eglCreateContext', P, P, P, P, P)(
            self.display, config, None, (I*3)(0x3098, 2, 0x3038))
        self._require(self.surface and self.context, 'create pbuffer and context')
        self._require(self._egl('eglMakeCurrent', U, P, P, P, P)(
            self.display, self.surface, self.surface, self.context), 'make pbuffer current')
        self.width, self.height = width, height
        self.pixels = (B * (width * height * 4))()
        self.fn('glViewport', None, I, I, I, I)(0, 0, width, height)
        self.fn('glDepthFunc', None, U)(0x0203)
        self.fn('glBlendFunc', None, U, U)(0x0302, 0x0303)

    def _egl(self, name, result, *types):
        func = getattr(self.egl, name)
        func.restype = result
        func.argtypes = types
        return func

    def _require(self, condition, operation):
        if not condition:
            error = self._egl('eglGetError', I)()
            raise RuntimeError(f'EGL could not {operation}: {error:#x}')

    @lru_cache(maxsize=None)
    def fn(self, name, result, *types):
        ptr = self.proc_address(name.encode())
        if not ptr:
            raise RuntimeError(f'OpenGL function unavailable: {name}')
        return c.CFUNCTYPE(result, *types)(ptr)

    def check(self, operation):
        error = self.fn('glGetError', U)()
        if error:
            raise RuntimeError(f'OpenGL during {operation}: {error:#x}')

    def read_pixels(self):
        self.fn('glReadPixels', None, I, I, I, I, U, U, P)(
            0, 0, self.width, self.height, RGBA, UNSIGNED_BYTE, self.pixels)
        self.check('reading a frame')
        return Image.frombytes('RGBA', (self.width, self.height), self.pixels).transpose(Image.Transpose.FLIP_TOP_BOTTOM)

    def close(self):
        self._egl('eglMakeCurrent', U, P, P, P, P)(self.display, None, None, None)
        self._egl('eglDestroyContext', U, P, P)(self.display, self.context)
        self._egl('eglDestroySurface', U, P, P)(self.display, self.surface)
        self._egl('eglTerminate', U, P)(self.display)
        self.fn.cache_clear()

    def buffer(self, target, data):
        obj = U()
        self.fn('glGenBuffers', None, I, P)(1, c.byref(obj))
        self.fn('glBindBuffer', None, U, U)(target, obj)
        self.fn('glBufferData', None, U, c.c_ssize_t, P, U)(target, len(data), data, STATIC_DRAW)
        return obj.value

    def texture(self, image, unit, *, wrap_x=False, mipmap=True):
        obj = U()
        self.fn('glGenTextures', None, I, P)(1, c.byref(obj))
        self.bind_texture(unit, obj.value)
        self.fn('glTexImage2D', None, U, I, I, I, I, I, U, U, P)(
            TEXTURE_2D, 0, RGBA, image.width, image.height, 0, RGBA, UNSIGNED_BYTE, image.convert('RGBA').tobytes())
        if mipmap:
            self.fn('glGenerateMipmap', None, U)(TEXTURE_2D)
        for key, value in ((0x2801, 0x2703 if mipmap else 0x2601), (0x2800, 0x2601),
                           (0x2802, 0x2901 if wrap_x else 0x812F), (0x2803, 0x812F)):
            self.fn('glTexParameteri', None, U, U, I)(TEXTURE_2D, key, value)
        return obj.value

    def bind_texture(self, unit, texture):
        self.fn('glActiveTexture', None, U)(TEXTURE0 + unit)
        self.fn('glBindTexture', None, U, U)(TEXTURE_2D, texture)

    def enable(self, capability, on=True):
        self.fn('glEnable' if on else 'glDisable', None, U)(capability)

    def attribute(self, index, size, kind, norm, stride, offset):
        self.fn('glEnableVertexAttribArray', None, U)(index)
        self.fn('glVertexAttribPointer', None, U, I, U, B, I, P)(index, size, kind, norm, stride, offset)

    def arrays(self, count, first=0):
        self.fn('glDrawArrays', None, U, I, I)(TRIANGLES, first, count)

    def elements(self, count, offset):
        self.fn('glDrawElements', None, U, I, U, P)(TRIANGLES, count, UNSIGNED_SHORT, offset)


class Program:
    def __init__(self, gl, vertex, fragment, label='shader', attributes=('aPos', 'aUv', 'aColor')):
        self.gl = gl
        self.program = gl.fn('glCreateProgram', U)()
        self.label = label
        shaders = [self._compile(0x8B31, vertex), self._compile(0x8B30, fragment)]
        for shader in shaders:
            gl.fn('glAttachShader', None, U, U)(self.program, shader)
        for index, name in enumerate(attributes):
            gl.fn('glBindAttribLocation', None, U, U, S)(self.program, index, name.encode())
        gl.fn('glLinkProgram', None, U)(self.program)
        self._validate(self.program, 'Program', 0x8B82)
        for shader in shaders:
            gl.fn('glDeleteShader', None, U)(shader)
        self.uniforms = {}

    def _compile(self, kind, source):
        gl = self.gl
        shader = gl.fn('glCreateShader', U, U)(kind)
        data = S(source.encode() if isinstance(source, str) else source)
        gl.fn('glShaderSource', None, U, I, P, P)(shader, 1, c.byref(data), None)
        gl.fn('glCompileShader', None, U)(shader)
        self._validate(shader, 'Shader', 0x8B81)
        return shader

    def _validate(self, obj, kind, test):
        gl, success = self.gl, I()
        gl.fn(f'glGet{kind}iv', None, U, U, P)(obj, test, c.byref(success))
        if not success.value:
            log = c.create_string_buffer(32768)
            gl.fn(f'glGet{kind}InfoLog', None, U, I, P, P)(obj, len(log), None, log)
            raise RuntimeError(f'{self.label} {kind.lower()}: {log.value.decode()}')

    def use(self):
        self.gl.fn('glUseProgram', None, U)(self.program)

    def location(self, name):
        if name not in self.uniforms:
            self.uniforms[name] = self.gl.fn('glGetUniformLocation', I, U, S)(self.program, name.encode())
        return self.uniforms[name]

    def integer(self, name, value):
        self.gl.fn('glUniform1i', None, I, I)(self.location(name), value)

    def floats(self, name, *values):
        self.gl.fn(f'glUniform{len(values)}f', None, I, *((F,) * len(values)))(self.location(name), *values)

    def vectors(self, name, n, values):
        flat = np.ascontiguousarray(values, dtype=np.float32)
        self.gl.fn(f'glUniform{n}fv', None, I, I, P)(self.location(name), flat.size // n, flat.ctypes.data)

    def matrix(self, name, value):
        flat = np.ascontiguousarray(value.T, dtype=np.float32)
        self.gl.fn('glUniformMatrix4fv', None, I, I, B, P)(self.location(name), 1, 0, flat.ctypes.data)


def parse_packed(path):
    vertices, indices, ranges = bytearray(), bytearray(), []
    with path.open('rb') as stream:
        if stream.read(4) != b'PMI1':
            raise ValueError(f'{path} is not a PMI1 mesh pack')
        total, = struct.unpack('<I', stream.read(4))
        for _ in range(total):
            *bounds, v_count, i_count = struct.unpack('<6fII', stream.read(32))
            vr, ir = stream.read(v_count*24), stream.read(i_count*2)
            if len(vr) != v_count*24 or len(ir) != i_count*2 or i_count % 3:
                raise ValueError(f'{path} has a damaged mesh batch')
            ranges.append((bounds, len(vertices), len(indices), i_count))
            vertices.extend(vr)
            indices.extend(ir)
        if stream.read(1):
            raise ValueError(f'{path} has trailing bytes')
    return bytes(vertices), bytes(indices), ranges


def _parse_raw(path):
    vertices, ranges = bytearray(), []
    with path.open('rb') as stream:
        total, = struct.unpack('<I', stream.read(4))
        for _ in range(total):
            *bounds, count = struct.unpack('<6fI', stream.read(28))
            data = stream.read(count*24)
            if len(data) != count*24 or count % 3:
                raise ValueError(f'{path} has a damaged raw mesh batch')
            ranges.append((bounds, 0, len(vertices)//24, count))
            vertices.extend(data)
        if stream.read(1):
            raise ValueError(f'{path} has trailing bytes')
    return bytes(vertices), None, ranges


def _subdivide_ranges(path, ranges):
    """Read the game's precomputed triangle ranges if this pack has a sidecar."""
    sidecar = path.with_suffix('.visibility')
    if not sidecar.is_file():
        return ranges
    result = []
    with sidecar.open('rb') as stream:
        magic, count = struct.unpack('>4sI', stream.read(8))
        if magic != b'PVR1' or count != len(ranges):
            raise ValueError(f'{sidecar} does not match {path}')
        for default in ranges:
            expected, sections = struct.unpack('>2I', stream.read(8))
            bounds, vertex, index, count = default
            if expected != count:
                raise ValueError(f'{sidecar} has inconsistent index counts')
            if sections == 0:
                result.append(default)
            start = 0
            for _ in range(sections):
                end, *bounds = struct.unpack('>I6f', stream.read(28))
                result.append((bounds, vertex, index + 2*start, end-start))
                start = end
    return result


class GameMesh:
    def __init__(self, gl, packed, raw):
        if packed.is_file():
            vertices, indices, ranges = parse_packed(packed)
            ranges = _subdivide_ranges(packed, ranges)
        else:
            vertices, indices, ranges = _parse_raw(raw)
        self.gl = gl
        self.vertices = gl.buffer(ARRAY_BUFFER, vertices)
        self.indices = gl.buffer(ELEMENT_ARRAY_BUFFER, indices) if indices is not None else 0
        self.ranges = ranges
        bounds = np.array([entry[0] for entry in ranges], dtype=np.float32)
        self.minimum, self.maximum = bounds[:, :3], bounds[:, 3:]
        self.center = (self.minimum + self.maximum) * .5
        self.radius = (self.maximum - self.minimum) * .5

    def draw(self, matrix=None, eye=None, distance=None):
        gl = self.gl
        gl.fn('glBindBuffer', None, U, U)(ARRAY_BUFFER, self.vertices)
        gl.fn('glBindBuffer', None, U, U)(ELEMENT_ARRAY_BUFFER, self.indices)
        if matrix is None:
            visible = range(len(self.ranges))
        else:
            planes = np.vstack((matrix[3] + matrix[:3], matrix[3] - matrix[:3]))
            normals = planes[:, :3]
            mask = np.all(self.center @ normals.T + self.radius @ np.abs(normals).T + planes[:, 3] >= 0., axis=1)
            if distance is not None:
                delta = np.maximum(0., np.maximum(self.minimum[:, [0,2]] - (eye[0], eye[2]),
                                                 (eye[0], eye[2]) - self.maximum[:, [0,2]]))
                mask &= np.sum(delta * delta, axis=1) < distance**2
            visible = np.nonzero(mask)[0]
        previous_vertex = -1
        for i in visible:
            _, vertex, index, count = self.ranges[i]
            if vertex != previous_vertex:
                gl.attribute(0, 3, FLOAT, 0, 24, vertex)
                gl.attribute(1, 2, FLOAT, 0, 24, vertex + 12)
                gl.attribute(2, 4, UNSIGNED_BYTE, 1, 24, vertex + 20)
                previous_vertex = vertex
            if self.indices:
                gl.elements(count, index)
            else:
                gl.arrays(count, index)
