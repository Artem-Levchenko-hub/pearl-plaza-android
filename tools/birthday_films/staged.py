"""World-space staging for the second Birthday Scenario film."""
from dataclasses import replace
from math import cos, pi, sin, tau

from cast import _leg_ik, actor_point, artem_jacket_grasp, artem_jacket_point, npc_hand, style_for
from finales import DIRECTOR_DURATION, FIRED_DURATION, director_scene, fired_scene
from hero_shots import ASHTRAY, ashtray_sergei, ashtray_set, cigarette
from mark_dog import DogActor
from stagekit import Actor, Camera, Frame, Prop, beam, facing, local, mix, progress, smooth
from story_sites import (BAKERY, DENIS_PORCH, bakery_facade, denis_entry_frame, denis_entry_parts,
                         denis_position, grisha_facade, loaf)


FRONT = (-53., 0., 518.)
VLAD = (-45.75, 0., 371.75)
# Exterior anchors surveyed with World and Runner. Hall and apartment are filmed interior sets.
CLINIC = (-91.35, 0., -247.50)
GRISHA_CALL = (-91.84, 0., -258.30)
GRISHA_HOME = (-548.80, 0., 271.80)
GRISHA_ENTRY = (-558.25, 0., 267.87)
HALL = (-563.21, 15.25, 267.87)
DENIS_HOME = denis_position(0., 8.4, -8.)
CANAL = (-44., 0., 367.65)
CANAL_BUCKET = (-54., 0., 367.65)
ARTEM_WAKE_DURATION, DENIS_PARTY_DURATION = 13.2, 6.70
EPILOGUE_BASE_DURATION, CREDITS_DURATION = 15.6, 9.45
EPILOGUE_DRINK_START, EPILOGUE_DRINK_END = 8.12, 8.68
EPILOGUE_DRINK_EXTRA = 2.368  # 111 AAC frames at 48 kHz, matching story-audio/epilogue.m4a.
EPILOGUE_DURATION = EPILOGUE_BASE_DURATION + EPILOGUE_DRINK_EXTRA
POST_CREDITS_DURATION = 7.0

CREAM = '#f0e2c7'
WALNUT = '#695143'
METAL = '#4c5553'
COAL = '#262b2d'
GOLD = '#daa650'
TEAL = '#406e67'
WHITE = '#f3e5cb'


def shift(origin, x=0., y=0., z=0.):
    return origin[0] + x, origin[1] + y, origin[2] + z


def camera(t, duration, eye, end, target, aim=None, **lens):
    eased = smooth(t, 0., duration)
    return Camera(mix(eye, end, eased), target if aim is None else mix(target, aim, eased), **lens)


def line(t, *cues):
    return next((text for stop, text in cues if t < stop), '')


def looked(name, at, target, **pose):
    return Actor(name, at, yaw=facing(at, target), **pose)


def walk(name, a, b, t, start, end, *, run=False, pose=None):
    amount = progress(t, start, end)
    motion = ('run' if run else 'walk') if 0. < amount < 1. else 'idle'
    return Actor(name, mix(a, b, amount), yaw=facing(a, b), motion=motion,
                 phase=amount * (tau * (4 if run else 3)), **(pose or {}))


def pocket(owner, t, *, pointing=False):
    at = local(owner.at, owner.yaw, -.136, 1.068, -.165)
    rim = Prop('box', local(owner.at, owner.yaw, -.136, 1.141, -.191),
               (.156, .057, .024), '#2b3038', yaw=owner.yaw, shine=.025)
    tiny = Actor('seryoga', at, yaw=owner.yaw + .12 + .23 * sin(t * 4.),
                 scale=.159, motion='point' if pointing else 'idle',
                 arms=(-1.22, -.20, -.64, -1.20) if pointing else None,
                 phase=t * 4., shadow=False)
    return tiny, rim


def arrival(t):
    start = FRONT
    finish = shift(FRONT, 2.8, 0., -9.7)
    hero = walk('denis', start, finish, t, .65, 4.9, run=True)
    eye = shift(hero.at, -1.7 - 1.0 * smooth(t, 0., 5.), 1.61, 4.9)
    aim = shift(hero.at, .09, 1.39 + .70 * smooth(t, 0., 5.), -5.7)
    subtitle = 'Собрать пацанов\nЖемчужная Плаза' if t < 2.2 else ''
    return Frame(Camera(eye, aim, fov=53), (hero,), subtitle=subtitle, checklist=0)


def vlad_group(t, *, later=False):
    offsets = ((-2.27, .88), (-1.22, 1.13), (-.25, 1.49), (1.04, 1.17), (2.07, .53))
    dancers = []
    for i, (x, z) in enumerate(offsets):
        beat = t * 6.45 + i * .73
        at = shift(VLAD, x + .12 * sin(beat), 0., z + .11 * cos(beat))
        if later and i == 1 and t > 3.05:
            friend = walk('woman2', at, shift(VLAD, -2.95, 0., -3.3), t, 3.05, 5.35)
            dancers.append(friend)
        else:
            dancers.append(Actor('woman' if i == 0 else f'woman{i + 1}', at, yaw=-.19 + .16 * x,
                                 motion='dance', phase=beat, power=.73 + i * .04))
    return tuple(dancers)


def vlad_dance(t):
    d = shift(VLAD, -2.75, 0., -1.40)
    arriving = walk('denis', shift(d, -.80, 0., -2.10), d, t, .38, 2.25)
    hero = arriving if t < 2.25 else looked('denis', d, VLAD, motion='idle', gaze=.12)
    if t < 3.0:
        vlad = Actor('vlad', shift(VLAD, .14 * sin(t * 6.), 0., 0.), yaw=-.12,
                     motion='dance', phase=t * 6.45, power=1.)
    else:
        vlad = looked('vlad', VLAD, d, motion='point', arms=(-.38, -.8, -1.38, -.35), gaze=.16)
    if t > 5.62:
        hero = walk('denis', d, shift(d, -3.6, 0., -.52), t, 5.62, 6.8)
    cam = camera(t, 6.8, shift(VLAD, -3.05, 1.64, -5.68), shift(VLAD, -1.28, 1.75, -5.05),
                 shift(VLAD, -.35, 1.12, .62), fov=52)
    subtitle = line(t, (.18, ''), (1.04, 'Хор\nКороль свитипса!'), (1.90, 'Хор\nМясная дубина!'),
                    (2.78, 'Хор\nМистер бизнес!'), (4.08, 'Денис\nТы не знаешь, где пацаны?'),
                    (6.27, 'Влад\nВ парке много собак. Поищи там.'))
    return Frame(cam, (hero, vlad, *vlad_group(t)), subtitle=subtitle, checklist=0)


POCKET_ROUTE_DURATION = 8.96
CLINIC_BENCH_DURATION = 6.64
GRISHA_WAIT_DURATION = 7.27


