attribute vec3 aPos;
attribute vec2 aUv;
attribute vec4 aColor;
uniform mat4 uVP;
uniform vec4 uActor;
uniform vec4 uGait;
uniform vec3 uPose;
uniform vec2 uBalance;
uniform vec2 uSoles;
uniform float uShadow;
uniform vec3 uEye;
varying mediump vec3 vReflect;
varying mediump vec3 vFoot;
varying mediump vec2 vUv;
varying mediump vec2 vTile;
varying lowp vec3 vColor;
varying mediump float vMat;
varying mediump float vFog;
vec2 rotate2(vec2 pt,float a) {
    float s=sin(a),c=cos(a);
    return vec2(c*pt.x-s*pt.y,s*pt.x+c*pt.y);
}
// A leg cycle contains a linear, planted stance and a lifted return. The
// horizontal Hermite tangents agree at toe-off/heel-strike, avoiding a foot snap.
// uGait is phase, stride amplitude, walk/run blend, airborne.
vec4 footPose(float cycle,float stride,float run){
    float duty=mix(.62,.31,run);
    float reach=(.40+.12*run)*stride;
    float z,pitch,lift,contact;
    if(cycle<duty){
        float t=cycle/duty;
        z=mix(-reach,reach,t);
        pitch=.16*(1.-smoothstep(0.,.20,t))-.55*smoothstep(.72,1.,t);
        lift=0.;contact=1.;
    }else{
        float t=(cycle-duty)/(1.-duty);
        float h=t*t*(3.-2.*t);
        float tangent=2.*reach*(1.-duty)/duty;
        z=reach*(1.-2.*h)+tangent*(2.*t*t*t-3.*t*t+t);
        pitch=mix(-.55,.16,h);
        lift=(.075+.21*run)*pow(max(0.,sin(3.141593*t)),1.35);
        contact=0.;
    }
    pitch*=stride;
    // Rotate the sole about the ankle, then put its lowest corner on the floor.
    // All sole vertices share this rigid transform; no vertex is floor-clamped.
    float sole=.006+.102*cos(pitch)+max(.054*sin(pitch),-.168*sin(pitch));
    return vec4(sole+lift,z+.005,pitch,contact);
}
void main(){
    vec3 p=aPos;
    vec3 normal=aColor.rgb*2.-1.;
    float kind=floor(aColor.a*255.+.5);
    vReflect=vec3(0.,1.,0.);
    if(kind==4. || kind==11. || kind==12. || kind==15.){
        vReflect=reflect(p-uEye,normalize(normal));
    }
    if(kind>=40.){
        float side=(kind==41.||kind==45.)?1.:-1.;
        float run=clamp(uGait.z,0.,1.);
        float air=clamp(uGait.w,0.,1.);
        float guard=smoothstep(.12,1.10,uPose.x);
        float stride=clamp(uGait.y,0.,1.)*(1.-air)*(1.-guard);
        float compression=clamp(uPose.y-.48*air-.13*uPose.x,0.,1.);
        float cycle=fract(uGait.x/6.283185);
        vec4 left=footPose(cycle,stride,run);
        vec4 right=footPose(fract(cycle+.5),stride,run);
        left.x+=uSoles.x;
        right.x+=uSoles.y;
        float stepCycle=fract(cycle*2.);
        float stance=mix(.62,.31,run)*2.;
        float runDrop;
        if(stepCycle<stance){
            float t=stepCycle/stance;
            runDrop=mix(.185,.13,t)+.045*sin(3.141593*t);
        }else{
            float t=(stepCycle-stance)/(1.-stance);
            runDrop=mix(.13,.185,t)-.21*sin(3.141593*t);
        }
        float bodyY=-mix(.055+.045*cos(uGait.x*2.),runDrop,run)*stride;
        bodyY-=.12*compression+.05*guard+.035*air;
        // A support leg can straighten but never stretch. Move the whole pelvis
        // down to fit the planted ankle; the other leg retains its own IK target.
        float supportL=left.x+sqrt(max(.627264-left.y*left.y,.015))-.90;
        float supportR=right.x+sqrt(max(.627264-right.y*right.y,.015))-.90;
        bodyY=min(bodyY,mix(bodyY,supportL,left.w));
        bodyY=min(bodyY,mix(bodyY,supportR,right.w));
        float bodyX=.027*stride*cos(uGait.x-3.141593*mix(.62,.31,run));
        float lean=-stride*(.025+.14*run)-.12*compression-.10*guard-.035*air;
        float twist=.035*stride*sin(uGait.x);
        float roll=.016*stride*cos(uGait.x);
        float balance=(1.-air)*(1.-guard);
        // Positive heading turns toward local +x: lean into that turn. Positive
        // longitudinal acceleration leans forward, braking brings the chest back.
        lean-=.055*clamp(uBalance.y,-1.,1.)*balance;
        roll-=.075*clamp(uBalance.x,-1.,1.)*balance;
        float rest=p.y;
        if(kind==41.||kind==42.){
            vec4 foot=kind==41.?left:right;
            foot.xy=mix(foot.xy,vec2(.30+.055*side*cos(uGait.x),-.18+.085*side),air);
            foot.xy=mix(foot.xy,vec2(.235+.035*side,-.25+.045*side),guard);
            foot.z=mix(foot.z,.12,air);
            foot.z=mix(foot.z,.28,guard);
            vec2 hipRest=vec2(.90,0.),kneeRest=vec2(.50,-.005),ankleRest=vec2(.108,.005);
            vec2 hip=hipRest+vec2(bodyY,0.);
            vec2 target=foot.xy;
            vec2 delta=target-hip;
            // During running flight the ankle folds toward the hip rather than
            // stretching the leg to chase an unreachable swing trajectory.
            target=hip+delta*min(1.,.7918/max(.001,length(delta)));
            delta=target-hip;
            float distance=clamp(length(delta),.08,.7918);
            float upperLength=.400031,lowerLength=.392128;
            float direction=atan(-delta.y,-delta.x);
            float opening=acos(clamp((upperLength*upperLength+distance*distance-lowerLength*lowerLength)/(2.*upperLength*distance),-1.,1.));
            float upper=direction+opening-.012499;
            vec2 knee=hip+rotate2(kneeRest-hipRest,upper);
            vec2 lowerDelta=target-knee;
            float lower=atan(-lowerDelta.y,-lowerDelta.x)+.025505;
            float lowerWeight=1.-smoothstep(.435,.565,rest);
            float footWeight=1.-smoothstep(.14,.235,rest);
            vec2 thigh=hip+rotate2(p.yz-hipRest,upper);
            vec2 shin=knee+rotate2(p.yz-kneeRest,lower);
            vec2 shoe=target+rotate2(p.yz-ankleRest,foot.z);
            p.yz=mix(mix(thigh,shin,lowerWeight),shoe,footWeight);
            normal.yz=mix(mix(rotate2(normal.yz,upper),rotate2(normal.yz,lower),lowerWeight),rotate2(normal.yz,foot.z),footWeight);
            p.x+=bodyX*smoothstep(.16,.88,rest);
            // The top of the trousers follows the pelvis under the hoodie.
            float seam=smoothstep(.84,.97,rest);
            vec2 waist=vec2(.90+bodyY,0.)+rotate2(aPos.yz-hipRest,lean);
            p.yz=mix(p.yz,waist,seam);
        }else{
            if(kind==45.||kind==46.){
                float upper=-cos(uGait.x)*side*stride*(.30+.32*run)-.025*stride;
                float flex=.16*stride+.88*run*stride+.55*air+.45*compression;
                upper+=.12*side*uBalance.x*balance;
                flex+=(.22*abs(uBalance.x)+.25*max(0.,-uBalance.y))*balance;
                upper=mix(upper,.45,guard);
                flex=mix(flex,2.30,guard);
                vec2 shoulder=vec2(1.455,0.),elbowRest=vec2(1.18,.005);
                vec2 elbow=shoulder+rotate2(elbowRest-shoulder,upper);
                float lowerWeight=1.-smoothstep(1.105,1.255,rest);
                p.yz=mix(shoulder+rotate2(p.yz-shoulder,upper),elbow+rotate2(p.yz-elbowRest,upper+flex),lowerWeight);
                normal.yz=mix(rotate2(normal.yz,upper),rotate2(normal.yz,upper+flex),lowerWeight);
                p.x-=side*.12*guard*(1.-smoothstep(.94,1.45,rest));
                p.x+=side*.07*max(0.,-side*uBalance.x)*balance*(1.-smoothstep(.94,1.45,rest));
            }
            p.yz=vec2(.90,0.)+rotate2(p.yz-vec2(.90,0.),lean);
            normal.yz=rotate2(normal.yz,lean);
            p.xz=rotate2(p.xz,twist);
            normal.xz=rotate2(normal.xz,twist);
            p.xy=vec2(0.,.90)+rotate2(p.xy-vec2(0.,.90),roll);
            normal.xy=rotate2(normal.xy,roll);
            p.x+=bodyX;p.y+=bodyY;
        }
        p.yz=rotate2(p.yz,uPose.x);
        normal.yz=rotate2(normal.yz,uPose.x);
        p.y+=max(0.,.13*sin(uPose.x)-.10)+.065*sin(uPose.x)*(1.-guard)+uActor.w;
        p.xz=rotate2(p.xz,uActor.z)+uActor.xy;
        normal.xz=rotate2(normal.xz,uActor.z);
        if(uShadow>.5){
            p.xz+=vec2(.59,-.41)*max(0.,p.y-uPose.z);
            p.y=uPose.z+.015;
            kind=31.;
        }
    }
    gl_Position=uVP*vec4(p,1.);
    vFog=smoothstep(65.,290.,gl_Position.w)*.60;
    vTile=(p.xz-uActor.xy)/2.56+fract(uActor.xy/2.56);
    vUv=kind==31.?(p.xz-vec2(-340.,170.))/vec2(560.,480.):aUv;
    vColor=aColor.rgb;
    if(kind>=40.){
        vec3 n=normalize(normal);
        float key=max(0.,dot(n,vec3(-.481,.816,.317)));
        vColor=vec3(.90,.93,.97)+key*vec3(.22,.17,.095);
    }
    vMat=kind;
    vFoot=vec3(p.xz-uActor.xy,max(0.,uActor.w-uPose.z));
}
