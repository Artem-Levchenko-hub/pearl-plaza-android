"""Ashtray and balcony sequences on their surveyed Pearl Plaza locations."""
from dataclasses import replace
from functools import lru_cache
from math import cos, pi, sin, tau
from random import Random

from cast import actor_point, npc_hand
from stagekit import Actor, Camera, Frame, Prop, beam, facing, local, mix, progress, smooth

ASHTRAY = (-10.78,0.,179.65)
BALCONY = (172.2,27.45,336.64)
LANDING = (172.2,0.,341.9)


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


def ashtray_sergei(t=0., yaw=-1.29):
    angry = smooth(t,1.29,1.55) * (1 - smooth(t,2.36,2.68))
    speaking = .05*sin(12.5*t) + .045*sin(8.16*t)
    return Actor('seryoga', shift(ASHTRAY, .019, 1.021, -.018), yaw=yaw + .15*sin(2.5*t),
                 scale=.159, motion='sit', drop=.255, lean=-.17, head_pitch=.03-.18*angry,
                 arms=(.54,.94,.81+angry*.34,1.36+speaking), legs=(1.18,1.07,1.28,1.12),
                 gaze=.12*speaking, spread=.15, shadow=False)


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


def cigarette(actor, t=0., camera=None):
    """Sergei holds a single visible torch with paper, filter, ember, and smoke."""
    root = actor_point(actor, (.216,.987,-.372), t)
    s = actor.scale/.159
    short = shift(root, .014*s, .092*s, -.035*s)
    long = shift(root, .027*s, .193*s, -.084*s)
    flicker = .09*sin(t*12.3) + .05*sin(t*40.)
    pieces = [beam(root,short,.022*s,'#b88655',shine=.07),
              beam(short,long,.021*s,'#ded5c1',shine=.04),
              Prop('sphere', long, (.023*s, .025*s, .024*s), '#ff6f32', shine=.18, glow=1.05+flicker),
              Prop('sphere', long, (.010*s,.014*s,.019*s), '#ffdc83', glow=1.1)]
    if camera:
        w = (.075+.014*sin(t*13.))*s
        pieces.append(Prop('smoke', long, (w,w,.010), '#f27a43', yaw=facing(long,camera.eye), alpha=.24))
        pieces.extend(_smoke(long,t,camera.eye,size=s,strength=.47))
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