def pocket_route(t):
    start = (-15.15, 0., 182.10)
    end = (-16.33, 0., 188.1)
    denis = walk('denis', start, end, t, .08, 6.75)
    tiny, rim = pocket(denis, t, pointing=1.0 < t < 4.4)
    eye = local(denis.at, denis.yaw, -.77 - .45 * smooth(t, 2.9, 6.51), 1.38, -1.64)
    aim = local(denis.at, denis.yaw, -.10, 1.22, -.15)
    subtitle = line(t, (.06, ''), (2.28, 'Серёга\nЗахвати все «ВкусВиллы» и «Ozon Fresh».'),
                    (2.35, ''), (3.55, 'Денис\nА если не захвачу?'), (3.63, ''),
                    (6.43, 'Серёга\nУволят, и меня из кармана вытряхнут.'),
                    (6.51, ''), (8.65, 'Серёга\nСтой-стой-стой-стой, я перепутал поворот.'))
    return Frame(Camera(eye, aim, fov=50, near=.024), (denis, tiny), (rim,), subtitle=subtitle, checklist=2)


def clinic_set():
    # The world bench from BirthdaySiteRenderer, including its ground clearance.
    def slat(left, low, front, right, top, back, color):
        center = shift(CLINIC, (left + right) * .5, .003 + (low + top) * .5, (front + back) * .5)
        return Prop('box', center, (right - left, top - low, back - front), color)

    props = []
    for i in range(3):
        x = -.281 + .195 * i
        props.append(slat(x, .422, -1.065, x + .178, .502, 1.065, '#765745' if i == 1 else WALNUT))
    props.extend((slat(-.292, .615, -1.065, -.228, .751, 1.065, '#82614b'),
                  slat(-.292, .775, -1.065, -.228, .915, 1.065, '#82614b')))
    for z in (-.81, .81):
        props.append(slat(-.184, 0., z - .04, .247, .438, z + .04, METAL))
        props.append(slat(-.271, .367, z - .032, -.207, .894, z + .032, METAL))
    return tuple(props)


def sleeping_artem():
    return Actor('artem', shift(CLINIC, .006, .702, -.57), yaw=0., motion='sleep',
                 pitch=-1.458, head_pitch=.14, arms=(-.20, -.55, -.24, -.61), legs=(.2, .27, .15, .42),
                 shadow=False)


def artem_closeup():
    # One camera for the entire gesture so the eye line has a fixed reference.
    return Camera(shift(CLINIC, .69, 1.52, -.32), shift(CLINIC, -.025, .97, .82), fov=44, near=.029)


def clinic_bench(t):
    from_entry = shift(CLINIC, 1.73, 0., -2.1)
    beside_bench = shift(CLINIC, 1.11, 0., -.84)
    denis = (walk('denis', from_entry, beside_bench, t, .16, 1.7) if t < 1.7 else
             looked('denis', beside_bench, CLINIC, motion='crouch', drop=.11, lean=.30,
                    head_pitch=.24, arms=(-.78, -.82, -.37, -.85)))
    tiny, rim = pocket(denis, t, pointing=t >= 3.1)
    nurse = walk('nurse', shift(CLINIC, -.30, 0., 4.97), shift(CLINIC, 2.05, 0., 2.70), t, .4, 3.2)
    if t >= 3.2:
        nurse = looked('nurse', nurse.at, CLINIC, arms=(-1.12, -1.05, -.23, -.50), gaze=.16)
    passer = looked('man', shift(CLINIC, 1.1, 0., 3.52), CLINIC, gaze=.16)
    cam = camera(t, CLINIC_BENCH_DURATION, shift(CLINIC, 4.65, 1.67, -2.43), shift(CLINIC, 3.67, 1.50, -2.02),
                 shift(CLINIC, .39, .81, .56), fov=50)
    if t < 1.04:
        cam = artem_closeup()
    subtitle = line(t, (.83, ''), (2.52, 'Денис\nАртём? Ты меня слышишь?'),
                    (2.61, ''), (3.58, 'Медсестра\nС утра лежит.'),
                    (3.65, ''), (6.33, 'Серёга\nВозьми хлеб у Лизы. От запаха проснётся.'))
    return Frame(cam, (sleeping_artem(), denis, tiny, nurse, passer), (*clinic_set(), rim),
                 subtitle=subtitle, checklist=2)


def bakery_liza(t):
    front = shift(BAKERY, 1.38, 0., .25)
    liza_at = shift(BAKERY, .09, 0., -.09)
    denis = walk('denis', shift(front, 1.03, 0., -1.17), front, t, 0., .74) if t < .74 else looked('denis', front, liza_at)
    offer = smooth(t, 4.00, 4.47) * (1. - smooth(t, 5.40, 5.98))
    take = smooth(t, 5.30, 5.76)
    liza = looked('liza', liza_at, front, arms=mix((.05, .19, .13, .29), (.69, 1.25, .58, 1.51), offer),
                  head_pitch=.08 * sin(t * 3.) * (1. - offer))
    reach = shift(BAKERY, .66, 1.14, .32)
    cash = mix(local(denis.at, denis.yaw, -.16, 1.17, -.16), reach, smooth(t, 3.44, 4.00))
    liza_hand = npc_hand(liza, t, right=True)
    cash = mix(cash, liza_hand, smooth(t, 4.13, 4.53))
    loaf_tray = shift(BAKERY, .31, 1.057, .36)
    loaf_held = shift(npc_hand(liza, t, right=False), .03, .045, .015)
    bread = mix(mix(loaf_tray, loaf_held, smooth(t, 4.51, 4.89)),
                local(front, denis.yaw, .13, 1.127, -.23), take)
    cash_weight = smooth(t, 3.18, 3.53) * (1. - smooth(t, 4.14, 4.44))
    bread_weight = smooth(t, 5.04, 5.37)
    denis = replace(denis, hands=(wake_hand(denis, cash, cash_weight),
                                  wake_hand(denis, shift(bread, .02, -.055, .02), bread_weight)))
    props = bakery_facade() + loaf(bread, yaw=pi / 2)
    if 3.32 < t < 4.61:
        props += (Prop('box', cash, (.089, .004, .045), '#c2c3a4', yaw=liza.yaw, shine=.08),)
    cam = camera(t, 6.7, shift(BAKERY, 3.97, 1.64, -2.65), shift(BAKERY, 3.52, 1.63, -1.98),
                 shift(BAKERY, .32, 1.30, .03), fov=49)
    close = smooth(t, .20, .74) * (1. - smooth(t, 2.53, 3.10))
    cam = replace(cam, eye=mix(cam.eye, shift(BAKERY, 1.43, 1.53, -.50), close),
                  target=mix(cam.target, shift(BAKERY, .09, 1.42, -.09), close))
    subtitle = line(t, (.75, ''), (2.54, 'Лиза\nЧто, Артём снова ебало топит?'),
                    (2.70, ''), (5.47, 'Денис\nДа он уже в сиськи сопли напускал.'))
    return Frame(cam, (denis, liza), props, subtitle=subtitle, checklist=2)


