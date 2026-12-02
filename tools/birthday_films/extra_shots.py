"""Three additional films on the surveyed exterior story route."""
from dataclasses import replace
from functools import lru_cache
from math import atan2, cos, hypot, pi, sin, tau
from pathlib import Path

from cast import _poses
from mark_dog import DogActor, DogAsset
from staged import CANAL, CANAL_BUCKET, camera, line, looked, pocket, serpent, shift
from stagekit import Actor, Camera, Frame, Prop, beam, facing, local, mix, progress, smooth
from story_sites import DENIS_ADDRESS, DENIS_PORCH, denis_entry_frame, denis_entry_parts

# The baked slipway meets the water just ahead of the lower dry landing.
CANAL_WATER_Y = -3.84
RAMP_TOP = (-49.079, -3.65, 349.35)
RAMP_LANDING = (-49.079, -3.65, 346.30)
RAMP_EDGE_Z = 345.895
RAMP_WADE = (-49.081, -3.920, 345.02)
CANAL_CARRY_START = (-46.15, 0., 371.15)
CANAL_CARRY_END = (-44.92, 0., 369.25)
CANAL_LIFT_DIALOGUE_DELAY = 1.30
CANAL_LIFT_BASE_DURATION = 15.4
# The dialogue insert starts on an AAC boundary and lasts 102 AAC frames at 48 kHz.
CANAL_GRISHA_INSERT_AT, CANAL_GRISHA_EXTRA = 8.96, 2.176
CANAL_LIFT_DURATION = CANAL_LIFT_BASE_DURATION + CANAL_LIFT_DIALOGUE_DELAY + CANAL_GRISHA_EXTRA
CANAL_BUCKET_DURATION = 10.25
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


def _lift_passenger(denis, t, *, pointing=None):
    if pointing is None:
        pointing = t < 3.25 or 5.10 <= t < 7.76 or t > 11.2
    tiny, rim = pocket(denis, t, pointing=pointing)
    # Move the pocket with the bent jacket using the authored chest pose.
    drop, lean, _, _ = _poses(denis, t)

    def chest(x, y, z):
        angle = lean * smooth(y, .92, 1.36)
        a, b = y - .90, z
        return local(denis.at, denis.yaw, x, .90 - drop + cos(angle)*a - sin(angle)*b,
                     sin(angle)*a + cos(angle)*b)

    socket = chest(-.136, 1.073, -.170)
    rim = replace(rim, at=chest(-.136, 1.141, -.191), pitch=lean * smooth(1.141, .92, 1.36))
    return replace(tiny, at=socket), rim


@lru_cache(maxsize=1)
def _mark_asset():
    return DogAsset(Path(__file__).resolve().parents[2] / 'app/src/main/assets')


def _mark_nose(t):
    start = shift(CANAL, .35, 0., 2.55)
    # The skinned muzzle projects ahead of the dog's root as it dips.
    stop = shift(CANAL, 2.62, 0., 1.68)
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
        close = smooth(t, 5.07, 5.68)
        near_eye = local(denis.at, denis.yaw, -.79, 1.47, -1.34)
        eye = mix(shift(CANAL, -3.71, 1.64, 2.65), near_eye, close)
        aim = mix(shift(CANAL, -.87, 1.07, 1.15), shift(tiny.at, .13, .13), close)
        return Camera(eye, aim, fov=mix(55, 45, close), near=.039)
    if t < 8.52:
        return camera(t - 7.30, 1.22, shift(CANAL, 5.03, 1.61, 1.61), shift(CANAL, 5.40, 1.49, .75),
                      shift(CANAL, 1.72, .79, 1.07), shift(CANAL, 2.49, .85, .75), fov=49)
    if t < 10.56:
        dolly = smooth(t, 8.52, 10.56)
        aim = head(0., 1.099, -.739)
        eye = head(.053 - .041 * dolly, 1.166, -1.469 + .117 * dolly)
        return Camera(eye, aim, fov=44, near=.032)
    dolly = smooth(t, 10.56, CANAL_LIFT_BASE_DURATION)
    eye = local(denis.at, denis.yaw, mix(-.82, -.56, dolly), mix(1.53, 1.42, dolly),
                mix(-1.22, -.99, dolly))
    return Camera(eye, shift(tiny.at, .13, .12), fov=44, near=.035)