def seryoga_ashtray(t):
    at = ASHTRAY
    approach = smooth(t,.62,1.34)
    pull = smooth(t,1.32,2.47)
    wide_eye = shift(at, -4.42,1.95,1.28)
    rim_eye = shift(at, -.99,1.66,-.095)
    close_eye = shift(at, -.47,1.43,-.24)
    close_focus = shift(at, .016,1.138,-.014)
    pick = smooth(t,5.81,7.17)
    drift = .038*sin(t*1.58)*pull
    eye = shift(mix(mix(wide_eye,rim_eye,approach),close_eye,pull), z=drift)
    target = mix(mix(shift(at,.27,1.337,-.07),shift(at,.015,1.146,-.08),approach),close_focus,pull)
    if t >= 5.79:
        eye = mix(shift(at,.85,1.71,-1.29),shift(at,.70,1.61,-1.46),pick)
        target = shift(at, -.52,1.256,.32)
    cam = Camera(eye,target, fov=mix(54.,45.,approach), near=.020)
    man = _passer(t)
    step = progress(t,1.83,3.09)
    denis_at = mix(shift(at,-1.97,0.,1.43), (-11.18,0.,180.10), step)
    denis_yaw = facing(denis_at,at)
    denis = Actor('denis', denis_at, yaw=denis_yaw, motion='walk' if .0 < step < 1. else 'idle',
                  phase=step*6.1, lean=.06+.10*pull-.16*pick, head_pitch=.15*pull,
                  arms=(.34+.40*pick,.81+.34*pick,.17,.51))
    tiny = ashtray_sergei(t, facing(at,close_eye))
    if pick:
        destination = local(denis_at,denis_yaw,-.119,1.149,-.164)
        lift = smooth(pick,0.,.57)
        cross = smooth(pick,.26,.95)
        start = tiny.at
        pocket_top = Prop('box', local(denis_at,denis_yaw,-.119,1.193,-.184),(.215,.100,.027),'#293037',yaw=denis_yaw)
        tiny = replace(tiny,at=(mix(start[0],destination[0],cross), mix(start[1]+.26*lift,destination[1],smooth(pick,.48,1.)),mix(start[2],destination[2],cross)),
                       yaw=mix(tiny.yaw,denis_yaw,cross), arms=(.67,1.03,.54,1.18))
        dx,dy,dz = (v-base for v,base in zip(tiny.at,denis.at))
        c,s = cos(denis_yaw),sin(denis_yaw)
        grip = smooth(pick,0.,.24)*(1.-smooth(pick,.74,1.))
        palm = (c*dx+s*dz-.031, dy+.040, -s*dx+c*dz-.019, grip)
        denis = replace(denis,hands=((0.,0.,0.,0.),palm))
    props = list(ashtray_set())
    if t < 3.08:
        props.extend(_spent_cigarette(t,man))
    if pick < .10:
        props.extend(cigarette(tiny,t,cam))
    else:
        start = shift(at,.04,1.04,.12)
        stop = shift(at,-.15,1.035,.071)
        seam = mix(start,stop,.27)
        props.extend((beam(start,seam,.021,'#a77951'),beam(seam,stop,.019,'#d1c6b5')))
        props.append(pocket_top)
    if 1.45 <= t <= 5.85:
        lip = actor_point(tiny,(0.,1.544,-.091),t,head=True)
        jaw = .001+.0019*abs(sin(t*21.8)*cos(t*10.3))
        props.append(Prop('sphere', lip,(.007,jaw,.0024),'#543737',yaw=tiny.yaw + tiny.gaze))
    actors = (denis, man, tiny) if t < 3.08 else (denis, tiny)
    subtitle = line(t,(1.43,''),(2.88,'Серёга\nТы чё делаешь, долбаёб?!'),
                    (4.13,'Серёга\nПросроченный энергетик. Вот и уменьшился.'),
                    (5.92,'Серёга\nАртём у поликлиники. Он навайбкодит зелье.'),
                    (7.28,'Денис\nЗалезай. Пойдём к Артёму.'))
    return Frame(cam, actors, props, subtitle=subtitle, checklist=2 if pick < .88 else 3)


@lru_cache(maxsize=1)
def balcony_set():
    at = BALCONY
    concrete, frame, glass = '#b5aea1', '#59625d', '#697a7b'
    pieces = [Prop('box',shift(at,y=-.122,z=.019),(3.49,.24,1.99),concrete,shine=.09),
              Prop('box',shift(at,y=.008,z=.035),(3.41,.039,1.90),'#8e877a',shine=.07),
              Prop('box',shift(at,x=-.58,y=1.03,z=-.783),(1.01,2.17,.071),frame,shine=.28),
              Prop('box',shift(at,x=-.58,y=1.44,z=-.720),(.87,1.10,.044),glass,shine=.50),
              Prop('box',shift(at,x=-.58,y=.43,z=-.723),(.87,.78,.050),'#889088',shine=.22),
              Prop('box',shift(at,x=-.21,y=.89,z=-.680),(.048,.139,.036),'#a9a49c',shine=.50),
              Prop('box',shift(at,x=.70,y=1.25,z=-.79),(1.28,1.56,.066),glass,shine=.52)]
    front = at[2]+.98
    for x in (-1.70,-1.16,-.61,-.06,.49,1.04,1.68):
        pieces.append(Prop('box', (at[0]+x,at[1]+.495,front),(.042,.95,.045),frame,shine=.40))
    for y in (.15,.89,.97):
        pieces.append(Prop('box', (at[0],at[1]+y,front),(3.45,.045,.060),frame,shine=.36))
    for x in (-1.70,1.68):
        pieces.append(Prop('box', (at[0]+x,at[1]+.98,at[2]+.12),(.051,.049,1.77),frame,shine=.36))
    for x in (-1.43,1.43):
        pieces.extend((Prop('cup',shift(at,x,.125,.48),(.264,.24,.25),'#96685a',shine=.11),
                       Prop('sphere',shift(at,x,.245,.48),(.249,.252,.234),'#637452',shine=.05)))
    return tuple(pieces)


def _woman_height(t):
    release, apex, landing = 1.33, 2.88, 3.76
    if t < apex:
        lift = progress(t, release, apex)
        return 30.9 * sin(lift*pi/2)**1.3
    return mix(30.9, BALCONY[1]+.038,smooth(t,apex,landing))


