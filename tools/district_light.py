"""Bake static sunlight occlusion in the alpha channel of the existing sky atlas.

The phone still uses eight texture units. Sky and reflection samples read RGB;
ground and characters read the mask at their world position. The base panorama
is preserved byte-for-byte in RGB after decoding.
"""
from pathlib import Path

import numpy as np
from PIL import Image, ImageChops, ImageDraw, ImageFilter
from shapely import intersects_xy

from plaza_lighting import add_gallery_light

VERTEX=np.dtype([('xyz','<f4',3),('uv','<f4',2),('color','u1',4)])
MIN_X=MIN_Z=-800.
EXTENT=1664.


def _occlusion(mesh, size, bridge=None):
    resolution=(size[0]*2,size[1]*2)
    scale=np.array(resolution)/EXTENT
    walls=Image.new('L',resolution)
    leaves=Image.new('L',resolution)
    solid_draw,leaf_draw=ImageDraw.Draw(walls),ImageDraw.Draw(leaves)
    # Direction matches the shadow cast by the animated character.
    for buf in mesh.parts.values():
        tri=np.frombuffer(buf,VERTEX).reshape(-1,3)
        xyz=tri['xyz']
        tags=tri['color'][:,0,3]
        heights=xyz[:,:,1] if bridge is None else bridge.shadow_heights(xyz)
        picked=(heights.max(axis=1)>.24)&~np.isin(tags,[1,11,23,24,25,30,31,37,38])
        if not np.any(picked):
            continue
        pts=xyz[picked]
        mat=tags[picked]
        xz=pts[:,:,[0,2]]+heights[picked,:,None]*[.59,-.41]
        projected=np.rint((xz-[MIN_X,MIN_Z])*scale).astype(np.int32)
        for corners,kind in zip(projected,mat):
            box=corners.min(axis=0),corners.max(axis=0)
            if box[1][0]<0 or box[1][1]<0 or box[0][0]>=resolution[0] or box[0][1]>=resolution[1]:
                continue
            coords=tuple(map(int,corners.ravel()))
            if kind==10:
                # Broad alpha-cutout plant cards have open crowns and no
                # rectangular silhouette. The two triangle bounds agree.
                leaf_draw.ellipse((*map(int,box[0]),*map(int,box[1])),fill=126)
            elif kind==33:
                leaf_draw.polygon(coords,fill=137)
            else:
                solid_draw.polygon(coords,fill=209)
    solid=walls.resize(size,Image.Resampling.LANCZOS).filter(ImageFilter.GaussianBlur(.64))
    foliage=leaves.resize(size,Image.Resampling.LANCZOS).filter(ImageFilter.GaussianBlur(1.10))
    return ImageChops.lighter(solid,foliage).point(lambda v:255-round(v*.64))


def bake(mesh,output,*,gallery=None,bridge=None):
    with Image.open(Path(__file__).with_name('daylight-base.jpg')) as source:
        sky=source.convert('RGBA')
    alpha=_occlusion(mesh,sky.size)
    if bridge is not None:
        # The same atlas serves the ground outside the bridge. Scope the
        # deck-height projection to its footprint to keep the shore shadows.
        x=(np.arange(sky.width)+.5)*EXTENT/sky.width+MIN_X
        z=(np.arange(sky.height)+.5)*EXTENT/sky.height+MIN_Z
        on_deck=Image.fromarray(intersects_xy(bridge.footprint,x[None,:],z[:,None]))
        alpha.paste(_occlusion(mesh,sky.size,bridge),mask=on_deck)
    if gallery is not None:
        add_gallery_light(alpha,mesh,*gallery)
    sky.putalpha(alpha)
    sky.save(output,lossless=True,method=4)