def canal_lift(seconds):
    pause = min(CANAL_GRISHA_EXTRA, max(0., seconds - CANAL_GRISHA_INSERT_AT))
    original = seconds - pause
    t = original - CANAL_LIFT_DIALOGUE_DELAY * smooth(original, 2.30, 3.32 + CANAL_LIFT_DIALOGUE_DELAY)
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
    waiting = smooth(pause, 0., .14) * (1. - smooth(pause, CANAL_GRISHA_EXTRA - .18, CANAL_GRISHA_EXTRA))
    mark = replace(mark, blend=mark.blend * (1. - waiting), head_yaw=mark.head_yaw - .13 * waiting,
                   clock=mark.clock + .44 * sin(pi * pause / CANAL_GRISHA_EXTRA))
    head = _mark_head(mark)
    view = _lift_camera(t, denis, tiny, head)
    if 9.10 <= seconds < 11.03:
        gesture = smooth(seconds, 9.13, 9.47) * (1. - smooth(seconds, 10.65, 11.04))
        grisha = replace(grisha, yaw=mix(grisha.yaw, facing(grisha.at, mark.at), gesture),
                         arms=mix(grisha.arms, (.16, .55, .88, 1.38), gesture),
                         head_pitch=grisha.head_pitch - gesture * (.11 + .055 * sin(6.7 * seconds)))
        drift = smooth(seconds, 9.10, 11.03)
        eye = local(grisha.at, grisha.yaw, mix(-.59, -.48, drift), 1.52, mix(-1.76, -1.67, drift))
        view = Camera(eye, shift(grisha.at, y=1.30), fov=49)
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
    text = line(seconds, (.18, ''), (4.56, 'Серёга\nЭто Ёрмунганд из God of War. Денис, попробуй его поднять.'),
                (4.80, ''), (5.95, 'Денис\nРаз… два…'), (6.40, ''),
                (9.06, 'Серёга\nХули ты думал? 35 тонн.'), (9.14, ''),
                (10.91, 'Гриша\nМарк, ну-ка подойди, понюхай.'),
                (9.95 + CANAL_GRISHA_EXTRA, ''), (11.60 + CANAL_GRISHA_EXTRA, 'Марк\nЭто хуй!'),
                (12.50 + CANAL_GRISHA_EXTRA, ''), (16.34 + CANAL_GRISHA_EXTRA,
                    'Серёга\nЧтобы его уменьшить, полей холодной водой. Стопроцентная тактика.'))
    return Frame(view, (denis, tiny, grisha), props, dusk=.41, subtitle=text,
                 checklist=4, dogs=(mark,))


def bucket_mesh(center, yaw, tilt, *, filled=0., bail_tilt=None):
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
    bail = tilt if bail_tilt is None else bail_tilt
    pivot = place(0.,.163,0.)
    points = [local(pivot, yaw, .233*cos(i*pi/count), .295*sin(i*pi/count)*cos(bail),
                    .295*sin(i*pi/count)*sin(bail)) for i in range(count+1)]
    for i,(a,b) in enumerate(zip(points,points[1:])):
        rubber = 4 <= i <= 7
        parts.append(beam(a,b,.026 if rubber else .015,'#344c4d' if rubber else '#b1b1a6',shine=.54))
    water = place(0.,mix(-.114,.168,filled),0.)
    parts.append(Prop('cylinder',water,(.316+.075*filled,.013,.316+.075*filled),
                      '#719ea6',yaw=yaw,pitch=tilt*.84,shine=.68,alpha=max(.00001,min(1.,filled/.06))))
    # Both palm targets sit on the actual rubber-covered bail segments.
    return parts, (mix(points[4],points[5],.40), mix(points[7],points[8],.60))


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


def _bucket_carry_pose(denis):
    stride = denis.power if denis.motion == 'walk' else 0.
    center = local(denis.at,denis.yaw,.012*stride*sin(denis.phase),
                   .615+stride*(.022+.006*sin(2.*denis.phase)),
                   -.50+stride*(.011+.005*cos(denis.phase)))
    return center, .024*stride*sin(denis.phase)


