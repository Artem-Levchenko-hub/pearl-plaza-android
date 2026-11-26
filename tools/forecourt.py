"""Photographic paving swatch from the real foreground of Pearl Plaza Mall SPB 02."""
from pathlib import Path
import sys
import numpy as np
from PIL import Image


def apply_paving(photo, atlas):
    src=Image.open(photo).convert('RGB')
    scale=src.width/831.
    # The plaza walk converges toward the vestibule. Sample a quadrilateral
    # between the curb and transverse drainage channel, in the original image.
    corners=[(349,426),(295,489),(533,489),(464,426)]
    quad=tuple(v*scale for p in corners for v in p)
    sample=src.transform((512,512),Image.Transform.QUAD,quad,Image.Resampling.BICUBIC)
    tone=np.asarray(sample.convert('L')).astype('float32')
    tone=(tone-np.median(tone))*2.55+131
    # Mirrored supertile keeps all four edges continuous at mobile mip levels.
    half=Image.fromarray(np.uint8(np.clip(tone,43,199))).resize((256,256),Image.Resampling.LANCZOS)
    out=Image.open(atlas).convert('L')
    out.paste(half,(0,0));out.paste(half.transpose(Image.Transpose.FLIP_LEFT_RIGHT),(256,0))
    out.paste(out.crop((0,0,512,256)).transpose(Image.Transpose.FLIP_TOP_BOTTOM),(0,256))
    out.save(atlas,quality=95)


def drainage(m,areas):
    """Transverse grille seen on the south approach, fitted between mapped beds."""
    from shapely.geometry import LineString

    z=506.0  # Station estimated from the frontal reference, in district metres.
    section=LineString([(-72.,z),(-30.,z)])
    west,east='346263472','346259640'
    banks={key:poly.intersection(section) for _,poly,key in areas if key in (west,east)}
    if any(key not in banks or banks[key].is_empty for key in (west,east)):
        return
    start=banks[west].bounds[2]+.035
    end=banks[east].bounds[0]-.035
    width=end-start
    if width<=0.:
        return
    def strip(x0,x1,z0,z1,y,color):
        m.quad((x0,y,z0),(x1,y,z0),(x1,y,z1),(x0,y,z1),color)

    # A shallow frame remains visible against the paving on 16-bit depth buffers.
    m.box((start+end)*.5,0.,z,width,.025,.19,(62,68,66))
    strip(start,end,z-.096,z-.073,.040,(139,141,130))
    strip(start,end,z+.073,z+.096,.040,(139,141,130))
    for xx in np.arange(start+.07,end-.03,.115):
        strip(xx-.013,xx+.013,z-.073,z+.073,.040,(111,118,112))


if __name__=='__main__':
    apply_paving(Path(sys.argv[1]),Path(sys.argv[2]))
