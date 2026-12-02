"""Denis's courtyard throw, Grisha's flight, and the playable landing."""
from dataclasses import replace
from functools import lru_cache
from math import atan2, cos, pi, sin, tau

from cast import _leg_ik, actor_point
from mark_dog import DogActor
from stagekit import Actor, Camera, Frame, Prop, facing, local, mix, progress, smooth
from story_sites import grisha_facade


# 22 Admiral Cherokova Street. Actual game coordinates for way 258783197.
# The fifth entrance is the scenario sector between the mapped fourth and sixth.
WALL_X, FLOOR, WALL_Z = -559.845, 15.25, 267.87
NX, NZ = .99998047, .00624988
YAW_OUT = atan2(NX, -NZ)
HALF_BAY, FRONT, THRESHOLD = 2.025, .325, -1.07
DOOR_U, DOOR_WIDTH = -.92, 1.21
RELEASE, AIR_CAMERA = 2.60, 3.36
BALCONY_OFFSET = 2.82
WOMAN_ENTRY, WOMAN_TOUCH, WOMAN_HIDDEN = 6.64, 7.02, 7.33
GRISHA_RUN, GRISHA_TAKEOFF, GRISHA_TOUCH, HANDOFF = 7.46, 8.48, 12.20, 13.10
DURATION = 14.10
DENIS = (-553.0499878, 0., 269.1199951)
DENIS_YAW = -1.15091479
GRISHA = (-555.8499756, 0., 267.8699951)
GRISHA_YAW = 1.75666249
FINAL_EYE = (-549.2023315, 1.2347225, 269.1199951)
FINAL_TARGET = (-553.0499878, 1.10, 269.1199951)
FINAL_HOUR = 12.0
MARK = local(DENIS, DENIS_YAW, 1.52, 0., .63)


def at(u=0., y=0., depth=0.):
    return (WALL_X + NX * depth - NZ * u, FLOOR + y,
            WALL_Z + NZ * depth + NX * u)


def path(t, keys):
    """Cubic interpolation with continuous velocities and bounded coordinate extrema."""
    def slope(i, axis):
        if i == 0 or i + 1 == len(keys):
            return 0.
        left = (keys[i][axis] - keys[i - 1][axis]) / (keys[i][0] - keys[i - 1][0])
        right = (keys[i + 1][axis] - keys[i][axis]) / (keys[i + 1][0] - keys[i][0])
        return 2 * left * right / (left + right) if left * right > 0. else 0.

    if t <= keys[0][0]:
        return keys[0][1:]
    if t >= keys[-1][0]:
        return keys[-1][1:]
    step = next(i for i in range(len(keys)-1) if t < keys[i+1][0])
    a, b = keys[step:step+2]
    dt = b[0] - a[0]
    u = (t - a[0]) / dt
    a_w, b_w = 1 - u*u*(3 - 2*u), u*u*(3 - 2*u)
    a_s, b_s = u * (u - 1)**2, u*u*(u - 1)
    return tuple(a_w*a[j] + b_w*b[j] + dt*(a_s*slope(step,j) + b_s*slope(step+1,j))
                 for j in range(1, len(a)))


# Both baked loggia glazing and wall are removed inside this one film opening.
# The original horizontal slabs below and above the sixth floor remain visible.
CUTOUT = ((WALL_X-.065,FLOOR+.052,WALL_Z-HALF_BAY),
          (WALL_X+.39,FLOOR+2.922,WALL_Z+HALF_BAY))


