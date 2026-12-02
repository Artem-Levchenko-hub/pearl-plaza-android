#ifdef GL_OES_standard_derivatives
#extension GL_OES_standard_derivatives : enable
#endif
#ifdef GL_EXT_shader_texture_lod
#extension GL_EXT_shader_texture_lod : enable
#endif
precision mediump float;
uniform sampler2D uGround;
uniform sampler2D uSign;
uniform sampler2D uFace;
uniform sampler2D uCladding;
uniform sampler2D uElevation;
uniform sampler2D uGrain;
uniform sampler2D uFoliage;
uniform sampler2D uDaylight;
uniform float uTime;
uniform vec4 uDayCycle; // night, twilight, horizontal sun direction (X, Z)
#ifdef ACTOR_PASS
uniform mediump vec2 uWetness; // clothing, hair
uniform float uInteriorLight;
uniform float uActorCoverage;
#endif
varying mediump vec2 vUv;
varying mediump vec4 vTile;
varying lowp vec3 vColor;
varying mediump float vMat;
varying mediump float vFog;
varying mediump vec3 vReflect;
varying mediump vec3 vFoot;
#ifdef ENVIRONMENT_PASS
uniform mediump vec3 uStageCutSize;
varying mediump vec3 vStagePoint;
#endif
// Four columns and four rows. Insets protect neighbours under mobile filtering.
vec3 grainRegion(vec2 origin,vec2 size,vec2 cell,bool mirrored){
    vec2 span=.992*size;
    vec2 phase=fract(cell);
    vec2 axes=vec2(1.);
    if(mirrored){
        // Mirror the outer granite crop. The eight-cell origin shifts preserve
        // this two-cell repeat as the runner moves.
        vec2 cycle=mod(cell,2.);
        phase=1.-abs(cycle-1.);
        axes=1.-2.*step(vec2(1.),cycle);
    }
    vec2 uv=(origin+(.004+.992*phase)*size)*.25;
    // Base the mip footprint on continuous metre coordinates at tile edges.
    vec3 detail;
    #if defined(GL_EXT_shader_texture_lod) && defined(GL_OES_standard_derivatives)
    detail=texture2DGradEXT(uGrain,uv,.25*span*axes*dFdx(cell),.25*span*axes*dFdy(cell)).rgb;
    #elif defined(GL_OES_standard_derivatives)
    vec2 seam=step(fwidth(cell)+.35,fwidth(phase));
    detail=texture2D(uGrain,uv,-4.*max(seam.x,seam.y)).rgb;
    #else
    detail=texture2D(uGrain,uv).rgb;
    #endif
    // Packed relief stores tangent normals in R/G and height in B.
    if(mirrored&&origin.y==2.)detail.rg=.5+(detail.rg-.5)*axes;
    return detail;
}
vec3 grainTile(float column,float row,vec2 cell,bool mirrored){
    return grainRegion(vec2(column,row),vec2(1.),cell,mirrored);
}
vec3 grainTile(float column,float row,vec2 cell){
    return grainTile(column,row,cell,false);
}
// Integral of a periodic stripe whose joint is at the integer boundary.
float plazaFloorInk(float x,float halfWidth){
    float phase=fract(x);
    return floor(x)*2.*halfWidth+min(phase,halfWidth)+max(0.,phase-(1.-halfWidth));
}
float plazaFloorLine(float cell,float pixel,float halfWidth){
    float phase=fract(cell);
    float halfPixel=clamp(pixel,.004,.5);
    return clamp((plazaFloorInk(phase+halfPixel,halfWidth)-
                  plazaFloorInk(phase-halfPixel,halfWidth))/(2.*halfPixel),0.,1.);
}
// F1 regular porcelain and the darker perimeter finish share a metric bond.
vec3 plazaFirstFloor(vec3 tint,vec2 cell,vec2 pixel,vec3 view,float viewLength,float facing,float night){
    float border=1.-step(.46,max(tint.r,max(tint.g,tint.b)));
    vec2 pitch=mix(vec2(.66,.38),vec2(.68,.40),border);
    vec2 groutWidth=.004/pitch, shoulderWidth=.009/pitch;
    float rowShift=.5*mod(floor(cell.y),2.);
    vec2 bond=cell+vec2(rowShift,0.);
    float pixelSize=max(pixel.x,pixel.y);
    float rowDetail=1.-smoothstep(.20,.49,pixel.y);
    float detail=1.-smoothstep(.045,.26,pixelSize);
    float tileDetail=1.-smoothstep(.16,.58,pixelSize);
    float gx=mix(2.*groutWidth.x,plazaFloorLine(bond.x,pixel.x,groutWidth.x),rowDetail);
    float gz=plazaFloorLine(bond.y,pixel.y,groutWidth.y);
    float bx=mix(2.*shoulderWidth.x,plazaFloorLine(bond.x,pixel.x,shoulderWidth.x),rowDetail);
    float bz=plazaFloorLine(bond.y,pixel.y,shoulderWidth.y);
    float joint=gx+gz-gx*gz;
    vec2 chamfer=max(vec2(0.),vec2(bx-gx,bz-gz));
    chamfer*=vec2(1.-gz,1.-gx)*sign(.5-fract(bond));
    float edgeShade=clamp(dot(chamfer,vec2(-.22,.16)),-.22,.16)*detail;

    // The 16-cell UV chunks contain whole repeats of the bond, grain and finish variation.
    vec2 slab=mod(floor(bond),16.);
    float tone=2.*fract(dot(slab,vec2(.75488,.56984))+.069*slab.x*slab.y)-1.;
    vec3 micro=grainTile(3.,3.,cell*vec2(1.8125,1.375));
    vec2 slope=micro.rg-.5;
    float grain=.11*(micro.b-.5)+dot(slope,vec2(.14,-.09));
    vec3 diffuse=tint*(.914+.053*tone*tileDetail+grain*detail+edgeShade);
    diffuse+=tone*tileDetail*mix(vec3(.015,.001,-.012),vec3(.007,.001,-.006),border);
    diffuse=mix(diffuse,tint*vec3(.58,.56,.53),.94*joint);

    // The centre of the south gallery and the base of its escalators anchor this metric frame.
    vec2 hall=vTile.xy;
    vec2 source=hall-view.xz*(4.74/max(view.y,.18*viewLength))+slope*vec2(1.8,1.0)*detail;
    float stripDistance=min(abs(source.x+6.825),abs(source.x-6.795));
    float strips=(1.-smoothstep(.18,1.86,stripDistance))*
                 smoothstep(-10.8,-7.8,source.y)*(1.-smoothstep(11.4,14.6,source.y));
    float lantern=(1.-smoothstep(2.15,6.10,abs(source.x+.095)))*
                  smoothstep(-60.,-47.,source.y)*(1.-smoothstep(8.4,15.2,source.y))*(1.-night);
    float grazing=1.-facing;
    float glaze=(.045+max(.30*lantern,.26*strips))*grazing*grazing*(1.-joint);
    glaze*=mix(1.,.71,border)*step(0.,view.y);
    vec3 reflection=mix(vec3(.84,.80,.73),vec3(.84,.88,.90),lantern);
    vec3 color=mix(diffuse,reflection,glaze);

    // Contact falls off across the tile band and rounds off at both storefront ends.
    float setback=9.325-abs(hall.x);
    float wallRange=smoothstep(-14.63,-13.25,hall.y)*(1.-smoothstep(10.80,12.24,hall.y));
    float contact=wallRange*smoothstep(-.18,.04,setback)*(1.-smoothstep(.045,.92,setback));
    return color*(1.-.22*contact);
}
vec3 plazaFloorFinish(vec3 tint,float night){
    vec2 cell=vUv/vec2(1.25,1.05);
    float viewScale=max(1.,max(abs(vReflect.x),max(abs(vReflect.y),abs(vReflect.z))));
    vec3 view=vReflect/viewScale;
    float viewLength=max(length(view),.001);
    float facing=clamp(abs(view.y)/viewLength,0.,1.);
    #ifdef GL_OES_standard_derivatives
    vec2 pixel=max(vec2(.004),.55*fwidth(cell));
    #else
    vec2 pixel=vec2(.004+.0027*viewScale*viewLength/max(facing,.30));
    #endif
    float brightness=max(tint.r,max(tint.g,tint.b));
    if(vTile.z<.08&&(brightness>.75||(brightness>.34&&brightness<.46)))
        return plazaFirstFloor(tint,cell,pixel,view,viewLength,facing,night);
    float detail=1.-smoothstep(.032,.26,max(pixel.x,pixel.y));
    float grain=dot(grainTile(3.,1.,cell*1.625),vec3(.27,.59,.14))-.5;
    // Keep an invalid anisotropic sample from blackening the tile.
    grain=abs(grain)<=1.?grain:0.;
    if(brightness<.34){
        float carpet=1.-step(.25,brightness);
        float rib=plazaFloorLine(cell.y*8.,pixel.y*8.,mix(.11,.18,carpet));
        return tint*(1.-mix(.20,.12,carpet)*rib+.09*detail*grain);
    }
    float temperature=tint.r-tint.b;
    float dining=smoothstep(.082,.104,temperature)*smoothstep(.70,.78,brightness);
    float traffic=(1.-smoothstep(.025,.040,abs(temperature)))*smoothstep(.73,.82,brightness);
    float graphite=1.-smoothstep(.40,.48,brightness);
    float even=plazaFloorLine(cell.y*.5-.25,pixel.y*.5,.25);
    float shift=.5*(1.-dining);
    float jx=mix(plazaFloorLine(cell.x+shift,pixel.x,.010),plazaFloorLine(cell.x,pixel.x,.010),even);
    float jy=plazaFloorLine(cell.y,pixel.y,.010);
    float ox=mix(plazaFloorLine(cell.x+shift,pixel.x,.024),plazaFloorLine(cell.x,pixel.x,.024),even);
    float oy=plazaFloorLine(cell.y,pixel.y,.024);
    float joint=jx+jy-jx*jy;
    float bevel=max(0.,ox+oy-ox*oy-joint);
    float tileTint=dot(abs(fract(cell*.125)-.5),vec2(.73,.27))-.25;
    float variation=detail*(.061*grain+.031*tileTint);
    float sheen=mix(.033,.062,graphite)*(1.-.56*traffic)*(1.-.44*dining);
    float grazing=1.-facing;
    float reflected=sheen*grazing*grazing*(1.-joint)*(.84+.16*detail*grain);
    return tint*(1.+variation-.27*joint+.050*bevel)+vec3(.82,.88,1.)*reflected;
}
vec3 oldCladding(vec2 uv){
    return texture2D(uCladding,vec2(.001+.498*fract(uv.x),uv.y)).rgb;
}
vec2 streetCell(float type){
    return vTile.xy*(type==1.?1.5:(type==3.?1.25:1.));
}
vec4 originalSign(vec2 uv){
    return texture2D(uSign,vec2(uv.x*.5,uv.y));
}
vec3 reliefRegion(vec2 colour,vec2 normal,vec2 size,vec2 cell,vec2 direction,float grazing,float amplitude,bool mirrored){
    float strength=(1.-smoothstep(7.,18.,length(vReflect)))*amplitude;
    vec2 offset=vec2(0.);
    float sunlight=0.;
    if(strength>=.002){
        vec3 relief=grainRegion(normal,size,cell,mirrored);
        offset=direction/max(.34,grazing)*(relief.b-.5)*strength*.010;
        sunlight=dot((relief.rg-.5)*2.,vec2(-.48,-.34));
    }
    return grainRegion(colour,size,cell+offset,mirrored)*(1.+strength*sunlight*.48);
}
vec3 reliefTile(float column,float row,float normalsRow,vec2 cell,vec2 direction,float grazing,float amplitude,bool mirrored){
    return reliefRegion(vec2(column,row),vec2(column,normalsRow),vec2(1.),cell,direction,grazing,amplitude,mirrored);
}
vec3 reliefTile(float column,float row,float normalsRow,vec2 cell,vec2 direction,float grazing,float amplitude){
    return reliefTile(column,row,normalsRow,cell,direction,grazing,amplitude,false);
}
float gallerySample(vec2 slot,vec2 position){
    vec2 texel=slot+vec2(2.)+position*vec2(108.,102.);
    return texture2D(uDaylight,texel/1664.).a;
}
float galleryIntensity(float alpha){
    return clamp((alpha*255.-32.)/192.,0.,1.);
}
vec3 galleryLight(vec2 position,float floorIndex,float night){
    vec3 legacy=mix(vec3(.99,.95,.88),vec3(.96,.89,.77),night);
    if(any(lessThan(position,vec2(0.)))||any(greaterThan(position,vec2(1.))))return legacy;
    vec2 slot=vec2(8.+120.*floorIndex,8.);
    float lampAlpha=gallerySample(slot+vec2(0.,124.),position);
    // An older bake has full opacity in these unused shadow texels.
    if(lampAlpha>.94)return legacy;
    float daylight=0.;
    if(night<.999)daylight=galleryIntensity(gallerySample(slot,position))*(1.-night);
    float lamps=galleryIntensity(lampAlpha);
    vec3 ambient=mix(vec3(.81,.82,.84),vec3(.71,.72,.75),night);
    return min(vec3(1.13),ambient+daylight*vec3(.30,.32,.37)+lamps*vec3(.35,.26,.16));
}
#if defined(GL_OES_standard_derivatives) && !defined(ACTOR_PASS)
vec3 facadeLight(float night,float twilight){
    // The world-position derivatives recover the direction of the drawn plane.
    vec3 dx=dFdx(vFoot.xzy),dy=dFdy(vFoot.xzy);
    // Rescale each derivative before crossing so pixel size cannot turn light on or off.
    float sx=max(abs(dx.x),max(abs(dx.y),abs(dx.z)));
    float sy=max(abs(dy.x),max(abs(dy.y),abs(dy.z)));
    vec3 normal=cross(dx/max(sx,.00012),dy/max(sy,.00012));
    float range=max(abs(normal.x),max(abs(normal.y),abs(normal.z)));
    if(range<.0005)return vec3(1.);
    normal=normalize(normal/range);
    vec3 sun=normalize(vec3(uDayCycle.z,.34+.72*max(0.,uDayCycle.w),.66*uDayCycle.w));
    float lit=max(0.,dot(normal,sun));
    vec3 tint=mix(vec3(.78,.85,.94),vec3(1.17,1.12,1.05),lit);
    return mix(vec3(1.),tint,(1.-night)*(.86+.12*twilight)*(1.-smoothstep(.29,.56,vFog)));
}
#endif
#if defined(IMPACT_DEFORMATION) && !defined(ACTOR_PASS) && defined(GL_FRAGMENT_PRECISION_HIGH)
#define WORLD_DENTS
uniform highp vec4 uDentContact[3];
uniform highp vec4 uDentSurface[3];
varying highp vec3 vDentPoint;

