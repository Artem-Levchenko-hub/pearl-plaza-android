"""Register the supplied face with the two-view character sheet and bake a mobile texture."""
from pathlib import Path
import sys
import numpy as np
from PIL import Image, ImageDraw, ImageFilter

def prepare(sheet,reference,target):
    image=Image.open(sheet).convert('RGB').resize((1254,1254),Image.Resampling.LANCZOS)
    photo=Image.open(reference).convert('RGB')
    # Matched left eye, right eye and centre of mouth in the source and destination.
    src=np.array([[65.3,117.2],[124.0,114.7],[96.3,174.5]])
    dst=np.array([[336.0,98.5],[375.0,98.0],[354.5,137.5]])
    inverse=np.linalg.solve(np.column_stack([dst,np.ones(3)]),src).T
    patch=photo.transform(image.size,Image.Transform.AFFINE,inverse.flatten(),
                          resample=Image.Resampling.BICUBIC)
    region=(311,78,400,169)
    original=np.array(patch.crop(region),dtype=float)
    light=np.array(image.crop(region),dtype=float)
    corrected=(original-original.mean(axis=(0,1)))*light.std(axis=(0,1))/np.maximum(1.,original.std(axis=(0,1)))+light.mean(axis=(0,1))
    mask=Image.new('L',(89,91));draw=ImageDraw.Draw(mask)
    draw.ellipse((3,2,86,89),fill=176);mask=mask.filter(ImageFilter.GaussianBlur(5))
    image.paste(Image.fromarray(np.clip(corrected,0,255).astype('uint8')),region[:2],mask)
    image.resize((1024,2048),Image.Resampling.LANCZOS).save(target,quality=95,subsampling=0)

if __name__=='__main__':prepare(*map(Path,sys.argv[1:4]))