@lru_cache(maxsize=1)
def balcony_set():
    def box(u, y, d, w, h, length, color, **args):
        return Prop('box', at(u,y,d), (w,h,length), color, yaw=YAW_OUT, **args)

    cream, frame, trim = '#c1b6a3', '#626a65', '#96958b'
    floor, inside = '#a4a096', '#807364'
    left, right = DOOR_U-DOOR_WIDTH/2, DOOR_U+DOOR_WIDTH/2
    pieces = [
        box(0,-.08,-.39,4.05,.16,1.47,trim),
        box(0,.001,-.39,3.92,.006,1.44,floor),
        box(0,2.877,-.40,4.05,.16,1.46,cream),
        box(-2.0,1.44,-.38,.09,2.91,1.48,cream), box(2.0,1.44,-.38,.09,2.91,1.48,cream),
        box(0,-.095,-2.23,3.94,.19,2.42,inside),
        box(0,2.76,-2.25,3.94,.14,2.58,'#beb3a0'),
        box(0,1.32,-3.53,3.94,2.68,.12,'#bfb49e'),
        box(-1.98,1.35,-2.31,.13,2.70,2.57,'#b9ad97'),
        box(1.98,1.35,-2.31,.13,2.70,2.57,'#a99c85'),
        box(-1.54,1.31,-2.36,.82,2.62,.105,'#a99882'),
        box(-1.54,.052,-2.30,.82,.104,.042,'#716454'),
        box((-1.98+left)*.5,1.40,THRESHOLD,1.98+left,2.80,.13,cream),
        box((right+1.98)*.5,1.40,THRESHOLD,1.98-right,2.80,.13,cream),
        box(DOOR_U,2.493,THRESHOLD,DOOR_WIDTH,.615,.135,cream),
        box(DOOR_U,.022,THRESHOLD,DOOR_WIDTH+.13,.045,.15,'#9c9487'),
        box(left-.044,1.10,THRESHOLD,.088,2.21,.16,frame,shine=.25),
        box(right+.044,1.10,THRESHOLD,.088,2.21,.16,frame,shine=.25),
        box(DOOR_U,2.20,THRESHOLD,DOOR_WIDTH+.16,.092,.16,frame,shine=.25),
        box(.82,1.47,THRESHOLD+.08,1.42,1.31,.058,'#777e79',shine=.36),
        box(.82,1.49,THRESHOLD+.115,.058,1.23,.032,frame),
        box(.82,.79,THRESHOLD+.12,1.46,.065,.15,trim),
        box(-.21,2.64,-2.28,.65,.032,.43,'#e9cc9f',glow=.38),
        box(0,.988,FRONT,4.05,.048,.055,frame,shine=.43),
        box(0,.124,FRONT,4.05,.058,.060,frame,shine=.38),
    ]
    for u in (-1.97,-1.32,-.66,0.,.66,1.32,1.97):
        pieces.append(box(u,.511,FRONT,.042,.966,.047,frame,shine=.36))
    for u in (-1.99,1.99):
        pieces.append(box(u,.985,-.37,.054,.05,1.41,frame,shine=.35))
        pieces.append(box(u,2.56,FRONT-.014,.066,.74,.057,frame,shine=.29))
    # Leave the rail perimeter sound. The fictional leap clears the top bar.
    angle = 1.49
    hinge = left + .025
    center = at(hinge+.50*DOOR_WIDTH*cos(angle),1.09,THRESHOLD-.50*DOOR_WIDTH*sin(angle))
    door_yaw = YAW_OUT + angle
    pieces.append(Prop('box',center,(DOOR_WIDTH-.05,2.12,.076),'#827568',yaw=door_yaw,shine=.17))
    for y, h, shade in ((.45,.69,'#75695e'),(1.50,1.04,'#676e64')):
        place = at(hinge+.50*DOOR_WIDTH*cos(angle),y,THRESHOLD-.50*DOOR_WIDTH*sin(angle)-.041)
        pieces.append(Prop('box',place,(DOOR_WIDTH-.18,h,.026),shade,yaw=door_yaw,shine=.23))
    handle = at(hinge+.81*DOOR_WIDTH*cos(angle)+.051,1.02,THRESHOLD-.81*DOOR_WIDTH*sin(angle))
    pieces.append(Prop('box',handle,(.096,.025,.038),'#c5a275',yaw=door_yaw,shine=.45))
    return tuple(pieces)


WINDUP = ((0.,0.,1.51,-.43),(.58,-.01,1.57,-.44),(1.29,-.012,1.88,.13),
          (1.70,.018,1.91,.31),(1.95,.014,1.94,.19),(2.19,.005,1.97,-.055),
          (2.44,0.,1.97,-.25),(RELEASE,0.,1.92,-.43))
GRISHA_EXIT = ((GRISHA_RUN,.23,.006,-2.20),(7.57,-.32,.006,-1.83),(7.69,-.81,.006,-1.23),
               (7.80,-.96,.007,-.86),(8.02,-.93,.019,-.52),(8.21,-.83,.083,-.20),
               (8.35,-.74,.66,.04),(GRISHA_TAKEOFF,-.65,1.15,.48))