def wake_hand(actor, point, weight):
    """Convert the world-space prop contact to the hero's palm target."""
    dx, y, dz = (target - root for target, root in zip(point, actor.at))
    c, s = cos(actor.yaw), sin(actor.yaw)
    return c*dx+s*dz, y, -s*dx+c*dz, weight


def artem_wakes(t):
    slide = smooth(t, 4.14, 4.99)
    awake = smooth(t, 2.27, 2.54)
    sit = smooth(t, 6.41, 7.71)
    stand = smooth(t, 9.84, 11.34)
    sitting = sit * (1. - stand)
    resting = sleeping_artem()
    seated = shift(CLINIC, .085, .045, .29)
    standing = shift(CLINIC, .69, 0., .29)
    position = mix(mix(resting.at, seated, sit), standing, stand)
    nod = smooth(t,4.56,5.12)
    drop = .326 * sitting
    legs = mix(resting.legs, (1.42, -.25, 1.37, -.26), sit)
    plant = smooth(t, 9.11, 9.84)
    if plant > 0.:
        forward = (standing[0] - position[0]) / style_for('artem').width
        both_feet = _leg_ik(forward, .763 + position[1] - CLINIC[1] - drop) * 2
        legs = mix(legs, both_feet, plant)
    artem = replace(resting, at=position, yaw=mix(pi/2*sit, 1.08, smooth(t, 10.97, 11.75)),
                    pitch=(resting.pitch+.071*nod)*(1.-sit), motion='idle' if sit > 0. else 'sleep',
                    drop=drop, lean=.21*sitting + .18*sin(pi*stand),
                    head_pitch=(.14+.078*awake-.418*nod)*(1.-sit)-.09*sitting,
                    head_lift=(.023*awake+.103*nod)*(1.-sit),
                    gaze=-.16*slide*(1.-sit)+.16*sin(t*2.4)*sitting,
                    legs=legs, arms=mix(mix(resting.arms, (.42, .91, .52, .96), sit),
                                       (-.04, .14, -.04, .14), stand))
    grasp = artem_jacket_grasp(artem,t)
    start = shift(CLINIC, 1.60, 0., -2.11)
    base = shift(CLINIC, .61, 0., 1.16)
    finish = shift(CLINIC, 1.12, 0., -.28)
    walk_in = progress(t,.06,1.97)
    back_off = smooth(t,5.91,7.32)
    denis_at = mix(mix(start,base,walk_in),finish,back_off)
    grip = smooth(t,3.72,4.02)*(1.-smooth(t,4.98,5.49))
    approach = smooth(t,1.48,2.23)*(1.-smooth(t,5.52,6.31))
    face = shift(CLINIC, .049, .96, .93)
    heading = mix(facing(start,base), facing(base,face), smooth(t,1.62,2.05))
    denis = Actor('denis',denis_at,yaw=heading,
                  motion='walk' if 0.<walk_in<1. or 0.<back_off<1. else 'idle',
                  phase=walk_in*13.4+back_off*4.1,head_pitch=.21*approach,
                  lean=.26*approach+.14*grip,drop=.17*approach+.17*grip,
                  arms=(.25,.62,.24,.56))
    carry = local(denis.at,denis.yaw,.148,1.114,-.333)
    sniff = shift(CLINIC,.126,1.236,1.114)
    bench_edge = shift(CLINIC,.185,.588,.936)
    bread = mix(mix(carry,sniff,smooth(t,1.92,2.75)),bench_edge,smooth(t,3.19,3.86))
    bread_in_hand = 1.-smooth(t,3.79,3.95)
    left = wake_hand(denis,shift(bread,-.018,-.062,.021),bread_in_hand)
    right = wake_hand(denis,grasp,grip)
    denis = replace(denis,hands=(left,right))
    if t < 2.06:
        view = camera(t,2.06,shift(CLINIC,3.99,1.74,-2.12),shift(CLINIC,3.20,1.50,-1.90),
                      shift(CLINIC, -.24, .88, .49), fov=49)
    elif t < 6.31:
        view = artem_closeup()
    else:
        view = camera(t-6.31,ARTEM_WAKE_DURATION-6.31,shift(CLINIC,2.58,1.55,1.53),shift(CLINIC,2.32,1.58,1.31),
                      shift(CLINIC, .11, .98, .42),shift(CLINIC, .51, 1.16, .31),fov=47)
    subtitle = line(t,(.6667,''),(2.375,'Денис\nАртём, я хлеб принёс.'),(2.53,''),
                    (5.03,'Артём\nПоднимите мои сиськи.'),(5.09,''),
                    (6.53,'Артём\nО, вот теперь и вижу.'),(6.85,''),
                    (10.69,'Артём\nПройду медкомиссию и навайбкодю зелье.'),(10.81,''),
                    (13.05,'Артём\nНа дне рождения излечу этого пиздюшка.'))
    tiny,rim = pocket(denis,t,pointing=t>=10.81)
    bread_turn = mix(heading-.30,pi/2,smooth(t,3.21,3.86))
    return Frame(view,(denis,artem,tiny),(*clinic_set(),*loaf(bread,yaw=bread_turn,scale=.83),rim),
                 subtitle=subtitle,checklist=2 if t<13.05 else 3)


def grisha_call(t):
    at = GRISHA_CALL
    denis = Actor('denis', at, yaw=.54 + .21 * smooth(t, 3.45, 4.7),
                  arms=(1.70, 4.19, .15, .43), gaze=-.16)
    denis = replace(denis, pocket_seryoga=True)
    phone = Prop('box', local(denis.at, denis.yaw, .251, 1.615, -.117),
                 (.070, .142, .020), COAL, yaw=denis.yaw, roll=.23, shine=.38)
    cam = camera(t, 7.65, shift(at, .83, 1.58, -2.02), shift(at, .51, 1.55, -1.64),
                 shift(at, -.09, 1.39, 0.), fov=44)
    subtitle = line(t, (1.16, 'Денис\nГриша, ты где?'),
                    (5.27, 'Гриша\nЧерокова, 22. Подъезд 5, этаж 6.'),
                    (7.52, 'Серёга\nВыходи быстрее. Ветер уши раздует!'))
    mark_at = local(denis.at, denis.yaw, -.78, 0., .44)
    mark = DogActor(mark_at, facing(mark_at, denis.at), clock=.68*t, head_pitch=-.04)
    return Frame(cam, (denis,), (phone,), subtitle=subtitle, checklist=3, dogs=(mark,))