def canal_bucket(t):
    grip, filled = 1., 0.
    if t < 2.44:
        empty = shift(CANAL_BUCKET,y=.235)
        start,end = shift(CANAL_BUCKET,.79,0.,2.32),shift(CANAL_BUCKET,.11,0.,.60)
        pickup = smooth(t,1.34,2.36)
        lower = smooth(t,.74,1.33)*(1.-smooth(t,1.67,2.31))
        if t < .96:
            denis = advance('denis',start,end,t,.08,.96)
        else:
            denis = looked('denis',end,empty,drop=.33*lower,lean=.058+.28*lower,
                           motion='crouch' if lower>.08 else 'idle',power=lower,head_pitch=.30*lower)
        lifted, tilt = _bucket_carry_pose(denis)
        center = mix(empty,lifted,pickup)
        grip = smooth(t,.99,1.34)
        grisha_at = shift(CANAL_BUCKET,1.07,0.,1.17)
        grisha = looked('grisha',grisha_at,denis.at,head_pitch=.16,gaze=-.12)
        cam = camera(t,2.44,shift(CANAL_BUCKET,-1.12,1.65,-2.55),shift(CANAL_BUCKET,-.77,1.47,-1.97),
                     shift(CANAL_BUCKET,.15,.91,.70),shift(CANAL_BUCKET,.10,.83,.53),fov=46)
    elif t < 3.92:
        denis = advance('denis',RAMP_TOP,RAMP_LANDING,t,2.45,3.92,lean=.06,head_pitch=.13)
        grisha_start,grisha_end = shift(RAMP_TOP,-.51,0.,-.08),shift(RAMP_LANDING,-.58,0.,1.10)
        grisha = advance('grisha',grisha_start,grisha_end,t,2.67,3.92,head_pitch=.16)
        center, tilt = _bucket_carry_pose(denis)
        u = smooth(t,2.44,3.92)
        cam = Camera(mix((-50.33,-2.12,346.70),(-50.64,-2.08,344.54),u),
                     shift(denis.at,-.08,.94,-.12),fov=50,near=.042)
    elif t < 7.73:
        walk = progress(t,3.92,4.55)
        x, _, z = mix(RAMP_LANDING,RAMP_WADE,walk)
        # Follow the baked stone slope past its lip into ankle-deep water.
        y = mix(RAMP_LANDING[1],RAMP_WADE[1],progress(z,RAMP_EDGE_Z,RAMP_WADE[2]))
        denis_at = (x,y,z)
        dip = smooth(t,4.47,4.99)*(1.-smooth(t,5.42,6.12))
        carry = smooth(t,5.41,6.82)
        turn = smooth(t,6.61,7.53)
        denis = Actor('denis',denis_at,yaw=-.21*turn,
                      motion='crouch' if dip>.028 else 'walk' if .01<walk<.99 else 'idle',
                      phase=walk*tau*1.04,power=min(1.,dip/.28) if dip>.028 else .70,
                      lean=.058+.54*dip,drop=.57*dip,head_pitch=.36*dip)
        carried, sway = _bucket_carry_pose(denis)
        under = (-49.081,CANAL_WATER_Y-.079,344.03)
        center, tilt = mix(carried,under,dip), mix(sway,.64,dip)
        filled = smooth(t,4.86,5.65)
        grisha_at = shift(RAMP_LANDING,-1.11,0.,1.11)
        grisha = looked('grisha',grisha_at,denis.at,lean=.14+.11*dip,head_pitch=.16,
                        arms=(.23,.57,.24+.22*carry,.55+.39*carry))
        cam = camera(t-3.92,3.81,(-50.28,-2.06,342.97),(-50.43,-1.96,342.96),
                     (-49.31,-2.76,346.29),(-49.43,-2.91,345.43),fov=51,near=.029)
        if 4.48 <= t < 5.82:
            cam = camera(t-4.48,1.34,(-50.25,-2.61,342.93),(-50.10,-2.49,342.90),
                         (-49.08,-3.34,345.09),(-49.07,-3.25,345.10),fov=57,near=.026)
    else:
        walk = smooth(t,7.75,9.98)
        turn = smooth(t,9.54,10.12)
        pace = smooth(t,7.73,8.21)*(1.-smooth(t,9.56,10.01))
        distance = hypot(CANAL_CARRY_END[0]-CANAL_CARRY_START[0], CANAL_CARRY_END[2]-CANAL_CARRY_START[2])
        heading = mix(facing(CANAL_CARRY_START,CANAL_CARRY_END),facing(CANAL_CARRY_END,CANAL),turn)
        denis = Actor('denis',mix(CANAL_CARRY_START,CANAL_CARRY_END,walk),yaw=heading,
                      motion='walk' if pace>0. else 'idle',power=.90*pace,phase=walk*tau*distance/1.23,
                      lean=.055+.042*pace,head_pitch=.13*(1.-turn))
        center, tilt = _bucket_carry_pose(denis)
        filled = 1.
        grisha_at = shift(denis.at,-.94,0.,1.11)
        grisha = replace(denis,name='grisha',at=grisha_at,head_pitch=.055,lean=.026)
        eye = local(denis.at,heading,1.06,1.49,-2.34)
        aim = local(denis.at,heading,-.11,.94,-.06)
        cam = Camera(eye,aim,fov=51,near=.039)
    props, hands = bucket_mesh(center,denis.yaw,tilt,filled=filled)
    denis = hold(denis,*hands,weight=grip)
    tiny,rim = _lift_passenger(denis,t,pointing=4.3<t<5.59 or 6.63<=t<8.08)
    props.append(rim)
    props.extend(_ripples(t,center))
    if t >= 7.73:
        props.extend(serpent(t,1.27))
    text = line(t,(1.125,''),(2.375,'Денис\nСейчас наберу воды.'),(5.78,''),
                (6.56,'Гриша\nДержи ровно.'),(6.63,''),(8.08,'Серёга\nТеперь обратно к змею.'))
    return Frame(cam,(denis,tiny,grisha),props,dusk=.41,subtitle=text,
                 tag='Матисов канал' if 2.44<=t<4.32 else '',checklist=4)


