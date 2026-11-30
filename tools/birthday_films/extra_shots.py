"""Three additional films on the surveyed exterior story route."""
from dataclasses import replace
from functools import lru_cache
from math import atan2, cos, hypot, pi, sin, tau
from pathlib import Path

from cast import _poses
from mark_dog import DogActor, DogAsset
from staged import CANAL, CANAL_BUCKET, DENIS_ENTRY, camera, line, looked, pocket, serpent, shift
from stagekit import Actor, Camera, Frame, Prop, beam, facing, local, mix, progress, smooth

# The baked slipway meets the water between the dry landing and the submerged ramp.
CANAL_WATER_Y = -3.84
RAMP_TOP = (-49.079, -3.514, 351.16)
RAMP_LANDING = (-49.079, -3.65, 347.26)
RAMP_TOE = (-49.079, -3.65, 346.09)
# The facade at this world position is z=216.7988 metres. The vestibule is film set dressing.
DOOR_HINGE = (54.45, .992, 216.956)
CANAL_LIFT_DURATION = 15.4
SERPENT_RELEASE = 4.96


def advance(name, a, b, t, start, stop, **pose):
    u = progress(t,start,stop)
    distance = ((a[0]-b[0])**2+(a[2]-b[2])**2)**.5
    return Actor(name,mix(a,b,u),yaw=facing(a,b),phase=u*tau*distance/1.23,
                 motion='walk' if 0. < u < 1. else 'idle',**pose)


def hold(denis, left=None, right=None, *, weight=1.):
    """Drive a game-hero palm to a world-space contact."""
    c,s = cos(denis.yaw),sin(denis.yaw)

    def point(xyz):
        if xyz is None:
            return (0.,0.,0.,0.)
        x,y,z = (p-a for p,a in zip(xyz,denis.at))
        return c*x+s*z,y,-s*x+c*z,weight

    return replace(denis,hands=(point(left),point(right)))


def _lift_hero(t, start, brace, load, grip, recoil):
    if t < 1.78:
        return advance('denis', start, brace, t, .26, 1.78)
    shake = .012 * sin(t * 31.) * load
    pose = looked('denis', shift(brace, shake, 0., .18 * recoil), shift(CANAL, -.72),
                  motion='crouch' if grip > .22 else 'idle', power=grip,
                  lean=.42 * grip + .20 * load - .43 * recoil, drop=.29 * grip - .07 * load,
                  arms=(.48 + .52 * grip, .76 + .70 * grip, .44 + .50 * grip, .86 + .68 * grip),
                  gaze=.56 * smooth(t, 7.0, 9.15), head_pitch=.26 * grip - .20 * recoil,
                  roll=.035 * sin(t * 11.) * load, spread=.10)
    left = shift(CANAL, -.57 + shake, .535, .26)
    right = shift(CANAL, -1.01 + shake, .462, .47)
    return hold(pose, left, right, weight=grip * .99)


def _lift_passenger(denis, t):
    tiny, rim = pocket(denis, t, pointing=t < 3.25 or t > 11.2)
    # Move the pocket with the bent jacket using the authored chest pose.
    drop, lean, _, _ = _poses(denis, t)

    def chest(x, y, z):
        angle = lean * smooth(y, .92, 1.36)
        a, b = y - .90, z
        return local(denis.at, denis.yaw, x, .90 - drop + cos(angle)*a - sin(angle)*b,
                     sin(angle)*a + cos(angle)*b)

    socket = chest(-.136, 1.073, -.170)
    rim = replace(rim, at=chest(-.136, 1.141, -.191), pitch=lean * smooth(1.141, .92, 1.36))
    if not SERPENT_RELEASE < t < 7.48:
        return replace(tiny, at=socket), rim

    u = progress(t, SERPENT_RELEASE, 7.48)
    orbit = smooth(u, 0., .41) * (1. - smooth(u, .70, 1.))
    height = 1.14 * sin(pi * u) ** 1.26
    at = local(socket, denis.yaw, -.72 * orbit, height, 1.50 * orbit)
    spin = tau * smooth(u, 0., 1.)
    return replace(tiny, at=at, yaw=tiny.yaw + spin, motion='air', shadow=False,
                   arms=(.27 + 1.1 * orbit, 1.27, .92 - .39 * orbit, 1.62),
                   roll=.61 * orbit * sin(tau * u), pitch=-.34 * orbit), rim