bool dentMaterial(float material){
    if(material==2.||material==7.){
        vec2 pane=fract(vUv/vec2(3.25,3.05));
        return pane.x<=.18||pane.x>=.77||pane.y<=.24||pane.y>=.81;
    }
    if(material==36.){
        vec2 cell=mod(vUv,vec2(9.6,3.05));
        return cell.x<=.42||cell.x>=7.20||cell.y<=.26||cell.y>=2.93;
    }
    return material==0.||material==3.||material==13.||material==16.||material==20.;
}

bool dentNearby(highp vec3 delta,highp vec4 contact,highp vec4 surface){
    return contact.w>0.&&max(abs(delta.x),abs(delta.z))<=surface.z&&abs(delta.y)<=.74*surface.z;
}

float dentShade(highp vec3 delta,highp vec4 contact,highp vec4 surface,vec3 plane,float material){
    if(surface.z<=0.||surface.w<1.||surface.w>2.)return 0.;
    if(surface.w==2.&&material!=0.)return 0.;
    highp float radius=surface.z;
    vec2 outward=surface.xy;
    vec2 tangent=vec2(outward.y,-outward.x);
    #ifdef GL_OES_standard_derivatives
    float planeMatch=abs(dot(plane.xz,outward));
    float onSurface=smoothstep(.65,.88,planeMatch);
    if(surface.w==2.)onSurface=smoothstep(.20,.49,planeMatch);
    #else
    if(surface.w!=1.)return 0.;
    float onSurface=1.;
    #endif
    float band=.08+.17*radius;
    float separation=abs(float(dot(delta.xz,surface.xy)));
    if(separation>=band||onSurface<=0.)return 0.;
    vec2 q=vec2(float(dot(delta.xz,vec2(surface.y,-surface.x))),float(delta.y))/float(radius);
    // A compact depression, with a curved crease and a lip lit from above.
    // All slopes go to zero outside the patch, even on one long triangle.
    q.x+=.14*q.y;
    q.y=q.y*1.55-.145*q.x*q.x+.05*q.x;
    float r2=dot(q,q);
    if(r2>=1.)return 0.;
    float edge=1.-r2;
    float cavity=edge*edge;
    float crease=(1.-smoothstep(.018,.102,abs(q.y+.08*q.x)))*cavity;
    float rim=smoothstep(.44,.61,r2)*(1.-smoothstep(.65,.86,r2));
    vec2 key=vec2(.33+.25*dot(tangent,uDayCycle.zw),.85);
    float profile=.69*dot(q,key)*edge-.31*cavity-.18*crease+.13*rim;
    return min(1.,contact.w)*onSurface*(1.-smoothstep(.45*band,band,separation))*profile;
}

