"""Ashtray and balcony sequences on their surveyed Pearl Plaza locations."""
from dataclasses import replace
from functools import lru_cache
from math import atan2, cos, hypot, pi, sin, tau
from random import Random

from balcony_shot import DURATION as BALCONY_DURATION, grisha_balcony
from cast import actor_point, npc_hand
from stagekit import Actor, Camera, Frame, Prop, beam, facing, local, mix, progress, smooth

ASHTRAY = (-10.78,0.,179.65)


def shift(origin, x=0., y=0., z=0.):
    return origin[0]+x, origin[1]+y, origin[2]+z


def line(t, *cues):
    return next((value for stop, value in cues if t < stop), '')


@lru_cache(maxsize=1)
def ashtray_set():
    """Fixed ashtray and original sign at the surveyed store frontage."""
    at = ASHTRAY
    pieces = [
        Prop('cylinder', shift(at, y=.055), (.39,.11,.39), '#434145', shine=.18),
        Prop('cylinder', shift(at, y=.496), (.32,.86,.32), '#53575b', shine=.29),
        Prop('cylinder', shift(at, y=.202), (.332,.055,.332), '#41464a', shine=.16),
        Prop('cylinder', shift(at, y=.908), (.335,.069,.335), '#43474b', shine=.28),
        Prop('cylinder', shift(at, y=.970), (.411,.039,.411), '#343943', shine=.42),
        Prop('bowl', shift(at, y=1.091), (.591,.217,.591), '#454149', shine=.26),
        Prop('torus', shift(at, y=1.195), (.603,.042,.603), '#66646a', shine=.44),
        Prop('cylinder', shift(at, y=1.017), (.395,.006,.395), '#39363b', shine=.07),
    ]
    for i in range(4):
        angle = i*pi/2 + .14
        p = shift(at, .278*cos(angle), 1.181, .278*sin(angle))
        pieces.append(Prop('box', p, (.050,.023,.086), '#77747a', yaw=-angle+pi/2, shine=.34))
    rng = Random(31)
    for _ in range(19):
        angle, length = rng.uniform(0, tau), rng.uniform(.065,.184)
        p = shift(at, length*cos(angle), rng.uniform(1.021,1.025), length*sin(angle))
        size = rng.uniform(.009,.021)
        shade = rng.choice(('#64636a','#757179','#504950','#665f61'))
        pieces.append(Prop('box', p, (size,.006,size*.82), shade, yaw=angle, shine=.04))
    for x,z,angle in ((.123,-.07,.43),(-.138,.059,2.4),(.046,.155,1.14)):
        pos = shift(at,x,1.028,z)
        q = shift(pos,.078*cos(angle),.001,.078*sin(angle))
        pieces += [beam(pos,mix(pos,q,.36),.016,'#a98359',shine=.04),
                   beam(mix(pos,q,.36),q,.014,'#938982',shine=.03)]
    own_can = shift(at,-.060,1.034,.111)
    can_top = shift(own_can,.054,.008,.025)
    pieces += [beam(own_can,can_top,.025,'#713341',shine=.42),
               beam(mix(own_can,can_top,.87),can_top,.026,'#aac0bf',shine=.44)]
    front_x, center_z = -9.13, 179.52
    shop_yaw = -pi/2
    pieces += [
        Prop('box', (front_x,1.292,center_z), (3.78,2.60,.16), '#544e49', yaw=shop_yaw, shine=.03),
        Prop('box', (front_x-.090,1.059,center_z+.10), (1.25,2.10,.09), '#35434b', yaw=shop_yaw, shine=.41),
        Prop('box', (front_x-.142,1.479,center_z+.10), (1.03,1.04,.022), '#758482', yaw=shop_yaw, shine=.48),
        Prop('box', (front_x-.157,.888,center_z+.56), (.043,.35,.033), '#98928b', yaw=shop_yaw, shine=.54),
        Prop('box', (front_x-.112,1.12,center_z-.99), (.67,1.49,.062), '#67736e', yaw=shop_yaw, shine=.39),
        Prop('box', (front_x-.095,1.12,center_z+1.24), (.60,1.49,.065), '#5d6b63', yaw=shop_yaw, shine=.40),
        Prop('box', (front_x-.113,2.474,center_z), (3.58,.462,.218), '#873238', yaw=shop_yaw, shine=.12),
        Prop('box', (front_x-.237,2.477,center_z), (3.445,.376,.035), '#b63338', yaw=shop_yaw, shine=.12),
        Prop('sign', (front_x-.260,2.475,center_z), (3.20,.375,.01), '#fff2e3', yaw=shop_yaw,
             text='КРАСНОЕ И БЕЛОЕ', glow=.24),
    ]
    return tuple(pieces)