def grisha_wait(t):
    pocket_talk = smooth(t, 1.50, 2.12) * (1. - smooth(t, 4.40, 4.80))
    denis = looked('denis', GRISHA_HOME, GRISHA_ENTRY, arms=(-.16, -.79, -.45, -.91),
                   head_pitch=.15 - .26 * smooth(t, 1.1, 1.5) + .30 * pocket_talk,
                   gaze=-.19 * pocket_talk)
    tiny, rim = pocket(denis, t, pointing=4.79 < t < 6.97)
    tiny = replace(tiny, gaze=.13 * sin(4.4*t) * pocket_talk, head_pitch=.08 * pocket_talk)
    pouch = replace(rim, at=local(denis.at, denis.yaw, -.136, 1.115, -.212),
                    size=(.176, .168, .026), color='#1c2028')
    rim = replace(rim, at=shift(pouch.at, 0., .086), size=(.179, .021, .031))
    mark_at = shift(GRISHA_HOME, -.81, 0., .28)
    mark = DogActor(mark_at, facing(mark_at, GRISHA_ENTRY), clock=.76*t, head_yaw=.16*sin(t*1.15))
    senior = walk('elder', shift(GRISHA_HOME, -3.30, 0., -1.71), shift(GRISHA_HOME, 2.32, 0., -.75),
                  t, .10, 5.6)
    cam = camera(t, GRISHA_WAIT_DURATION, shift(GRISHA_HOME, 2.13, 1.54, 4.24), shift(GRISHA_HOME, 1.35, 1.62, 3.04),
                 shift(GRISHA_HOME, -.37, 1.07, .05), fov=50)
    close_eye = local(denis.at, denis.yaw, -.73, 1.48, -1.49)
    cam = replace(cam, eye=mix(cam.eye, close_eye, pocket_talk),
                  target=mix(cam.target, shift(tiny.at, 0., .22, 0.), pocket_talk),
                  fov=mix(cam.fov, 44., pocket_talk))
    subtitle = line(t, (1.50, '15 минут спустя'), (1.67, ''),
                    (4.55, 'Серёга\nЭтот пидор, блять, как всегда опаздывает нахуй.'), (4.79, ''),
                    (6.97, 'Серёга\nПятый подъезд, шестой этаж.'))
    return Frame(cam, (denis, tiny, senior), (*grisha_facade(), pouch, rim), dusk=.28,
                 subtitle=subtitle, checklist=3, dogs=(mark,))


def hallway_set():
    def place(x, y, z):
        return shift(HALL, x, y, z)

    # Clear width matches the deck and collision ring in grisha-hall.json.
    half_width = 2.85
    slab_width = 2. * half_width + .17
    side_wall = half_width + .095
    plaster = '#b4aa91'
    props = [
        Prop('box', place(0., -.09, -.04), (slab_width, .18, 7.80), '#766e61'),
        Prop('box', place(0., 2.64, -.04), (slab_width, .13, 7.80), '#c2bca8'),
        Prop('box', place(-side_wall, 1.31, -.04), (.19, 2.69, 7.80), plaster),
        Prop('box', place(side_wall, 1.31, -.04), (.19, 2.69, 7.80), '#c3b9a3'),
        Prop('box', place(0., 1.31, -3.94), (slab_width, 2.69, .21), plaster),
        Prop('box', place(0., 1.31, 3.88), (slab_width, 2.69, .21), plaster),
        Prop('box', place(0., 1.125, -3.79), (1.16, 2.25, .13), '#3d332d'),
        Prop('box', place(0., 1.075, -3.707), (.985, 2.15, .075), '#796052'),
        Prop('box', place(.339, 1.05, -3.65), (.19, .042, .048), '#cbb184', shine=.38),
        Prop('sign', place(.00, 1.76, -3.66), (.234, .143, .025), '#38322a',
             yaw=pi, text='87'),
        Prop('sign', place(-.89, 1.68, -3.82), (.28, .28, .021), '#56594d',
             yaw=pi, text='6'),
    ]
    for z in (-2.7, .1, 2.8):
        props.append(Prop('box', place(0., 2.52, z), (.25, .08, 1.07), '#efe0b8', glow=.68))
    for side in (-1., 1.):
        props.append(Prop('box', place(side * (half_width - .015), .28, .01), (.048, .45, 7.64), '#848474'))
    return tuple(props)


def grisha_hall(t):
    def place(x, y, z):
        return shift(HALL, x, y, z)

    door = place(0., 0., -3.53)
    hero_start, standoff, hero_end = place(-.09, 0., 1.63), place(.05, 0., .82), place(.26, 0., -2.90)
    if t < 2.55:
        denis = walk('denis', hero_start, standoff, t, .09, 1.26)
    elif t < 4.34:
        denis = walk('denis', standoff, hero_end, t, 2.55, 4.34)
    else:
        startled = smooth(t, 4.77, 5.02) * (1. - smooth(t, 5.20, 5.55))
        denis = looked('denis', shift(hero_end, 0., 0., .31 * startled), door,
                       arms=(-.44 - .75 * startled, -.80, -.37 - .58 * startled, -.63),
                       lean=-.21 * startled, head_pitch=.12)
    denis = replace(denis, pocket_seryoga=True)
    sentries = []
    for idx, (start_x, start_z, end_x, end_z) in enumerate(((-.79, -1.24, -1.21, -.57),
                                                             (.77, -1.36, 1.21, -1.14),
                                                             (-.01, -1.80, -1.19, -2.29))):
        start, end = place(start_x, 0., start_z), place(end_x, 0., end_z)
        if t < 2.08:
            sentries.append(looked(f'woman{idx + 3}', start, denis.at,
                                   arms=(-.44, -1.12, -.23, -.90)))
        else:
            sentries.append(walk(f'woman{idx + 3}', start, end, t, 2.08, 2.85 + .09 * idx))
    if t < 3.5:
        cam = camera(t, 3.5, place(-.88, 1.53, 3.31), place(-.62, 1.50, 2.45),
                     place(.05, 1.12, -1.59), fov=53)
    else:
        cam = camera(t - 3.5, 3.3, place(-1.18, 1.49, -.89), place(-1.13, 1.56, -1.32),
                     place(.19, 1.24, -3.23), fov=48)
    subtitle = line(t, (1.48, 'Серёга\nМожет, он из-за них не выходит?'),
                    (2.59, 'Денис\nДевушки, можно пройти?'), (4.15, ''),
                    (4.85, 'Денис\nГриш?'), (5.49, '[За дверью грохот]'),
                    (6.73, 'Серёга\nКажется, нам снова к Владу.'))
    mark_at = shift(denis.at, -.54, 0., .78)
    mark = DogActor(mark_at, denis.yaw, 'Walk' if denis.motion == 'walk' else 'Idle',
                    clock=t * 1.17, head_yaw=.09*sin(t*2.2))
    return Frame(cam, (denis, *sentries), hallway_set(), world=False, dusk=.35,
                 subtitle=subtitle, checklist=3, dogs=(mark,))


