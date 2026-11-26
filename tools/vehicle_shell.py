"""Round the CC0 vehicles' shoulder, roof and overhang in their authored coordinates."""
import math


def _cut(face, axis, level):
    values=[p[axis]-level for p in face]
    if min(values)>=-1e-7 or max(values)<=1e-7:
        return [face]
    sides=[[],[]]
    for index,a in enumerate(face):
        b=face[(index+1)%len(face)]
        da,db=values[index],b[axis]-level
        if da<=0:sides[0].append(a)
        if da>=0:sides[1].append(a)
        if da*db<0:
            t=da/(da-db)
            p=tuple(x+t*(y-x) for x,y in zip(a,b))
            sides[0].append(p)
            sides[1].append(p)
    return sides


def shape(faces,spec):
    length,width,radius,_,shoulder,cabin=spec
    roof=cabin[-1]
    half=width*.5

    def point(v):
        x,y,z=v
        across=min(1,abs(x)/half)
        end=min(1,max(0,(abs(z)-length*.35)/(length*.15)))
        upper=min(1,max(0,(y-shoulder+.01)/(roof-shoulder+.01)))
        lower=min(1,max(0,(shoulder-y)/(shoulder-radius)))
        # The side glass leans in towards the roof. The bonnet and deck bow
        # across their width, then turn down as they approach the wings.
        scale=1-.12*upper-.09*end*end-.047*lower*lower
        crown=.041*(1-across*across)*max(0,min(1,(y-.4)/.37))
        return x*scale,y+crown-.035*(across**6)*upper,z

    result=[]
    for face,normal,mat in faces:
        if mat in ('Tire','Tyre','Hub','Brake','Rim','RimEdge') and max(p[1] for p in face)<radius*2.05:
            result.append((face,normal,mat))
            continue
        polygons=[face]
        if mat in ('Paint','Glass') and max(math.dist(a,b) for a,b in zip(face,face[1:]+face[:1]))>.7:
            # Trim and tyres retain their authoring topology. Only broad sheets
            # need supporting vertices to carry the curvature.
            planes=((0,-half*.72),(0,half*.72),(2,-length*.36),(2,length*.36))
            for axis,level in planes:
                polygons=[part for poly in polygons for part in _cut(poly,axis,level)]
        for polygon in polygons:
            a,*others=map(point,polygon)
            for b,c in zip(others,others[1:]):
                u=[q-p for p,q in zip(a,b)]
                v=[q-p for p,q in zip(a,c)]
                n=(u[1]*v[2]-u[2]*v[1],u[2]*v[0]-u[0]*v[2],u[0]*v[1]-u[1]*v[0])
                size=math.sqrt(sum(k*k for k in n))
                if size>1e-9:
                    result.append(([a,b,c],tuple(k/size for k in n),mat))
    return result
