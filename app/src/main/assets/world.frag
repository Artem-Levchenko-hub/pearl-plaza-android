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
varying mediump vec2 vUv;
varying mediump vec2 vTile;
varying lowp vec3 vColor;
varying mediump float vMat;
varying mediump float vFog;
varying mediump vec3 vReflect;
varying mediump vec3 vFoot;
void main(){
    float material=floor(vMat+.5);
    vec3 color=vColor;
    if(material==1. || material==31.){
        vec4 ground=texture2D(uGround,vUv);
        color=ground.rgb;
        float type=min(3.,floor(ground.a*4.));
        vec2 tile=fract(vTile);
        float detail=texture2D(uGrain,vec2(tile.x,(type+tile.y)*.25)).r;
        color*=.49+1.02*detail;
        vec2 feet=vFoot.xy/vec2(.46,.37);
        float contact=1.-smoothstep(.16,1.48,length(feet));
        color*=1.-.26*contact*(1.-smoothstep(.015,.8,vFoot.z));
        if(material==31.)color*=vec3(.64,.68,.73);
    }
    else if(material==9.)color=texture2D(uElevation,vUv).rgb;
    else if(material==20.){
        float blades=texture2D(uGrain,vec2(fract(vUv.x),.25+.25*fract(vUv.y))).r;
        color*=.55+blades*.9;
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
        vec4 leaf=texture2D(uFoliage,vUv);
        if(leaf.a<.42)discard;
        color=leaf.rgb*vColor/max(leaf.a,.58);
    }
    else if(material==3.) color=texture2D(uCladding,vec2(vUv.x/34.,clamp(1.-vUv.y/16.4,.003,.997)*.25)).rgb*(vColor*1.12);
    else if(material==13.){
        vec2 uv=vec2(vUv.x/17.4,.251+(1.-fract(vUv.y/12.2))*.247);
        color=texture2D(uCladding,uv).rgb*(vec3(.78)+.27*vColor);
    }
    else if(material==19.){
        // Two real balcony and window arrangements from the canal-side blocks.
        float tower=step(2.,mod(floor(vUv.x/14.2),5.));
        vec2 uv=fract(vUv/vec2(14.2,12.2));
        color=texture2D(uSign,vec2(.501+uv.x*.498,(1.-uv.y)*.496+.5*tower)).rgb;
        color*=vec3(.82)+vColor*.20;
        color*=mix(.68,1.,smoothstep(0.,3.2,vUv.y));
    }
    else if(material==14.)color=texture2D(uCladding,vec2(.002+clamp(vUv.x,0.,1.)*.496,.501+vUv.y*.496)).rgb;
    else if(material==18.)color=texture2D(uCladding,.502+clamp(vUv,0.,1.)*.495).rgb*(vec3(.78)+.21*vColor);
    else if(material==15.){
        vec2 trim=fract(vUv/vec2(1.05,.27));
        float seam=smoothstep(.015,.075,min(trim.y,1.-trim.y));
        float grain=texture2D(uGrain,vec2(fract(vUv.x*.44),.754+fract(vUv.y*.65)*.239)).r;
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
        vec4 c=texture2D(uSign,vec2(vUv.x*.5,vUv.y));
        if(c.a<.42) discard;
        color=c.rgb;
    }
    else if(material>=40.)color=texture2D(uFace,vUv).rgb*vColor;
    float luminance=dot(color,vec3(.2126,.7152,.0722));
    float saturation=material>=40.?1.02:1.11;
    color=mix(vec3(luminance),color,saturation);
    float shadow=1.-smoothstep(.11,.61,luminance);
    color=(color-.42)*1.10+.42;
    color+=mix(vec3(.035,.017,-.012),vec3(.012,.019,.034),shadow);
    gl_FragColor=vec4(mix(max(color,vec3(.027)),vec3(.72,.81,.83),vFog*.86),material==30.?.32:1.);
}
