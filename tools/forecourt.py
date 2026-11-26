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


if __name__=='__main__':
    apply_paving(Path(sys.argv[1]),Path(sys.argv[2]))
