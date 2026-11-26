"""Bake colour, relief lighting and silhouettes into the mobile street atlases.

Inputs are the two local Pearl Plaza photographs, the Poly Haven pavement and
grass-blade assets, and ambientCG Grass001 Color, NormalGL and AmbientOcclusion.
The RGB detail tiles sit around middle gray so the mapped pavement colour and
baked building shadows can be applied separately at runtime.
"""
import io
import math
import random
import zipfile
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageOps


def tile_light(photo, contrast, chroma=.68):
    rgb=np.asarray(photo.convert('RGB').resize((512,512),Image.Resampling.LANCZOS),dtype=float)
    avg=np.mean(rgb,axis=(0,1))
    value=rgb/np.maximum(avg,1.)
    gray=value@np.array([.27,.59,.14])
    return Image.fromarray(np.uint8(np.clip(128*(1+contrast*(gray[:,:,None]-1)+chroma*(value-gray[:,:,None])),28,241)))


def paving(photo):
    # Extract rectangular face fragments of the front pavers below the drain.
    # A two-by-two brick unit is .20 m x .20 m. Local variations in chips and
    # mortar sit in the diffuse tile; they remain stationary as the camera moves.
    src=Image.open(photo).convert('RGB')
    scale=src.width/831.
    def rect(x,y,w,h):
        return src.crop(tuple(round(v*scale) for v in (x,y,x+w,y+h)))
    grains=[rect(x,y,9,3) for x in (270,300,328,356,411,451,487,520,573) for y in (513,523,536)]
    rng=np.random.default_rng(7823)
    face=np.empty((512,512,3),np.float32)
    for col in range(16):
        for row in range(16):
            more=(row+col)%2==0
            for part in range(2):
                w,h=(32,16) if more else (16,32)
                x=32*col+(0 if more else part*16);y=32*row+(part*16 if more else 0)
                sample=grains[int(rng.integers(len(grains)))].resize((w,h),Image.Resampling.BICUBIC)
                a=np.array(sample,dtype=float);a-=a.mean(axis=(0,1))
                yy,xx=np.indices((h,w))
                edge=np.minimum(np.minimum(xx+.42,w-xx-.42),np.minimum(yy+.42,h-yy-.42))
                grain=rng.normal(0,3.2,(h,w))
                chip=rng.random((h,w))
                shade=1-.31*np.exp(-2.1*edge)+.076*(xx<1.5)+.044*(yy<1.5)-.085*(chip<.016)
                value=rng.normal(134,6)+grain
                face[y:y+h,x:x+w]=(value[:,:,None]+a*1.3)*shade[:,:,None]
    return Image.fromarray(np.uint8(np.clip(face,30,219)))


