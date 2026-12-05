precision mediump float;
varying mediump vec2 pos;
uniform vec3 aim;
uniform vec2 uLens;
uniform sampler2D clouds;
uniform vec4 uDayCycle; // night, twilight, horizontal sun direction (X, Z)
void main(){
    vec2 p=vec2(pos.x*aim.z,pos.y);
    p=mat2(uLens.x,uLens.y,-uLens.y,uLens.x)*p;
    vec3 ray=normalize(vec3(p,1.));
    float up=ray.y*cos(aim.y)-ray.z*sin(aim.y);
    float forward=ray.z*cos(aim.y)+ray.y*sin(aim.y);
    float azimuth=atan(ray.x,forward)+aim.x;
    float elevation=asin(clamp(up,-1.,1.));
    vec2 uv=vec2(.44+azimuth*.159155,min(.496,.5-elevation*.31831));
    vec3 color=texture2D(clouds,uv).rgb;
    vec3 sky=mix(color,vec3(.74,.80,.82),.29*(1.-smoothstep(0.,.23,up)));
    if(uDayCycle.x>0.){
        vec3 moonlight=mix(vec3(.072,.105,.168),vec3(.013,.026,.061),smoothstep(.035,.68,up));
        sky=mix(sky,moonlight+color*vec3(.029,.033,.045),uDayCycle.x);
    }
    if(uDayCycle.y>0.){
        vec2 horizon=vec2(sin(azimuth),-cos(azimuth));
        float towardSun=smoothstep(-.42,.96,dot(horizon,uDayCycle.zw));
        float low=1.-smoothstep(0.,.64,up);
        vec3 glow=mix(vec3(.91,.38,.28),vec3(.85,.51,.43),.5+.5*uDayCycle.z);
        vec3 dusk=mix(vec3(.27,.31,.47),glow,low*(.30+.70*towardSun));
        sky=mix(sky,dusk*(.76+color*.30),uDayCycle.y*(.24+.60*low));
    }
    gl_FragColor=vec4(sky,1.);
}
