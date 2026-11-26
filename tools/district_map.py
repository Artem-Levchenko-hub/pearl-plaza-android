"""Offline top-down map, exactly one pixel per metre in the scene coordinates."""
from PIL import Image, ImageDraw


def render(assets,areas,roads,test):
    image=Image.new('RGB',(560,480),(93,105,100))
    draw=ImageDraw.Draw(image)
    def xy(points):return [(x+340,z-170) for x,z in points]
    def fill(shape,color):
        if shape.is_empty:return
        if shape.geom_type!='Polygon':
            for item in getattr(shape,'geoms',[]):fill(item,color)
            return
        if not shape.interiors:
            draw.polygon(xy(shape.exterior.coords),fill=color)
        else:
            mask=Image.new('1',image.size);p=ImageDraw.Draw(mask)
            p.polygon(xy(shape.exterior.coords),fill=1)
            for hole in shape.interiors:p.polygon(xy(hole.coords),fill=0)
            image.paste(color,(0,0,*image.size),mask)
    for t,p,key in areas:
        if t.get('natural')=='water':fill(p,(50,108,132))
        if t.get('landuse') in ('grass','meadow') or t.get('leisure') in ('garden','park') or t.get('natural') in ('wood','scrub','grassland'):fill(p,(77,119,83))
        if t.get('parking')=='surface':fill(p,(109,116,113))
    for foot,t,line,p,w in roads: fill(p,(161,168,155) if foot else (201,202,190))
    for t,p,key in areas:
        if t.get('building') and t.get('location')!='underground':
            fill(p,(201,162,93) if key=='168301122' else (60,72,72))
    image.save(assets/'district.png',optimize=True)
