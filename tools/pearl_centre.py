"""Street-scale reconstruction of the business centre at Peterhof Highway 47."""
import math
from PIL import Image
from shapely.geometry import Polygon, box
from shapely.ops import unary_union
import mapbox_earcut
import numpy as np


def finish_atlas(cladding, street_photo, centre_photo):
    base = Image.open(cladding).convert('RGB')
    atlas = Image.new('RGB', (1024, 2048))
    atlas.paste(base.crop((0, 0, 1024, 512)))
    street = Image.open(street_photo).convert('RGB')
    # Four floors of the glazed loggias and staggered masonry of Tributsa Street.
    panel = street.crop((2755, 1174, 2953, 1286))
    atlas.paste(panel.resize((1024, 512), Image.Resampling.LANCZOS), (0, 512))
    centre = Image.open(centre_photo).convert('RGB')
    s = centre.width / 803
    # Frame the mirrored sphere, preserving its triangulated glazing and horizon.
    bounds = tuple(round(v*s) for v in (224, 240, 454, 423))
    globe = centre.crop(bounds).resize((512,1024), Image.Resampling.LANCZOS)
    atlas.paste(globe, (0, 1024))
    # Project the photographed panel colour and lighting onto the west shell.
    # Pixels beyond the original silhouette or inside a window get metal from
    # a clean panel on the same photo, so the mesh retains its actual openings.
    crop=lambda bounds:centre.crop(tuple(round(v*s) for v in bounds))
    elevation=np.asarray(crop((119,202,683,423)).resize((512,1024),Image.Resampling.LANCZOS)).astype(float)
    panel=np.asarray(crop((485,277,520,312)).resize((128,128),Image.Resampling.LANCZOS)).astype(float)
    yy,xx=np.mgrid[:1024,:512];r,g,b=elevation.transpose(2,0,1)
    mask=np.clip((r-g-4)/13,0,1)*np.clip((g-b-12)/14,0,1)
    filler=panel[yy%128,xx%128]*(1.-.17*yy[:,:,None]/1024.)
    result=elevation*mask[:,:,None]+filler*(1-mask[:,:,None])
    atlas.paste(Image.fromarray(np.uint8(np.clip(result,0,255))),(512,1024))
    atlas.save(cladding, quality=93, subsampling=0)


def build_centre(m, footprint):
    # Front of the larger gold shell opens toward the road to the southwest.
    fx, fz = -.82, .572
    tx, tz = fz, -fx
    cx, cz = 210.8, 491.7
    def from_front(s, d, y):
        return (cx+tx*s+fx*d, y, cz+tz*s+fz*d)
    def shell(s, d, y, scale):
        return from_front(s*scale, d*scale, y)
    ring = list(footprint.exterior.coords)
    widths=[(x-cx)*tx+(z-cz)*tz for x,z in ring]
    left,right=min(widths),max(widths)
    def photo_uv(v):
        x,y,z=v
        return (((x-cx)*tx+(z-cz)*tz-left)/(right-left),1-y/23.6)
    course = [(0, .79), (3, .84), (8, .93), (13, 1.), (17, 1.035),
              (20, 1.01), (22, .96), (23.1, .89)]
    # Glazed core behind the exterior cut-outs, readable around the pearl.
    core = footprint.buffer(-7.4, join_style=1)
    m.walls(core, .08, 18.5, (74, 99, 108), 4)
    m.slab(core, 18.5, (71, 76, 75))
    openings=unary_union([
        Polygon([(-16.6,0),(-3.4,0),(1.0,19.8),(-21.0,19.8)]),
        Polygon([(9.7,0),(15.3,0),(17.5,13.8),(8.0,13.8)]),
        box(16.5,17.1,22,18.6),box(-26.8,17.1,-22.2,18.6)])
    u = 0.
    for a, b in zip(ring, ring[1:]):
        length = math.dist(a, b)
        count = max(1, math.ceil(length/1.25))
        for i in range(count):
            ts = (i/count, (i+1)/count)
            projected = []
            for t in ts:
                x=a[0]+(b[0]-a[0])*t-cx
                z=a[1]+(b[1]-a[1])*t-cz
                projected.append((x*tx+z*tz,x*fx+z*fz))
            d=sum(p[1] for p in projected)*.5
            for (y0,k0),(y1,k1) in zip(course,course[1:]):
                p, q = projected
                ua=u+length*ts[0];ub=u+length*ts[1]
                pane=box(min(p[0],q[0]),y0,max(p[0],q[0]),y1)
                if d>6 and abs(q[0]-p[0])>.0001 and pane.intersects(openings):
                    clipped=pane.difference(openings)
                    for poly in getattr(clipped,'geoms',[clipped]):
                        if poly.is_empty or poly.geom_type!='Polygon':continue
                        pts=np.asarray(poly.exterior.coords[:-1],dtype='float64')
                        tris=mapbox_earcut.triangulate_float64(pts,np.array([len(pts)],dtype='uint32'))
                        for ids in tris.reshape(-1,3):
                            vertices=[];uv=[]
                            for sc,yy in pts[ids]:
                                along=(sc-p[0])/(q[0]-p[0])
                                k=k0+(k1-k0)*(yy-y0)/(y1-y0)
                                vertices.append(shell(sc,p[1]+(q[1]-p[1])*along,yy,k))
                                uv.append((ua+(ub-ua)*along,yy))
                            m.tri(*vertices,(255,255,255),18,[photo_uv(v) for v in vertices])
                else:
                    vs=[shell(*p,y0,k0),shell(*q,y0,k0),shell(*q,y1,k1),shell(*p,y1,k1)]
                    if d>0:
                        m.quad(*vs,(255,255,255),18,[photo_uv(v) for v in vs])
                    else:
                        m.quad(*vs,(193,157,92),12,[(ua,y0),(ub,y0),(ub,y1),(ua,y1)])
                if d>6 and y0==20:
                    m.quad(shell(*p,y0,k0),shell(*q,y0,k0),shell(q[0],q[1]-3,y0,k0),
                           shell(p[0],p[1]-3,y0,k0),(99,84,62))
            p,q=projected
            m.tri(shell(*p,23.1,.89),shell(*q,23.1,.89),(cx,23.6,cz),(172,148,98))
        u+=length
    # Bottom of the sphere is inset in the dark circular plinth.
    gx,_,gz=from_front(-10.,27.,0)
    m.rings([(gx,.03,gz,11.4,11.4),(gx,.58,gz,11.4,11.4),
             (gx,.63,gz,10.8,10.8)],(68,71,70),n=44)
    radius, mid = 9.7, 6.5
    phi0=math.asin((.61-mid)/radius)
    def sphere(theta,phi):
        r=radius*math.cos(phi)
        along=r*math.cos(theta);out=r*math.sin(theta)
        y=mid+radius*math.sin(phi)
        return (gx+tx*along+fx*out,y,gz+tz*along+fz*out), (.5+along/(2*radius), (mid+radius-y)/(mid+radius-.61))
    for j in range(12):
        low=phi0+(math.pi/2-phi0)*j/12
        high=phi0+(math.pi/2-phi0)*(j+1)/12
        for i in range(44):
            a=2*math.pi*i/44;b=2*math.pi*(i+1)/44
            verts,uv=zip(*[sphere(a,low),sphere(b,low),sphere(b,high),sphere(a,high)])
            m.quad(*verts,(255,255,255),14,uv)
