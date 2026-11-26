from pathlib import Path
import numpy as np
import math
import random
from PIL import Image, ImageDraw

root=Path(__file__).resolve().parents[1]/'app/src/main'
assets=root/'assets'
rng=np.random.default_rng(72)
w,h=1024,512
img=Image.new('RGB',(w,h),(217,219,215)); d=ImageDraw.Draw(img)
# Composite cassette panels, a dark plinth, glazing and perforated horizontal ribbons.
for row in range(16):
    for col in range(-1,20):
        x=col*56+(row%2)*28;y=row*32
        k=int(rng.integers(-5,5))
        d.rectangle((x+1,y+1,x+55,y+31),fill=(218+k,219+k,214+k))
    d.line([(0,row*32),(w,row*32)],fill=(177,183,180))
for y,ht in [(121,10),(235,8),(337,9)]:
    d.rectangle((0,y,w,y+ht),fill=(162,168,165))
    for col in range(32):
        x=col*32
        d.rectangle((x+1,y+1,x+30,y+ht-1),fill=(101+col%4*5,127+col%4*4,137+col%4*3))
    d.line([(0,y+ht),(w,y+ht)],fill=(139,146,143),width=2)
for x in range(0,w,32):
    k=int(rng.integers(-9,10))
    d.rectangle((x,404,x+31,503),fill=(81+k,103+k,105+k))
    d.rectangle((x+2,408,x+29,453),fill=(104+k,127+k,131+k))
    d.line([(x+1,404),(x+1,506)],fill=(155,161,157),width=2)
    d.line([(x,456),(x+32,456)],fill=(64,82,84),width=3)
d.rectangle((0,504,w,512),fill=(101,104,99))
cladding=Path(__file__).with_name('cladding-base.jpg')
if cladding.exists() and Image.open(cladding).size==(1024,2048):
    composite=Image.open(cladding).copy()
    composite.paste(img,(0,0))
    composite.save(cladding,quality=93,subsampling=0)
else:
    img.save(cladding,quality=92)
from east_housing import pack
pack(assets/'cladding.jpg')
# Opaque launcher artwork with the mall's rising entrance arch.
icon=Image.new('RGB',(192,192),(37,66,72)); q=ImageDraw.Draw(icon)
q.rounded_rectangle((17,17,175,175),radius=36,fill=(45,84,89))
q.polygon([(29,137),(29,99),(56,99),(67,75),(82,59),(96,52),(112,58),(128,75),(141,99),(163,99),(163,137)],fill=(231,196,139))
q.polygon([(58,137),(58,105),(74,81),(86,71),(97,66),(110,73),(126,95),(136,108),(136,137)],fill=(82,131,138))
q.line([(21,143),(171,143)],fill=(224,220,201),width=6)
icon.save(root/'res/drawable/icon.png')
