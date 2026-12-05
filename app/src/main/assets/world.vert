attribute vec3 aPos;
attribute vec2 aUv;
attribute vec4 aColor;
uniform mat4 uVP;
uniform vec4 uActor;
uniform vec4 uGait;
uniform vec3 uPose;
uniform vec2 uBalance;
uniform vec2 uSoles;
// CPU-retargeted, world-contacted measured gait. All accesses are constant
// indices for OpenGL ES 2 / GLSL ES 1.00 (including old Android ANGLE drivers).
// 0/1 ankle xyz,pitch; 2 pelvis xyz,yaw; 3 chest lean,yaw,roll,movement;
// 4/5 upper arm,elbow flex,abduction,head counter-yaw/roll;
// 6 shoe yaw L/R,contact L/R (negative values bend the climb knees outward);
// 7 pelvic roll,head counter-pitch,spine displacement,fall guard.
uniform vec4 uSkeleton[8];
uniform float uShadow;
uniform mediump float uTime;
uniform vec3 uEye;
#ifndef ENVIRONMENT_PASS
uniform mediump vec2 uWetness;
uniform vec2 uWaterPose;
uniform float uBikeRig;
uniform vec2 uStoryScale;
// Local palm XYZ and blend, indexed left then right.
uniform vec4 uClimbHands[2];
#endif
varying mediump vec3 vReflect;
varying mediump vec3 vFoot;
varying mediump vec2 vUv;
varying mediump vec4 vTile;
varying lowp vec3 vColor;
varying mediump float vMat;
varying mediump float vFog;
#ifdef ENVIRONMENT_PASS
uniform highp vec3 uStageCutOrigin;
varying mediump vec3 vStagePoint;
#endif
#if defined(IMPACT_DEFORMATION) && defined(ENVIRONMENT_PASS) && defined(GL_FRAGMENT_PRECISION_HIGH)
#define WORLD_DENTS
uniform highp vec4 uDentContact[3]; // world x, y, z, severity (zero is inactive)
uniform highp vec4 uDentSurface[3]; // outward X/Z normal, radius, surface type
varying highp vec3 vDentPoint;

float finitePush(vec3 p,vec4 contact,vec4 surface){
    if(contact.w<=0.||surface.w!=2.||surface.z<=0.)return 0.;
    float radius=surface.z;
    vec3 q=(p-contact.xyz)/radius;
    float reach=max(0.,1.-dot(q.xz,q.xz));
    float flex=smoothstep(-.53,.25,q.y)*(1.-smoothstep(.63,1.25,q.y));
    return min(.14,.22*radius)*min(1.,contact.w)*reach*reach*flex;
}
#endif

vec2 rotate2(vec2 pt,float angle){
    float s=sin(angle),c=cos(angle);
    return vec2(c*pt.x-s*pt.y,s*pt.x+c*pt.y);
}

// Rigid segment rotation. Unlike independent yz bends this also puts both knees
// and ankles in the right frontal plane during a turn or asymmetric stair step.
vec3 boneRotate(vec3 point,vec3 restDirection,vec3 direction){
    vec3 from=normalize(restDirection),to=normalize(direction);
    float cosine=dot(from,to);
    vec3 axis=cross(from,to);
    if(cosine<-.985)return vec3(-point.x,-point.y,point.z);
    return point+cross(axis,point)+cross(axis,cross(axis,point))/max(.015,1.+cosine);
}

vec3 pelvisPoint(vec3 point){
    vec3 q=point-vec3(0.,.90,0.);
    q.xz=rotate2(q.xz,uSkeleton[2].w);
    q.xy=rotate2(q.xy,uSkeleton[7].x);
    return q+vec3(uSkeleton[2].x,.90+uSkeleton[2].y,uSkeleton[2].z);
}

vec3 pelvisNormal(vec3 normal){
    normal.xz=rotate2(normal.xz,uSkeleton[2].w);
    normal.xy=rotate2(normal.xy,uSkeleton[7].x);
    return normal;
}