@lru_cache(maxsize=1)
def _mark_asset():
    return DogAsset(Path(__file__).resolve().parents[2] / 'app/src/main/assets')


def _mark_nose(t):
    start = shift(CANAL, .35, 0., 2.55)
    stop = shift(CANAL, 2.35, 0., 1.38)
    take = smooth(t, 6.27, 8.00)
    sniff = smooth(t, 7.70, 8.16) * (1. - smooth(t, 8.32, 8.59))
    recoil = smooth(t, 8.33, 8.65)
    at = shift(mix(start, stop, take), .064 * recoil, 0., .28 * recoil)
    held_yaw = facing(start, stop)
    at_snake = facing(stop, shift(CANAL, 2.80, 0., .02))
    yaw = mix(held_yaw, at_snake, smooth(t, 7.11, 8.02)) - 1.24 * recoil
    walk = smooth(t, 6.16, 6.68) * (1. - smooth(t, 7.71, 8.08))
    pant = .10 * sin((t - 7.75) * 28.) * sniff
    return DogActor(at, yaw, 'Walk' if walk > 0. else 'Idle', t + .77 * take,
                    head_yaw=-.18 * recoil, head_pitch=-.42 * sniff + pant + .15 * recoil, blend=walk)


def _mark_head(dog):
    asset = _mark_asset()
    matrix = asset.actor_pose(dog)[asset.head_bone]

    def point(x, y, z):
        return local(dog.at, dog.yaw, *(matrix @ (x, y, z, 1.)))

    return point


def _mark_round_eyes(head, wide):
    if wide <= 0.:
        return ()
    # These sockets are the actual Mark portrait iris centers before skinning.
    origin = head(0., 1.112, -.736)
    ahead = head(0., 1.112, -.836)
    dx, dy, dz = (b - a for a, b in zip(origin, ahead))
    yaw = atan2(dx, -dz)
    pitch = atan2(dy, hypot(dx, dz))
    diameter = .050 * (wide ** .60)
    props = []
    for x, y in ((-.0444, 1.1120), (.0469, 1.1130)):
        props.extend((
            Prop('sphere', head(x, y, -.741 - .005 * wide), (diameter, diameter, .019 * wide),
                 '#efeee5', yaw=yaw, pitch=pitch, shine=.56),
            Prop('sphere', head(x - .002, y + .001, -.742 - .015 * wide),
                 (.39 * diameter, .40 * diameter, .008 * wide), '#372a27', yaw=yaw, pitch=pitch, shine=.40),
            Prop('sphere', head(x - .004, y + .005, -.743 - .019 * wide),
                 (.12 * diameter, .12 * diameter, .004 * wide), '#fbfbef', yaw=yaw, pitch=pitch, glow=.12),
        ))
    return tuple(props)


def _lift_camera(t, denis, tiny, head):
    if t < 3.32:
        return camera(t, 3.32, shift(CANAL, 2.35, 1.64, 2.21), shift(CANAL, .88, 1.33, -.11),
                      shift(CANAL, -.60, 1.17, 1.73), shift(tiny.at, .18, .085, -.38), fov=50)
    if t < 4.70:
        return camera(t - 3.32, 1.38, shift(CANAL, 1.51, 1.54, 1.31), shift(CANAL, 1.18, 1.29, 1.71),
                      shift(CANAL, -.66, .69, .63), shift(CANAL, -.58, .74, .68), fov=53)
    if t < 7.30:
        follow = .63 * smooth(t, SERPENT_RELEASE, 5.69) * (1. - smooth(t, 6.67, 7.29))
        base = shift(CANAL, -.87, 1.07, 1.15)
        aim = mix(base, shift(tiny.at, y=.18), follow)
        eye = mix(shift(CANAL, -3.71, 1.64, 2.65), shift(CANAL, -3.75, 1.96, 2.26),
                  smooth(t, 4.70, 6.47))
        return Camera(eye, aim, fov=55, near=.039)
    if t < 8.52:
        return camera(t - 7.30, 1.22, shift(CANAL, 4.1, 1.64, 3.16), shift(CANAL, 4.02, 1.31, 2.38),
                      shift(CANAL, 1.48, .76, 1.04), shift(CANAL, 2.46, .88, .43), fov=49)
    if t < 10.56:
        dolly = smooth(t, 8.52, 10.56)
        aim = head(0., 1.099, -.739)
        eye = head(.053 - .041 * dolly, 1.166, -1.469 + .117 * dolly)
        return Camera(eye, aim, fov=44, near=.032)
    dolly = smooth(t, 10.56, CANAL_LIFT_DURATION)
    eye = local(denis.at, denis.yaw, mix(-.82, -.56, dolly), mix(1.53, 1.42, dolly),
                mix(-1.22, -.99, dolly))
    return Camera(eye, shift(tiny.at, .13, .12), fov=44, near=.035)


