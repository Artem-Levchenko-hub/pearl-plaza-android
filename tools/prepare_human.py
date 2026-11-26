"""Register the supplied face with the two-view character sheet and bake a mobile texture."""
from pathlib import Path
import sys
import math
import numpy as np
from PIL import Image, ImageDraw, ImageFilter

def registered_front(turnaround, original):
    """Keep the original eyes, mouth and expression, with fine photographic detail."""
    src=np.array([[190.,101.],[242.,98.],[220.,148.]])
    dst=np.array([[250.,598.],[443.,594.],[344.,800.]])
    inverse=np.linalg.solve(np.column_stack([dst,np.ones(3)]),src).T
    region=(120,386,575,1048)
    mapped=original.transform(turnaround.size,Image.Transform.AFFINE,inverse.flatten(),
                              resample=Image.Resampling.BICUBIC).crop(region)
    original_rgb=np.asarray(mapped,dtype=float)
    donor=turnaround.crop(region)
    donor_rgb=np.asarray(donor,dtype=float)
    skin=(slice(158,368),slice(88,357))
    a,b=original_rgb[skin],donor_rgb[skin]
    gain=np.clip(b.std(axis=(0,1))/np.maximum(1.,a.std(axis=(0,1))),.72,1.28)
    corrected=(original_rgb-a.mean(axis=(0,1)))*gain+b.mean(axis=(0,1))
    # The broad tonal pattern comes from the real subject. Transfer fine pores,
    # eyelid edges and beard hairs at a scale below the source's pixel footprint.
    donor_blur=np.asarray(donor.filter(ImageFilter.GaussianBlur(4.7)),dtype=float)
    corrected+=.88*(donor_rgb-donor_blur)
    yy,xx=np.mgrid[region[1]:region[3],region[0]:region[2]]
    radius=((xx-345)/212)**2+((yy-711)/326)**2
    t=np.clip((1.03-radius)/.39,0,1)
    mask=Image.fromarray(np.uint8(226*t*t*(3-2*t)))
    turnaround.paste(Image.fromarray(np.uint8(np.clip(corrected,0,255))),region[:2],mask)
    return turnaround


def portrait_sampler(source, left, right, view):
    """Extrude portrait-edge colour into the grey studio background for silhouette UVs."""
    photo=np.asarray(source.crop((left,0,right,1170)),dtype=np.uint8).copy()
    warm=photo[:,:,0].astype('int16')-photo[:,:,2]>16
    stripe=np.arange(photo.shape[1])+left
    for y in range(192,len(photo)):
        mask=warm[y].copy()
        if view=='side' and y>873:
            limit=np.interp(y,[873,895,925,970,1010,1050,1095,1170],
                              [1295,1277,1214,1140,1091,1009,929,919])
            mask &= stripe<limit+2
        if view=='back' and y>916:
            photo[y]=photo[916]
            continue
        coloured=np.flatnonzero(np.convolve(mask.astype('int16'),np.ones(7,dtype='int16'),'same')>=5)
        if len(coloured):
            lo=min(coloured[0]+5,coloured[-1])
            hi=max(lo,coloured[-1]-5)
            photo[y,:lo+1]=photo[y,lo]
            photo[y,hi:]=photo[y,hi]
        elif y>210:
            photo[y]=photo[y-1]
    first={'front':220,'side':224,'back':222}[view]
    # Hair at the very apex is partially transparent over the photographed backdrop.
    photo[:first]=photo[first]
    def lookup(x,y):
        x=np.clip(x-left,0.,photo.shape[1]-1.01)
        y=np.clip(y,0.,photo.shape[0]-1.01)
        x0,y0=x.astype(int),y.astype(int)
        dx,dy=(x-x0)[...,None],(y-y0)[...,None]
        return ((photo[y0,x0]*(1-dx)+photo[y0,x0+1]*dx)*(1-dy)+
                (photo[y0+1,x0]*(1-dx)+photo[y0+1,x0+1]*dx)*dy)
    return lookup


def prepare_hero(target):
    """Bake the same calibrated 3-D projections used by the head mesh."""
    from photohead import STRIP_WIDTH, GUTTER, Y_MIN, Y_MAX, surface
    source=Path(__file__).resolve().parent/'hero'
    body=Image.open(source/'body-sheet.png').convert('RGB').resize((1024,2048),Image.Resampling.LANCZOS)
    original=Image.open(source/'original-reference.png').convert('RGB')
    portraits=registered_front(Image.open(source/'turnaround.png').convert('RGB'),original)
    front=portrait_sampler(portraits,0,655,'front')
    side=portrait_sampler(portraits,664,1376,'side')
    back=portrait_sampler(portraits,1380,2048,'back')
    size=(2048,STRIP_WIDTH)
    pixels=np.empty((*size,3),dtype='uint8')
    ang=np.linspace(-math.pi,math.pi,STRIP_WIDTH-2*GUTTER)[None,:]
    ys=Y_MIN+(np.arange(size[0])+.5)/size[0]*(Y_MAX-Y_MIN)
    absa=np.abs(ang)
    def transition(value,lo,hi):
        t=np.clip((value-lo)/(hi-lo),0,1)
        return t*t*(3-2*t)
    # Use one clear source for eyes, lips and ears. Feather the registrations on
    # broad uninterrupted skin/hair, away from high-contrast facial landmarks.
    forward=1-transition(absa,.67,1.20)
    backward=transition(absa,1.96,2.49)
    for start in range(0,len(ys),96):
        y=ys[start:start+96,None]
        x,z=surface(y,ang)
        head=(front(344+x,y)*forward[...,None]+side(z,y)*(1-forward-backward)[...,None]+
              back(1710-x,y)*backward[...,None])
        crown=(1-transition(y,222,346))*(.53+.47*transition(z,870,1020))
        top=back(1710-.85*x,321+.41*(z-1040))
        head=head*(1-crown[...,None])+top*crown[...,None]
        pixels[start:start+len(y),GUTTER:-GUTTER]=np.uint8(np.clip(head,0,255))
    pixels[:,:GUTTER]=pixels[:,-2*GUTTER:-GUTTER]
    pixels[:,-GUTTER:]=pixels[:,GUTTER:2*GUTTER]
    atlas=Image.new('RGB',(2048,2048))
    atlas.paste(body,(0,0))
    atlas.paste(Image.fromarray(pixels),(1024,0))
    atlas.save(target,quality=96,subsampling=0)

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