def ashtray_sergei(t=0., yaw=-1.29, *, shock=0., sorrow=1.):
    breathing = sin(t*2.22)
    return Actor('seryoga', shift(ASHTRAY,.019,1.021,-.018), yaw=yaw+.055*sin(t*1.1),
                 scale=.159, motion='sit', drop=.251+.004*breathing, lean=.094+.069*sorrow-.16*shock,
                 head_pitch=-.035-.047*sorrow+.163*shock+.013*breathing,
                 arms=(.48,.81,.62+.17*shock,1.07+.18*shock+.072*sin(t*1.8)),
                 legs=(1.18,1.07,1.28,1.12),gaze=.067*sin(t*.94)-.051*sorrow,
                 spread=.105,shadow=False)


def _smoke(start, t, eye, *, size=1., strength=1.):
    particles = []
    for i in range(8):
        age = (t*.93 + i*.137) % 1.
        position = shift(start, size*(.013*sin(t*4.+age*5)+.13*age*age), .21*age*size, size*.027*cos(t*3.+12*age))
        width = (.021+.081*age)*size
        particles.append(Prop('smoke', position, (width,width*.95,.008), '#c1c1bc',
                              yaw=facing(position,eye), roll=.81*age,
                              alpha=.27*strength*(1.-age)*smooth(age,0.,.09)))
    return tuple(particles)


def cigarette(actor, t=0., camera=None, *, settle=0.):
    """A hand-held ember and a short arc down to the bowl when set aside."""
    s = actor.scale/.159
    held = npc_hand(actor,t,right=True)
    base = mix(held,shift(ASHTRAY,.053,1.032,.113),settle)
    filter_end = mix(local(held,actor.yaw,.032*s,.077*s,-.032*s),
                     shift(ASHTRAY,.003,1.033,.137),settle)
    tip = mix(local(held,actor.yaw,.055*s,.164*s,-.053*s),
              shift(ASHTRAY,-.104,1.032,.172),settle)
    flicker = .071*sin(t*11.1)+.061*sin(t*31.)
    pieces = [beam(base,filter_end,.022*s,'#a8754c',shine=.07),
              beam(filter_end,tip,.018*s,'#ddd4c3',shine=.04),
              Prop('sphere',tip,(.020*s,.020*s,.020*s),'#f36c35',shine=.13,glow=.57+flicker),
              Prop('sphere',tip,(.009*s,.010*s,.012*s),'#ffda8d',glow=.69)]
    if camera is not None:
        pieces.extend(_smoke(tip,t,camera.eye,size=s,strength=.33))
    return tuple(pieces)


def _passer(t):
    pause = (-10.58,0.,178.96)
    begin, finish = (-10.56,0.,177.14), (-12.84,0.,177.85)
    if t < .96:
        a = progress(t,0.,.96)
        at = mix(begin,pause,a)
        return Actor('man', at, yaw=facing(begin,pause), motion='walk', phase=a*7.4,
                     arms=(.08,.33,.31,1.30))
    if t < 1.78:
        a = smooth(t,.96,1.32)
        recoil = smooth(t,1.47,1.68)
        return Actor('man', pause, yaw=facing(pause,ASHTRAY)-.31*recoil,
                     arms=(.10,.32,.21+.75*a+.56*recoil,.34+1.25*a+.37*recoil),
                     lean=.11*a-.26*recoil, head_pitch=-.23*a+.27*recoil, spread=.03)
    a = progress(t,1.78,3.08)
    return Actor('man', mix(pause,finish,a), yaw=facing(pause,finish), motion='run', phase=a*10.8)


def _spent_cigarette(t, passer):
    if t > 1.7:
        return ()
    tap = smooth(t,.82,1.30)
    finger = npc_hand(passer, t, right=True)
    contact = shift(ASHTRAY,-.052,1.130,-.207)
    tip = mix(shift(finger,-.035,-.066,.074),contact,tap)
    butt = finger
    mid = mix(butt,tip,.27)
    pieces = [beam(butt,mid,.013,'#a8774f',shine=.08),beam(mid,tip,.012,'#c8bfb1',shine=.08)]
    ember = 1.-smooth(t,1.29,1.43)
    pieces.append(Prop('sphere', tip, (.012,.012,.012), '#f07746', glow=1.1, alpha=ember))
    return tuple(pieces)


def _wide_ashtray(t):
    position = ASHTRAY
    drift = smooth(t,0.,3.82)
    eye = mix(shift(position,-5.38,1.98,3.37),shift(position,-3.34,1.73,1.38),drift)
    target = mix(shift(position,.34,1.42,-.05),shift(position,.045,1.34,-.056),drift)
    return eye,target


def _pocket_hands(denis, point, weight):
    x,y,z = (p-base for p,base in zip(point,denis.at))
    c,s = cos(denis.yaw),sin(denis.yaw)
    return (0.,0.,0.,0.), (c*x+s*z-.021,y,-s*x+c*z-.012,weight)


