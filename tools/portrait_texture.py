"""Bake the left reference portrait while preserving the positions of its facial features."""
import json
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFilter


FACE_OVAL = (10,338,297,332,284,251,389,356,454,323,361,288,397,365,379,
             378,400,377,152,148,176,149,150,136,172,58,132,93,234,127,
             162,21,54,103,67,109)


def warp_detail(image, source, target, triangles):
    """Bilinear sampling with a separate correspondence for each measured triangle."""
    pixels = np.asarray(image, dtype=np.float32)
    height, width = pixels.shape[:2]
    out = pixels.copy()
    for triangle in triangles:
        to = target[triangle]
        left, top = np.maximum(np.floor(to.min(axis=0)).astype(int), 0)
        right, bottom = np.minimum(np.ceil(to.max(axis=0)).astype(int), [width-1, height-1])
        if top > bottom or left > right:
            continue
        basis = (to[1:] - to[0]).T
        if abs(np.linalg.det(basis)) < .05:
            continue
        y, x = np.mgrid[top:bottom+1, left:right+1]
        uv = (np.stack([x,y],axis=-1)-to[0]) @ np.linalg.inv(basis).T
        valid = (uv.min(axis=-1) >= -1e-5) & (uv.sum(axis=-1) <= 1.00001)
        src = source[triangle]
        px, py = (src[0] + uv[valid] @ (src[1:]-src[0])).T
        px = np.clip(px,0,width-1.001)
        py = np.clip(py,0,height-1.001)
        ix, iy = px.astype(int), py.astype(int)
        dx, dy = (px-ix)[:,None], (py-iy)[:,None]
        out[y[valid],x[valid]] = ((pixels[iy,ix]*(1-dx)+pixels[iy,ix+1]*dx)*(1-dy)
                                + (pixels[iy+1,ix]*(1-dx)+pixels[iy+1,ix+1]*dx)*dy)
    return Image.fromarray(out.clip(0,255).astype(np.uint8))


def layer(image, radius=0):
    if radius:
        image = image.filter(ImageFilter.GaussianBlur(radius))
    return np.asarray(image, dtype=np.float32)


def registered_front(sheet, photograph):
    landmarks = json.loads((Path(__file__).parent/'hero/face-landmarks.json').read_text())
    target = np.asarray(landmarks['target'])[:,:2]
    donor = np.asarray(landmarks['donor'])[:,:2]
    boundary = np.asarray(landmarks['warp_boundary'])
    size = (655,1150)
    portrait = sheet.crop((0,0,*size))
    detail = warp_detail(portrait, np.vstack([donor,boundary]), np.vstack([target,boundary]),
                         np.asarray(landmarks['warp_triangles']))
    transform = np.vstack([landmarks['original_to_target'], [0,0,1]])
    photo = photograph.transform(size, Image.Transform.AFFINE,
                                 np.linalg.inv(transform)[:2].ravel(),
                                 resample=Image.Resampling.BICUBIC)

    # Correct the outdoor amber cast on skin while retaining the original
    # differences in tone between the eyebrows, cheeks, moustache and beard.
    mask = Image.new('L',size)
    pen = ImageDraw.Draw(mask)
    for index in (50,280,205,425):
        x,y=target[index]
        pen.ellipse((x-13,y-13,x+13,y+13),fill=255)
    patches = np.asarray(mask)>0
    a = np.median(layer(photo)[patches],axis=0)
    b = np.median(layer(detail)[patches],axis=0)
    gain = np.clip((b+4)/(a+4),.65,1.48)
    original = layer(photo,1.6)*(.24+.76*gain)

    # Fine detail follows the real eyelids, lip corners and nose wings. Mixing
    # high frequencies alone keeps the original expression and beard outline.
    high = layer(detail)-layer(detail,2.6)
    mid = layer(detail,2.6)-layer(detail,10)
    matched = original + .94*high + .73*np.clip(mid,-22,22)
    base = layer(detail)
    yy,xx=np.mgrid[:size[1],:size[0]]
    eye_weight = np.zeros(yy.shape,dtype=np.float32)
    for corners in ((33,133),(263,362)):
        centre=target[list(corners)].mean(axis=0)
        eye_weight += np.exp(-((xx-centre[0])/51)**4-((yy-centre[1])/18)**4)
    # At the iris the low-resolution photograph carries only a few pixels.
    # Use the registered donor's local contrast without changing eye positions.
    matched += .28*eye_weight[...,None]*(base-layer(detail,14) - .62*(layer(photo)-layer(photo,14)))

    # The detector traces the anatomic chin. The photographed beard extends
    # below it and the mouth sits higher than on the studio reference.
    oval = target[list(FACE_OVAL)].copy()
    chin=np.maximum(0,(oval[:,1]-790)/(target[152,1]-790))
    oval[:,1] += 48*chin**1.45
    mask = Image.new('L',size)
    ImageDraw.Draw(mask).polygon([tuple(p) for p in oval], fill=255)
    opacity=(np.asarray(mask.filter(ImageFilter.GaussianBlur(14)),dtype=np.float32)/255)[...,None]
    # These points trace the *visible* hair in the original 410-pixel-wide
    # photograph. The anatomical jaw sits above the full beard. The hairline
    # and the fuller silhouette at the temples also sit outside the face oval.
    rows=np.array([(10,204,230),(13,187,245),(19,173,259),(30,160,271),
                   (45,155,275),(65,154,277),(90,154,277),(111,157,276),
                   (136,157,277),(150,159,276),(164,162,273),(174,167,267),
                   (184,176,260),(194,187,251),(200,202,239),(202,211,230)])
    contour=[(x,y,1) for y,x,_ in rows]+[(x,y,1) for y,_,x in rows[::-1]]
    outline=(np.asarray(contour) @ transform.T)[:,:2]
    hair=Image.new('L',size)
    ImageDraw.Draw(hair).polygon([tuple(p) for p in outline],fill=255)
    hair=np.asarray(hair.filter(ImageFilter.GaussianBlur(11)),dtype=np.float32)/255
    coverage=.66+.34*np.clip((yy-675)/200,0,1)
    opacity=np.maximum(opacity,(hair*coverage)[...,None])
    # Feather into the adjoining studio views at the temples.
    front=base+(matched-base)*opacity
    sheet.paste(Image.fromarray(front.clip(0,255).astype('uint8')), (0,0))
    return sheet
