precision mediump float;

varying mediump vec2 vPane;
uniform vec3 uEye;
uniform float uPhase, uNight;

const float PI = 3.141593;
const float ROOM_HALF_WIDTH = 1.52;
const float CEILING = .91;
const float FLOOR = 1.09;
const float BACK_WALL = 2.25;
const vec3 BALL = vec3(.025, .34, .61);
const float BALL_RADIUS = .228;

float spot(vec2 p, vec2 center, float radius) {
    return 1. - smoothstep(0., radius, length(p - center));
}

vec3 roomLight(vec3 hit) {
    // The walls catch pools of steady ambient light and smaller moving reflections.
    vec2 p = hit.xy + vec2(.12, .07) * (hit.z - BACK_WALL);
    vec2 sweep = vec2(sin(uPhase * 2.), cos(uPhase * 2.));
    vec3 color = vec3(.30, .125, .199);
    color += vec3(.60, .31, .14) * spot(p, vec2(-.36, .56), 1.28);
    color += vec3(.12, .28, .37) * spot(p, vec2(.88, .14), 1.07);
    color += vec3(.32, .07, .22) * spot(p, vec2(-.84, -.35), .91);
    color += vec3(.84, .42, .11) * spot(p, vec2(-.70, .46) + sweep * .14, .14);
    color += vec3(.12, .65, .91) * spot(p, vec2(.83, .39) - sweep.yx * .20, .15);
    color += vec3(.83, .21, .39) * spot(p, vec2(.39, -.26) + sweep * .21, .13);
    color += vec3(.60, .25, .69) * spot(p, vec2(-1.06, -.23) - sweep.yx * .13, .12);
    color += vec3(.86, .56, .19) * spot(p, vec2(.74, -.73) + sweep * .16, .15);
    color += vec3(.17, .51, .66) * spot(p, vec2(-.44, -.60) - sweep * .17, .11);
    color += vec3(.72, .28, .45) * spot(p, vec2(.30, .58) + sweep.yx * .13, .11);
    return color;
}

vec3 room(vec3 origin, vec3 ray, float depth) {
    vec3 hit = origin + ray * depth;
    vec3 color = roomLight(hit);
    if (hit.y > CEILING - .003) {
        float cove = 1. - smoothstep(0., .22, BACK_WALL - hit.z);
        return color * .59 + vec3(.61, .28, .10) * cove;
    }
    if (hit.y < .003 - FLOOR) {
        float bands = .79 + .21 * smoothstep(.0, .08, fract(hit.z * 2.2));
        return color * bands * .72;
    }
    if (abs(hit.x) > ROOM_HALF_WIDTH - .003) return color * .72;

    float cornice = smoothstep(.016, .025, abs(hit.y - .76));
    float panel = smoothstep(0., .07, fract((.17 + hit.x) * 1.8));
    color *= (.70 + .30 * cornice) * (.92 + .08 * panel);
    color += vec3(.55, .31, .15) * spot(hit.xy, vec2(-.87, .73), .085);
    color += vec3(.13, .52, .58) * spot(hit.xy, vec2(.96, .73), .081);
    return color;
}

float limb(vec2 p, vec2 a, vec2 b, float width) {
    vec2 axis = b - a;
    return length(p - a - axis * clamp(dot(p - a, axis) / dot(axis, axis), 0., 1.)) - width;
}

vec3 dancer(vec3 color, vec2 p, float rhythm, float direction, float pixel, vec3 rim) {
    p -= vec2(.071 * sin(rhythm), .031 * sin(rhythm * 2.));
    p.x *= direction;
    vec2 head = vec2(.018, -.13);
    float body = length((p - head) * vec2(1., .84)) - .094;
    body = min(body, limb(p, head, vec2(.008, -.37), .050));
    body = min(body, length((p - vec2(.002, -.54)) * vec2(1., .49)) - .146);
    vec2 leftFoot = vec2(-.115 - .06 * cos(rhythm), -1.10);
    vec2 rightFoot = vec2(.139 + .044 * sin(rhythm), -1.10);
    body = min(body, limb(p, vec2(-.047, -.74), leftFoot, .068));
    body = min(body, limb(p, vec2(.053, -.74), rightFoot, .057));

    // A raised hand and a bent elbow give the silhouettes different dance poses.
    vec2 raisedElbow = vec2(.25, -.24 + .07 * sin(rhythm));
    vec2 raisedHand = raisedElbow + vec2(.077 + .063 * cos(rhythm), .27);
    body = min(body, limb(p, vec2(.097, -.347), raisedElbow, .041));
    body = min(body, limb(p, raisedElbow, raisedHand, .031));
    body = min(body, length(p - raisedHand) - .040);
    vec2 downElbow = vec2(-.24, -.49 - .055 * cos(rhythm));
    vec2 downHand = downElbow + vec2(-.12, .11 + .09 * cos(rhythm));
    body = min(body, limb(p, vec2(-.098, -.355), downElbow, .044));
    body = min(body, limb(p, downElbow, downHand, .033));

    float outline = 1. - smoothstep(-pixel, pixel, body);
    float edgeLight = smoothstep(-.035, .009, body) * .63;
    return mix(color, vec3(.081, .047, .106) + rim * edgeLight, outline);
}

