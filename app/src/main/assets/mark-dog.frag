
precision mediump float;
uniform sampler2D uDogAtlas;
uniform vec3 uSun, uEye, uLight;
varying highp vec3 vPosition, vNormal;
varying mediump vec2 vUv;
varying lowp vec4 vColor;
void main(){
    vec3 n=normalize(vNormal), l=normalize(uSun), v=normalize(uEye-vPosition);
    vec3 albedo=mix(vColor.rgb,texture2D(uDogAtlas,vUv).rgb,vColor.a);
    float light=.57+.36*max(dot(n,l),0.)+.14*max(n.y,0.);
    float spec=.027*pow(max(dot(n,normalize(l+v)),0.),22.);
    gl_FragColor=vec4((albedo*light+spec)*uLight,1.);
}