def _woman_position(t):
    start = (172.94,0.,343.09)
    u = smooth(t,1.33,3.75)
    return (mix(start[0],BALCONY[0]+.90,u)+.26*sin(u*pi), _woman_height(t),
            mix(start[2],BALCONY[2]+.18,u))


def _flight_glints(t):
    glints = []
    if 1.36 < t < 4.0:
        for i in range(14):
            delay = .034*(i+1)
            sample = t-delay
            if sample < 1.3:
                continue
            location = shift(_woman_position(sample), .22*cos(i*2.4+t*10), .66+.19*sin(i*1.03), .23*sin(i*2.4+t*10))
            width = .025+.027*cos(i*.7+t*11)**2
            opacity = (1.-smooth(t,3.35,3.97))*(1.-.037*i)
            glints.append(Prop('sphere',location,(width,width,width),'#ffe2a1',glow=.75,alpha=opacity))
    return glints


def _grisha_ears(actor, t, spread):
    if spread < .02:
        return ()
    pieces = []
    for sign in (-1, 1):
        x = sign*(.105+.399*spread)
        y = 1.63+.25*spread + .028*spread*sin(t*14.+sign)
        z = .001+.068*spread
        rim = actor_point(actor,(x,y,z),t,head=True)
        base = actor_point(actor,(sign*(.108+.100*spread),1.576+.05*spread,z*.5),t,head=True)
        ears_roll = actor.roll + sign*(-.34-.40*spread)
        orient = dict(yaw=actor.yaw+actor.gaze-sign*.18*spread,pitch=actor.head_pitch-actor.pitch,roll=ears_roll)
        pieces.extend((
            Prop('sphere',base,(.081+.22*spread,.13+.19*spread,.069+.06*spread),'#c08b73',shine=.13,**orient),
            Prop('ear',rim,(.14+.94*spread,.19+.85*spread,.087+.29*spread),'#c9957d',shine=.22,**orient),
        ))
    return tuple(pieces)


