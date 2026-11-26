"""Addressed canal blocks from Viktoriya Kirillova's 2016 Matisov Canal photo.

Pass the original Commons photograph to recreate canal-elevations.jpg.
The low members are seven storeys; the relation maximum belongs to the outer
towers. Only the photographed south and canal elevations receive photo skins.
Other elevations retain a conservative cream/brown/glazed architectural family.
"""
import math
import sys
from pathlib import Path
from PIL import Image

BLOCKS={'r2954299','r2954300','r4045390','r4045391'}
SWATCH=Path(__file__).with_name('canal-elevations.jpg')

# Bounds in bake.py's east/south metres identify the distinct OSM members.
# Each source quad uses the entire photograph reduced to width 1948; order is
# upper-left, lower-left, lower-right, upper-right (Pillow QUAD convention).
FACADES={
    'r4045391':dict(address='Адмирала Черокова, 18 к3',row=0,bank='west',
        low_member='1558871066',low_x=(-115.80,-89.64),
        cream=(231,215,176),
        end=((317,523),(317,751),(487,754),(487,524)),
        side=((488,531),(488,748),(718,748),(718,643))),
    'r4045390':dict(address='Адмирала Черокова, 18 к2',row=1,bank='west',
        low_member='1558871067',low_x=(-115.30,-89.14),
        cream=(225,211,177),
        end=((742,649),(742,748),(775,749),(775,662)),
        side=((775,664),(775,749),(844,749),(844,710))),
    'r2954300':dict(address='Адмирала Трибуца, 7',row=2,bank='east',
        low_member='1558871068',low_x=(-9.12,17.02),
        cream=(233,217,177),
        end=((1459,526),(1459,753),(1631,756),(1631,526)),
        side=((1236,643),(1236,749),(1458,753),(1458,533))),
    'r2954299':dict(address='Адмирала Трибуца, 5',row=3,bank='east',
        low_member='1558871069',low_x=(-8.63,17.50),
        cream=(229,215,181),
        end=((1200,661),(1200,747),(1235,747),(1235,642)),
        side=((1160,707),(1160,744),(1199,747),(1199,669))),
}


def _low_member(key,p):
    spec=FACADES.get(str(key))
    return spec is not None and all(abs(a-b)<.20 for a,b in zip((p.bounds[0],p.bounds[2]),spec['low_x']))


def height_for(key,p,default):
    """Do not let a relation's nineteen-storey maximum inflate its low wing."""
    return 7*3.05+.6 if _low_member(key,p) else default


def _photo_uv(spec,side,u,y,height):
    # Eight address/elevation-specific cells, each 256 x 128, inside the exact
    # existing top-right quarter of uSign. One-pixel gutters prevent atlas bleed.
    x=512+(256 if side else 0)+1+254*max(0.,min(1.,u))
    v=spec['row']*128+1+126*(1-max(0.,min(1.,y/height)))
    return x/1024,v/1024


def build_walls(m,p,key,height):
    """Build only the four matched addresses; caller retains its roofs/collisions."""
    spec=FACADES.get(str(key))
    if spec is None:return False
    low=_low_member(key,p)
    west,north,east,south=p.bounds
    for ring_index,ring in enumerate([p.exterior,*p.interiors]):
        points=list(ring.coords)
        area=sum(a[0]*b[1]-b[0]*a[1] for a,b in zip(points,points[1:]))
        distance=0.
        for a,b in zip(points,points[1:]):
            length=math.dist(a,b)
            if length<.001:continue
            dx,dz=(b[0]-a[0])/length,(b[1]-a[1])/length
            sign=1 if area>0 else -1
            if ring_index:sign=-sign
            nx,nz=sign*dz,-sign*dx
            end=low and not ring_index and nz>.85 and min(a[1],b[1])>south-.35
            side=low and not ring_index and ((spec['bank']=='west' and nx>.85) or (spec['bank']=='east' and nx<-.85))
            verts=[(a[0],.02,a[1]),(b[0],.02,b[1]),(b[0],height,b[1]),(a[0],height,a[1])]
            if end or side:
                def horizontal(pt):
                    if end:return (pt[0]-west)/max(.1,east-west)
                    q=(pt[2]-north)/max(.1,south-north)
                    return 1-q if spec['bank']=='west' else q
                uv=[_photo_uv(spec,side,horizontal(v),v[1],height) for v in verts]
                m.quad(*verts,(255,255,255),35,uv)
            else:
                uv=[(distance,.02),(distance+length,.02),(distance+length,height),(distance,height)]
                m.quad(*verts,spec['cream'],36,uv)
            distance+=length
    return True

def extract(photo):
    src=Image.open(photo).convert('RGB')
    scale=src.width/1948
    sheet=Image.new('RGB',(512,512))
    for spec in FACADES.values():
        for column,name in enumerate(('end','side')):
            quad=tuple(v*scale for point in spec[name] for v in point)
            panel=src.transform((254,126),Image.Transform.QUAD,quad,Image.Resampling.BICUBIC)
            cell=panel.resize((256,128),Image.Resampling.BICUBIC)
            cell.paste(panel,(1,1))
            sheet.paste(cell,(column*256,spec['row']*128))
    sheet.save(SWATCH,quality=94,subsampling=0)

def add_to_signs(signs):
    atlas=Image.new('RGBA',(1024,1024))
    atlas.paste(signs,(0,0));atlas.paste(Image.open(SWATCH).convert('RGB'),(512,0))
    atlas.paste(Image.open(Path(__file__).with_name('shop-bays.jpg')),(0,512))
    return atlas

if __name__=='__main__':
    extract(sys.argv[1])
