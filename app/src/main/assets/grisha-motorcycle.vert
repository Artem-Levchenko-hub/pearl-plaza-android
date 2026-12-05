attribute vec3 aPos;
attribute vec4 aUv;        // signed normal, moving part
attribute vec4 aColor;     // painted shade, material
attribute vec4 aOrigin;    // x, ground, z, yaw
attribute vec4 aMovement;  // front wheel, rear wheel, lean, steering
attribute vec4 aFinish;    // paint RGB, 0 parked or 1 + rider jacket colour
attribute vec3 aSurface;   // terrain grade, chassis pitch, brake lamp
uniform mat4 uVP;
uniform vec4 uDay;
uniform vec3 uEye;
uniform float uSport;
uniform vec3 uBearing;    // bearing Y/Z and fork rake
uniform vec4 uWheels;     // front radius and axle Z, rear radius and axle Z
varying mediump vec4 vColor;
varying mediump vec2 vGround;
varying lowp float vShadow;

vec2 turn(vec2 at, float a) {
    float c = cos(a), s = sin(a);
    return vec2(at.x*c-at.y*s, at.x*s+at.y*c);
}

vec3 steering(vec3 at, float a) {
    at.yz = turn(at.yz, -uBearing.z);
    at.xz = turn(at.xz, a);
    at.yz = turn(at.yz, uBearing.z);
    return at;
}

void main() {
    vec3 p = aPos, n = aUv.xyz;
    float part = floor(127.*aUv.w + .5), material = floor(255.*aColor.a + .5);
    float riding = step(.5, aFinish.w);
    vGround = aPos.xz;
    vShadow = step(6.5, material);
    if (vShadow < .5) {
        if (part == 1. || part == 2.) {
            bool front = part == 1.;
            vec2 axle = front ? uWheels.xy : uWheels.zw;
            float spin = front ? aMovement.x : aMovement.y;
            p.yz = axle + turn(p.yz-axle, spin);
            n.yz = turn(n.yz, spin);
        }
        if (part == 1. || (part >= 3. && part <= 12.)) {
            vec3 pivot = vec3(0.,uBearing.xy);
            float weight = part <= 3. ? 1. : (part-4.)/8.;
            p = mix(p, pivot+steering(p-pivot,aMovement.w),weight);
            n = mix(n, steering(n,aMovement.w),weight);
        }
        if (part == 13.) {
            vec2 pivot = vec2(0.,-.036-.116*uSport);
            p.xz = pivot + turn(p.xz-pivot, .33*aMovement.w);
            n.xz = turn(n.xz, .33*aMovement.w);
        }
        if (part == 14. && riding > .5) {
            vec3 hinge = vec3(-.138,.302,.255);
            p -= hinge;
            p.yz = turn(p.yz, -1.32);
            p.x *= .43;
            p += hinge;
            n.yz = turn(n.yz, -1.32);
        }
        p.xy = turn(p.xy, aMovement.z);
        n.xy = turn(n.xy, aMovement.z);
        p.yz = turn(p.yz, aSurface.x + aSurface.y);
        n.yz = turn(n.yz, aSurface.x + aSurface.y);
    } else {
        p.yz = turn(p.yz, aSurface.x);
    }
    p.xz = turn(p.xz, aOrigin.w);
    n.xz = turn(n.xz, aOrigin.w);
    p += aOrigin.xyz;
    gl_Position = uVP*vec4(p,1.);

    vec3 tint = mix(vec3(1.),vec3(.31,.38,.54),uDay.x)
                * mix(vec3(1.),vec3(1.16,.92,.83),uDay.y);
    vec3 sun = normalize(vec3(uDay.z,.76+.28*abs(uDay.w),uDay.w));
    vec3 normal = normalize(n);
    float diffuse = max(0.,dot(normal,sun));
    vec3 surface = aColor.rgb;
    if (material == 1.) surface *= aFinish.rgb;
    if (material == 5.) {
        vec3 jacket = mix(vec3(.21,.29,.36),vec3(.52,.32,.22),clamp(aFinish.w-1.,0.,1.));
        surface *= jacket;
    }
    vec3 lit = surface*tint*(.64+.26*diffuse+.16*max(normal.y,0.));
    if (material == 1. || material == 2. || material == 6.) {
        vec3 eye = normalize(uEye-p);
        float reflectance = 1.-abs(dot(normal,eye));
        vec3 reflected = reflect(-eye,normal);
        vec3 reflectedSky = mix(vec3(.23,.25,.26),vec3(.68,.78,.84),.5+.5*reflected.y);
        float shine = pow(max(0.,dot(reflect(-sun,normal),eye)),18.);
        float gloss = material == 6. ? .38 : material == 2. ? .34 : .22;
        lit += tint * (reflectedSky * gloss*(.13+.51*reflectance*reflectance) + shine*gloss*.36);
    }
    if (material == 3.) lit = mix(lit,surface*1.13,riding*(.58+.40*uDay.x));
    if (material == 4.) {
        float brake = riding*aSurface.z;
        lit = mix(lit,surface*(1.12+.40*brake),max(brake,riding*(.42+.47*uDay.x)));
    }
    vec3 haze = mix(vec3(.71,.80,.82),vec3(.11,.15,.21),uDay.x);
    lit = mix(lit,haze,.50*smoothstep(57.,175.,gl_Position.w));
    vColor = vShadow > .5 ? vec4(.050,.057,.063,1.-.42*uDay.x) : vec4(lit,1.);
}
