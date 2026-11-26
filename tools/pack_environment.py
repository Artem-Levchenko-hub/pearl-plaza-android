"""Combine the sky photograph with four 90-degree views captured at the canal."""
import argparse
from pathlib import Path
import numpy as np
from PIL import Image, ImageFilter

def pack(sky_path,views,output):
    sky=Image.open(sky_path).convert('RGB').resize((2048,1024),Image.Resampling.LANCZOS)
    yy,xx=np.mgrid[0:512,0:2048]
    az=(xx+.5-1024)/2048*(2*np.pi)
    el=(255.5-yy)/1024/.465
    sector=np.rint(az/(np.pi/2))
    local=az-sector*np.pi/2
    band=np.empty((512,2048,3),np.uint8)
    for i,path in enumerate(views):
        frame=np.asarray(Image.open(path).convert('RGB'))
        h,w=frame.shape[:2]
        u=np.clip(np.rint((np.tan(local)+1)*(w-1)/2),0,w-1).astype(int)
        v=np.clip(np.rint((h-1)/2-w/2*np.tan(el)/np.cos(local)),0,h-1).astype(int)
        mask=sector%4==i
        band[mask]=frame[v[mask],u[mask]]
    sky.paste(Image.fromarray(band).filter(ImageFilter.GaussianBlur(2.1)),(0,512))
    sky.save(output,quality=90,subsampling=0)

if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('sky',type=Path)
    p.add_argument('views',type=Path,nargs=4,help='north, east, south, west')
    p.add_argument('output',type=Path)
    args=p.parse_args()
    pack(args.sky,args.views,args.output)
