#!/usr/bin/env python3
"""Bake a hollow thimble and the finger pads that grip its sides."""
import argparse
from math import cos, sin, tau
from pathlib import Path
import struct
import sys

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().with_name('birthday_films')))
from seryoga_model import Costume, PAINT, SKIN


RIGHT_FOREARM = 10
SIDES = 48

# The profile runs from the outside of the closed end, over the rolled rim,
# then back down to the inside floor. The opening itself has no cap.
PROFILE = (
    (-.083, .008, (154, 158, 162)), (-.082, .052, (158, 162, 168)),
    (-.075, .063, (201, 205, 210)), (-.065, .068, (160, 167, 174)),
    (-.046, .071, (164, 172, 180)), (-.027, .074, (177, 184, 192)),
    (-.008, .077, (166, 174, 182)), (.011, .080, (184, 192, 198)),
    (.030, .082, (177, 185, 192)), (.049, .084, (185, 194, 202)),
    (.063, .087, (223, 228, 232)), (.071, .090, (238, 242, 244)),
    (.079, .088, (210, 221, 228)), (.080, .080, (177, 188, 195)),
    (.072, .074, (123, 132, 139)), (.050, .071, (93, 105, 113)),
    (-.046, .058, (64, 74, 83)), (-.061, .045, (95, 65, 40)),
    (-.064, .007, (123, 82, 46)),
)


def build():
    mesh = Costume()
    theta = np.arange(SIDES)*tau/SIDES
    rings, colors = [], []
    for row, (height, radius, color) in enumerate(PROFILE):
        dots = np.maximum(0., np.cos(theta*12+(row%2)*tau/2.))**3 if 4 <= row <= 9 else np.zeros(SIDES)
        r = radius - .0030*dots
        rings.append(np.column_stack((r*np.cos(theta), np.full(SIDES,height), r*np.sin(theta))))
        brushed = 8.*np.sin(3*theta+.40) + 4.*np.sin(11*theta+.70)
        colors.append(np.clip(np.asarray(color)+(brushed-17*dots)[:,None], 0., 255.))
    mesh.surface(rings, RIGHT_FOREARM, PAINT, (194, 203, 211))
    mesh.vertices[0]['paint'][:-2,:3] = np.vstack(colors).astype(np.uint8)
    mesh.vertices[0]['paint'][-2:,:3] = PROFILE[0][2], PROFILE[-1][2]

    mesh.cord(((.108,.035,.006),(.086,.042,.025),(.064,.043,.049),(.043,.036,.062)),
              .012, RIGHT_FOREARM, SKIN, (250, 245, 241))
    for height, length, shade in ((.003,.036,249),(-.023,.044,242),(-.047,.055,231)):
        mesh.cord(((.110,height,-.012),(.082,height+.004,-.046),
                   (.061,height+.003,-.065),(length,height,-.074)),
                  .0099, RIGHT_FOREARM, SKIN, (shade, shade-6, shade-12))

    # Transfer from the upright cup into the model's right palm. The rig applies
    # the same forearm and shoulder transforms to every vertex at runtime.
    tilt = -1.17
    for vertices in mesh.vertices:
        y, z = vertices['xyz'][:,1:3].copy().T
        vertices['xyz'][:,0] += .090
        vertices['xyz'][:,1] = .858 + cos(tilt)*y - sin(tilt)*z
        vertices['xyz'][:,2] = -.011 + sin(tilt)*y + cos(tilt)*z
        ny, nz = vertices['normal'][:,1:3].astype(float).T
        vertices['normal'][:,1] = np.rint(cos(tilt)*ny-sin(tilt)*nz).astype(np.int8)
        vertices['normal'][:,2] = np.rint(sin(tilt)*ny+cos(tilt)*nz).astype(np.int8)
    data = np.concatenate(mesh.vertices)
    indices = np.concatenate(mesh.faces).astype('<u2')
    return struct.pack('<4sII', b'THM1', len(data), indices.size)+data.tobytes()+indices.tobytes()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('output', type=Path, help='Destination seryoga-thimble.bin')
    args = parser.parse_args()
    args.output.write_bytes(build())


if __name__ == '__main__':
    main()