def held_woman(t):
    windup = smooth(t, .50, 1.72)
    unload = smooth(t, 1.88, RELEASE)
    # The upper body, then the hips, rest against the two hands during the arc.
    pose = Actor('vlad_guest', (0., 0., 0.), yaw=DENIS_YAW - 1.47 + 1.30 * windup + .02 * unload,
                 motion='air', pitch=1.47 + .21 * windup - .23 * unload,
                 roll=-.12 + .35 * windup - .16 * unload,
                 arms=(.46,.88,.56,.92), legs=(.14,-.37,.24,-.51), spread=.12,
                 head_pitch=-.07, gaze=.09, shadow=False)
    pivot = local(DENIS, DENIS_YAW, *path(t,WINDUP))
    support = actor_point(pose,(0.,1.10,.065),t)
    return replace(pose,at=tuple(point-offset for point,offset in zip(pivot,support)))


@lru_cache(maxsize=1)
def woman_flight():
    before = held_woman(RELEASE-.13).at
    release = held_woman(RELEASE).at
    return ((RELEASE-.13,*before), (RELEASE,*release),
            (2.86,release[0]-.39,release[1]+.83,release[2]-.11),
            (AIR_CAMERA,-554.17,4.22,268.65), (4.13,-555.26,9.21,268.07),
            (4.82,-556.43,15.77,267.53), (5.34,*at(-.34,3.25,2.62)),
            (5.83,*at(-.57,2.28,1.49)), (6.14,*at(-.79,1.52,.79)),
            (6.31,*at(-.91,1.19,.42)), (6.49,*at(-.93,.56,-.42)),
            (WOMAN_ENTRY,*at(-.93,.16,THRESHOLD)), (6.83,*at(-.89,.095,-1.93)),
            (WOMAN_TOUCH,*at(-.84,.006,-2.65)), (7.16,*at(-1.24,.006,-2.97)),
            (WOMAN_HIDDEN,*at(-1.65,.006,-3.03)))


def woman(t):
    if t <= RELEASE:
        return held_woman(t), ()
    if t >= WOMAN_HIDDEN:
        return None, ()
    initial = held_woman(RELEASE)
    lift = smooth(t,RELEASE,RELEASE+1.24)
    spread = smooth(t,RELEASE,RELEASE+.62)
    fold = smooth(t,5.89,WOMAN_ENTRY)
    land = smooth(t,6.79,WOMAN_TOUCH)
    inside_turn = smooth(t,6.94,7.23)
    settle = smooth(t,6.95,7.11)*(1-smooth(t,7.16,WOMAN_HIDDEN))
    air = 1.-land
    bend = _leg_ik(.035*settle,.763-.18*settle)
    legs = mix(mix(initial.legs,(.58,-.41,.34,-.56),spread),(*bend,*bend),land)
    yaw = YAW_OUT + pi + (-.71+.21*sin(4.3*t))*(1.-fold) + .98*inside_turn
    turn = atan2(sin(yaw-initial.yaw),cos(yaw-initial.yaw))
    flare = .14*sin(8.7*t)*air
    arms = mix(mix(initial.arms,(1.87+flare,2.46+flare,2.18-flare,2.86-flare),spread),
               (.53,.91,.62,1.12),fold)
    a = replace(initial,at=path(t,woman_flight()),yaw=initial.yaw+lift*turn,
                motion='air' if t < WOMAN_TOUCH else 'walk', phase=max(0.,t-WOMAN_TOUCH)*16.,
                power=.74, lean=-.19*air*lift+.19*settle,drop=.18*settle,
                legs=legs if t < WOMAN_TOUCH else None,arms=arms,
                pitch=mix(initial.pitch,.18*air-.11*settle,lift),
                roll=mix(initial.roll,.11*sin(t*5.1)*air,lift),
                spread=mix(initial.spread,mix(.38+.27*sin(t*2.8)**2,.09,fold),spread),
                head_pitch=mix(initial.head_pitch,.07+.18*air,lift),
                gaze=mix(initial.gaze,-.73*air+.16*settle,lift),shadow=t >= WOMAN_TOUCH)
    cry = smooth(t,2.68,2.82)*(1-smooth(t,6.47,6.65))
    # Fitted face-space mouth cue on the existing actor. The audio is original.
    mouth = actor_point(a,(0.,1.550,-.103),t,head=True)
    voice = Prop('sphere',mouth,(.037+.020*cry,.009+.058*cry,.014),'#3d2528',
                 yaw=a.yaw+a.gaze,pitch=a.head_pitch-a.pitch,roll=a.roll,shine=.055)
    return a, (voice,) if cry > .04 else ()