def canal_lift(t):
    start = shift(CANAL, -.80, 0., 2.88)
    brace = shift(CANAL, -.80, 0., 1.15)
    first = smooth(t, 3.52, 3.75) * (1. - smooth(t, 3.88, 4.09))
    second = smooth(t, 4.11, 4.66) * (1. - smooth(t, SERPENT_RELEASE, 5.15))
    load = .65 * first + second
    grip = smooth(t, 2.64, 3.49) * (1. - smooth(t, SERPENT_RELEASE, 5.37))
    recoil = smooth(t, SERPENT_RELEASE, 5.28) * (1. - smooth(t, 5.40, 6.26))
    denis = _lift_hero(t, start, brace, load, grip, recoil)
    tiny, rim = _lift_passenger(denis, t)
    grisha = looked('grisha', shift(CANAL, -2.36, 0., 1.12), denis.at,
                    head_pitch=.05 + .13 * grip, gaze=-.16 + .24 * recoil,
                    arms=(.12, .63, .28 + .62 * recoil, .74 + .63 * recoil))
    mark = _mark_nose(t)
    head = _mark_head(mark)
    wide = smooth(t, 8.39, 8.65) * (1. - smooth(t, 10.31, 10.63))
    # Briefly displace the heavy coil in the direction of the shove before it settles.
    give = .085 * load + .18 * recoil
    coil = [replace(part, at=shift(part.at, y=.19 * give, z=-give)) for part in serpent(t, 1.27)]
    props = [*coil, rim, *_mark_round_eyes(head, wide)]
    skid = load * (.50 + .50 * sin(t * 28.) ** 2)
    for i in range(7):
        theta = i * 2.399 + t * 3.1
        offset = .25 + .22 * (i / 7)
        dust = shift(brace, offset * cos(theta), .07 + .10 * (i % 4), offset * sin(theta))
        props.append(Prop('smoke', dust, (.09, .11, .014), '#c69578', yaw=.32 * sin(theta), alpha=.19 * skid))
    text = line(t, (.18, ''), (3.25, 'Серёга\nЭто Ёрмунганд из God of War. Денис, попробуй его поднять.'),
                (3.50, ''), (4.65, 'Денис\nРаз… два…'), (8.65, ''), (10.30, 'Марк\nЭто хуй!'),
                (11.20, ''), (15.04, 'Серёга\nЧтобы его уменьшить, полей холодной водой. Стопроцентная тактика.'))
    return Frame(_lift_camera(t, denis, tiny, head), (denis, tiny, grisha), props, dusk=.41, subtitle=text,
                 checklist=5, dogs=(mark,))