def ground_tiles(photo,grass_zip,brick,granite,asphalt,stone_zip,target):
    with zipfile.ZipFile(grass_zip) as archive:
        def read(kind):
            name=next(k for k in archive.namelist() if k.endswith('_'+kind+'.jpg'))
            return np.array(Image.open(io.BytesIO(archive.read(name))).convert('RGB').resize((512,512)),dtype=float)/255.
        g,n,ao=read('Color'),read('NormalGL')*2-1,read('AmbientOcclusion')[:,:,0]
        grass_height=read('Displacement')[:,:,0]
    lighting=(.82+.21*n[:,:,2]-.16*n[:,:,0]+.14*n[:,:,1])*(.77+.23*ao)
    grass=tile_light(Image.fromarray(np.uint8(np.clip(g*lighting[:,:,None]*255,0,255))),.84,.68)
    p=paving(photo)
    with zipfile.ZipFile(stone_zip) as archive:
        name=next(k for k in archive.namelist() if k.endswith('_Color.jpg'))
        src=Image.open(io.BytesIO(archive.read(name))).convert('RGB')
        # The physical riser and tread seams are baked in metres, so use the
        # grain inside intact stones here. A reflected tile has continuous edges.
        s=src.width/360.
        cut=src.crop(tuple(round(k*s) for k in (147,95,193,174))).resize((256,256),Image.Resampling.LANCZOS)
        slab=Image.new('RGB',(512,512));slab.paste(cut)
        slab.paste(ImageOps.mirror(cut),(256,0))
        slab.paste(ImageOps.flip(slab.crop((0,0,512,256))),(0,256))
    tiles=[p,grass,tile_light(Image.open(granite),.90),tile_light(Image.open(asphalt),1.45),
           ImageOps.mirror(p),ImageOps.mirror(grass),tile_light(Image.open(brick),.96),tile_light(slab,1.22)]
    def packed_relief(tile):
        value=np.asarray(tile.convert('L'),float)/255
        dx=(np.roll(value,-1,1)-np.roll(value,1,1))*.85
        dz=(np.roll(value,-1,0)-np.roll(value,1,0))*.85
        return Image.fromarray(np.uint8(np.clip(np.stack((.5-dx,.5-dz,value),axis=2)*255,0,255)))
    out=Image.new('RGB',(2048,2048))
    for i,t in enumerate(tiles):out.paste(t,(i%4*512,i//4*512))
    for i,t in enumerate(tiles[:4]):
        relief=packed_relief(t)
        if i==1:
            relief=Image.fromarray(np.uint8(np.clip(np.stack((n[:,:,0]*.5+.5,n[:,:,1]*.5+.5,grass_height),axis=2)*255,0,255)))
        out.paste(relief,(i*512,1024))
    out.paste(packed_relief(tiles[-1]),(1536,1536))
    out.save(target,quality=95,subsampling=0)


def blade_sheet(color,alpha,foliage):
    source=Image.open(color).convert('RGBA');source.putalpha(Image.open(alpha).convert('L'))
    # Each box selects one photographed isolated blade from Poly Haven's atlas.
    boxes=[(3,7,44,311),(43,53,87,308),(114,78,135,231),(209,64,236,288),(288,25,319,311)]
    blades=[source.crop(tuple(round(a*source.width/320) for a in b)) for b in boxes]
    out=Image.new('RGBA',(1024,1024))
    out.paste(Image.open(foliage).convert('RGBA').crop((0,0,1024,512)),(0,0))
    rng=random.Random(8843)
    for variant in range(4):
        tuft=Image.new('RGBA',(256,256))
        for i in range(55):
            layer=Image.new('RGBA',(256,256))
            h=rng.randrange(65,169) if i<37 else rng.randrange(41,108)
            blade=rng.choice(blades).resize((rng.randrange(8,22),h),Image.Resampling.LANCZOS)
            a=np.array(blade);c=a[:,:,:3].astype(float)
            shade=np.linspace(1.18,.69,h)[:,None,None]*rng.uniform(.93,1.21)
            a[:,:,:3]=np.uint8(np.clip(c*shade*[.98,1.14,.76],0,255))
            base=rng.randrange(72,184)
            layer.paste(Image.fromarray(a),(base-blade.width//2,249-h))
            layer=layer.rotate(rng.uniform(-42,42),Image.Resampling.BICUBIC,center=(base,249))
            tuft.alpha_composite(layer)
        out.paste(tuft.resize((256,512),Image.Resampling.LANCZOS),(variant*256,512))
    out.save(foliage,optimize=True)
    from urban_trees import build_atlas
    build_atlas(foliage)


def storefront(photo,target):
    src=Image.open(photo).convert('RGB');s=src.width/831.
    # Each swatch comes from real glazing or doors at the south entrance.
    regions=[(340,266,365,300),(359,322,385,345),(432,334,447,351),(399,334,414,351)]
    result=Image.new('RGB',(1024,512))
    for i,box in enumerate(regions):
        tile=src.crop(tuple(round(v*s) for v in box)).resize((256,512),Image.Resampling.LANCZOS)
        result.paste(tile,(i*256,0))
    result.save(target,quality=95,subsampling=0)


def grass_geometry(m,greens,roads,buildings,limit,samples=59000,seed=9971,cut_height=1.):
    from shapely import contains_xy
    habitat=greens.intersection(limit.buffer(4)).difference(roads.buffer(.14)).difference(buildings).buffer(-.15)
    if habitat.is_empty:return 0
    rng=np.random.default_rng(seed)
    x0,z0,x1,z1=habitat.bounds
    xs=rng.uniform(x0,x1,samples);zs=rng.uniform(z0,z1,samples)
    keep=contains_xy(habitat,xs,zs)
    for x,z in zip(xs[keep],zs[keep]):
        width=rng.uniform(.23,.51);h=rng.uniform(.095,.22)*cut_height;theta=rng.uniform(0,math.pi)
        index=int(rng.integers(4));u0=(index+.002)/4;u1=(index+.998)/4
        shade=int(rng.integers(193,245))
        for angle in (theta,theta+1.83):
            dx,dz=math.cos(angle)*width*.5,math.sin(angle)*width*.5
            m.quad((x-dx,-.018,z-dz),(x+dx,-.018,z+dz),(x+dx,h,z+dz),(x-dx,h,z-dz),
                   (shade,shade,shade-9),25,[(u0,.999),(u1,.999),(u1,.501),(u0,.501)])
    return int(keep.sum())