def grisha(seconds):
    if seconds < GRISHA_RUN:
        return None
    t = seconds - BALCONY_OFFSET
    takeoff, touch_time = 5.66, 9.38
    wingbeat = smooth(t,5.24,5.87)*(1-smooth(t,9.28,10.03))
    ears = .86 * wingbeat * sin((t-5.36)*tau*1.83)
    if seconds < GRISHA_TAKEOFF:
        body = at(*path(seconds,GRISHA_EXIT))
        fear = 1.-smooth(seconds,7.99,8.34)
        launch = smooth(seconds,8.08,GRISHA_TAKEOFF)
        stride = 1.-smooth(seconds,8.21,8.39)
        turn = -.64*(1.-smooth(seconds,7.54,7.96))
        return Actor('grisha',body,yaw=YAW_OUT+turn,motion='run' if stride > .11 else 'air',
                     power=stride, phase=(seconds-GRISHA_RUN)*2.17*tau,
                     arms=mix((.56,1.14,.82,1.32),(1.10,1.35,1.04,1.38),launch) if stride < .21 else None,
                     lean=.11*fear+.15*stride, gaze=-.23*fear,
                     head_pitch=-.21*fear+.12*launch, pitch=.13*launch,
                     spread=.10+.18*fear+.36*launch,
                     shadow=seconds >= 7.80 and launch < .29,ear_flap=ears)

    launch = at(*GRISHA_EXIT[-1][1:])
    touch = (GRISHA[0],GRISHA[1]+.006,GRISHA[2])
    flight = ((takeoff,*launch),(6.14,-558.41,16.57,267.39),
              (6.85,-555.9,13.35,266.76),(7.52,-553.73,9.28,266.13),
              (8.21,-552.94,4.95,266.55),(8.84,-554.44,1.64,267.07),
              (touch_time,*touch),(10.32,*GRISHA))
    body = path(t,flight)
    settle = smooth(t,touch_time,9.61)*(1-smooth(t,9.70,10.24))
    landing = smooth(t,8.76,touch_time)
    turning = smooth(t,7.61,8.71)*(1-smooth(t,9.15,10.26))
    sweep = sin(progress(t,takeoff,touch_time)*pi)
    yaw = mix(YAW_OUT+.21*sweep,GRISHA_YAW,landing)+.96*turning
    legs = _leg_ik(.045*settle,.763-.19*settle)
    flying = t < touch_time
    arms = mix((.98,.95,1.21,1.27),(.18,.40,.16,.36),landing)
    takeoff_pose = 1.-smooth(t,takeoff,6.07)
    return Actor('grisha',body,yaw=yaw,motion='air' if flying else 'idle',
                 pitch=.13*takeoff_pose-.40*sweep*(1-landing),
                 roll=.19*sweep*sin(3.8*t)*(1-landing),
                 arms=mix(arms,(1.10,1.35,1.04,1.38),takeoff_pose),
                 legs=mix((.49,-.25,.63,-.33),(*legs,*legs),landing),
                 drop=.19*settle, lean=.20*settle,
                 spread=.13+.37*(1.-landing), gaze=.08*sweep,
                 head_pitch=.12*takeoff_pose+.13*sweep-.09*settle,
                 shadow=not flying,ear_flap=ears)


def denis_throw(t, arriving):
    windup = smooth(t,.57,1.72)
    unload = smooth(t,1.88,RELEASE)
    recover = smooth(t,RELEASE+.11,AIR_CAMERA)
    load = windup*(1.-unload)
    look_up = smooth(t,RELEASE,3.48)*(1.-smooth(t,12.15,12.85))
    hero = Actor('denis',DENIS,yaw=DENIS_YAW,lean=-.19*load+.25*unload*(1.-recover),
                 drop=.055*load,roll=.045*load,gaze=.13*look_up,head_pitch=-.31*look_up,
                 arms=mix((.69,.90,.61,.87),(-.03,.13,-.03,.13),recover),pocket_seryoga=True)
    if recover >= 1.:
        return hero

    held = arriving if t <= RELEASE else held_woman(RELEASE)
    c,s = cos(hero.yaw),sin(hero.yaw)
    hands = []
    for side in (1.,-1.):
        body_contact = (side*mix(.035,.164,windup),1.10-side*.219*(1.-windup),.064)
        world = actor_point(held,body_contact,min(t,RELEASE))
        dx,y,dz = (value-pivot for value,pivot in zip(world,DENIS))
        forward = smooth(t,RELEASE,RELEASE+.15)*(1.-recover)
        hands.append((c*dx+s*dz,y+.035*forward,-s*dx+c*dz-.106*forward,1.-recover))
    return replace(hero,hands=tuple(hands))