def vlad_again(t):
    denis_at = shift(VLAD, -2.99, 0., -1.88)
    friend_at = shift(VLAD, -2.95, 0., -3.30)
    if t < 3.70:
        denis = looked('denis', denis_at, VLAD, arms=(-.72, -.38, -.23, -.76))
    else:
        denis = walk('denis', denis_at, shift(friend_at, -.62, 0., -1.27), t, 3.70, 5.86)
    vlad = looked('vlad', VLAD, denis.at, motion='dance', phase=t * 6.25, power=.76)
    cam = camera(t, 5.9, shift(VLAD, -3.14, 1.53, -5.68), shift(VLAD, -4.44, 1.69, -5.40),
                 shift(VLAD, -1.05, 1.12, .06), shift(VLAD, -1.93, 1.12, -.67), fov=52)
    subtitle = line(t, (1.16, ''), (2.78, 'Денис\nКто поможет выманить Гришу?'),
                    (4.30, 'Подруга Влада\nЯ помогу. Покажи, где балкон.'),
                    (5.76, 'Влад\nУдачи, я держу ритм!'))
    return Frame(cam, (denis, vlad, *vlad_group(t, later=True)), dusk=.28,
                 subtitle=subtitle, checklist=3)


def serpent(t, scale):
    """Original green canal creature, balanced on its lower coils."""
    halo = .10 * sin(t * 3.1)
    jaw = .016 + .026 * sin(t * 4.) ** 2

    def place(x, y, z):
        return shift(CANAL, x * scale, y * scale + .021, z * scale)

    def shape(kind, x, y, z, sx, sy, sz, tint, **pose):
        return Prop(kind, place(x, y, z), (sx * scale, sy * scale, sz * scale), tint, **pose)

    props = []
    # A rise in its neck, two broad turns, and a narrowing tail distinguish the silhouette.
    anchors = [(1.70, .68, -.25, .51), (1.01, .59, -.58, .55), (.13, .53, -.60, .54),
               (-.72, .43, -.29, .51), (-1.37, .36, .24, .47), (-2.13, .33, .55, .38),
               (-2.92, .28, .43, .30), (-3.52, .23, -.04, .233), (-3.92, .18, -.55, .154),
               (-4.34, .10, -.86, .086)]
    for i, (x, y, z, radius) in enumerate(anchors):
        if i:
            prev = anchors[i - 1]
            props.append(beam(place(prev[0], prev[1], prev[2]), place(x, y, z), (radius * scale * 1.89,) * 2,
                              '#547965', kind='capsule', shine=.16))
        props.append(shape('sphere', x, y, z, radius * 2., radius * 1.69, radius * 2.11,
                           '#66896f' if i % 3 else '#597b66', shine=.15))
    for i, (x, y, z, radius) in enumerate(anchors[:8]):
        ridge = place(x - .14, y + radius * .65, z - .12)
        point = place(x - .29, y + radius * 1.55, z - .16)
        props.append(beam(ridge, point, .32 * scale * radius / .5, '#9db383', kind='cone', shine=.08))
        for dz in (-.26, .23):
            props.append(shape('sphere', x - .08, y + radius * .29, z + dz * radius / .5,
                               .23 * radius / .5, .11 * radius / .5, .24 * radius / .5,
                               '#375948', yaw=1.44 + i * .13))
    props.extend((
        shape('sphere', 2.11, .83 + halo, -.04, 1.27, .88, .89, '#5d8068', yaw=1.20),
        shape('sphere', 2.49, .58 + halo - jaw, .065, .98, .28, .61, '#d0bc77', yaw=1.20),
        shape('sphere', 2.48, .72 + halo, .053, .98, .46, .67, '#88a479', yaw=1.20),
        shape('sphere', 2.776, .78 + halo, .10, .047, .029, .061, '#2d463c', yaw=1.20),
        shape('sphere', 2.79, .78 + halo, -.08, .047, .029, .061, '#2d463c', yaw=1.20),
    ))
    for z in (-.33, .31):
        at = place(2.22, .99 + halo, z)
        offset = .36 if z > 0 else -.38
        props.extend((
            Prop('sphere', at, (.327 * scale, .286 * scale, .17 * scale), '#e2cc75', shine=.36),
            shape('sphere', 2.29, 1.003 + halo, offset, .093, .198, .064, '#223429', shine=.23),
            shape('sphere', 2.30, 1.052 + halo, offset + (-.018 if offset < 0 else .018),
                  .036, .048, .037, '#fbf0cc', glow=.12),
        ))
    return tuple(props)


def canal_snake(t):
    from extra_shots import CANAL_CARRY_END, _lift_passenger, bucket_mesh, hold

    yaw = facing(CANAL_CARRY_END, CANAL)
    ready = smooth(t, .04, .56) * (1. - smooth(t, 2.95, 3.72))
    lift = smooth(t, 2.11, 4.35) * (1. - smooth(t, 5.22, 6.22))
    tip = smooth(t, 4.19, 4.80) * (1. - smooth(t, 5.14, 5.88))
    lean = .055 + .138 * lift + .095 * tip
    bucket = local(CANAL_CARRY_END, yaw, 0., .615 + .09 * ready + .53 * lift, -.50 - .085 * lift)
    pitch = -1.34 * tip
    volume = 1. - smooth(t, 4.52, 5.13)
    bucket_parts, hands = bucket_mesh(bucket, yaw, pitch, filled=volume, bail_tilt=-.14 * tip)
    denis = Actor('denis', CANAL_CARRY_END, yaw=yaw, lean=lean, drop=.06 * tip,
                  head_pitch=.07 * ready + .20 * tip)
    denis = hold(denis, *hands)
    tiny, rim = _lift_passenger(denis, t, pointing=.15 <= t < 1.68)

    shrink = smooth(t, 4.84, 5.60)
    props = [*serpent(t, mix(1.27, .125, shrink)), *bucket_parts, rim]
    rim_edge = local(bucket, yaw, 0., .224*cos(pitch) + .22*sin(pitch),
                     .224*sin(pitch) - .22*cos(pitch))
    impact = mix((-44.74, .966, 367.71), shift(CANAL, -.052, .131, .066), shrink)
    flow = smooth(t, 4.48, 4.58) * (1. - smooth(t, 4.96, 5.15))
    # Keep the water slots stable between keyframes so the hands and bail interpolate together.
    path = []
    fall_arc = min(.278, .91 * max(0., rim_edge[1] - impact[1]))
    for i in range(8):
        u = i / 7.
        point = mix(rim_edge, impact, u)
        path.append(shift(point, .012*sin(pi*u)*sin(27.*t + 4.*u), fall_arc*u*(1.-u)))
    for i, (a, b) in enumerate(zip(path, path[1:])):
        props.append(beam(a, b, (.062 - .004*i)*max(.01,flow), '#afd8e0', shine=.52,
                          alpha=max(.00001,.66*flow)))
    sparkle = smooth(t, 4.66, 4.79) * (1. - smooth(t, 5.23, 5.59))
    for i in range(21):
        a = i * 2.399
        u = (5.6*t + .217*i) % 1.
        radius = (.18 + .15*(i % 3))*u
        drop = shift(impact, radius*cos(a), .025 + .27*u*(1.-u), radius*sin(a))
        bead = (.012 + .008*(i % 4))*(1. - .55*u)
        props.append(Prop('sphere', drop, (bead, bead*(1.25+1.6*u), bead),
                          '#9fcbd5', shine=.58, alpha=max(.00001,sparkle*(1.-.70*u))))

    fisherman_at = shift(CANAL, 3.67, 0., -1.55)
    fisherman = looked('fisher', fisherman_at, CANAL, arms=(-.61, -.45, -.24, -.62))
    props.append(beam(shift(fisherman_at, -.18, 1., -.03), shift(fisherman_at, -.88, 1.95, -.82),
                      .020, '#52483d'))
    cam = Camera(local(CANAL_CARRY_END, yaw + .58, 0., 1.89, 3.55),
                 shift(CANAL_CARRY_END, y=1.1), fov=54)
    subtitle = line(t, (.15, ''), (1.68, 'Серёга\nВедро наготове?'),
                    (2.11, ''), (3.49, 'Денис\nСейчас полью.'), (5.16, ''),
                    (6.88, 'Рыбак\nТеперь на удочку можно.'))
    return Frame(cam, (denis, tiny, fisherman), tuple(props), dusk=.41, subtitle=subtitle, checklist=4)


