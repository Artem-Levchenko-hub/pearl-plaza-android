"""Continuous arrival, the startled launch, and the playable courtyard handoff."""
from functools import lru_cache
from math import atan2, cos, pi, sin, tau

from cast import _leg_ik, actor_point
from stagekit import Actor, Camera, Frame, Prop, mix, progress, smooth


# 22 Admiral Cherokova Street. Actual game coordinates for way 258783197.
# The fifth entrance is the scenario sector between the mapped fourth and sixth.
WALL_X, FLOOR, WALL_Z = -559.845, 15.25, 267.87
NX, NZ = .99998047, .00624988
YAW_OUT = atan2(NX, -NZ)
HALF_BAY, FRONT, THRESHOLD = 2.025, .325, -1.07
DOOR_U, DOOR_WIDTH = -.92, 1.21
WOMAN_TOUCH, GRISHA_TAKEOFF, GRISHA_TOUCH, HANDOFF = 3.96, 5.66, 9.38, 10.28
DURATION = 11.25
DENIS = (-553.0499878, 0., 269.1199951)
DENIS_YAW = -1.15091479
GRISHA = (-555.8499756, 0., 267.8699951)
GRISHA_YAW = 1.75666249
FINAL_EYE = (-549.2023315, 1.2347225, 269.1199951)
FINAL_TARGET = (-553.0499878, 1.10, 269.1199951)
FINAL_HOUR = 12.0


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


WOMAN_PATH = ((0.,-2.77,2.74,13.8),(1.04,-2.53,3.73,10.17),(2.00,-1.97,3.46,6.91),
              (2.83,-.63,2.54,3.21),(3.49,.61,1.27,.46),(3.68,.77,.72,-.06),
              (WOMAN_TOUCH,.86,.005,-.41),(4.23,.95,.005,-.47),(5.00,.96,.005,-.47))
WOMAN_VIEW = ((0.,3.62,5.10,19.65),(1.08,3.98,4.42,16.11),(2.06,4.09,3.53,10.29),
              (2.94,4.28,2.49,6.74),(3.5,4.08,2.22,5.74),(4.38,3.51,2.05,4.77))
GRISHA_EXIT = ((0.,DOOR_U,.006,-1.31),(3.92,DOOR_U,.006,-1.31),(4.23,-.95,.006,-1.64),
               (4.54,-1.01,.006,-1.62),(4.89,-.99,.007,-.94),(5.12,-.93,.019,-.51),
               (5.39,-.83,.083,-.20),(5.53,-.74,.66,.04),(GRISHA_TAKEOFF,-.65,1.15,.48))


def woman(t):
    close = smooth(t,3.38,WOMAN_TOUCH)
    settle = smooth(t,WOMAN_TOUCH,4.17)*(1-smooth(t,4.21,4.94))
    air = 1-close
    body = at(*path(t,WOMAN_PATH))
    bend = _leg_ik(.035*settle,.763-.18*settle)
    pose_legs = mix((.58,-.41,.34,-.56),(*bend,*bend),close)
    look = YAW_OUT + pi - .71 + .21*sin(4.3*t)*air
    flare = .14*sin(8.7*t)*air
    a = Actor('woman2',body,yaw=look,motion='air' if t < WOMAN_TOUCH else 'idle',
              lean=-.19*air + .19*settle, drop=.18*settle, legs=pose_legs,
              pitch=.18*air-.11*settle, roll=.11*sin(t*5.1)*air,
              arms=mix((1.87+flare,2.46+flare,2.18-flare,2.86-flare),(.53,.91,.62,1.12),close),
              spread=mix(.38+.27*sin(t*2.8)**2,.18,close),
              head_pitch=.07+.18*air, gaze=-.73*air+.16*settle, shadow=t >= WOMAN_TOUCH)
    cry = smooth(t,.55,.70)*(1-smooth(t,3.83,3.99))
    # Fitted face-space mouth cue on the existing actor. The audio is original.
    mouth = actor_point(a,(0.,1.550,-.103),t,head=True)
    voice = Prop('sphere',mouth,(.037+.020*cry,.009+.058*cry,.014),'#3d2528',
                 yaw=a.yaw+a.gaze,pitch=a.head_pitch-a.pitch,roll=a.roll,shine=.055)
    return a, (voice,) if cry > .04 else ()