#ifndef ENVIRONMENT_PASS
void bikeArm(float side,vec3 palm,vec3 shoulder,inout vec3 p,inout vec3 normal){
    vec3 shoulderRest=vec3(side*.180,1.465,0.);
    vec3 elbowRest=vec3(side*.247,1.105,-.002);
    vec3 palmRest=vec3(side*.253,.831,-.047);
    vec3 upper=elbowRest-shoulderRest,lower=palmRest-elbowRest;
    float upperLength=length(upper),lowerLength=length(lower);
    vec3 direction=normalize(palm-shoulder);
    float reach=clamp(length(palm-shoulder),.09,upperLength+lowerLength-.0001);
    float along=(upperLength*upperLength-lowerLength*lowerLength+reach*reach)/(2.*reach);
    vec3 pole=vec3(side*.40,-1.,.30);
    pole=normalize(pole-direction*dot(pole,direction));
    vec3 elbow=shoulder+direction*along+pole*sqrt(max(.00001,upperLength*upperLength-along*along));
    float forearm=1.-smoothstep(1.055,1.165,aPos.y);
    float seam=smoothstep(1.405,1.505,aPos.y);
    vec3 upperPoint=shoulder+boneRotate(aPos-shoulderRest,upper,elbow-shoulder);
    vec3 forePoint=palm+boneRotate(aPos-palmRest,lower,palm-elbow);
    vec3 restNormal=aColor.rgb*2.-1.;
    vec3 upperNormal=boneRotate(restNormal,upper,elbow-shoulder);
    vec3 foreNormal=boneRotate(restNormal,lower,palm-elbow);
    p=mix(mix(upperPoint,forePoint,forearm),p,seam);
    normal=mix(mix(upperNormal,foreNormal,forearm),normal,seam);
}
#endif

