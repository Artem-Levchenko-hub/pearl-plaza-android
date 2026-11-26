attribute vec3 aPos;
attribute vec4 aNormal;
attribute vec4 aColor;
uniform mat4 uVP;
uniform mat4 uModel;
uniform vec3 uEye;
varying lowp vec3 vPaint;
varying mediump vec4 vSurface;

void main(){
    vec3 p=(uModel*vec4(aPos,1.)).xyz;
    vec3 n=normalize(mat3(uModel)*aNormal.xyz);
    vec3 sun=vec3(-.481,.816,.317);
    float key=max(0.,dot(n,sun));
    float sky=.5+.5*n.y;
    vec3 halfVector=normalize(normalize(uEye-p)+sun);
    float pad=step(.3,aNormal.w)*(1.-step(.75,aNormal.w));
    float gloss=pow(max(0.,dot(n,halfVector)),27.)*mix(.20,.025,pad);
    vPaint=aColor.rgb*(vec3(.65,.69,.74)+.055*sky+key*vec3(.32,.29,.23))
        +gloss*vec3(.88,.92,.95);
    gl_Position=uVP*vec4(p,1.);
    vSurface=vec4(aPos.xz,pad,gl_Position.w);
}