def apartment_set(*, full=True, dessert=True):
    def place(x, y, z):
        return shift(DENIS_HOME, x, y, z)

    walls = '#b3a68c'
    props = [
        Prop('box', place(0., -.11, 0.), (8.15, .22, 7.30), '#886d57'),
        Prop('box', place(0., 2.72, 0.), (8.15, .15, 7.30), '#cec1a8'),
        Prop('box', place(0., 1.34, -3.62), (8.15, 2.7, .18), walls),
        Prop('box', place(0., 1.34, 3.62), (8.15, 2.7, .18), walls),
        Prop('box', place(-4.02, 1.34, 0.), (.18, 2.7, 7.30), '#a88f79'),
        Prop('box', place(4.02, 1.34, 0.), (.18, 2.7, 7.30), '#bbad91'),
        Prop('box', place(-.22, .025, -.31), (5.70, .036, 3.76), '#746252' if full else '#625e51'),
        Prop('box', place(0., 1.42, -3.511), (2.40, 1.26, .088), '#534e4b'),
        Prop('box', place(0., 1.42, -3.451), (2.23, 1.10, .031), '#7a94a5', glow=.19),
        Prop('box', place(.00, 1.42, -3.42), (.050, 1.10, .021), '#877665'),
        Prop('box', place(.00, 1.42, -3.415), (2.22, .047, .021), '#877665'),
        Prop('box', place(0., .79, -3.40), (2.42, .059, .19), WALNUT),
        Prop('box', place(0., .88, -.62), (2.93, .11, 1.25), '#a98056'),
        Prop('box', place(0., .951, -.62), (2.76, .040, 1.15), '#b29b77' if full else '#8d816e'),
        Prop('box', place(-2.65, 1.04, -3.492), (.91, 2.08, .13), '#704f3b'),
        Prop('box', place(-2.34, 1.06, -3.403), (.13, .042, .048), '#b99865', shine=.26),
        Prop('sphere', place(0., 2.49, -.54), (.47, .22, .47), '#f1db9b', glow=.76),
    ]
    for x in (-1.28, 1.28):
        for z in (-1.08, -.17):
            props.append(Prop('box', place(x, .42, z), (.084, .84, .093), WALNUT))
    for x in (-1.15, .02, 1.15):
        z = -.18 if x < 1 else -.99
        props.extend((
            Prop('cylinder', place(x, .981, z), (.239, .015, .25), '#e7ddc6', shine=.23),
            Prop('cylinder', place(x + .21, 1.034, z - .10), (.077, .12, .077), '#bea77c' if full else '#9c947f'),
        ))
    for x in (-.91, 1.13):
        props.append(Prop('box', place(x, 1.49, -3.394), (.45, 1.56, .072), '#756568'))
    for z in (-1.30, .20, 1.72):
        props.append(Prop('box', place(3.05, .025, z), (1.61, .036, .018), '#a78061'))
    if full:
        props.append(Prop('sign', place(2.85, 1.91, -3.47), (1.64, .45, .038), '#605d55',
                          yaw=pi, text='С ДНЁМ РОЖДЕНИЯ'))
    if full and dessert:
        props.extend((
            Prop('cylinder', place(0., 1.052, -.72), (.55, .18, .55), '#c48d5b'),
            Prop('cylinder', place(0., 1.148, -.72), (.56, .047, .56), '#edc89c'),
            Prop('cylinder', place(0., 1.173, -.72), (.302, .022, .302), '#ab6d4d'),
        ))
        for i in range(5):
            x, z = .138 * sin(i * tau / 5.), -.72 + .138 * cos(i * tau / 5.)
            props.append(Prop('cylinder', place(x, 1.233, z), (.023, .104, .023), '#e6d4aa'))
            props.append(Prop('sphere', place(x, 1.301, z), (.029, .055, .029), '#ffcb66', glow=.88))
    elif dessert:
        props.extend(loaf(place(.31, 1.054, -.73), yaw=.33, scale=.80))
        props.append(Prop('cylinder', place(.31, 1.179, -.73), (.030, .18, .030), CREAM))
        props.append(Prop('sphere', place(.31, 1.296, -.73), (.035, .060, .033), GOLD, glow=.67))
    return tuple(props)


def party_cast(t):
    center = shift(DENIS_HOME, 0., 0., -.75)
    slots = (
        ('denis', -1.95, -.07, 0), ('grisha', .71, -1.83, 1), ('artem', -.35, -1.91, 4),
    )
    return tuple(looked(name, shift(DENIS_HOME, x, 0., z), center, gaze=.15 * sin(t * 1.5 + phase_offset),
                        arms=(-.85, -.55, -.35, -.78) if name == 'denis' else None)
                 for name, x, z, phase_offset in slots)


def party_dog(t):
    at = shift(DENIS_HOME, 1.34, 0., 1.25)
    yaw = facing(at, shift(DENIS_HOME, -1.63, 0., .58))
    return DogActor(at, yaw, clock=t*.76, head_yaw=.19*sin(t*2.3),
                    head_pitch=.14+.06*sin(t*2.9))


