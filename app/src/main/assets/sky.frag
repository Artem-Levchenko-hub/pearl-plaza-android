precision mediump float;
varying mediump vec2 pos;
uniform vec3 aim;
uniform sampler2D clouds;
void main(){
    vec3 ray=normalize(vec3(pos.x*aim.z*.53171,pos.y*.53171,1.));
    float up=ray.y*cos(aim.y)-ray.z*sin(aim.y);
    float forward=ray.z*cos(aim.y)+ray.y*sin(aim.y);
    float azimuth=atan(ray.x,forward)+aim.x;
    float elevation=asin(clamp(up,-1.,1.));
    vec2 uv=vec2(.44+azimuth*.159155,min(.496,.5-elevation*.31831));
    vec3 color=texture2D(clouds,uv).rgb;
    gl_FragColor=vec4(mix(color,vec3(.74,.80,.82),.29*(1.-smoothstep(0.,.23,up))),1.);
}
