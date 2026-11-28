"""Three additional films on the surveyed exterior story route."""
from dataclasses import replace
from math import cos, pi, sin, tau

from staged import CANAL, CANAL_BUCKET, DENIS_ENTRY, camera, line, looked, pocket, serpent, shift
from stagekit import Actor, Camera, Frame, Prop, beam, facing, local, mix, progress, smooth

# The baked slipway meets the water between the dry landing and the submerged ramp.
CANAL_WATER_Y = -3.84
RAMP_TOP = (-49.079, -3.514, 351.16)
RAMP_LANDING = (-49.079, -3.65, 347.26)
RAMP_TOE = (-49.079, -3.65, 346.09)
# The facade at this world position is z=216.7988 metres. The vestibule is film set dressing.
DOOR_HINGE = (54.45, .992, 216.956)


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


def canal_lift(t):
    start = shift(CANAL,-.83,0.,2.92)
    braced = shift(CANAL,-.80,0.,1.15)
    first = smooth(t,2.22,2.78)*(1.-smooth(t,3.27,3.72))
    second = smooth(t,3.83,4.58)*(1.-smooth(t,5.11,5.53))
    load = .83*first + second
    grip = smooth(t,1.76,2.49)*(1.-smooth(t,5.38,5.92))
    recoil = smooth(t,5.25,5.57)*(1.-smooth(t,5.66,6.22))
    shake = .012*sin(t*31.)*load
    palms = (shift(CANAL,-.57+shake,.535, .26),shift(CANAL,-1.01+shake,.462,.47))
    if t < 1.78:
        denis = advance('denis',start,braced,t,.26,1.78)
    else:
        pose = looked('denis', shift(braced,shake,0.,.16*recoil), shift(CANAL,-.72,0.,0.),
                      motion='crouch' if grip>.22 else 'idle', power=grip,
                      lean=.40*grip+.23*load-.29*recoil,drop=.32*grip-.087*load,
                      arms=(.58+.42*grip,.84+.65*grip,.48+.50*grip,.96+.58*grip),
                      gaze=.33*smooth(t,5.67,6.41),head_pitch=.24*grip-.22*recoil,
                      roll=.035*sin(t*11.)*load,spread=.11)
        denis = hold(pose,*palms,weight=grip*.99)
    tiny,rim = pocket(denis,t,pointing=t<1.6 or t>6.14)
    grisha_at = shift(CANAL,-2.20,0.,1.64)
    grisha = looked('grisha',grisha_at,denis.at,head_pitch=.05+.13*grip,
                    gaze=-.16+.24*recoil,arms=(.12,.63,.28+.62*recoil,.74+.63*recoil))
    mark_at = shift(CANAL,-1.58,0.,2.28)
    mark = looked('mark',mark_at,denis.at,lean=.17+.2*load,head_pitch=.17,
                  arms=(.16,.49,.38,.79),drop=.063*load)
    props = list(serpent(t,1.27))
    props.append(rim)
    skid = max(first,second) * (.50+.50*sin(t*28.)**2)
    for i in range(7):
        theta = i*2.399 + t*3.1
        offset = .25+.22*(i/7)
        dust = shift(braced,offset*cos(theta),.07+.10*(i % 4),offset*sin(theta))
        props.append(Prop('smoke',dust,(.09,.11,.014),'#c69578',yaw=.32*sin(theta),alpha=.19*skid))
    if t < 1.76:
        cam = camera(t,1.76,shift(CANAL,-6.42,2.18,-3.33),shift(CANAL,-4.58,1.87,-2.67),
                     shift(CANAL,.02,.90,.64),shift(CANAL,-.61,.99,.51),fov=52)
    elif t < 5.48:
        f = smooth(t,1.76,5.48)
        eye = (mix(-42.38,-42.86,f)+shake, mix(1.54,1.13,f), mix(368.47,369.08,f))
        cam = Camera(eye,(-44.67,.79+.08*recoil,368.62),fov=55,roll=.012*load)
    else:
        u = smooth(t,5.48,7.55)
        cam = Camera(mix((-43.13,1.60,367.79),(-43.67,1.48,367.94),u),
                     mix((-44.85,1.21,368.83),(-44.86,1.29,368.90),u),fov=53,near=.035)
    text = line(t,(1.55,'Серёга\nДавай, ты же сильный.'),(2.42,''),(3.67,'Денис\nРаз… два…'),
                (5.48,''),(6.32,'Денис\nДа он даже не качнулся!'),
                (7.52,'Серёга\nТриста миллионов тонн. Возьми ведро.'))
    return Frame(cam,(denis,tiny,grisha,mark),props,dusk=.41,subtitle=text,checklist=5)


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


SHOTS = {'canal_lift': (7.55,canal_lift), 'canal_bucket': (7.73,canal_bucket), 'denis_door': (7.95,denis_door)}