def denis_party(t):
    if t < 1.69:
        denis = walk('denis', shift(DENIS_PORCH, -.78, 0., 3.47), DENIS_PORCH, t, .05, 1.65)
        start = shift(DENIS_PORCH, -.22, 0., 4.56)
        door = shift(DENIS_PORCH, -.04, 0., 1.02)
        mark = DogActor(mix(start, door, progress(t, .05, 1.65)), facing(start, door),
                        'Walk', t*1.21, blend=smooth(t, .05, .24)*(1.-smooth(t, 1.45, 1.65)))
        cam = camera(t, 1.69, shift(DENIS_PORCH, 2.68, 1.90, 7.22), shift(DENIS_PORCH, 2., 1.72, 6.82),
                     shift(DENIS_PORCH, .07, 1.61, -.64), fov=51)
        props, _ = denis_entry_parts(1.29, 0.)
        return denis_entry_frame(Frame(cam, (denis,), props, dusk=.68, subtitle='Квартира Дениса', checklist=4,
                                       dogs=(mark,)))
    cast = party_cast(t)
    tiny, rim = pocket(cast[0], t)
    cam = camera(t - 1.69, 4.51, shift(DENIS_HOME, -2.67, 1.64, 3.08), shift(DENIS_HOME, -1.25, 1.69, 2.63),
                 shift(DENIS_HOME, .04, 1.18, -.87), shift(DENIS_HOME, -.28, 1.22, -.67), fov=57)
    subtitle = line(t, (3.4583, 'Денис\nВсе собрались. Начинаем!'),
                    (5.2083, 'Гриша\nЯ даже уши не задел в дверях.'), (6.67, 'Все\nС днём рождения!'))
    return Frame(cam, (*cast, tiny), (*apartment_set(), rim), world=False, dusk=.38, subtitle=subtitle, checklist=4,
                 dogs=(party_dog(t),))


def ending_director(t):
    return director_scene(t, DENIS_HOME, apartment_set, party_cast(t), party_dog(t), pocket)


def ending_fired(t):
    return fired_scene(t, DENIS_HOME, apartment_set, pocket, wake_hand, loaf)


def potion_vial(center, up, fill):
    def along(distance):
        return tuple(value + axis * distance for value, axis in zip(center, up))

    vial = [Prop('cup', center, (.074, .132, .074), '#7bb0a6', axis=up, alpha=.47, shine=.81),
            Prop('torus', along(.061), (.073, .012, .073), '#65938d', axis=up, shine=.71),
            Prop('torus', along(-.057), (.060, .014, .060), '#426a66', axis=up, shine=.28)]
    if fill > .005:
        height = .100 * fill
        vial.append(Prop('cylinder', along(-.045 + height / 2), (.057, height, .057),
                         '#f1deb0', axis=up, glow=.13, shine=.28))
    return tuple(vial)


def epilogue_artem(t):
    grip = smooth(t, .58, 2.28)
    turn = smooth(t, 5.27, 6.76)
    release = smooth(t, 7.55, 8.43)
    active = smooth(t, 2.51, 2.72) * (1. - smooth(t, 5.02, 5.28))
    squeeze = active * (.53 + .47 * sin(12.6 * (t - 2.64)))
    arms = mix((-.03, .13, .31, .86), (.37 + .065 * squeeze, 2.49 + .13 * squeeze, .18, 1.21), grip)
    arms = mix(mix(arms, (.02, .62, .49, 1.57), turn), (-.03, .13, -.03, .13), release)
    artem = Actor('artem', shift(DENIS_HOME, -1.66 + .06 * turn, 0., -.49 - .05 * turn),
                  yaw=mix(2.88, 1.34, turn), spread=mix(-.38 * grip, -.20, turn) * (1. - release),
                  lean=mix(.01, .28, turn) * (1. - release), arms=arms,
                  head_pitch=.18 * grip * (1. - release) - .05 * sin(t * 2.) * release)
    source = artem_jacket_point(artem, t, .047, 1.248 + .006 * squeeze, gap=.012)
    return artem, source, active


def epilogue_seryoga(t, bottle, artem, pull):
    hop = smooth(t, 9.60, 10.42)
    grow = smooth(t, 10.26, 11.66)
    crouch = smooth(t, 10.17, 10.40) * (1. - smooth(t, 10.43, 10.96))
    height = mix(.974, 0., smooth(t, 9.97, 10.42)) + .126 * sin(pi * hop)
    at = shift(DENIS_HOME, mix(-.83, -.64, hop), height, mix(-.50, .63, hop))
    reach = smooth(t, 6.36, 7.25) * (1. - smooth(t, 9.0, 9.56))
    sip = smooth(t, 7.62, EPILOGUE_DRINK_START) * (1. - smooth(t, 8.61, 9.14))
    cheer = smooth(t, 11.40, 12.31) * (1. - smooth(t, 13.13, 14.41))
    yaw = mix(facing(at, mix(artem.at, bottle, reach)), 2.69, smooth(t, 9.74, 11.03))
    grip = mix((1.06, 1.42, .98, 1.46), (.53, 2.39, .60, 2.52), sip)
    arms = mix(mix((-.03, .13, -.03, .13), grip, reach), (1.05, 1.67, .91, 1.74), cheer)
    if 0. < hop < 1.:
        arms = mix(arms, (.68, 1.32, .73, 1.48), sin(pi * hop))
    seryoga = Actor('seryoga', at, yaw=yaw, scale=mix(.23, .98, grow), arms=arms,
                    motion='air' if 0. < hop < 1. else 'crouch' if crouch > .02 else 'idle',
                    power=crouch if crouch > .02 else 1., spread=-.24 * reach + .19 * cheer,
                    head_pitch=.19 * reach - (.41 + .052 * pull) * sip - .08 * cheer, shadow=hop >= 1.)
    return seryoga, sip


def epilogue_view(t, group):
    close = smooth(t, 1.78, 2.73)
    transfer = smooth(t, 5.22, 6.58)
    wide = smooth(t, 8.93, 10.57)
    end = smooth(t, 10.58, EPILOGUE_BASE_DURATION)
    drink = smooth(t, 7.68, EPILOGUE_DRINK_START) * (1. - smooth(t, EPILOGUE_DRINK_END, 9.05))
    eye = mix((-1.36, 1.54, 1.56), (-1.54, 1.49, .88), close)
    eye = mix(eye, (-.58, 1.48, .93), transfer)
    target = mix((-1.52, 1.30, -.33), (-1.59, 1.24, -.28), close)
    target = mix(target, (-1.08, 1.23, -.49), transfer)
    eye = mix(eye, (-.51, 1.49, .55), drink)
    target = mix(target, (-.87, 1.26, -.49), drink)
    eye = mix(eye, mix((.58, 1.68, 2.99), (.85, 1.74, 3.09), end), wide)
    target = mix(target, group, wide)
    return Camera(shift(DENIS_HOME, *eye), shift(DENIS_HOME, *target),
                  fov=mix(mix(mix(52., 48., close), 42., drink), 54., wide), near=.055)


