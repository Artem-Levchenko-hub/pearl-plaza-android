attribute vec3 aPos;
attribute vec4 aUv;  // signed normal xyz, moving part / 127
attribute vec4 aColor;
uniform mat4 uVP;
uniform vec4 uBody;  // x, ground, z, heading
uniform vec4 uMotion; // wheel rotation, steering, crank rotation, roll
uniform vec4 uWheel;  // front and rear axle Z, radius, half track
uniform vec4 uWheelGround; // ground relative to the chassis at front-left, front-right, rear-left, rear-right
uniform vec4 uSurface; // longitudinal grade, crossfall, chassis pitch, airborne
uniform vec4 uBikeSteering; // bearing Y/Z, rake from vertical, bicycle flag
uniform vec3 uEye;
uniform vec4 uPaint;
uniform float uCabinHeight;
uniform vec4 uBodyDent;  // chassis-local strike position and strength
uniform vec2 uBodyDentNormal;
varying lowp vec4 vPaint;
vec2 rot(vec2 v,float a){
    float c=cos(a),s=sin(a);
    return vec2(c*v.x-s*v.y,s*v.x+c*v.y);
}
vec3 steerBike(vec3 v){
    v.yz=rot(v.yz,-uBikeSteering.z);
    v.xz=rot(v.xz,uMotion.y);
    v.yz=rot(v.yz,uBikeSteering.z);
    return v;
}
void main(){
    vec3 p=aPos,n=aUv.xyz;
    float code=floor(aUv.w*127.+.5);
    float painted=step(8.,code);
    float part=mod(code,8.);
    if(part>0.5 && part<3.5){
        bool front=part>1.5;
        vec3 hub=vec3(sign(p.x)*uWheel.w,uWheel.z,front?uWheel.x:uWheel.y);
        p-=hub;
        if(part<2.5){p.yz=rot(p.yz,uMotion.x);n.yz=rot(n.yz,uMotion.x);}
        if(front&&uBikeSteering.w<.5){p.xz=rot(p.xz,uMotion.y);n.xz=rot(n.xz,uMotion.y);}
        p+=hub;
        if(front&&uBikeSteering.w>.5){
            vec3 bearing=vec3(0.,uBikeSteering.xy);
            p=bearing+steerBike(p-bearing);
            n=steerBike(n);
        }
    }else if(part>5.5){
        // A flat pedal rotates on its spindle. Only its centre follows the crank.
        vec2 throwOffset=vec2(part<6.5?.16:-.16,0.);
        p.yz+=rot(throwOffset,-uMotion.z)-throwOffset;
    }else if(part>4.5){
        vec3 pivot=vec3(-.37,1.018+uCabinHeight,-.54);
        p-=pivot;
        p.yz=rot(p.yz,.487);n.yz=rot(n.yz,.487);
        p.xy=rot(p.xy,-uMotion.y*3.4);n.xy=rot(n.xy,-uMotion.y*3.4);
        p.yz=rot(p.yz,-.487);n.yz=rot(n.yz,-.487);p+=pivot;
    }else if(part>3.5){
        vec2 crank=vec2(.325,-.09);
        p.yz=rot(p.yz-crank,-uMotion.z)+crank;
        n.yz=rot(n.yz,-uMotion.z);
    }
    bool car=uWheel.w>0.;
    float dent=0.;
    if(car && part<.5 && uBodyDent.w>0.){
        vec3 delta=p-uBodyDent.xyz;
        float distance=length(vec3(delta.x,delta.y*1.37,delta.z));
        dent=(1.-smoothstep(.11,.83,distance))*uBodyDent.w;
        p.xz+=uBodyDentNormal*dent*.12;
        n=normalize(n+delta*dent*.9);
    }
    bool airborne=uSurface.w>.5;
    if(airborne || ((aColor.a>.90 || aColor.b>.45) && (!car || part<.5 || part>4.5))){
        float pivot=car?.42:0.;
        p.y-=pivot;
        p.xy=rot(p.xy,uMotion.w);n.xy=rot(n.xy,uMotion.w);
        p.yz=rot(p.yz,uSurface.z);n.yz=rot(n.yz,uSurface.z);
        p.y+=pivot;
    }
    p.xy=rot(p.xy,uSurface.y);n.xy=rot(n.xy,uSurface.y);
    p.yz=rot(p.yz,uSurface.x);n.yz=rot(n.yz,uSurface.x);
    if(car && !airborne && part>.5 && part<2.5){
        bool front=part>1.5,left=aPos.x<0.;
        float ground=front?(left?uWheelGround.x:uWheelGround.y):(left?uWheelGround.z:uWheelGround.w);
        float axle=front?uWheel.x:uWheel.y;
        float hubX=left?-uWheel.w:uWheel.w;
        float chassisAtWheel=hubX*sin(uSurface.y)*cos(uSurface.x)-axle*sin(uSurface.x);
        p.y+=ground-chassisAtWheel;
    }
    p.xz=rot(p.xz,uBody.w);n.xz=rot(n.xz,uBody.w);
    gl_Position=uVP*vec4(p+uBody.xyz,1.);
    float light=.82+.12*abs(n.y)+.13*dot(n,vec3(-.48,.816,.317));
    vec3 lit=mix(aColor.rgb,uPaint.rgb,painted*uPaint.a)*light*(1.-.28*dent);
    if(car && (aColor.a<.6 && aColor.b>.45 || painted>.5)){
        vec3 eye=normalize(uEye-(p+uBody.xyz));
        float grazing=1.-abs(dot(normalize(n),eye));
        float sky=clamp(.5+.5*reflect(-eye,normalize(n)).y,0.,1.);
        lit=mix(lit,vec3(.66,.74,.78)*(.70+.30*sky),.08+.23*grazing*grazing);
    }
    vPaint=vec4(mix(lit,vec3(.71,.77,.78),smoothstep(65.,205.,gl_Position.w)*.50),aColor.a);
}
