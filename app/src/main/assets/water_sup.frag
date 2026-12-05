#ifdef CANAL_SURFACE
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

uniform sampler2D uDaylight;
uniform vec4 uDayCycle;
uniform vec2 uPhase;
uniform float uWake;
varying mediump vec4 vCanal;
varying mediump vec4 vSight;

void main(){
    float night=uDayCycle.x, twilight=uDayCycle.y;
    vec3 light=mix(vec3(1.),vec3(.31,.38,.54),night)*
               mix(vec3(1.),vec3(1.16,.92,.83),twilight);
    vec3 skyFog=mix(mix(vec3(.72,.81,.83),vec3(.090,.123,.185),night),
                    vec3(.56,.32,.33),twilight*.57);
    float fog=smoothstep(65.,290.,vSight.w)*.60*mix(.86,1.08,night);
    vec3 sight=vSight.xyz+vec3(0.,.0001,0.);
    float sightLength=max(.0001,length(sight));
    vec3 view=sight/sightLength;
    float distance=sightLength*64.;
    float patch=smoothstep(.2,8.,vCanal.y)*(1.-smoothstep(74.,102.,distance));
    if(uWake>.5){
        float side=vCanal.w;
        float crest=1.-smoothstep(.06,1.,abs(side));
        vec3 tint=mix(vec3(.088,.154,.170),vec3(.52,.63,.65),
                      smoothstep(-.40,.35,side));
        float sideLight=.68+.32*(1.-clamp(view.y,0.,1.));
        gl_FragColor=vec4(mix(tint*light,skyFog,fog),patch*crest*vCanal.z*sideLight);
        return;
    }

    vec2 p=vCanal.xy;
    float swell=sin(dot(p,vec2(1.03,1.43))+uPhase.x);
    float ripples=sin(dot(p,vec2(-3.45,1.71))+uPhase.y+.80*swell);
    vec2 slope=(vec2(.014,.011)*swell+vec2(.008,-.012)*ripples)*
               (1.-.55*smoothstep(18.,76.,distance));
    vec3 normal=normalize(vec3(-slope.x,1.,-slope.y));
    vec3 ray=reflect(-view,normal);
    // The lower half of the shared atlas contains the skyline, the upper half the sky.
    float az=atan(ray.x,-ray.z+.0001)*.159155;
    float angle=asin(clamp(ray.y,-.999,.999));
    vec3 bank=texture2D(uDaylight,vec2(az+.50,.75-clamp(angle,-.51,.51)*.465)).rgb;
    vec3 sky=texture2D(uDaylight,vec2(az+.44,min(.496,.50-angle*.31831))).rgb;
    vec3 reflected=mix(bank,sky,smoothstep(.03,.25,ray.y));
    float grazing=1.-clamp(dot(normal,view),0.,1.);
    float g2=grazing*grazing;
    float fresnel=.030+.90*g2*g2*grazing;
    float path=vCanal.z/(.42+.58*clamp(view.y,0.,1.));
    float absorption=1.-1./(1.+1.24*path);
    vec3 shallow=vec3(.261,.290,.235), deep=vec3(.061,.148,.180);
    // Blend the shallow body tint into the dark shoreline contact.
    float contact=1.-smoothstep(.040,.175,vCanal.z);
    vec3 body=mix(shallow,deep,absorption)*(1.-.18*contact);
    vec3 color=mix(body,reflected*vec3(.82,.90,.95),fresnel);
    gl_FragColor=vec4(mix(color*light,skyFog,fog),patch);
}
#else
precision mediump float;
uniform vec4 uDayCycle;
varying lowp vec3 vPaint;
varying mediump vec4 vSurface;

void main(){
    float close=1.-smoothstep(4.,15.,vSurface.w);
    vec2 cell=fract((vSurface.xy*vec2(34.,29.))+vec2(.5*step(.5,fract(vSurface.y*14.5)),0.));
    float emboss=smoothstep(.16,.36,min(cell.x,1.-cell.x))
                *smoothstep(.13,.36,min(cell.y,1.-cell.y));
    vec3 color=vPaint*(1.+(.125*emboss-.08)*vSurface.z*close);
    float night=uDayCycle.x, twilight=uDayCycle.y;
    color*=mix(vec3(1.),vec3(.31,.38,.54),night)*mix(vec3(1.),vec3(1.16,.92,.83),twilight);
    vec3 fogColor=mix(mix(vec3(.72,.81,.83),vec3(.090,.123,.185),night),vec3(.56,.32,.33),twilight*.57);
    float fog=smoothstep(65.,290.,vSurface.w)*.60*mix(.86,1.08,night);
    gl_FragColor=vec4(mix(color,fogColor,fog),1.);
}
#endif
