
attribute vec3 aPos, aNormal;
attribute vec2 aUv;
attribute vec4 aJoints, aColor, aWeights;
uniform mat4 uVP;
uniform vec4 uBones[MARK_BONE_ROWS];
uniform vec3 uAt;
uniform vec2 uYaw;
uniform float uScale;
varying highp vec3 vPosition, vNormal;
varying mediump vec2 vUv;
varying lowp vec4 vColor;
vec4 row(ivec4 i, int r){
    return aWeights.x*uBones[i.x+r] + aWeights.y*uBones[i.y+r]
         + aWeights.z*uBones[i.z+r] + aWeights.w*uBones[i.w+r];
}
void main(){
    ivec4 i=3*ivec4(aJoints);
    vec4 p=vec4(aPos,1.);
    vec4 a=row(i,0), b=row(i,1), c=row(i,2);
    vec3 q=vec3(dot(a,p),dot(b,p),dot(c,p));
    vec3 n=vec3(dot(a.xyz,aNormal),dot(b.xyz,aNormal),dot(c.xyz,aNormal));
    vPosition=uAt+uScale*vec3(uYaw.x*q.x-uYaw.y*q.z,q.y,uYaw.y*q.x+uYaw.x*q.z);
    vNormal=vec3(uYaw.x*n.x-uYaw.y*n.z,n.y,uYaw.y*n.x+uYaw.x*n.z);
    vUv=aUv;
    vColor=aColor;
    gl_Position=uVP*vec4(vPosition,1.);
}
