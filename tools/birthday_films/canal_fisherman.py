"""The optional fisherman conversation on the east end of the Matisov pier."""
from math import acos, atan2, cos, hypot, sin, sqrt

from cast import _poses, actor_point
from stagekit import Actor, Camera, Frame, Prop, beam, clamp, local, mix, smooth


# Fixed to the same dry landing as CanalFisherman.java.
SEAT = (-39.25, -3.65, 349.32)
YAW = -1.08
DURATION = 6.125
LINE_START, LINE_END = 3.14, 4.86
CONTACTS = (46 / 24, 58 / 24, 70 / 24)
CAPTION = 'Рыбак\nХуй вам, а не каноэ!'

METAL = '#737c70'
VEST = '#aba275'
FORK_STEEL = '#c2d3d9'
FORK_BUTT = '#37535a'
BUTT_LENGTH = .104
GRIP_X, TINE_END = .196, .174
PAD_Y, PAD_Z = 1.197, -.150
PAD_DEPTH, PAD_GIVE = .024, .007
REST_HAND = (.961, -.261)
POCKET_HAND = (1.045, -.159)
WINDUP_HAND = (1.273, -.461)
RECOIL_HAND = (1.155, -.451)
FLECKS = (
    (-.087, .159, -.160, .021, '#a22939'),
    (-.043, .105, -.230, .017, '#c53643'),
    (.017, .188, -.195, .023, '#d84f53'),
    (.092, .099, -.220, .019, '#ad2536'),
    (.121, .012, -.143, .016, '#b83240'),
    (.026, -.054, -.166, .014, '#822c37'),
)


def unit(direction):
    length = sqrt(sum(axis ** 2 for axis in direction))
    return tuple(axis / length for axis in direction)


FORK_AXIS = unit((-.21, .39, .89))
PAD_X = GRIP_X + FORK_AXIS[0] * TINE_END
TAP_HAND = (PAD_Y - FORK_AXIS[1] * TINE_END, PAD_Z - FORK_AXIS[2] * TINE_END)


def place(x, y, z):
    return local(SEAT, YAW, x, y, z)


def _landing_props():
    def box(x, y, z, size, color, **material):
        return Prop('box', place(x, y, z), size, color, yaw=YAW, **material)

    props = [box(0., .423, .042, (.55, .044, .52), '#3e5a53'),
             box(0., .689, .267, (.53, .284, .038), '#42625b', pitch=-.12)]
    for x in (-.242, .242):
        props.extend((beam(place(x, .019, -.206), place(x, .80, .24), .037, METAL, shine=.34),
                      beam(place(x, .019, .275), place(x, .414, -.219), .036, METAL, shine=.34),
                      box(x, .024, -.206, (.056, .043, .057), '#343c35'),
                      box(x, .024, .275, (.056, .043, .057), '#343c35')))
    props.extend((beam(place(-.24, .212, .088), place(.24, .212, .088), .028, METAL),
                  box(-.56, .12, .11, (.38, .24, .28), '#344b4c'),
                  box(-.56, .243, .11, (.39, .047, .30), '#566964'),
                  box(-.56, .245, -.045, (.088, .039, .016), '#b6a66d', shine=.34)))

    # The rod stays in its rest while both hands are free to mime the punchline.
    handle = place(-.365, .169, .083)
    support = place(-.470, .48, -.462)
    middle = place(-.682, .92, -1.54)
    tip = place(-.805, 1.13, -2.77)
    float_at = (-44.82, -3.809, 344.73)
    props.extend((beam(place(-.47, .008, -.462), support, .026, METAL),
                  beam(handle, support, .035, '#62533f'),
                  beam(support, middle, .017, '#3f4a43', shine=.28),
                  beam(middle, tip, .010, '#635b43', shine=.35),
                  Prop('torus', place(-.38, .315, -.095), (.088, .018, .088), '#7e9893',
                       yaw=YAW, pitch=1.23, shine=.47),
                  beam(tip, float_at, .0035, '#a4b6b4', alpha=.68),
                  Prop('sphere', float_at, (.045, .075, .045), '#c17448', shine=.45)))
    return tuple(props)


LANDING_PROPS = _landing_props()


def _arm(grip):
    """Solve the authored upper arm and forearm angles for the fork grip."""
    y, z = grip
    upper, lower = .283, hypot(.246, .005)
    down = 1.395 - y
    radius = hypot(down, z)
    bend = acos(clamp((upper * upper + radius * radius - lower * lower) / (2. * upper * radius), -1., 1.))
    shoulder = atan2(-z, down) - bend
    forearm = atan2(-z - upper * sin(shoulder), down - upper * cos(shoulder)) - atan2(.005, .246)
    return shoulder, forearm


def _gesture(seconds, rise, peak, hold, fall):
    return sum(smooth(seconds, hit + rise, hit + peak) * (1. - smooth(seconds, hit + hold, hit + fall))
               for hit in CONTACTS)


