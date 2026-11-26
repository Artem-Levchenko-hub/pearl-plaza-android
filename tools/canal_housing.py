"""Rectify two elevations visible in Viktoriya Kirillova's Matisov Canal photo.

Pass the original Commons photograph to recreate canal-elevations.jpg.
The source quadrilaterals follow floor belts and vertical window mullions.
"""
import sys
from pathlib import Path
from PIL import Image

BLOCKS={'r2954299','r2954300','r4045390','r4045391'}
SWATCH=Path(__file__).with_name('canal-elevations.jpg')

def extract(photo):
    src=Image.open(photo).convert('RGB')
    scale=src.width/1300
    sheet=Image.new('RGB',(512,512))
    quads=[[(210,223),(210,303),(274,303),(274,223)],
           [(445,119),(445,203),(492,189),(492,105)]]
    for i,corners in enumerate(quads):
        quad=tuple(v*scale for x,y in corners for v in (801+x,160+y))
        panel=src.transform((512,256),Image.Transform.QUAD,quad,Image.Resampling.BICUBIC)
        sheet.paste(panel,(0,i*256))
    sheet.save(SWATCH,quality=94,subsampling=0)

def add_to_signs(signs):
    atlas=Image.new('RGBA',(1024,1024))
    atlas.paste(signs,(0,0));atlas.paste(Image.open(SWATCH).convert('RGB'),(512,0))
    atlas.paste(Image.open(Path(__file__).with_name('shop-bays.jpg')),(0,512))
    return atlas

if __name__=='__main__':
    extract(sys.argv[1])