def seryoga_ashtray(t):
    at = ASHTRAY
    # Passerby walks at his ordinary pace, then hesitates at the rim.
    reaction_time = (.96*progress(t,0.,1.89)+.82*progress(t,1.89,3.36)
                     +1.30*progress(t,3.36,5.04))
    man = _passer(reaction_time)
    dolly = smooth(t,3.78,5.79)
    hold = smooth(t,5.84,11.61)
    eye_wide,target_wide = _wide_ashtray(t)
    eye_macro = shift(at,-.329-.014*hold,1.302+.005*hold,-.257+.029*hold)
    target_macro = shift(at,-.014,1.218,-.023)
    eye = mix(eye_wide,eye_macro,dolly)
    target = mix(target_wide,target_macro,dolly)
    macro_fov = mix(21.6,18.6,hold)
    fov = mix(51.,macro_fov,dolly)
    step = progress(t,3.08,5.37)
    denis_at = mix(shift(at,-2.98,0.,2.76),shift(at,-.438,0.,.505),step)
    denis_yaw = facing(denis_at,at)
    lean = .054+.078*dolly
    denis = Actor('denis',denis_at,yaw=denis_yaw,motion='walk' if 0.<step<1. else 'idle',
                  phase=step*10.6,lean=lean,head_pitch=-.05-.19*dolly,
                  arms=(.15,.39,.22,.47))
    startled = smooth(t,2.52,2.86)*(1.-smooth(t,3.37,4.72))
    sorrow = smooth(t,3.48,6.03)
    tiny = ashtray_sergei(t,facing(at,eye_macro)+.13,shock=startled,sorrow=sorrow)
    settle = smooth(t,11.44,12.18)
    turn = smooth(t,11.67,13.05)
    transfer = smooth(t,12.45,14.46)
    if turn>0.:
        # Widen around the bowl before following the hand to the chest pocket.
        radius = hypot(eye_macro[0]-at[0],eye_macro[2]-at[2])
        angle = atan2(eye_macro[2]-at[2],eye_macro[0]-at[0])
        direction = mix(angle,-1.04,turn)
        radius = mix(radius,1.68,turn)
        eye = shift(at,radius*cos(direction),mix(eye_macro[1],1.57,turn),radius*sin(direction))
        target = mix(target_macro,shift(at,-.38,1.228,.33),turn)
        fov = mix(macro_fov,45.,turn)
    rim = Prop('box',local(denis_at,denis_yaw,-.136,1.141,-.191),(.156,.057,.024),
               '#2b3038',yaw=denis_yaw,shine=.025)
    if transfer>0.:
        end = local(denis_at,denis_yaw,-.136,1.068,-.165)
        start = tiny.at
        crossing = smooth(transfer,.24,.90)
        lift = smooth(transfer,0.,.39)*(1.-smooth(transfer,.61,1.))
        tiny = replace(tiny,at=(mix(start[0],end[0],crossing),mix(start[1],end[1],crossing)+.245*lift,
                                mix(start[2],end[2],crossing)),yaw=mix(tiny.yaw,denis_yaw,crossing),
                       arms=(.37+.22*lift,.72+.26*lift,.40+.18*lift,.73+.24*lift),
                       lean=mix(tiny.lean,.075,crossing),head_pitch=mix(tiny.head_pitch,-.04,crossing))
    reach = smooth(t,12.14,12.66)*(1.-smooth(t,14.13,14.70))
    if reach>0.:
        point = shift(tiny.at,-.006,.069,.008)
        denis = replace(denis,lean=lean+.105*reach,drop=.055*reach,
                        hands=_pocket_hands(denis,point,reach))
    if t>14.56:
        glance = smooth(t,14.56,15.)
        denis = replace(denis,gaze=.15*glance,head_pitch=mix(denis.head_pitch,-.045,glance))
    cam = Camera(eye,target,fov=fov,near=.020)
    props = list(ashtray_set())
    props.extend(_spent_cigarette(reaction_time,man))
    # The ember stays to the side during the close-up. Smoke keeps below the eye line.
    props.extend(cigarette(ashtray_sergei(t,facing(at,eye_macro)+.13,shock=startled,sorrow=sorrow),t,
                           cam if t<5.25 else None,settle=settle))
    if t>=12.43:
        props.append(rim)
    talking = ((2.76<t<4.09) or (6.27<t<8.57) or (9.13<t<11.58))
    if talking:
        lip = actor_point(tiny,(0.,1.537,-.094),t,head=True)
        height = .0006+.0009*abs(sin(t*13.45)*cos(t*7.33))
        props.append(Prop('sphere',lip,(.0034,height,.0013),'#65443c',yaw=tiny.yaw+tiny.gaze))
    actors = (denis,man,tiny) if t<5.04 else (denis,tiny)
    subtitle = line(t,(2.79,''),(4.26,'Серёга\nТы чё делаешь, долбаёб?!'),(6.20,''),
                    (8.76,'Серёга\nПросроченный энергетик. Вот и уменьшился.'),(9.09,''),
                    (11.78,'Серёга\nАртём у поликлиники. Он навайбкодит зелье.'),
                    (12.12,''),(14.09,'Денис\nЗалезай. Пойдём к Артёму.'),(15.,''))
    return Frame(cam,actors,props,dusk=.13,subtitle=subtitle,checklist=1 if t<14.40 else 2)


SHOTS = {'seryoga_ashtray': (15.0, seryoga_ashtray), 'grisha_balcony': (BALCONY_DURATION, grisha_balcony)}