def _fisher(seconds, tap):
    notice = smooth(seconds, .15, .77) * (1. - smooth(seconds, 5.32, 6.06))
    voice = smooth(seconds, LINE_START, 3.34) * (1. - smooth(seconds, 4.58, LINE_END))
    grab = smooth(seconds, .40, .83) * (1. - smooth(seconds, 1.23, 1.53))
    lift = smooth(seconds, .79, 1.44) * (1. - smooth(seconds, 4.76, 5.42))
    stow = smooth(seconds, 4.84, 5.42) * (1. - smooth(seconds, 5.48, 6.01))
    windup = _gesture(seconds, -.28, -.145, -.115, -.040)
    follow = _gesture(seconds, 0., .070, .080, .138)
    recoil = _gesture(seconds, .067, .151, .159, .242)
    flinch = recoil * (.61 + .39 * smooth(seconds, CONTACTS[1], CONTACTS[2]))
    offered = (1.255 + .027 * voice * sin(4.8 * seconds), -.398 + .021 * voice)
    hand = mix(mix(REST_HAND, POCKET_HAND, grab), offered, lift)
    hand = mix(mix(hand, POCKET_HAND, stow), WINDUP_HAND, windup)
    hand = mix(hand, (TAP_HAND[0] - .036 * follow, TAP_HAND[1] + PAD_GIVE * tap), tap)
    hand = mix(hand, RECOIL_HAND, recoil)
    left_arm = mix((.29, .68), (.55, 1.28), voice * (.60 + .29 * sin(5.7 * seconds)))
    left_arm = mix(left_arm, (.71, 1.44), .68 * flinch)
    fisher = Actor('fisher', SEAT, yaw=YAW, drop=.34, lean=.075 + .023 * notice - .046 * tap - .192 * flinch,
                   legs=(1.40, -.21, 1.35, -.30), arms=(*left_arm, *_arm(hand)),
                   gaze=.09 + .21 * notice + .14 * voice, head_pitch=.055 - .08 * notice + .08 * tap
                   + .17 * flinch + .029 * voice * sin(9.4 * seconds), roll=.017 * voice - .090 * flinch)
    return fisher, hand, lift


def _vest(fisher, seconds, tap):
    _, lean, _, _ = _poses(fisher, seconds)

    def detail(x, y, z, size, color):
        return Prop('box', actor_point(fisher, (x, y, z), seconds), size, color,
                    yaw=fisher.yaw, pitch=lean, roll=fisher.roll)

    props = []
    for side in (-1., 1.):
        x = .093 * side
        props.extend((detail(x, 1.198, -.080, (.153, .318, .086), VEST),
                      detail(.112 * side, 1.365, -.069, (.081, .091, .078), VEST),
                      detail(x, 1.072, -.121, (.141, .113, .042), '#888362'),
                      detail(x, 1.128, -.143, (.145, .023, .015), '#c0b088')))
    props.append(detail(PAD_X, PAD_Y, PAD_Z + PAD_DEPTH * .5 + PAD_GIVE * tap,
                        (.070, .064, PAD_DEPTH), '#988f6c'))
    return tuple(props)


def _fork(fisher, seconds, hand, lift, tap):
    # Place the four tips on the vest's exterior face at the peak of each tap.
    axis = unit(mix((.30, .57, .77), mix((-.06, .57, .82), FORK_AXIS, tap), lift))
    across = unit((axis[1], -axis[0], 0.))

    def point(shaft, drift=0.):
        grip = (GRIP_X, *hand)
        position = tuple(origin + shaft * along + drift * side
                         for origin, along, side in zip(grip, axis, across, strict=True))
        return actor_point(fisher, position, seconds)

    props = [beam(point(-BUTT_LENGTH), point(.040), (.028, .019), FORK_BUTT, shine=.45),
             Prop('sphere', point(-BUTT_LENGTH), (.030, .023, .029), FORK_BUTT, shine=.48),
             beam(point(.032), point(.112), (.020, .014), FORK_STEEL, shine=.80),
             beam(point(.112, -.036), point(.112, .036), (.023, .015), FORK_STEEL, kind='box', shine=.79)]
    for offset in (-.033, -.011, .011, .033):
        props.append(beam(point(.115, offset * .9), point(TINE_END, offset),
                          (.011, .010), FORK_STEEL, shine=.77))
    return props


def _contact_flecks(seconds):
    hit = CONTACTS[-1]
    age = (seconds - hit) / .34
    if not 0. <= age < 1.:
        return ()
    origin = actor_point(_fisher(hit, 1.)[0], (PAD_X, PAD_Y, PAD_Z - .012), hit)
    fade = 1. - smooth(age, .30, 1.)
    radius = mix(.82, 1.22, smooth(age, 0., .14)) * mix(.53, 1., fade)
    return tuple(Prop('sphere', local(origin, YAW, dx * age, dy * age - .17 * age ** 2, dz * age),
                      (size * radius, size * radius * 1.20, size * radius), color,
                      alpha=.88 * fade, shine=.22, glow=.10)
                 for dx, dy, dz, size, color in FLECKS)


def canal_fisherman(seconds):
    tap = _gesture(seconds, -.124, 0., .065, .146)
    fisher, hand, lift = _fisher(seconds, tap)
    props = [*LANDING_PROPS, *_vest(fisher, seconds, tap)]
    if .79 <= seconds < 5.48:
        props.extend(_fork(fisher, seconds, hand, lift, tap))
    props.extend(_contact_flecks(seconds))

    close = smooth(seconds, .51, 1.57) * (1. - smooth(seconds, 5.16, 6.08))
    drift = smooth(seconds, 1.61, 4.64)
    eye = place(mix(-1.16, .70 - .25 * drift, close), mix(1.42, 1.19, close), mix(-3., -1.63, close))
    aim = place(mix(-.08, .075, close), mix(.77, 1.013, close), mix(-.04, -.105, close))
    subtitle = CAPTION if LINE_START <= seconds < LINE_END else ''
    return Frame(Camera(eye, aim, fov=mix(49., 42., close)), (fisher,), tuple(props), dusk=.31, subtitle=subtitle)


SHOTS = {'canal_fisherman': (DURATION, canal_fisherman)}
