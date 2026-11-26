"""Pack the CC0 Clean Asphalt scan into the existing street atlas."""
from pathlib import Path
import numpy as np
from PIL import Image

TILES=Path(__file__).with_name('asphalt-scan.webp')


def prepare(colour, normal, displacement):
    def read(file,mode):
        with Image.open(file) as original:
            return np.asarray(original.convert(mode).resize((512,512),Image.Resampling.LANCZOS),dtype=np.float32)
    rgb=read(colour,'RGB')
    # The game supplies each road's asphalt tone; keep the scan's aggregate
    # and its low-frequency wear around neutral gray in this shared tile.
    rgb=128.+1.15*(rgb/rgb.mean(axis=(0,1))-1.)*128.
    packed=read(normal,'RGB')
    packed[:,:,2]=read(displacement,'L')
    strip=np.concatenate((rgb,packed),axis=0)
    Image.fromarray(np.uint8(np.clip(strip,0,255))).save(TILES,lossless=True,method=6)


def pack_into(atlas):
    with Image.open(TILES) as strip:
        atlas.paste(strip.crop((0,0,512,512)),(1536,0))
        atlas.paste(strip.crop((0,512,512,1024)),(1536,1024))
    return atlas


if __name__=='__main__':
    import argparse
    parser=argparse.ArgumentParser(description=__doc__)
    for name in ('colour','normal','displacement'):
        parser.add_argument(name,type=Path)
    args=parser.parse_args()
    prepare(args.colour,args.normal,args.displacement)