vec3 mirrorTile(vec3 normal, vec3 ray, float pixel) {
    // Quantized latitude and longitude give each rotating mirror its own normal.
    vec2 grid = vec2((atan(normal.x, -normal.z) + uPhase) * (9. / PI),
                     (asin(clamp(normal.y, -.999, .999)) + .5 * PI) * (10. / PI));
    vec2 tile = floor(grid), fraction = fract(grid);
    float yaw = (tile.x + .5) * (PI / 9.) - uPhase;
    float latitude = (tile.y + .5) * (PI / 10.) - .5 * PI;
    vec3 facet = vec3(sin(yaw) * cos(latitude), sin(latitude), -cos(yaw) * cos(latitude));
    vec3 reflected = reflect(normalize(ray), facet);
    float amber = smoothstep(.43, .97, dot(reflected, vec3(-.74, .52, -.42)));
    float cyan = smoothstep(.47, .98, dot(reflected, vec3(.72, -.31, -.62)));
    float white = smoothstep(.68, .995, dot(reflected, vec3(-.19, .30, -.935)));
    float variation = fract(mod(tile.x, 18.) * .618 + tile.y * .392);
    float brightness = .33 + .27 * variation + .28 * max(0., dot(facet, vec3(-.31, .55, -.77)));
    vec3 mirror = vec3(.66, .77, 1.) * brightness;
    mirror += amber * vec3(.62, .33, .15) + cyan * vec3(.11, .45, .49) + white * vec3(.48, .46, .38);

    vec2 edge = min(fraction, 1. - fraction);
    float joint = smoothstep(.024, .13, min(edge.x, edge.y));
    joint = mix(joint, .84, smoothstep(.009, .030, pixel));
    return mix(vec3(.16, .15, .24), mirror, .37 + .63 * joint);
}

float sparkle(vec2 p, float width) {
    vec2 q = abs(vec2(.866 * p.x + .50 * p.y, .866 * p.y - .50 * p.x));
    float arms = min(q.x + 4.5 * q.y, q.y + 4.5 * q.x);
    return 1. - smoothstep(0., width, arms);
}

vec3 mirrorBall(vec3 color, vec3 origin, vec3 ray, float roomDepth, float pixel) {
    if (roomDepth < BALL.z) return color;
    vec3 plane = origin + ray * BALL.z - BALL;
    float cable = (1. - smoothstep(.009, .013 + pixel, abs(plane.x)))
            * step(BALL.y + BALL_RADIUS - .035, plane.y + BALL.y)
            * step(plane.y + BALL.y, CEILING);
    color = mix(color, vec3(.71, .60, .57), cable * .91);
    float cap = spot(vec2(plane.x, (plane.y + BALL.y - CEILING + .007) * 2.4), vec2(0.), .052);
    color = mix(color, vec3(.21, .16, .22), cap * .94);

    float rayLengthSquared = dot(ray, ray);
    float ballDepth = dot(BALL - origin, ray) / rayLengthSquared;
    vec3 nearest = origin + ray * ballDepth - BALL;
    float radius = length(nearest);
    float halo = 1. - smoothstep(BALL_RADIUS, BALL_RADIUS + .16, radius);
    color += halo * vec3(.16, .085, .11);
    float coverage = 1. - smoothstep(BALL_RADIUS - pixel, BALL_RADIUS + pixel, radius);
    if (coverage > 0.) {
        float surface = sqrt(max(0., (BALL_RADIUS * BALL_RADIUS - radius * radius) / rayLengthSquared));
        vec3 normal = normalize(nearest - ray * surface);
        color = mix(color, mirrorTile(normal, ray, pixel), coverage);
    }
    float bright = .59 + .23 * sin(uPhase * 3.);
    float glint = sparkle(plane.xy - vec2(-.143, .149), .074) * bright;
    glint += sparkle(plane.xy - vec2(.164, -.091), .057) * (1.12 - bright);
    return color + glint * vec3(.96, .84, .73);
}

void main() {
    vec3 origin = vec3(vPane, 0.);
    vec3 ray = vec3(clamp((vPane - uEye.xy) / uEye.z, -3., 3.), 1.);
    float sideDepth = (ROOM_HALF_WIDTH - sign(ray.x) * origin.x) / max(abs(ray.x), .001);
    float roomHeight = ray.y < 0. ? FLOOR : CEILING;
    float verticalDepth = (roomHeight - sign(ray.y) * origin.y) / max(abs(ray.y), .001);
    float roomDepth = min(BACK_WALL, min(sideDepth, verticalDepth));
    float pixel = clamp(length(uEye) * .0013, .004, .031);
    vec3 color = room(origin, ray, roomDepth);
    if (roomDepth > 1.48) {
        vec2 p = origin.xy + ray.xy * 1.48 - vec2(.58, .03);
        color = dancer(color, p, uPhase * 2. + 2.27, 1., pixel, vec3(.13, .32, .45));
    }
    if (roomDepth > 1.17) {
        vec2 p = origin.xy + ray.xy * 1.17 - vec2(-.65, -.036);
        color = dancer(color, p, uPhase * 2., -1., pixel, vec3(.43, .19, .21));
    }
    color = mirrorBall(color, origin, ray, roomDepth, pixel);
    float glaze = 1. - smoothstep(0., .15, abs(vPane.x + vPane.y * .37 + .61));
    color = mix(color, vec3(.72, .81, .88), glaze * (.025 + .035 * (1. - uNight)));

    vec2 edge = vec2(.933, .849) - abs(vPane);
    float recess = min(edge.x, edge.y);
    vec3 rim = mix(vec3(.23, .21, .19), vec3(.098, .079, .091), uNight);
    rim += smoothstep(.012, .019, recess) * vec3(.13, .105, .09);
    gl_FragColor = vec4(mix(rim, color, smoothstep(.024, .048, recess)), 1.);
}