void main(){
    vec3 p=aPos;
    vec3 normal=aColor.rgb*2.-1.;
    float kind=floor(aColor.a*255.+.5);
    vReflect=vec3(0.,1.,0.);
    if(kind==1.||kind==2.||kind==7.||kind==31.||kind==23.||kind==24.||kind==37.||kind==38.||kind==52.)vReflect=uEye-p;
    if(kind==26.||kind==27.){
        float horizontal=sqrt(max(0.,1.-aUv.y*aUv.y));
        vec3 carNormal=vec3(cos(aUv.x)*horizontal,aUv.y,sin(aUv.x)*horizontal);
        vReflect=reflect(normalize(p-uEye),carNormal);
    }
    if(kind==4.||kind==11.||kind==12.||kind==15.||kind==21.||kind==22.||kind==39.){
        vReflect=reflect(p-uEye,normalize(normal));
    }
    #ifndef ENVIRONMENT_PASS
    if(kind>=40.){
        float side=(kind==41.||kind==45.)?1.:-1.;
        float rest=aPos.y;
        float guard=uSkeleton[7].w;
        if(kind==41.||kind==42.){
            vec4 foot=kind==41.?uSkeleton[0]:uSkeleton[1];
            float shoeYaw=kind==41.?uSkeleton[6].x:uSkeleton[6].y;
            vec3 hipRest=vec3(side*.098,.90,0.);
            vec3 kneeRest=vec3(side*.112,.50,-.005);
            vec3 ankleRest=vec3(side*.114,.108,.005);
            vec3 hip=pelvisPoint(hipRest);
            vec3 target=foot.xyz;
            vec3 delta=target-hip;
            float distance=clamp(length(delta),.10,.7919);
            vec3 direction=delta/max(.0001,length(delta));
            float upperLength=.400276,lowerLength=.392133;
            float along=(upperLength*upperLength-lowerLength*lowerLength+distance*distance)/(2.*distance);
            float opening=sqrt(max(.00001,upperLength*upperLength-along*along));
            vec3 pole=vec3(side*.055,0.,-1.);
            float kneeSweep=kind==41.?uSkeleton[6].z:uSkeleton[6].w;
            if(uBikeRig<.5&&kneeSweep<0.)
                pole=mix(pole,vec3(side,0.,-.045),-kneeSweep);
            pole.xz=rotate2(pole.xz,uSkeleton[2].w*.55);
            pole=normalize(pole-direction*dot(pole,direction));
            vec3 knee=hip+direction*along+pole*opening;
            float shinWeight=1.-smoothstep(.455,.545,rest);
            float shoeWeight=1.-smoothstep(.145,.215,rest);
            vec3 thigh=hip+boneRotate(aPos-hipRest,kneeRest-hipRest,knee-hip);
            vec3 shin=knee+boneRotate(aPos-kneeRest,ankleRest-kneeRest,target-knee);
            vec3 shoe=aPos-ankleRest;
            shoe.yz=rotate2(shoe.yz,foot.w);
            shoe.xz=rotate2(shoe.xz,shoeYaw);
            vec3 thighN=boneRotate(normal,kneeRest-hipRest,knee-hip);
            vec3 shinN=boneRotate(normal,ankleRest-kneeRest,target-knee);
            vec3 shoeN=normal;
            shoeN.yz=rotate2(shoeN.yz,foot.w);
            shoeN.xz=rotate2(shoeN.xz,shoeYaw);
            if(uBikeRig>.5){
                // The platforms stay level with the frame while the crank turns.
                shoe.xy=rotate2(shoe.xy,uSkeleton[6].z);
                shoe.yz=rotate2(shoe.yz,uSkeleton[6].w);
                shoeN.xy=rotate2(shoeN.xy,uSkeleton[6].z);
                shoeN.yz=rotate2(shoeN.yz,uSkeleton[6].w);
            }
            p=mix(mix(thigh,shin,shinWeight),shoe+target,shoeWeight);
            normal=mix(mix(thighN,shinN,shinWeight),shoeN,shoeWeight);
            float waistWeight=smoothstep(.84,.958,rest);
            p=mix(p,pelvisPoint(aPos),waistWeight);
            normal=mix(normal,pelvisNormal(aColor.rgb*2.-1.),waistWeight);
        }else{
            float chestWeight=smoothstep(.92,1.36,rest);
            bool armPart=kind==45.||kind==46.;
            if(armPart&&uBikeRig<.5){
                vec4 arm=kind==45.?uSkeleton[4]:uSkeleton[5];
                vec3 shoulder=vec3(side*.180,1.465,0.);
                vec3 elbowRest=vec3(side*.247,1.105,-.002);
                vec3 elbow=elbowRest-shoulder;
                elbow.yz=rotate2(elbow.yz,arm.x);
                elbow.xy=rotate2(elbow.xy,arm.z);
                elbow+=shoulder;
                vec3 upper=aPos-shoulder;
                upper.yz=rotate2(upper.yz,arm.x);
                upper.xy=rotate2(upper.xy,arm.z);
                upper+=shoulder;
                vec3 forearm=aPos-elbowRest;
                forearm.yz=rotate2(forearm.yz,arm.x+arm.y);
                forearm.xy=rotate2(forearm.xy,arm.z);
                forearm+=elbow;
                float forearmWeight=1.-smoothstep(1.055,1.165,rest);
                p=mix(upper,forearm,forearmWeight);
                vec3 upperN=normal,forearmN=normal;
                upperN.yz=rotate2(upperN.yz,arm.x);
                upperN.xy=rotate2(upperN.xy,arm.z);
                forearmN.yz=rotate2(forearmN.yz,arm.x+arm.y);
                forearmN.xy=rotate2(forearmN.xy,arm.z);
                normal=mix(upperN,forearmN,forearmWeight);
                float shoulderWeight=1.-smoothstep(1.405,1.505,rest);
                p=mix(aPos,p,shoulderWeight);
                normal=mix(aColor.rgb*2.-1.,normal,shoulderWeight);
            }
            // The entire shoulder and sleeve use the same chest transform.
            if(armPart)chestWeight=1.;
            float lean=uSkeleton[3].x*chestWeight;
            float yaw=mix(uSkeleton[2].w,uSkeleton[3].y,chestWeight);
            float roll=mix(uSkeleton[7].x,uSkeleton[3].z,chestWeight);
            // Work in chest-local space so the neck pivot follows all three
            // torso rotations. A continuous band also deforms the shirt collar
            // and hood where their geometry overlaps the neck.
            float neckWeight=(kind==40.)?smoothstep(1.505,1.63,rest):0.;
            vec3 neck=vec3(0.,1.59,0.);
            p-=neck;
            p.yz=rotate2(p.yz,uSkeleton[7].y*neckWeight);
            p.xz=rotate2(p.xz,uSkeleton[4].w*neckWeight);
            p.xy=rotate2(p.xy,uSkeleton[5].w*neckWeight);
            p+=neck;
            normal.yz=rotate2(normal.yz,uSkeleton[7].y*neckWeight);
            normal.xz=rotate2(normal.xz,uSkeleton[4].w*neckWeight);
            normal.xy=rotate2(normal.xy,uSkeleton[5].w*neckWeight);
            p-=vec3(0.,.90,0.);
            p.yz=rotate2(p.yz,lean);
            p.xz=rotate2(p.xz,yaw);
            p.xy=rotate2(p.xy,roll);
            p+=vec3(uSkeleton[2].x,.90+uSkeleton[2].y,uSkeleton[2].z);
            p.y+=chestWeight*uSkeleton[7].z;
            normal.yz=rotate2(normal.yz,lean);
            normal.xz=rotate2(normal.xz,yaw);
            normal.xy=rotate2(normal.xy,roll);
            if(armPart){
                vec4 hand=kind==45.?uClimbHands[0]:uClimbHands[1];
                if(uBikeRig>.5)hand=vec4(kind==45.?uSkeleton[4].xyz:uSkeleton[5].xyz,1.);
                if(hand.w>0.){
                    vec3 shoulder=vec3(side*.180,.565,0.);
                    shoulder.yz=rotate2(shoulder.yz,lean);
                    shoulder.xz=rotate2(shoulder.xz,yaw);
                    shoulder.xy=rotate2(shoulder.xy,roll);
                    shoulder+=vec3(uSkeleton[2].x,.90+uSkeleton[2].y+uSkeleton[7].z,uSkeleton[2].z);
                    vec3 ikPoint=p,ikNormal=normal;
                    bikeArm(side,hand.xyz,shoulder,ikPoint,ikNormal);
                    p=mix(p,ikPoint,hand.w);
                    normal=mix(normal,ikNormal,hand.w);
                }
            }
        }
        if(uBikeRig<.5){
            vec2 waterPivot=vec2(.90,0.);
            p.yz=rotate2(p.yz-waterPivot,uWaterPose.x)+waterPivot;
            normal.yz=rotate2(normal.yz,uWaterPose.x);
            p.y+=uWaterPose.y;
        }
        // Existing contact-driven fall and recovery rotate the solved body.
        p.yz=rotate2(p.yz,uPose.x);
        normal.yz=rotate2(normal.yz,uPose.x);
        p*=vec3(uStoryScale.x,uStoryScale.y,uStoryScale.x);
        p.y+=max(0.,.13*sin(uPose.x)-.10)+.065*sin(uPose.x)*(1.-guard)+uActor.w;
        p.xz=rotate2(p.xz,uActor.z)+uActor.xy;
        normal.xz=rotate2(normal.xz,uActor.z);
        if(uShadow>.5){
            float height=clamp((p.y-uActor.w+.4)/3.,0.,1.);
            gl_Position=vec4((p.xz-uActor.xy+vec2(.59,-.41)*(p.y-uActor.w))/2.5,1.-2.*height,1.);
            vMat=32.;vColor=vec3(1.,height,0.);
            vFoot=vec3(0.);vFog=0.;vUv=vec2(0.);vTile=vec4(0.);vReflect=vec3(0.,1.,0.);
            return;
        }
    }
    #endif
    if(kind==25.){
        float tip=1.-clamp((aUv.y-.501)/.498,0.,1.);
        p.x+=.018*tip*sin(uTime*1.13+p.x*1.62+p.z*.91);
    }
    #ifdef WORLD_DENTS
    vDentPoint=p;
    // Small finite props made from solid-colour pieces can flex locally.
    // Keep large facade faces and their door, window and ground joins fixed.
    if(kind==0.&&(uDentSurface[0].w==2.||uDentSurface[1].w==2.||uDentSurface[2].w==2.)){
        float a=finitePush(p,uDentContact[0],uDentSurface[0]);
        float b=finitePush(p,uDentContact[1],uDentSurface[1]);
        float c=finitePush(p,uDentContact[2],uDentSurface[2]);
        vec2 displacement=a*uDentSurface[0].xy+b*uDentSurface[1].xy+c*uDentSurface[2].xy;
        p.xz-=displacement*min(1.,.14/max(a+b+c,.0001));
        p.y-=.09*min(.14,a+b+c);
    }
    #endif
    #ifdef ENVIRONMENT_PASS
    vStagePoint=p-uStageCutOrigin;
    #endif
    gl_Position=uVP*vec4(p,1.);
    if(kind==37.)gl_Position.z-=.000002*gl_Position.w;
    vFog=smoothstep(65.,290.,gl_Position.w)*.60;
    // Wrap the local origin in groups of eight cells. This is an integer
    // number of repeats for paving (8), grass (12) and asphalt (10).
    // Moving over a cell boundary must not move the photographed grain.
    vTile=vec4(p.xz/2.56-8.*floor(uActor.xy/20.48+.5),
               (p.xz-vec2(-340.,170.))/vec2(560.,480.));
    #ifdef ENVIRONMENT_PASS
    // Use local metres for floor contacts before mediump interpolation.
    if(kind==52.)
        vTile.xyz=vec3(p.xz-vec2(-48.075,441.6),p.y);
    else if(kind==50.)
        vTile.xyz=vec3((p.xz-vec2(-170.,366.))/vec2(230.,110.),p.y);
    #else
    if(kind>=40.)vTile.x=uActor.w;
    #endif
    if(kind==26.||kind==27.){
        // Reflection and incident direction give the incidence cosine
        // without storing another normal in the mesh.
        vTile.z=sqrt(clamp(.5-.5*dot(normalize(p-uEye),vReflect),0.,1.));
    }
    vUv=kind==31.?(p.xz-vec2(-340.,170.))/vec2(560.,480.):aUv;
    vColor=aColor.rgb;
    #ifndef ENVIRONMENT_PASS
    if(kind>=40.){
        vec3 n=normalize(normal);
        vec3 light=vec3(-.481,.816,.317);
        float key=max(0.,dot(n,light));
        vColor=vec3(.90,.93,.97)+key*vec3(.22,.17,.095);
        // Material 53 is the chest pocket and miniature, with baked palette RGB.
        if(kind==53.){
            vColor*=vec3(floor(aUv.x/256.)/255.,mod(aUv.x,256.)/255.,aUv.y);
            vUv=vec2(0.);
        }
        bool head=kind==40.&&aUv.x>.5;
        if(head){
            float sky=.5+.5*n.y;
            float fill=max(0.,dot(n,vec3(.34,.44,-.831)));
            vColor=vec3(.73,.75,.77)+sky*vec3(.12,.13,.15)
                   +fill*vec3(.112,.111,.105)+key*vec3(.25,.20,.14);
        }
        bool wet=max(uWetness.x,uWetness.y)>0.;
        if(head||wet){
            float gloss=max(0.,dot(n,normalize(normalize(uEye-p)+light)));
            float gloss2=gloss*gloss;
            float gloss4=gloss2*gloss2;
            if(head)vReflect.x=gloss4*gloss4*gloss4;
            // Interpolate two specular widths on the skinned mesh. The UV
            // material masks stay per-fragment to preserve the hairline.
            if(wet){
                float gloss8=gloss4*gloss4;
                vReflect.y=gloss8*(.42+.58*key);
                vReflect.z=gloss8*gloss8;
            }
        }
    }
    #endif
    vMat=kind;
    vFoot=vec3(p.xz-uActor.xy,p.y-uActor.w);
}
