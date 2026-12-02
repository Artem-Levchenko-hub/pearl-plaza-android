precision mediump float;
varying mediump vec4 vColor;
varying mediump vec2 vGround;
varying lowp float vShadow;

void main() {
    if (vShadow > .5) {
        float frame = 1.-smoothstep(.20,1.,length(vGround/vec2(.60,1.17)));
        float front = 1.-smoothstep(.17,1.,length((vGround-vec2(0.,-.73))/vec2(.16,.24)));
        float rear = 1.-smoothstep(.17,1.,length((vGround-vec2(0.,.71))/vec2(.16,.24)));
        gl_FragColor = vec4(vColor.rgb,vColor.a*(.19*frame+.31*max(front,rear)));
    } else gl_FragColor = vColor;
}