def denis_door(t):
    at = DENIS_PORCH
    leader_start, entrance = shift(at,-.49,0.,5.06), (.62,.01,.8912)
    if t < 4.25:
        denis = advance('denis',leader_start,entrance,t,.10,4.25,head_pitch=-.06)
    else:
        press = smooth(t,4.28,4.86)*(1.-smooth(t,5.27,5.57))
        exit = smooth(t,6.21,7.48)
        denis_at = mix(entrance,(-.18,.068,.2212),exit)
        denis = Actor('denis',denis_at,yaw=.28*(1.-exit),lean=.17*press,head_pitch=.14*press,
                      motion='walk' if .02<exit<.98 else 'idle',phase=exit*tau*.84)
    artem_at = shift(at, .94, 0., 2.70)
    artem = looked('artem', artem_at, denis.at, arms=(.18,.35,.32,.63))
    if t >= 3.72:
        artem = advance('artem',artem_at,shift(at,.93,0.,-1.02),t,3.72,7.81)
    friends = []
    for i,(name,sx,sz,ex,ez) in enumerate((('grisha',-1.17,5.96,-.69,-.38),
                                           ('mark',.52,6.39,.75,-.09))):
        first,stop = shift(at,sx,0.,sz),shift(at,ex,0.,ez)
        arr = advance(name,first,stop,t,.18+i*.19,4.64+i*.13,head_pitch=-.04)
        if t>4.78+i*.13:
            arr = looked(name,stop,entrance,gaze=.25*sin(2.1*t+i),arms=(.23,.40,.38,.78))
        if name=='grisha' and t>=6.42:
            arr = advance(name,stop,(-.59,.02,1.2412),t,6.42,7.5,gaze=.14)
            arr = replace(arr,yaw=mix(arr.yaw,-1.23,smooth(t,7.27,7.92)),head_pitch=.15)
        friends.append(arr)
    door_swing = 1.29*smooth(t,5.63,6.85)
    lit = smooth(t,4.63,4.87)*(1.-smooth(t,5.39,5.72))
    props,grip = denis_entry_parts(door_swing,lit)
    if 4.25<=t<5.56:
        denis = hold(denis,right=(.800,1.204,.2462),weight=lit)
    elif 5.56<=t<6.79:
        denis = hold(denis,left=grip,weight=smooth(t,5.56,5.83)*(1.-smooth(t,6.54,6.79)))
    tiny,rim = pocket(denis,t,pointing=t>6.55)
    props.append(rim)
    if t < 2.76:
        cam = camera(t,2.76,(-3.98,2.19,11.8612),(-3.23,1.92,9.1312),
                     (-.05,1.31,5.3012),(.04,1.36,2.7612),fov=52)
    elif t < 5.72:
        cam = camera(t-2.76,2.96,(3.41,1.68,4.2812),(2.67,1.58,3.4412),
                     (.09,1.11,1.1312),(.50,1.17,.7212),fov=54,near=.032)
    else:
        cam = camera(t-5.72,2.23,(-2.36,1.23,3.1612),(-1.65,1.35,2.7612),
                     (.15,1.21,1.0112),(.00,1.20,.5412),fov=51,near=.038)
    text = line(t,(3.25,DENIS_ADDRESS),(4.7083,'Денис\nНу вот, пришли.'),(5.80,''),
                (6.97,'Марк\nВсе на месте?'),(7.04,''),(7.94,'Денис\nЗаходите.'))
    return denis_entry_frame(Frame(cam,(denis,tiny,artem,*friends),props,dusk=.66,subtitle=text,checklist=4))


SHOTS = {'canal_lift': (CANAL_LIFT_DURATION, canal_lift), 'canal_bucket': (CANAL_BUCKET_DURATION,canal_bucket),
         'denis_door': (7.95,denis_door)}