def grisha(t):
    fear = smooth(t,3.65,4.12)*(1-smooth(t,4.53,5.03))
    if t < GRISHA_TAKEOFF:
        body = at(*path(t,GRISHA_EXIT))
        sprint = smooth(t,4.49,4.76)*(1-smooth(t,5.36,5.62))
        launch = smooth(t,5.21,GRISHA_TAKEOFF)
        actor = Actor('grisha',body,yaw=YAW_OUT+.23*rear_glance(t),
                      motion='run' if sprint > .02 else 'air' if launch > .2 else 'idle',
                      power=sprint, phase=progress(t,4.49,5.41)*2.27*tau,
                      arms=mix((.16+1.49* fear,.63+1.62*fear,.18+1.40*fear,.62+1.70*fear),
                               (1.10,1.35,1.04,1.38),launch) if sprint < .1 else None,
                      lean=.20*fear+.22*sprint, gaze=-.29*fear,
                      head_pitch=-.21*fear+.12*launch, pitch=.13*launch,
                      spread=.12+.62*fear+.38*launch, shadow=launch < .23)
        wings = smooth(t,5.11,GRISHA_TAKEOFF)
        return actor,wings

    launch = at(*GRISHA_EXIT[-1][1:])
    touch = (GRISHA[0],GRISHA[1]+.006,GRISHA[2])
    flight = ((GRISHA_TAKEOFF,*launch),(6.14,-558.41,16.57,267.39),
              (6.85,-555.9,13.35,266.76),(7.52,-553.73,9.28,266.13),
              (8.21,-552.94,4.95,266.55),(8.84,-554.44,1.64,267.07),
              (GRISHA_TOUCH,*touch),(10.32,*GRISHA))
    body = path(t,flight)
    settle = smooth(t,GRISHA_TOUCH,9.61)*(1-smooth(t,9.70,10.24))
    landing = smooth(t,8.76,GRISHA_TOUCH)
    turning = smooth(t,7.61,8.71)*(1-smooth(t,9.15,10.26))
    sweep = sin(progress(t,GRISHA_TAKEOFF,GRISHA_TOUCH)*pi)
    yaw = mix(YAW_OUT+.21*sweep,GRISHA_YAW,landing)+.96*turning
    legs = _leg_ik(.045*settle,.763-.19*settle)
    flying = t < GRISHA_TOUCH
    arms = mix((.98,.95,1.21,1.27),(.18,.40,.16,.36),landing)
    actor = Actor('grisha',body,yaw=yaw,motion='air' if flying else 'idle',
                  pitch=-.49*sweep*(1-landing), roll=.23*sweep*sin(3.8*t)*(1-landing),
                  arms=arms,legs=mix((.49,-.25,.63,-.33),(*legs,*legs),landing),
                  drop=.19*settle, lean=.20*settle,
                  spread=.13+.48*(1.-landing), gaze=.08*sweep,
                  head_pitch=.13*sweep-.09*settle, shadow=not flying)
    wings = 1.-smooth(t,9.48,10.19)
    return actor,wings


def rear_glance(t):
    return smooth(t,3.66,4.31)*(1-smooth(t,4.42,4.83))


def plumage(actor, t, spread):
    if spread <= .001:
        return ()
    phase = (t-5.37) * tau * 1.31
    flapping = sin(phase) * (.13+.45*smooth(t,5.22,6.17))
    flapping *= 1.-.38*smooth(t,6.48,8.68)
    folded = 1.-spread
    pieces = []
    for side in (-1,1):
        root = actor_point(actor,(side*.139,1.34,.133),t)
        roll = side*(.28 + flapping - .93*folded + actor.roll)
        yaw = actor.yaw + side*.18*folded
        size = (.22+1.67*spread,.84+.13*spread,.45+.83*spread)
        mirror = '_left' if side < 0 else ''
        args = dict(yaw=yaw,pitch=-.45*actor.pitch+.72+.11*folded,roll=roll,alpha=smooth(spread,0.,.18))
        pieces.extend((Prop('wing'+mirror,root,size,'#574d44',shine=.08,**args),
                       Prop('wing_cover'+mirror,root,size,'#a58462',shine=.13,**args)))
    return tuple(pieces)


def camera(t, arriving, flying):
    if t < 4.38:
        eye = at(*path(t,WOMAN_VIEW))
        center = (arriving.at[0],arriving.at[1]+1.05,arriving.at[2])
        aim = mix(center,at(-.08,1.15,-.23),smooth(t,3.20,4.20)*.52)
        return Camera(eye,aim,fov=mix(50.,43.,smooth(t,.4,3.3)),roll=.025*sin(t*1.9),near=.075)
    if t < 5.64:
        eye = at(*path(t,((4.38,1.12,1.63,1.01),(4.82,.82,1.62,1.05),(5.28,.11,1.74,3.18),
                         (5.64,.24,2.31,4.91))))
        aim = mix((flying.at[0],flying.at[1]+1.43,flying.at[2]),at(-.29,1.52,.10),smooth(t,5.31,5.64)*.35)
        return Camera(eye,aim,fov=mix(34.,56.,smooth(t,4.81,5.48)),near=.075)
    if t < 9.91:
        pacing = smooth(t,5.66,8.34)
        eye = (flying.at[0]+mix(4.88,6.01,pacing),max(1.45,flying.at[1]+mix(2.22,1.88,pacing)),
               flying.at[2]+mix(3.56,3.31,pacing))
        center = (flying.at[0],flying.at[1]+1.09,flying.at[2])
        lock = smooth(t,8.84,9.91)
        return Camera(mix(eye,FINAL_EYE,lock),mix(center,FINAL_TARGET,lock),
                      fov=mix(53.,56.,lock),roll=.038*sin(2.9*t)*(1-lock),near=.075)
    return Camera(FINAL_EYE,FINAL_TARGET,fov=56.,near=.075)


def grisha_balcony(t):
    arriving, mouth = woman(t)
    flying, opened = grisha(t)
    eye = camera(t,arriving,flying)
    props = list(balcony_set())
    props.extend(mouth)
    props.extend(plumage(flying,t,opened))
    denis = Actor('denis',DENIS,yaw=DENIS_YAW,motion='idle',gaze=.18*(1-smooth(t,9.45,10.08)),
                  head_pitch=-.23*(1-smooth(t,9.43,10.22)))
    caption = ('Адмирала Черокова, 22\nПодъезд 5 · 6-й этаж' if t < 1.94 else
               'Женщина\nА-а-а!' if 2.55 < t < 3.80 else '')
    check = (4 if t < GRISHA_TOUCH else 5) if t < HANDOFF else None
    return Frame(eye,(arriving,flying,denis),tuple(props),subtitle=caption,checklist=check,
                 cutout=CUTOUT,sun=(0.,1.))