def grisha_balcony(t):
    props = list(balcony_set())
    a = _woman_position(t)
    airborne = 1.33 < t < 3.76
    ready = smooth(t,.37,1.24)
    raised = ready*(1.-smooth(t,1.72,2.62))
    caught = smooth(t,3.34,3.79) * (1.-smooth(t,3.86,4.23))
    willow = Actor('woman2', a, yaw=2.9 if t < 1.33 else 3.03+.33*sin(t*5.1)*(1.-smooth(t,3.55,3.80)),
                   motion='air' if airborne else 'idle', pitch=-.09+.11*sin(t*5.8) if airborne else 0.,
                   spread=.34+.27*sin(t*4.) if airborne else .12*ready,
                   drop=.17*caught, arms=(.50+1.34*ready,1.34+1.24*ready,.45+1.21*ready,1.22+1.13*ready),
                   legs=(.58,-.31,.38,-.48) if airborne else None,
                   head_pitch=.17 if airborne else -.05, shadow=not airborne)
    denis_at = (171.91,0.,343.36)
    denis = Actor('denis',denis_at,yaw=facing(denis_at,a)+.04*ready, motion='idle',
                  arms=(.26+1.00*raised,.52+1.62*raised,.22+1.35*raised,.51+1.78*raised),
                  spread=.27, head_pitch=-.09-.44*raised, lean=-.12*raised)
    mark_at = (174.69,0.,342.40) if t > 5.5 else (174.06,0.,344.08)
    mark = Actor('mark',mark_at,yaw=facing(mark_at,LANDING),head_pitch=-.44*raised, arms=(.28,1.09,.16,.71))
    actors = [denis, willow, mark]
    props.extend(_flight_glints(t))
    if t < 1.35:
        u = smooth(t,0.,1.34)
        cam = Camera(mix((175.00,1.83,347.02),(175.32,1.58,347.34),u),
                     (172.8,1.37+.40*u,342.98),fov=52,roll=.018*u)
    elif t < 2.93:
        u = progress(t,1.35,2.93)
        cam = Camera((a[0]+5.13+1.1*sin(pi*u), a[1]+2.35-.96*u, a[2]+8.85-1.54*u),
                     (a[0]-.35,a[1]+1.55,a[2]-.62),fov=51,roll=-.033*sin(pi*u))
    elif t < 4.38:
        u = smooth(t,2.94,4.34)
        eye = mix((176.25,30.89,341.48),(175.30,29.65,342.01),u)
        cam = Camera(eye,(172.29,29.27+.17*(1.-u),336.51),fov=45)
    else:
        descent = progress(t,4.30,6.38)
        y = 28.91*(1.-descent)**1.64
        z = mix(BALCONY[2]+1.62,LANDING[2],smooth(descent,0.,1.))
        g = (LANDING[0]+.29*sin(descent*pi),y,z)
        detail = smooth(t,4.38,5.61)
        stop = smooth(t,5.65,6.84)
        eye = (g[0]+mix(3.86,2.05,detail),g[1]+mix(2.24,1.56,stop),g[2]+mix(7.09,3.54,detail))
        target = shift(g,.03,1.23+.45*(1.-stop),.04)
        cam = Camera(eye,target,fov=mix(46.,43.,stop),roll=.026*sin(descent*pi))
    if 2.94 <= t < 4.38:
        appear = smooth(t,3.21,3.64)
        jump = smooth(t,3.79,4.36)
        grisha = Actor('grisha',(mix(171.62,172.20,jump),BALCONY[1]+.036+1.42*jump,
                                mix(BALCONY[2]-.54,BALCONY[2]+1.62,smooth(t,3.18,4.35))),
                       yaw=pi-.30, motion='air' if jump>.12 else 'idle', scale=mix(.91,1.,appear),
                       arms=(.32+1.58*jump,.51+1.71*jump,.31+1.60*jump,.52+1.83*jump),
                       spread=.21+.64*jump, pitch=.17*jump, gaze=.06, shadow=False)
        if appear > 0.:
            actors.append(grisha)
            props.extend(_grisha_ears(grisha,t,jump*.57))
    elif t >= 4.38:
        open_ears = .51+.49*smooth(t,4.38,4.92)-.96*smooth(t,6.05,6.62)
        crouch = .19*(smooth(t,6.22,6.41)-smooth(t,6.44,6.73))
        grisha = Actor('grisha',g,yaw=2.98-.29*sin(descent*pi),
                       motion='air' if descent < 1. else 'idle',
                       arms=(.26+.67*open_ears,.63+.64*open_ears,.25+.63*open_ears,.54+.64*open_ears),
                       legs=(.32,-.12,.24,-.27) if descent < 1. else None, spread=.17+.71*open_ears,
                       pitch=.11*sin(descent*pi), head_pitch=.03+.10*open_ears, drop=crouch,
                       roll=.066*sin(descent*tau),shadow=descent>.975)
        actors.append(grisha)
        props.extend(_grisha_ears(grisha,t,open_ears))
        if t >= 6.05:
            elder_at = (174.13,0.,340.32)
            actors.append(Actor('elder',elder_at,yaw=facing(elder_at,LANDING)-.2,head_pitch=-.18,
                                arms=(.27,1.04,.61,1.48),gaze=.08))
            fisher_at = (169.97,0.,342.06)
            actors.append(Actor('fisher',fisher_at,yaw=facing(fisher_at,LANDING),arms=(.16,.53,.41,.94)))
            props.append(beam(shift(fisher_at,.19,.58,.12),shift(fisher_at,.45,2.08,.20),.024,'#675d4e',shine=.08))
            puff = smooth(t,6.08,6.36)*(1.-smooth(t,6.40,6.75))
            for i in range(6):
                f = smooth(t,6.29,6.71)
                p = shift(LANDING,(.19+.5*f)*sin(i*tau/6),.066+.14*f,(.19+.5*f)*cos(i*tau/6))
                props.append(Prop('smoke',p,(.14+.29*f,.14+.17*f,.015),'#bbc3bb',yaw=facing(p,cam.eye),alpha=.21*puff))
    caption = line(t,(1.31,''),(2.84,'Десятый этаж'),(6.42,''),
                   (7.03,'Бабушка\nГосподи, опять Гриша.'),(7.62,'Рыбак\nОпять эти из ЖП.'))
    return Frame(cam, actors, props, subtitle=caption, checklist=4 if t < 6.4 else 5)


SHOTS = {'seryoga_ashtray': (7.28, seryoga_ashtray), 'grisha_balcony': (7.64, grisha_balcony)}