vec3 dentTint(vec3 color,float material){
    if(uDentContact[0].w<=0.&&uDentContact[1].w<=0.&&uDentContact[2].w<=0.)return color;
    #ifdef GL_OES_standard_derivatives
    // Keep derivatives in uniform flow. Compute a plane only near a mark.
    highp vec3 dx=dFdx(vDentPoint),dy=dFdy(vDentPoint);
    #else
    // Only wall materials with metre UVs are unambiguous without derivatives.
    if(!(material==2.||material==7.||material==3.||material==13.||material==36.))return color;
    #endif
    highp vec3 q0=vDentPoint-uDentContact[0].xyz;
    highp vec3 q1=vDentPoint-uDentContact[1].xyz;
    highp vec3 q2=vDentPoint-uDentContact[2].xyz;
    bool near0=dentNearby(q0,uDentContact[0],uDentSurface[0]);
    bool near1=dentNearby(q1,uDentContact[1],uDentSurface[1]);
    bool near2=dentNearby(q2,uDentContact[2],uDentSurface[2]);
    if(!(near0||near1||near2)||!dentMaterial(material))return color;
    #ifdef GL_OES_standard_derivatives
    highp vec3 area=cross(dx,dy);
    highp float scale=max(max(abs(area.x),abs(area.y)),abs(area.z));
    if(scale<.000000001)return color;
    vec3 plane=normalize(area/scale);
    #else
    vec3 plane=vec3(0.);
    #endif
    float shade=0.;
    if(near0)shade+=dentShade(q0,uDentContact[0],uDentSurface[0],plane,material);
    if(near1)shade+=dentShade(q1,uDentContact[1],uDentSurface[1],plane,material);
    if(near2)shade+=dentShade(q2,uDentContact[2],uDentSurface[2],plane,material);
    return color * clamp(1.+shade,.45,1.25);
}
#endif
float shadowTap(vec2 uv,float depth){
    vec3 mask=texture2D(uFace,uv).rgb;
    return mask.r*smoothstep(-.035,.018,mask.g/max(mask.r,.001)-depth);
}
#ifdef ENVIRONMENT_PASS
// @food-court-cut
#endif
void main(){
    #ifdef ENVIRONMENT_PASS
    if(uStageCutSize.x>0. && all(greaterThan(vStagePoint,vec3(0.)))
        && all(lessThan(vStagePoint,uStageCutSize)))discard;
    float architecturalMaterial=floor(vMat+.5);
    if(uStageCutSize.x<0. && (architecturalMaterial==50.||architecturalMaterial==0.||architecturalMaterial==4.)
        && foodCourtAperture(vStagePoint,architecturalMaterial))discard;
    #endif
    #ifdef ACTOR_PASS
    if(uActorCoverage<1.){
        // Ordered coverage leaves depth untouched where the camera can see through Denis.
        vec2 pixel=floor(mod(gl_FragCoord.xy,4.));
        vec2 fine=mod(pixel,2.),coarse=floor(pixel*.5);
        float f=2.*mod(fine.x+fine.y,2.)+fine.y;
        float c=2.*mod(coarse.x+coarse.y,2.)+coarse.y;
        if(uActorCoverage<(4.*f+c+.5)/16.)discard;
    }
    #endif
    float material=floor(vMat+.5);
    if(material==32.){gl_FragColor=vec4(vColor,1.);return;}
    float night=uDayCycle.x;
    float twilight=uDayCycle.y;
    #ifdef ACTOR_PASS
    float indoor=clamp(uInteriorLight,0.,1.);
    #else
    // Interior surfaces retain their baked RGB and luminaires remain emissive.
    if(material==51.){gl_FragColor=vec4(vColor,1.);return;}
    float indoor=float(material==50.||material==52.);
    #endif
    vec3 color=vColor;
    #ifndef ACTOR_PASS
    if(material==1. || material==31.){
        vec4 ground=texture2D(uGround,vUv);
        color=ground.rgb;
        float type=min(3.,floor(ground.a*4.));
        vec3 ray=normalize(vReflect);
        vec3 detail=reliefTile(type,0.,2.,streetCell(type),ray.xz,abs(ray.y),1.);
        color*=mix(vec3(1.),detail*1.97,.89);
        vec2 feet=vFoot.xy/vec2(.46,.37);
        float contact=1.-smoothstep(.16,1.48,length(feet));
        color*=1.-.18*contact*(1.-smoothstep(.025,.7,abs(vFoot.z)));
        if(material==31.)color*=vec3(.64,.68,.73);
    }
    else if(material==38.){
        float type=clamp(floor(vUv.x+.5),0.,3.);
        vec3 ray=normalize(vReflect);
        vec2 cell=streetCell(type);
        // Match the unshaded outer_district walk tint within one RGB8 step.
        // Type 2 also covers playgrounds, soil, and decks, which retain their finish.
        vec3 walkTint=vec3(151.,152.,141.)/255.;
        bool sidewalk=type==2.&&all(lessThan(abs(vColor-walkTint),vec3(1.5/255.)));
        vec3 detail;
        // Each eight-cell origin shift spans eleven whole paving repeats.
        if(type==0.)detail=reliefTile(1.,1.,3.,cell*1.375,ray.xz,abs(ray.y),1.);
        else if(sidewalk)detail=reliefRegion(vec2(0.,1.),vec2(.5,1.),vec2(.5,1.),
                                           cell*1.375,ray.xz,abs(ray.y),1.,false);
        else detail=reliefTile(type,0.,2.,cell,ray.xz,abs(ray.y),1.,type==2.);
        color*=mix(vec3(1.),detail*1.97,.89);
        // Retain the baked ground tint when filtered relief is non-finite.
        if(!all(lessThanEqual(abs(color),vec3(3.))))color=vColor;
        vec2 feet=vFoot.xy/vec2(.46,.37);
        color*=1.-.18*(1.-smoothstep(.16,1.48,length(feet)))*(1.-smoothstep(.025,.7,abs(vFoot.z)));
    }
    else if(material==37.){
        // Local, dimensionless shape coordinates preserve metric paint widths.
        // Arrow UVs have y+4; their tail/head are one SDF, without interior seams.
        vec2 q=vUv;
        bool outerPaint=q.y>6.;
        if(outerPaint)q.y-=8.;
        bool arrow=q.y>2.;
        if(arrow)q.y-=4.;
        float edge=min(1.-abs(q.x),1.-abs(q.y));
        if(arrow){
            float tail=min(.272727-abs(q.x),min(q.y+1.,.376-q.y));
            float head=min(q.y-.176,1.-q.y-.824*abs(q.x));
            edge=max(tail,head);
        }
        vec2 footprint;
        float spread;
        #ifdef GL_OES_standard_derivatives
        footprint=max(fwidth(q),vec2(.001));
        spread=max(.001,fwidth(edge));
        #else
        footprint=vec2(clamp(length(vReflect)*.010,.02,1.5));
        spread=footprint.x;
        #endif
        float coverage=clamp(edge/spread+.5,0.,1.);
        coverage*=min(1.,2./max(footprint.x,footprint.y));
        coverage*=1.-smoothstep(85.,165.,length(vReflect));
        if(coverage<.002)discard;
        vec4 ground=outerPaint?vec4(83./255.,87./255.,87./255.,1.):texture2D(uGround,vTile.zw);
        float type=min(3.,floor(ground.a*4.));
        vec3 ray=normalize(vReflect);
        vec3 detail=reliefTile(type,0.,2.,streetCell(type),ray.xz,abs(ray.y),1.);
        vec3 below=ground.rgb*mix(vec3(1.),detail*1.97,.89);
        float light=clamp(dot(ground.rgb,vec3(.2126,.7152,.0722))/.43,.28,1.);
        float aggregate=dot(detail,vec3(.2126,.7152,.0722));
        color=mix(below,vec3(.882,.886,.839)*mix(light,1.,float(outerPaint))*(.92+.16*aggregate),coverage);
        vec2 feet=vFoot.xy/vec2(.46,.37);
        float contact=1.-smoothstep(.16,1.48,length(feet));
        color*=1.-.18*contact*(1.-smoothstep(.025,.7,abs(vFoot.z)));
    }
    else if(material==9.)color=texture2D(uElevation,vUv).rgb;
    else if(material==39.){
        // The inset pane samples a window from the photo-derived cladding atlas.
        // Work in local pane coordinates so mullions stay straight at grazing angles.
        vec2 pane=vec2(fract(vUv.x),clamp(vUv.y,0.,1.));
        float sampleIndex=floor(vUv.x);
        bool shop=sampleIndex>=8.;
        float ix=shop?sampleIndex-8.:sampleIndex;
        vec2 cell=shop?vec2(1536.+256.*mod(ix,2.),512.+256.*floor(ix*.5)):
                       vec2(1024.+128.*mod(ix,4.),256.*floor(ix*.25));
        vec2 swatch=(cell+vec2(2.)+vec2(pane.x,1.-pane.y)*vec2(shop?252.:124.,252.))/vec2(2048.,1024.);
        vec3 interior=texture2D(uSign,swatch).rgb;
        vec3 ray=normalize(vReflect);
        vec2 reflection=vec2(.44+atan(ray.x,-ray.z)*.159155,.75-clamp(asin(clamp(ray.y,-1.,1.)),-.50,.50)*.465);
        vec3 outdoors=texture2D(uDaylight,reflection).rgb;
        vec2 edge=min(pane,1.-pane);
        float frame=min(min(edge.x*2.1,edge.y*1.55),min(abs(pane.x-.53)*2.1,abs(pane.y-.70)*1.55));
        #ifdef GL_OES_standard_derivatives
        float aa=max(.004,fwidth(frame));
        #else
        float aa=.012;
        #endif
        float glass=smoothstep(.023-aa,.023+aa,frame);
        vec3 glazing=interior*vec3(.76,.80,.83)+outdoors*vec3(.11,.14,.16);
        color=mix(vec3(.20,.22,.22),glazing,glass);
    }
    else if(material==29.)color=texture2D(uSign,vUv).rgb*vColor;
    else if(material==16.){
        vec2 tile=vec2(.003)+.994*fract(vUv/vec2(1.24,.72));
        vec3 ceramic=texture2D(uSign,(vec2(1536.,256.)+tile*256.)/vec2(2048.,1024.)).rgb;
        bool granite=vColor.r<.43;
        vec2 size=granite?vec2(.84,.41):vec2(1.12,.135);
        vec2 course=fract((vUv+vec2(.5*size.x*mod(floor(vUv.y/size.y),2.),0.))/size);
        vec2 joints=min(course,1.-course)*size;
        float edge=min(joints.x,joints.y);
        #ifdef GL_OES_standard_derivatives
        float aa=max(.0007,fwidth(edge));
        #else
        float aa=.002;
        #endif
        float grout=1.-smoothstep(.002-aa,.004+aa,edge);
        if(granite){
            vec3 stone=texture2D(uSign,(vec2(1792.,768.)+tile*256.)/vec2(2048.,1024.)).rgb;
            color=vColor*(.78+.40*dot(stone,vec3(.24,.60,.16)))+grout*.049;
        }else color=vColor*(.76+.27*dot(ceramic,vec3(.24,.60,.16))-.12*grout);
    }
    else if(material==52.&&abs(vUv.x)<10.125&&abs(vUv.y)<8.525){
        color=plazaFloorFinish(vColor,night);
    }
    else if(material==28.){
        vec2 cell=vUv/vec2(1.25,1.05);
        #ifdef GL_OES_standard_derivatives
        vec2 pixel=max(vec2(.004),.55*fwidth(cell));
        #else
        vec2 pixel=vec2(.012+.065*vFog);
        #endif
        float a=plazaFloorLine(cell.x,pixel.x,.009);
        float b=plazaFloorLine(cell.y,pixel.y,.009);
        float joint=a+b-a*b;
        float edge=max(plazaFloorLine(cell.x,pixel.x,.019),plazaFloorLine(cell.y,pixel.y,.019));
        float finish=1.-.025*abs(fract(dot(floor(cell),vec2(.29,.17)))-.5);
        color*=finish*(1.-.24*joint+.055*max(0.,edge-joint));
    }
    else if(material==52.){
        vec2 tile=fract(vUv/vec2(1.25,1.05));
        vec2 edge=min(tile,1.-tile);
        color*=mix(.60,1.,smoothstep(.005,.018,min(edge.x,edge.y)));
    }
    else if(material==26.||material==27.){
        vec3 ray=normalize(vReflect);
        float azimuth=atan(ray.x,-ray.z)*.159155;
        float elevation=asin(clamp(ray.y,-1.,1.));
        vec3 sky=texture2D(uDaylight,vec2(.44+azimuth,min(.496,.5-elevation*.31831))).rgb;
        vec3 street=texture2D(uDaylight,vec2(.5+azimuth,.75-clamp(elevation,-.51,.51)*.465)).rgb;
        vec3 environment=mix(street,sky,smoothstep(.22,.46,elevation));
        float grazing=1.-clamp(vTile.z,0.,1.);
        float fresnel=grazing*grazing*grazing;
        float sun=max(0.,dot(ray,vec3(-.481,.816,.317)));
        sun*=sun;sun*=sun;sun*=sun;sun*=sun;
        if(material==26.){
            color=mix(color*(.80+.15*environment),environment,.095+.36*fresnel);
            color+=sun*sun*(1.-night)*vec3(.22,.21,.17);
        }else{
            color=mix(vec3(.075,.105,.118),environment*vec3(.69,.78,.83),.55+.43*fresnel);
            color+=sun*sun*(1.-night)*vec3(.19,.18,.14);
        }
    }
    // Keep material dispatch in shallow groups for GLES2 shader compilers.
    if(material==20.){
        color*=.20+1.6*grainTile(1.,0.,vUv*1.4);
    }
    else if(material==23.||material==24.){
        float tread=step(23.5,material);
        vec3 ray=normalize(vReflect);
        vec3 stone=reliefTile(3.,1.,3.,vec2(vUv.x*1.8,vUv.y*mix(.29,.88,tread)),
                            mix(ray.xy,ray.xz,tread),mix(abs(ray.z),abs(ray.y),tread),.74);
        float edge=min(fract(vUv.x),1.-fract(vUv.x));
        float joint=mix(.61,1.,smoothstep(.002,.008,edge));
        float rise=clamp(vUv.y,0.,1.);
        float profile=mix(.80+.22*smoothstep(.08,.40,rise)-.24*smoothstep(.85,.99,rise),
                          1.-.18*smoothstep(.85,1.,rise)+.15*(1.-smoothstep(.015,.048,rise)),tread);
        color*=stone*1.97*joint*profile;
    }
    else if(material==21.||material==22.){
        bool door=material==22.;
        float segment=door?floor(vUv.x):floor(vUv.x/3.55);
        float variant=door?(segment==1.?2.:3.):mod(segment,2.);
        vec2 local=vec2(door?fract(vUv.x):fract(vUv.x/3.55),1.-clamp(door?vUv.y:vUv.y/4.6,.003,.997));
        vec3 photo=originalSign(vec2((variant+.008+.984*local.x)*.25,.501+.497*local.y)).rgb;
        vec3 ray=normalize(vReflect);
        vec3 outside=texture2D(uDaylight,vec2(.44+atan(ray.x,-ray.z)*.159155,.47-.22*max(ray.y,0.))).rgb;
        color=photo*.88+outside*vec3(.075,.097,.11);
    }
    else if(material==11.){
        vec2 wave=vec2(sin(vUv.x*.71+vUv.y*2.1-uTime*1.04)+.5*sin(vUv.y*5.2+uTime*1.41),
                       sin(vUv.x*1.48-vUv.y*1.34+uTime*.84)+.43*cos(vUv.y*4.1-uTime*1.58));
        vec3 ray=normalize(vReflect);
        float az=atan(ray.x,-ray.z)*.159155;
        float elevation=asin(clamp(ray.y,-1.,1.))+.03*wave.y;
        vec3 bank=texture2D(uDaylight,vec2(az+.5+.008*wave.x,.75-clamp(elevation,-.51,.51)*.465)).rgb;
        vec3 sky=texture2D(uDaylight,vec2(az+.44+.010*wave.x,min(.496,.50-elevation*.31831))).rgb;
        vec3 reflection=mix(bank,sky,smoothstep(.02,.22,elevation));
        color=mix(reflection*vec3(.69,.78,.81),vec3(.088,.235,.225),.19+.48*max(0.,ray.y));
    }
    else if(material==10.){
        vec4 leaf=texture2D(uFoliage,vUv*.5);
        if(leaf.a<.42)discard;
        color=leaf.rgb*vColor/max(leaf.a,.58);
    }
    else if(material==25.){
        vec4 blade=texture2D(uFoliage,vec2(vUv.x*.5,vUv.y));
        if(blade.a<.34)discard;
        color=blade.rgb*vColor/max(.44,blade.a);
    }
    else if(material==33.){
        vec4 sprig=texture2D(uFoliage,vUv);
        if(sprig.a<.26)discard;
        color=sprig.rgb*vColor/max(sprig.a,.46);
    }
    if(material==34.)color=texture2D(uCladding,vUv).rgb*(.73+.32*vColor);
    else if(material==3.) color=oldCladding(vec2(vUv.x/34.,clamp(1.-vUv.y/16.4,.003,.997)*.25))*(vColor*1.12);
    else if(material==13.){
        vec2 uv=vec2(vUv.x/17.4,.251+(1.-fract(vUv.y/12.2))*.247);
        color=oldCladding(uv)*(vec3(.78)+.27*vColor);
    }
    else if(material==35.){
        // Negative U selects the photo of Katernikov 7 in the free bottom
        // row of the surface atlas. Canal elevations retain their original UV.
        color=vUv.x<0.?texture2D(uGrain,vec2(-vUv.x,vUv.y)).rgb:originalSign(vUv).rgb;
    }
    else if(material==36.){
        // Cream stone, bronze belts and full-height glazed loggias visible in
        // the confirmed canal photograph; world-metre window proportions.
        vec2 cell=vec2(mod(vUv.x,9.6),mod(vUv.y,3.05));
        float window=step(.42,cell.x)*step(cell.x,7.20)*step(.26,cell.y)*step(cell.y,2.93);
        float upright=step(.055,mod(cell.x-.42,1.13));
        float transom=step(.045,abs(cell.y-1.04));
        vec3 glass=mix(vec3(.20,.29,.29),vec3(.38,.46,.43),smoothstep(.35,2.7,cell.y));
        glass*=.88+.12*sin(floor(vUv.x/1.13)*1.7+floor(vUv.y/3.05)*2.3);
        color=mix(vColor,mix(vec3(.16,.18,.17),glass,upright*transom),window);
        float belt=1.-step(.19,mod(vUv.y,9.15));
        color=mix(color,vec3(.57,.43,.31),belt);
        color=mix(vec3(.28,.22,.19),color,smoothstep(2.85,3.35,vUv.y));
    }
    else if(material==19.){
        // Two real balcony and window arrangements from the canal-side blocks.
        float tower=step(2.,mod(floor(vUv.x/14.2),5.));
        vec2 uv=fract(vUv/vec2(14.2,12.2));
        color=originalSign(vec2(.501+uv.x*.498,(1.-uv.y)*.248+.25*tower)).rgb;
        color*=vec3(.82)+vColor*.20;
        color*=mix(.68,1.,smoothstep(0.,3.2,vUv.y));
    }
    else if(material==14.)color=oldCladding(vec2(.002+clamp(vUv.x,0.,1.)*.496,.501+vUv.y*.496));
    else if(material==18.)color=oldCladding(.502+clamp(vUv,0.,1.)*.495)*(vec3(.78)+.21*vColor);
    else if(material==15.){
        vec2 trim=fract(vUv/vec2(1.05,.27));
        float seam=smoothstep(.015,.075,min(trim.y,1.-trim.y));
        float grain=grainTile(2.,1.,vUv*.5).r;
        color=vec3(.66,.62,.53)*(.78+.20*seam+.16*grain);
        vec2 frame=vec2(fract(vUv.x/2.34),vUv.y);
        float aperture=min(min(frame.x-.105,.895-frame.x)*2.34,min(frame.y-.80,2.47-frame.y));
        if(aperture>0.){
            vec3 ray=normalize(vReflect);
            float az=atan(ray.x,-ray.z)*.159155;
            float el=asin(clamp(ray.y,-1.,1.));
            vec3 glass=texture2D(uDaylight,vec2(.5+az,.75-clamp(el,-.51,.51)*.465)).rgb*vec3(.53,.63,.68);
            float edge=min(aperture,min(abs(frame.x-.5)*2.34,abs(frame.y-2.06)));
            color=mix(vec3(.19,.23,.22),glass+.03,smoothstep(.02,.043,edge));
        }
        if(vUv.y<.19 || vUv.y>3.42) color=mix(color,vec3(.21,.24,.24),.85);
    }
    else if(material==4. || material==12.){
        vec2 size=material==4.?vec2(1.56,1.82):vec2(1.80,1.09);
        vec2 pane=vUv/size;
        vec2 cell=fract(pane);
        vec2 edge=min(cell,1.-cell)*size;
        float bevel=min(edge.x,edge.y);
        vec3 ray=normalize(vReflect);
        float az=atan(ray.x,-ray.z)*.159155;
        float el=asin(clamp(ray.y,-1.,1.));
        float warp=.004*sin(pane.y*2.1)+.002*cos(pane.x*3.5);
        vec3 street=texture2D(uDaylight,vec2(az+.5+warp,.75-clamp(el,-.52,.52)*.465)).rgb;
        vec3 sky=texture2D(uDaylight,vec2(az+.44+warp,min(.496,.50-el*.31831))).rgb;
        vec3 reflected=mix(street,sky,smoothstep(.27,.49,el));
        if(material==4.){
            float paneTone=.92+.07*fract(sin(dot(mod(floor(pane),vec2(19.,13.)),vec2(.61,1.73)))*15.4);
            color=(reflected*vec3(.69,.83,.91)+vec3(.034,.056,.073))*paneTone;
            vec3 metal=mix(vec3(.19,.22,.24),vec3(.60,.64,.64),smoothstep(.007,.022,bevel));
            float softness=clamp(length(vReflect)*.00065,.008,.08);
            color=mix(metal,color,smoothstep(.031-softness,.031+softness,bevel));
        }else{
            float tone=dot(reflected,vec3(.26,.58,.16));
            color=vec3(.65,.54,.34)+tone*vec3(.24,.23,.19)+.018*(cell.y-.5);
            float softness=clamp(length(vReflect)*.0008,.012,.085);
            color=mix(vec3(.58,.47,.31),color,smoothstep(.012-softness,.012+softness,bevel));
        }
    }
    else if(material==2. || material==7.){
        vec2 cell=fract(vUv/vec2(3.25,3.05));
        float pane=step(.18,cell.x)*step(cell.x,.77)*step(.24,cell.y)*step(cell.y,.81);
        float mull=step(.035,abs(cell.x-.45));
        float scanWeight=(1.-pane)*(1.-smoothstep(13.,35.,length(vReflect)));
        if(scanWeight>.003){
            // Material 2/7 walls have metre UVs. Keep glass and the address-specific photographs on their own paths.
            vec2 scan=vUv*.5;
            vec3 relief=grainTile(2.,3.,scan);
            float reliefLight=dot(relief.rg-.5,vec2(-.29,.35))+.11*(relief.b-.5);
            vec3 concrete=grainTile(2.,1.,scan)*1.992;
            color*=mix(vec3(1.),concrete*(1.+reliefLight),scanWeight*.78);
        }
        if(material==2.){
            float bay=mod(floor(vUv.x/3.25),7.);
            float balcony=step(bay,1.1);
            color=mix(color,mix(color*.66,vec3(.31,.37,.38),.60),balcony*.86);
            color=mix(color,vec3(.83,.82,.76),step(.946,cell.y)*.65);
            color*=.94+.06*step(.04,cell.x);
            float railing=balcony*step(.05,cell.y)*step(cell.y,.33);
            color=mix(color,vec3(.55,.65,.66),railing*.82);
        }
        color=mix(color, mix(vec3(.72,.74,.69),vec3(.24,.36,.41)+cell.y*.15,mull),pane);
    }
    else if(material==6.){
        vec4 c=originalSign(vUv*.5);
        if(c.a<.42) discard;
        color=c.rgb;
    }
    #else
    float wetCloth=0.,wetHair=0.;
    if(material>=40.&&material!=53.){
        vec3 clothOrSkin=texture2D(uFace,vUv).rgb;
        color=clothOrSkin*vColor;
        color+=vReflect.x*smoothstep(.22,.65,clothOrSkin.r)*vec3(.023,.021,.018);
        if(vUv.x<.5&&uWetness.x>0.){
            // photohuman.py shares bone IDs between sleeves and hands, and
            // between trousers and shoes. Separate their body-atlas bands.
            float garment=0.;
            if(material==40.)garment=1.;
            if(material==45.||material==46.)garment=1.-step(.495,vUv.y);
            if(material==41.||material==42.)garment=1.-smoothstep(.867,.893,vUv.y);
            wetCloth=garment*clamp(uWetness.x,0.,1.);
        }else if(material==40.&&vUv.x>.5&&uWetness.y>0.){
            // The head strip has a taller hair band along the temples.
            // Dark, warm texels identify hair within it and spare bare scalp.
            float temples=smoothstep(.058,.155,abs(vUv.x-.75));
            float hairline=mix(.17,.236,temples);
            float crown=1.-smoothstep(hairline-.014,hairline+.022,vUv.y);
            float luma=dot(clothOrSkin,vec3(.2126,.7152,.0722));
            float pigment=(1.-smoothstep(.46,.54,luma))
                        *smoothstep(.003,.026,clothOrSkin.r-1.12*clothOrSkin.b);
            wetHair=crown*pigment*clamp(uWetness.y,0.,1.);
        }
    }
    #endif
    #ifndef ACTOR_PASS
    if((material<30.||material==37.||material==38.||material==50.||material==52.)&&material!=11.&&abs(vFoot.x)<4.&&abs(vFoot.y)<4.&&abs(vFoot.z)<3.){
        vec2 projected=(vFoot.xy+vec2(.59,-.41)*vFoot.z)*.20+.5;
        if(all(greaterThan(projected,vec2(.012)))&&all(lessThan(projected,vec2(.988)))){
            float d=clamp((vFoot.z+.40)/3.,0.,1.);
            float spread=.0035+.0065*clamp(length(vFoot.xy)*.85,0.,1.);
            float shade=shadowTap(projected,d)*.28;
            shade+=.18*(shadowTap(projected+vec2(spread,0.),d)+shadowTap(projected-vec2(spread,0.),d)
                       +shadowTap(projected+vec2(0.,spread),d)+shadowTap(projected-vec2(0.,spread),d));
            float shadowWeight=mix(mix(1.,.28,night),.62,indoor);
            color*=mix(vec3(1.),vec3(.54,.61,.70),shade*shadowWeight);
        }
    }
    #endif
    #ifdef ACTOR_PASS
    if(material>=40.){
        float strength=.86*(1.-indoor);
    #else
    if(material==1.||material==31.||material==37.||material==38.){
        float strength=material==38.||(material==37.&&vUv.y>6.)?1.:.58;
    #endif
        vec2 uv=(vTile.zw*vec2(560.,480.)+vec2(460.,970.))/1664.;
        float shade=0.;
        bool insideAtlas=all(greaterThanEqual(uv,vec2(0.)))&&all(lessThan(uv,vec2(1.)));
        if(insideAtlas&&(uv.x>=364./1664.||uv.y>=248./1664.))
            shade=1.-texture2D(uDaylight,uv).a;
        color*=vec3(1.)-vec3(.91,.82,.69)*shade*strength*(1.-.70*night);
    }
    float luminance=dot(color,vec3(.2126,.7152,.0722));
    float saturation=material>=40.?1.02:1.11;
    color=mix(vec3(luminance),color,saturation);
    float shadow=1.-smoothstep(.11,.61,luminance);
    color=(color-.42)*1.10+.42;
    color+=mix(vec3(.035,.017,-.012),vec3(.012,.019,.034),shadow);
    color=max(color,vec3(.027));
    #ifdef ACTOR_PASS
    color*=1.-(.36*wetCloth+.45*wetHair);
    color+=vec3(.62,.77,.91)*(.13*wetCloth*vReflect.y+.26*wetHair*vReflect.z);
    #endif
    vec3 outdoorLight=mix(vec3(1.),vec3(.31,.38,.54),night)*mix(vec3(1.),vec3(1.16,.92,.83),twilight);
    vec3 interiorLight=vec3(1.);
    #ifdef ACTOR_PASS
    if(indoor>0.){
        vec2 local=(vTile.zw*vec2(560.,480.)-vec2(170.,196.))/vec2(230.,110.);
        float deck=clamp(vTile.x/5.10,0.,2.);
        float floorIndex=floor(deck);
        float transition=smoothstep(.86,1.,deck-floorIndex);
        interiorLight=galleryLight(local,floorIndex,night);
        if(transition>0.){
            vec3 next=galleryLight(local,min(floorIndex+1.,2.),night);
            interiorLight=mix(interiorLight,next,transition);
        }
    }
    #else
    if(indoor>0.){
        float floorIndex=clamp(floor((vTile.z+.075)/5.10),0.,2.);
        vec2 position=material==52.?(vTile.xy+vec2(121.925,75.6))/vec2(230.,110.):vTile.xy;
        interiorLight=galleryLight(position,floorIndex,night);
    }
    #ifdef GL_OES_standard_derivatives
    if(material==3.||material==19.||material==20.||material==28.||material==34.||material==35.||material==36.)
        color*=facadeLight(night,twilight);
    #endif
    #endif
    color*=mix(outdoorLight,interiorLight,indoor);
    #ifdef WORLD_DENTS
    color=dentTint(color,material);
    #endif
    #ifndef ACTOR_PASS
    // Leave headroom in pale F2 tile highlights under the gallery lighting.
    if(material==52.&&abs(vTile.z-5.10)<.075){
        float peak=max(color.r,max(color.g,color.b));
        color-=vec3(.65*max(peak-.90,0.));
    }
    #endif
    vec3 fogColor=mix(mix(vec3(.72,.81,.83),vec3(.090,.123,.185),night),vec3(.56,.32,.33),twilight*.57);
    float fog=vFog*mix(.86,1.08,night)*mix(1.,.28,indoor);
    gl_FragColor=vec4(mix(color,fogColor,fog),material==30.?.32:1.);
}