def bucket_mesh(center, yaw, tilt, *, filled=0.):
    """A hollow enamel pail with a swinging wire bail and visible water."""
    def place(x,y,z):
        c,s = cos(tilt),sin(tilt)
        return local(center,yaw,x,y*c-z*s,y*s+z*c)

    parts = [Prop('bowl',center,(.465,.47,.465),'#557984',yaw=yaw,pitch=tilt,shine=.43),
             Prop('torus',place(0.,.224,0.),(.477,.025,.477),'#a1b0a3',yaw=yaw,pitch=tilt,shine=.46),
             Prop('torus',place(0.,-.163,0.),(.402,.019,.402),'#7f9a99',yaw=yaw,pitch=tilt,shine=.42)]
    for x in (-.232,.232):
        parts.append(Prop('sphere',place(x,.166,0.),(.047,.065,.049),'#7d8e8e',shine=.45))
    count = 12
    points = [place(.233*cos(i*pi/count),.163+.295*sin(i*pi/count),0.) for i in range(count+1)]
    for i,(a,b) in enumerate(zip(points,points[1:])):
        rubber = 4 <= i <= 7
        parts.append(beam(a,b,.026 if rubber else .015,'#344c4d' if rubber else '#b1b1a6',shine=.54))
    if filled>.02:
        water = place(0.,mix(-.114,.168,filled),0.)
        parts.append(Prop('cylinder',water,(.316+.075*filled,.013,.316+.075*filled),
                          '#719ea6',yaw=yaw,pitch=tilt*.84,shine=.68))
    return parts,points[count//2]


def _ripples(t, center):
    parts = []
    for start in (4.63,4.83,5.19,5.59,5.87):
        u = (t-start)/1.23
        if 0. < u < 1.:
            r = .21+.75*u
            parts.append(Prop('torus',(center[0],CANAL_WATER_Y+.013,center[2]),
                              (r,.014,r),'#97c6c9',shine=.60,alpha=.41*(1.-u)**1.3))
    if 5.43 <= t <= 6.91:
        lift = sin(pi*progress(t,5.43,6.91))
        for i in range(12):
            cycle = (t*5.58+i*.298)%1.
            a = i*2.399
            size = .012+.014*(1.-cycle)
            splash = shift(center,.18*cos(a)*cycle,-.27*cycle,.15*sin(a)*cycle)
            if splash[1]>CANAL_WATER_Y:
                parts.append(Prop('sphere',splash,(size,size*(1.2+2.3*cycle),size),
                                  '#aad3d8',shine=.60,alpha=.83*lift))
    return parts


def canal_bucket(t):
    if t < 2.44:
        empty = shift(CANAL_BUCKET,y=.235)
        start,end = shift(CANAL_BUCKET,.79,0.,2.32),shift(CANAL_BUCKET,.11,0.,.60)
        pickup = smooth(t,1.34,2.40)
        lower = smooth(t,.82,1.35)*(1.-smooth(t,1.67,2.31))
        if t < .96:
            denis = advance('denis',start,end,t,.08,.96)
        else:
            denis = looked('denis',end,empty,drop=.29*lower,lean=.28*lower,
                           motion='crouch' if lower>.08 else 'idle',power=lower,head_pitch=.30*lower)
        lifted = local(denis.at,denis.yaw,-.34,.56,-.22)
        center = mix(empty,lifted,pickup)
        props, handle = bucket_mesh(center,denis.yaw,.17*pickup)
        denis = hold(denis,right=handle,weight=smooth(t,.94,1.36))
        grisha_at = shift(CANAL_BUCKET,1.07,0.,1.17)
        grisha = looked('grisha',grisha_at,denis.at,head_pitch=.16,gaze=-.12)
        cam = camera(t,2.44,shift(CANAL_BUCKET,-2.85,1.38,2.62),shift(CANAL_BUCKET,-2.18,1.11,2.02),
                     shift(CANAL_BUCKET,.19,.83,.47),shift(CANAL_BUCKET,.26,.78,.52),fov=50)
    elif t < 3.92:
        denis = advance('denis',RAMP_TOP,RAMP_LANDING,t,2.45,3.92,head_pitch=.13)
        grisha_start,grisha_end = shift(RAMP_TOP,-.51,.167,1.08),shift(RAMP_LANDING,-.58,0.,1.20)
        grisha = advance('grisha',grisha_start,grisha_end,t,2.67,3.92,head_pitch=.16)
        center = local(denis.at,denis.yaw,-.333,.56,-.07+.072*sin(denis.phase))
        props, handle = bucket_mesh(center,denis.yaw,.19*sin(denis.phase*.5))
        denis = hold(denis,right=handle)
        u = smooth(t,2.44,3.92)
        cam = Camera(mix((-51.42,-1.49,353.08),(-51.83,-2.05,349.22),u),
                     shift(denis.at,-.11,.97,-1.73),fov=59,roll=.029*(1.-u))
    else:
        walk = progress(t,3.92,4.44)
        denis_at = mix(RAMP_LANDING,RAMP_TOE,walk)
        dip = smooth(t,4.32,4.94)*(1.-smooth(t,5.42,6.12))
        lean = .57*dip
        carry = smooth(t,5.41,6.82)
        leave = smooth(t,6.76,7.73)
        denis_at = shift(denis_at,.09*leave,0.,.81*leave)
        denis = Actor('denis',denis_at,yaw=mix(.02,1.09,leave),
                      motion='crouch' if dip>.18 else 'walk' if .01<walk<.99 or .01<leave<.99 else 'idle',
                      phase=t*6.9,power=max(.28,dip),lean=lean,drop=.38*dip,head_pitch=.34*dip)
        carried = local(denis.at,denis.yaw,-.29,.48,-.34)
        under = (-49.39,CANAL_WATER_Y-.091,345.173)
        center = mix(carried,under,dip)
        props, handle = bucket_mesh(center,denis.yaw,mix(.045,.63,dip),filled=smooth(t,4.86,5.65))
        denis = hold(denis,right=handle)
        grisha_at = shift(RAMP_LANDING,-1.11,0.,1.11)
        grisha = looked('grisha',grisha_at,denis.at,lean=.14+.11*dip,head_pitch=.16,
                        arms=(.23,.57,.24+.22*carry,.55+.39*carry))
        cam = camera(t-3.92,3.81,(-51.48,-2.30,344.01),(-52.36,-2.09,344.87),
                     (-49.16,-2.91,346.39),(-49.38,-2.70,346.47),fov=53,near=.028)
        if 4.48 <= t < 5.82:
            cam = camera(t-4.48,1.34,(-51.37,-2.63,344.42),(-51.20,-2.66,344.11),
                         (-49.41,-3.39,345.63),(-49.37,-3.36,345.59),fov=54,near=.025)
        props.extend(_ripples(t,center))
    tiny,rim = pocket(denis,t,pointing=4.3<t<5.59)
    props.append(rim)
    text = line(t,(1.11,''),(2.34,'Денис\nСейчас наберу воды.'),(5.93,''),
                (6.69,'Гриша\nДержи ровно.'),(7.67,'Серёга\nТеперь обратно к змею.'))
    return Frame(cam,(denis,tiny,grisha),props,dusk=.41,subtitle=text,
                 tag='Матисов канал' if 2.44<=t<4.32 else '',checklist=5)


def entry_set(opening, pressed):
    dark, stone, metal = '#534843','#a48c73','#565b58'
    parts = [
        Prop('box',(55.02,1.19,216.837),(1.55,2.34,.054),'#282e2b',shine=.04),
        Prop('box',(55.01,.036,217.16),(2.38,.077,.80),stone,shine=.06),
        Prop('box',(55.00,2.41,217.10),(2.56,.159,.69),stone,shine=.10),
        Prop('box',(55.00,2.315,217.0),(2.39,.041,.53),'#736854',shine=.09),
        Prop('box',(54.325,1.185,216.962),(.169,2.34,.137),stone,shine=.11),
        Prop('box',(55.668,1.185,216.962),(.169,2.34,.137),stone,shine=.11),
        Prop('box',(55.013,2.192,216.975),(1.33,.306,.113),metal,shine=.15),
        Prop('sign',(55.01,2.187,217.042),(1.18,.207,.03),'#e5dbc6',yaw=pi,text='ПОДЪЕЗД'),
        Prop('box',(55.807,1.218,216.950),(.139,.259,.063),'#414946',shine=.24),
        Prop('box',(55.807,1.270,216.987),(.096,.064,.020),'#7ac391' if pressed else '#51635e',glow=.5*pressed),
        Prop('box',(55.808,1.186,216.988),(.086,.091,.016),'#818a83'),
        Prop('box',(54.15,2.100,216.944),(.168,.23,.137),'#5d5146',shine=.18),
        Prop('box',(54.15,2.119,217.018),(.115,.131,.037),'#f0c39c',glow=.59),
    ]
    for x in (53.22,56.73):
        parts.append(Prop('cup',(x,.226,217.34),(.48,.45,.48),dark,shine=.09))
        for i in range(4):
            parts.append(Prop('sphere',(x+.096*cos(i*tau/4),.46+.034*(i%2),217.34+.09*sin(i*tau/4)),
                              (.26,.24,.22),'#657850',shine=.05))
    c,s = cos(opening),sin(opening)

    def point(x,y,z):
        return shift(DOOR_HINGE,c*x-s*z,y,s*x+c*z)

    parts.extend((
        Prop('box',point(.545,.083,0.),(1.09,2.14,.067),metal,yaw=opening,shine=.22),
        Prop('box',point(.545,.482,.041),(.89,.767,.026),'#809392',yaw=opening,shine=.54),
        Prop('box',point(.545,-.301,.040),(.90,.76,.016),'#626b61',yaw=opening,shine=.14),
        Prop('box',point(.868,-.069,.064),(.042,.245,.044),'#c3b1a0',yaw=opening,shine=.61),
        Prop('box',point(.906,-.040,.042),(.081,.026,.063),'#b6a491',yaw=opening,shine=.48),
    ))
    return parts,point(.86,-.010,.081)


def denis_door(t):
    at = DENIS_ENTRY
    leader_start, entrance = shift(at,-.49,0.,5.06), (55.62,.01,217.69)
    if t < 4.25:
        denis = advance('denis',leader_start,entrance,t,.10,4.25,head_pitch=-.06)
    else:
        press = smooth(t,4.28,4.86)*(1.-smooth(t,5.27,5.57))
        exit = smooth(t,6.21,7.48)
        denis_at = mix(entrance,(54.82,.068,217.02),exit)
        denis = Actor('denis',denis_at,yaw=.28*(1.-exit),lean=.17*press,head_pitch=.14*press,
                      motion='walk' if .02<exit<.98 else 'idle',phase=exit*tau*.84)
    friends = []
    for i,(name,sx,sz,ex,ez) in enumerate((('grisha',-1.17,5.96,-.69,-.38),
                                           ('mark',.52,6.39,.75,-.09),('vlad',-1.62,6.74,-1.68,1.82))):
        first,stop = shift(at,sx,0.,sz),shift(at,ex,0.,ez)
        arr = advance(name,first,stop,t,.18+i*.19,4.64+i*.13,head_pitch=-.04)
        if t>4.78+i*.13:
            arr = looked(name,stop,entrance,gaze=.25*sin(2.1*t+i),arms=(.23,.40,.38,.78))
        if name=='grisha' and t>=6.42:
            arr = advance(name,stop,(54.41,.02,218.04),t,6.42,7.5,gaze=.14)
            arr = replace(arr,yaw=mix(arr.yaw,-1.23,smooth(t,7.27,7.92)),head_pitch=.15)
        friends.append(arr)
    door_swing = 1.29*smooth(t,5.63,6.85)
    lit = smooth(t,4.63,4.87)*(1.-smooth(t,5.39,5.72))
    props,grip = entry_set(door_swing,lit)
    if 4.25<=t<5.56:
        denis = hold(denis,right=(55.800,1.204,217.045),weight=lit)
    elif 5.56<=t<6.79:
        denis = hold(denis,left=grip,weight=smooth(t,5.56,5.83)*(1.-smooth(t,6.54,6.79)))
    tiny,rim = pocket(denis,t,pointing=t>6.55)
    props.append(rim)
    if t < 2.76:
        cam = camera(t,2.76,(51.02,2.19,228.66),(51.77,1.92,225.93),
                     (54.95,1.31,222.10),(55.04,1.36,219.56),fov=52)
    elif t < 5.72:
        cam = camera(t-2.76,2.96,(58.41,1.68,221.08),(57.67,1.58,220.24),
                     (55.09,1.11,217.93),(55.50,1.17,217.52),fov=54,near=.032)
    else:
        cam = camera(t-5.72,2.23,(52.64,1.23,219.96),(53.35,1.35,219.56),
                     (55.15,1.21,217.81),(55.00,1.20,217.34),fov=51,near=.038)
    text = line(t,(3.22,''),(4.70,'Денис\nНу вот, пришли.'),(6.30,''),
                (7.16,'Марк\nВсе на месте?'),(7.90,'Денис\nВсе. Заходите.'))
    return Frame(cam,(denis,tiny,*friends),props,dusk=.66,subtitle=text,checklist=5)


SHOTS = {'canal_lift': (CANAL_LIFT_DURATION, canal_lift), 'canal_bucket': (7.73,canal_bucket),
         'denis_door': (7.95,denis_door)}
