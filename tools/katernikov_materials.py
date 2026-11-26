"""Registered street photo swatches and signage for the Katernikov elevations.

Run with Florstein's Katernikov_Street_SPB_01.jpg to regenerate the source tiles.
The quadrilaterals use the two reference crops below. Input and derivative photo
tiles are CC BY-SA 4.0. See REFERENCES.md and app/src/main/assets/CREDITS.txt.
"""
from pathlib import Path
import sys

import numpy as np
from PIL import Image,ImageDraw,ImageFont

ROOT=Path(__file__).resolve().parent
TILES=ROOT/'katernikov-photos.webp'


def rectify(image,crop,frame,points,size):
    # Projective rectification. Transform maps a destination point to the
    # original full-resolution photo; the intermediate crop is never resampled.
    scale=image.width/920.
    src=[((crop[0]+x*(crop[2]-crop[0])/frame[0])*scale,
          (crop[1]+y*(crop[3]-crop[1])/frame[1])*scale) for x,y in points]
    w,h=size
    dest=((0,0),(w,0),(w,h),(0,h))
    matrix=[]
    for (u,v),(x,y) in zip(dest,src):
        matrix.extend(((u,v,1,0,0,0,-u*x,-v*x),(0,0,0,u,v,1,-u*y,-v*y)))
    coeff=np.linalg.solve(matrix,np.asarray(src).ravel())
    return image.transform(size,Image.Transform.PERSPECTIVE,coeff,Image.Resampling.BICUBIC)


def make_tiles(source):
    image=Image.open(source).convert('RGB')
    result=Image.new('RGB',(1024,1024),(132,130,122))
    east=(700,42,920,335),(676,900)
    west=(0,0,214,365),(504,860)
    windows=[
        (east,[(247,522),(277,511),(277,598),(247,605)]),
        (east,[(301,505),(330,495),(330,579),(301,585)]),
        (east,[(249,397),(277,383),(277,465),(249,475)]),
        (east,[(300,370),(333,351),(333,438),(300,454)]),
        (east,[(245,661),(275,652),(275,729),(245,738)]),
        (east,[(299,645),(330,637),(330,716),(299,726)]),
        (west,[(105,407),(145,421),(144,476),(105,465)]),
        (west,[(104,254),(144,276),(144,336),(104,322)]),
    ]
    for i,(ref,quad) in enumerate(windows):
        result.paste(rectify(image,*ref,quad,(128,256)),(i%4*128,i//4*256))
    extras=[
        (east,[(375,468),(439,446),(439,582),(372,603)]), # projected loggia
        (east,[(443,443),(517,438),(517,573),(440,581)]), # loggia return
        (east,[(400,114),(553,114),(553,181),(400,181)]), # ceramic courses
        (east,[(242,804),(342,795),(342,861),(241,873)]), # black podium/window
    ]
    for i,(ref,quad) in enumerate(extras):
        result.paste(rectify(image,*ref,quad,(256,256)),(512+i%2*256,i//2*256))
    # Very dark granite plinth. Keep the fine stone surface without shop signs.
    plinth=rectify(image,*west,[(153,560),(199,570),(199,631),(153,627)],(256,256))
    result.paste(plinth,(768,768))
    # Daylight and interiors at street level, sampled from the existing licensed
    # Pearl Plaza photograph used for the main entrance shop bays.
    shops=Image.open(ROOT/'shop-bays.jpg').convert('RGB')
    for i,bounds in enumerate(((5,11,140,485),(151,13,288,478),(872,111,1009,466))):
        tile=shops.crop(bounds).resize((256,256),Image.Resampling.LANCZOS)
        result.paste(tile,(512+(i%2)*256,512+(i//2)*256))
    result.save(TILES,lossless=True)


def pack(existing,regular,bold):
    atlas=Image.new('RGBA',(2048,1024))
    atlas.paste(existing,(0,0))
    panel=Image.open(TILES).convert('RGB')
    draw=ImageDraw.Draw(panel)
    for i,(label,size,bg,fg) in enumerate((
        ('Пятёрочка',63,(233,231,214),(147,39,35)),
        ('ШАВЕРЛЭНД',49,(69,77,74),(226,215,182)),
        ('КАТЕРНИКОВ   8',43,(49,76,100),(237,238,227)),
        ('КАТЕРНИКОВ   8А',43,(49,76,100),(237,238,227)),
        ('УЛИЦА КАТЕРНИКОВ',38,(58,78,92),(233,236,229)),
    )):
        y=512+i*96
        draw.rectangle((0,y,511,y+95),fill=bg)
        font=ImageFont.truetype(str(bold if i<2 else regular),size)
        draw.text((256,y+46),label,font=font,anchor='mm',fill=fg)
    atlas.paste(panel,(1024,0))
    return atlas


if __name__=='__main__':
    make_tiles(sys.argv[1])