def epilogue(seconds):
    # Stretch the drinking beat and keep the original blocking and dialogue after it.
    t = seconds - EPILOGUE_DRINK_EXTRA * progress(seconds, EPILOGUE_DRINK_START,
                                                  EPILOGUE_DRINK_END + EPILOGUE_DRINK_EXTRA)
    elapsed = seconds - EPILOGUE_DRINK_START
    first_pull = smooth(elapsed, .15, .41) * (1. - smooth(elapsed, .59, .90))
    second_pull = smooth(elapsed, 1.17, 1.51) * (1. - smooth(elapsed, 2.27, 2.58))
    artem, stream, flowing = epilogue_artem(t)
    offered = shift(npc_hand(artem, seconds, right=True), 0., .034, 0.)
    seryoga, sip = epilogue_seryoga(t, offered, artem, first_pull + .76 * second_pull)
    hand = npc_hand(seryoga, seconds, right=True)
    mouth = actor_point(seryoga, (0., 1.542, -.110), seconds, head=True)
    upright = (0., 1., 0.)
    to_mouth = tuple(end - start for start, end in zip(hand, mouth))
    length = sum(value * value for value in to_mouth) ** .5
    lift = mix(upright, tuple(value / max(.001, length) for value in to_mouth), sip)
    norm = sum(value * value for value in lift) ** .5
    axis = tuple(value / max(.001, norm) for value in lift)
    held = mix(shift(hand, 0., .026, 0.),
               tuple(end - .063 * direction for end, direction in zip(mouth, axis)), sip)
    passed = smooth(t, 7.14, 7.54)
    put_down = smooth(t, 9.08, 9.53)
    bottle = mix(mix(offered, held, passed), shift(DENIS_HOME, -.99, 1.038, -.58), put_down)
    fill = smooth(t, 2.59, 5.26) * (1. - smooth(t, EPILOGUE_DRINK_START, EPILOGUE_DRINK_END))
    props = [*apartment_set(dessert=False), *potion_vial(bottle, axis, fill)]
    if flowing > .015:
        opening = shift(bottle, 0., .062, 0.)
        bend = shift(mix(stream, opening, .46), .003 * sin(t * 13.), .009, .008)
        thickness = (.0066 + .0016 * sin(t * 17.)) * flowing
        props.extend((beam(stream, bend, thickness, '#f8e8ba', glow=.18),
                      beam(bend, opening, thickness * .88, '#f8e8ba', glow=.18)))

    proud = smooth(t, 10.83, 12.12)
    reaction = smooth(t, 2.96, 3.38) * (1. - smooth(t, 4.69, 5.4))
    denis = looked('denis', shift(DENIS_HOME, .69, 0., .54), mix(artem.at, seryoga.at, proud),
                   head_pitch=.23 * reaction, arms=(.26, .66, .48 + .28 * reaction, .89 + .41 * reaction))
    grisha = looked('grisha', shift(DENIS_HOME, -.04, 0., -1.64), seryoga.at,
                    arms=mix((.05, .18, .10, .22), (.37, .82, .44, .91), proud))
    patch = local(grisha.at, grisha.yaw, -.264, 1.53, -.040)
    props.append(Prop('box', patch, (.131, .081, .022), CREAM, yaw=grisha.yaw, roll=-.18))
    mark_at = shift(DENIS_HOME, 1.66, 0., 1.13)
    mark = DogActor(mark_at, facing(mark_at, seryoga.at), clock=t * .74,
                    head_yaw=.10 * sin(t * 3.4), head_pitch=-.12 * proud)
    subtitle = line(t, (.44, ''), (2.93, 'Артём\nЯ же говорил, что я навайбкодю зелье.'),
                    (5.60, 'Денис\nПогоди. Ты его прямо сейчас сцеживаешь?'),
                    (7.94, 'Артём\nДа. Держи, Серёга, пока свежее.'), (10.6667, ''),
                    (14.96 - EPILOGUE_DRINK_EXTRA, 'Серёга\nДа мне и в кармане заебись было.'),
                    (15. - EPILOGUE_DRINK_EXTRA, ''),
                    (17.33 - EPILOGUE_DRINK_EXTRA, 'Гриша\nДа ты бы к Денису в очко залез.'))
    return Frame(epilogue_view(t, (.02, 1.09, -.46)), (artem, seryoga, denis, grisha),
                 tuple(props), world=False, dusk=.38, subtitle=subtitle, checklist=4, dogs=(mark,))


def credits(t):
    # Continue from the group shot after Серёга has returned to full size.
    room = epilogue(EPILOGUE_DURATION + t)
    drift = smooth(t, 0., CREDITS_DURATION)
    view = replace(room.camera,
                   eye=mix(room.camera.eye, shift(DENIS_HOME, .15, 1.80, 3.21), drift),
                   target=mix(room.camera.target, shift(DENIS_HOME, .03, 1.02, -.47), drift),
                   fov=mix(room.camera.fov, 58., drift))
    turn = .54 * smooth(t, .30, 2.65)

    def look_toward_camera(at, yaw):
        difference = facing(at, view.eye) - yaw
        return turn * ((difference + pi) % tau - pi)

    cast = tuple(replace(actor, gaze=actor.gaze + look_toward_camera(actor.at, actor.yaw))
                 for actor in room.actors)
    mark, = room.dogs
    mark = replace(mark, head_yaw=mark.head_yaw + look_toward_camera(mark.at, mark.yaw))
    subtitle = line(t, (.10, ''), (2.42, 'Жемчужная Плаза\nСобрать пацанов'))
    return replace(room, camera=view, actors=cast, subtitle=subtitle, checklist=None, dogs=(mark,))


def post_credits_caption(t):
    return line(t, (.10, ''), (1.20, 'Чуть раньше, у КБ'),
                (3.86, 'Серёга\nДжинна встретите? Пошлите его нахуй!'),
                (4.00, ''), (6.86, 'Серёга\nНу что, до встречи во второй части!'))


def post_credits(t):
    cam = camera(t, POST_CREDITS_DURATION, shift(ASHTRAY, -.67, 1.404, .31), shift(ASHTRAY, -.56, 1.397, .25),
                 shift(ASHTRAY, .025, 1.132, .000), fov=43, near=.022)
    tiny = ashtray_sergei(t, yaw=facing(ASHTRAY, cam.eye))
    props = (*ashtray_set(), *cigarette(tiny, t, cam))
    return Frame(cam, (tiny,), props, night=.16, dusk=.56, subtitle=post_credits_caption(t))


SHOTS = {
    'arrival': (5.0, arrival),
    'vlad_dance': (6.8, vlad_dance),
    'pocket_route': (POCKET_ROUTE_DURATION, pocket_route),
    'clinic_bench': (CLINIC_BENCH_DURATION, clinic_bench),
    'bakery_liza': (6.7, bakery_liza),
    'artem_wakes': (ARTEM_WAKE_DURATION, artem_wakes),
    'grisha_call': (7.65, grisha_call),
    'grisha_wait': (GRISHA_WAIT_DURATION, grisha_wait),
    'grisha_hall': (6.8, grisha_hall),
    'vlad_again': (5.9, vlad_again),
    'canal_snake': (6.95, canal_snake),
    'denis_party': (DENIS_PARTY_DURATION, denis_party),
    'ending_director': (DIRECTOR_DURATION, ending_director),
    'ending_fired': (FIRED_DURATION, ending_fired),
    'epilogue': (EPILOGUE_DURATION, epilogue),
    'credits': (CREDITS_DURATION, credits),
    'post_credits': (POST_CREDITS_DURATION, post_credits),
}
