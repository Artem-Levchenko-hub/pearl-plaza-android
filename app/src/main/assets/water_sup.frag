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