def camera(t, arriving, flying):
    if t < AIR_CAMERA:
        opening = smooth(t,0.,2.25)
        lift = smooth(t,RELEASE,3.38)
        eye = local(DENIS,DENIS_YAW,2.63+.18*opening,1.73+.35*lift,-3.27-.14*opening)
        aim = local(DENIS,DENIS_YAW,-.05,1.21+.81*lift,-.19-.39*lift)
        return Camera(eye,aim,fov=47.+6.*lift,near=.075)
    if t < GRISHA_TAKEOFF:
        door_eye, door_aim = at(-1.01,1.73,3.39), at(DOOR_U,1.14,-1.76)
        approach = smooth(t,5.14,6.41)
        if t < 6.56:
            x,y,z = arriving.at
            height = mix(.52,1.03,smooth(t,3.42,4.26))
            return Camera(mix((x+3.12,y+1.78,z+4.02),door_eye,approach),
                          mix((x,y+height,z),door_aim,smooth(t,6.16,6.56)),fov=mix(47.,43.,approach),
                          roll=.022*sin(t*1.9)*(1.-approach),near=.075)
        pull_back = smooth(t,7.57,GRISHA_TAKEOFF)
        launch = at(*GRISHA_EXIT[-1][1:])
        launch_eye = (launch[0]+4.88,launch[1]+2.22,launch[2]+3.56)
        aim = door_aim if flying is None else mix(door_aim,(flying.at[0],flying.at[1]+1.13,flying.at[2]),
                                                  smooth(t,7.67,8.17))
        aim = mix(aim,(launch[0],launch[1]+1.09,launch[2]),smooth(t,8.19,GRISHA_TAKEOFF))
        return Camera(mix(door_eye,launch_eye,pull_back),aim,fov=mix(43.,53.,pull_back),near=.075)
    time = t-BALCONY_OFFSET
    if time < 9.91:
        pacing = smooth(time,5.66,8.34)
        portrait = smooth(time,5.88,6.56)*(1.-smooth(time,7.62,8.54))
        eye = (flying.at[0]+mix(mix(4.88,6.01,pacing),3.42,portrait),
               max(1.45,flying.at[1]+mix(mix(2.22,1.88,pacing),1.54,portrait)),
               flying.at[2]+mix(mix(3.56,3.31,pacing),2.18,portrait))
        center = (flying.at[0],flying.at[1]+mix(1.09,1.20,portrait),flying.at[2])
        lock = smooth(time,8.84,9.91)
        return Camera(mix(eye,FINAL_EYE,lock),mix(center,FINAL_TARGET,lock),
                      fov=mix(mix(53.,49.,portrait),56.,lock),roll=.038*sin(2.9*time)*(1-lock),near=.075)
    return Camera(FINAL_EYE,FINAL_TARGET,fov=56.,near=.075)


def grisha_balcony(t):
    arriving, mouth = woman(t)
    flying = grisha(t)
    eye = camera(t,arriving,flying)
    denis = denis_throw(t,arriving)
    watching = .36*smooth(t,RELEASE,4.64)*(1.-smooth(t,11.70,12.83))
    mark = DogActor(MARK,facing(MARK,DENIS)-.17,clock=.76*t,
                    head_yaw=-.16*watching,head_pitch=-watching)
    caption = ('Адмирала Черокова, 22\nПодъезд 5 · 6-й этаж' if t < 1.9583 else
               'Женщина\nА-а-а!' if 2.68 <= t < 6.47 else
               'Гриша\nДа ну нахуй!' if 7.72 <= t < 9.31 else
               'Гриша\nДенис, ну ты что, совсем ебанутый, что ли?' if 12.24 <= t < DURATION else '')
    check = (3 if t < GRISHA_TOUCH else 4) if t < HANDOFF else None
    actors = tuple(actor for actor in (arriving,flying,denis) if actor is not None)
    return Frame(eye,actors,(*grisha_facade(),*balcony_set(),*mouth),subtitle=caption,checklist=check,
                 cutout=CUTOUT,sun=(0.,1.),dogs=(mark,))
