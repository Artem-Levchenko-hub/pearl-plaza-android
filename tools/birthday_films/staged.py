"""World-space staging for the second Birthday Scenario film."""
from dataclasses import replace
from math import acos, cos, pi, sin, tau

from cast import artem_jacket_grasp
from hero_shots import ASHTRAY, ashtray_sergei, ashtray_set, cigarette
from mark_dog import DogActor
from stagekit import Actor, Camera, Frame, Prop, beam, facing, local, mix, progress, smooth


FRONT = (-53., 0., 518.)
VLAD = (-45.75, 0., 371.75)
MARK = (166.40, 0., 382.90)
NASTYA = (169.32, 0., 382.89)
# Exterior anchors surveyed with World and Runner. Hall and apartment are filmed interior sets.
CLINIC = (-91.35, 0., -247.50)
BAKERY = (-89.40, 0., 185.10)
GRISHA_CALL = (-91.84, 0., -258.30)
GRISHA_HOME = (-548.80, 0., 271.80)
GRISHA_ENTRY = (-558.25, 0., 267.87)
HALL = (-563.21, 15.25, 267.87)
DENIS_ENTRY = (55., 0., 219.35)
DENIS_HOME = (55., 8.4, 213.05)
CANAL = (-44., 0., 367.65)
CANAL_BUCKET = (-54., 0., 367.65)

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
    return Frame(cam, (hero, vlad, *vlad_group(t)), subtitle=subtitle, checklist=int(t >= 5.8))


def quadruped(name, at, goal, t, *, amount=1., pace=0., nip=0.):
    sway = sin(t * 10.7) * pace
    lean = (1.26 + .12 * nip) * amount
    drop = .445 * amount
    thighs = (-1.09 * amount + .19 * sway, -1.17 * amount - .19 * sway)

    def knee(upper, direction):
        needed = (.875 - drop - .390 * cos(upper) - .112 - direction * .027 * sway) / .373
        return acos(max(-1., min(1., needed)))

    return looked(name, at, goal, lean=lean, drop=drop, head_pitch=1.15 * amount,
                  arms=(lean + .04 + .16 * sway, lean + .18 + .10 * sway,
                        lean + .04 - .16 * sway, lean + .18 - .10 * sway),
                  legs=(thighs[0], knee(thighs[0], 1), thighs[1], knee(thighs[1], -1)))


def small_dog(at):
    body = '#80664c'
    dark = '#473d32'
    return (
        Prop('sphere', shift(at, 0., .35, 0.), (.30, .29, .52), body),
        Prop('sphere', shift(at, 0., .407, -.229), (.224, .22, .25), body),
        Prop('sphere', shift(at, 0., .372, -.336), (.145, .11, .15), '#b69c78'),
        Prop('sphere', shift(at, .00, .400, -.407), (.059, .041, .051), dark),
        Prop('capsule', shift(at, -.079, .445, -.240), (.061, .169, .062), dark, roll=-.42),
        Prop('capsule', shift(at, .079, .445, -.240), (.061, .169, .062), dark, roll=.42),
        *(Prop('capsule', shift(at, x, .16, z), (.081, .27, .082), dark)
          for x in (-.090, .090) for z in (-.15, .17)),
        beam(shift(at, 0., .38, .196), shift(at, .045, .56, .407), .058, body, kind='capsule'),
    )

def park_mark(t):
    before = shift(MARK, 1.55, 0., -.57)
    first, turn, end = (162.67, 0., 382.92), (162.51, 0., 385.47), (162.52, 0., 388.15)
    launch = facing(MARK, first)
    path_turn = facing(first, turn)
    path_end = facing(turn, end) - tau
    bite = smooth(t, .75, 1.12) * (1. - smooth(t, 1.25, 1.48))
    if t < 1.3:
        at = shift(MARK, .205 * bite, 0., -.102 * bite)
        yaw = mix(facing(MARK, before), launch, smooth(t, 1.16, 1.52))
    elif t < 3.15:
        bite_at_launch = 1. - smooth(1.3, 1.25, 1.48)
        at = mix(shift(MARK, .205*bite_at_launch, 0., -.102*bite_at_launch), first,
                 progress(t, 1.3, 3.15))
        yaw = mix(facing(MARK, before), launch, smooth(t, 1.16, 1.52))
        yaw = mix(yaw, path_turn, smooth(t, 2.93, 3.36))
    elif t < 4.35:
        at = mix(first, turn, progress(t, 3.15, 4.35))
        yaw = mix(launch, path_turn, smooth(t, 2.93, 3.36))
        yaw = mix(yaw, path_end, smooth(t, 4.17, 4.54))
    else:
        at = mix(turn, end, progress(t, 4.35, 6.4))
        yaw = mix(path_turn, path_end, smooth(t, 4.17, 4.54))
    if t < 1.37:
        mark = DogActor(at, yaw, 'Attack', 1.20*progress(t, .60, 1.37),
                        head_yaw=-.33*(1.-bite), head_pitch=.05 + .13*bite,
                        blend=smooth(t, .60, .78))
    else:
        mark = DogActor(at, yaw, 'Run', .44 + .73*(t - 1.37), head_yaw=.08*sin(t*3.8),
                        blend=smooth(t, 1.37, 1.58))
    denis = looked('denis', before, at, motion='point', arms=(-1.23, -.91, -.29, -.75)) if t < 1.4 else \
        looked('denis', shift(at, 1.13 + .75 * bite, 0., -.44), at, motion='run', phase=t * 8.2)
    mom = walk('woman3', (167.93, 0., 385.50), (168.85, 0., 389.7), t, 1.5, 4.8)
    child = walk('child', (167.64, 0., 385.58), (168.56, 0., 389.78), t, 1.5, 4.8, pose={'scale': .69})
    elder = looked('elder', (164.45, 0., 388.78), at, arms=(-.70, -1.42, -.18, -.69), head_pitch=.18)
    man = looked('man', (166.60, 0., 386.47), at, motion='idle', gaze=-.22)
    food = Prop('sphere', shift(MARK, .823, 1.01, -.346), (.135, .073, .092), '#8c5f39')
    dog = shift(man.at, .42, 0., -.72)
    leash = beam(shift(man.at, .17, .95, -.12), shift(dog, .02, .41, -.10), .016, COAL)
    props = (*small_dog(dog), leash, *((food,) if t < 1.20 else ()))
    if t < 1.31:
        eye = shift(at, 1.81, 1.09, -2.49 + .32*sin(t*.62))
        aim = shift(at, .34, .76, .02)
    else:
        wide = smooth(t, 2.01, 2.40)
        eye = shift(at, mix(1.22, 2.12, wide), mix(1.16, .98, wide),
                    mix(-1.83, -2.80, wide) + .32*sin(t*.62))
        aim = shift(at, .39, .76, .28)
    subtitle = line(t, (1.25, ''), (2.08, 'Денис\nАй! Марк укусил!'),
                    (3.52, 'Мама\nНе смотри, сынок.'), (5.31, 'Прохожий\nЭто что, новый вид?'))
    return Frame(Camera(eye, aim, fov=56), (denis, mom, child, elder, man), props,
                 subtitle=subtitle, checklist=1, dogs=(mark,))


def park_nastya(t):
    denis_at, mark_at = (165.22, 0., 383.93), (165.80, 0., 382.58)
    naz = walk('nastya', shift(NASTYA, 1.3, 0., -.35), shift(NASTYA, -.70, 0., .41), t, 0., 1.5)
    if t >= 1.5:
        naz = looked('nastya', naz.at, mark_at, arms=(-.41, -1.09, -.35, -.85), gaze=-.16)
    denis = looked('denis', denis_at, naz.at, motion='idle')
    if 1.40 <= t < 2.95:
        cam = camera(t-1.4, 1.55, (167.17, .99, 384.51), (167.08, 1.02, 384.29),
                     (165.75, .70, 382.51), (165.79, .74, 382.50), fov=51)
    else:
        cam = camera(t, 6.6, (169.32, 1.24, 386.05), (169.0, 1.32, 385.68),
                     (166.57, .86, 383.19), (166.71, .96, 383.17), fov=57)
    reacting = smooth(t, 3.3, 3.9) * (1. - smooth(t, 4.43, 5.5))
    yaw = facing(mark_at, naz.at) - .23
    to_camera = facing(mark_at, cam.eye) - yaw
    head_yaw = mix(.12, to_camera, .68 if 1.4 <= t < 2.95 else .32 + .35*reacting)
    mark = DogActor(mark_at, yaw, clock=t*.74, head_yaw=head_yaw,
                    head_pitch=.09 - .24*reacting + .045*sin(t*4.6))
    subtitle = line(t, (1.39, 'Настя\nЧто здесь происходит?'),
                    (2.95, 'Марк\nТы же говорила, что тебе нравятся квадроберы.'),
                    (4.15, 'Настя\nЯ говорила, что мне нравятся собаки.'),
                    (6.40, 'Марк\nСходи закупись. Я пока отмоюсь.'))
    return Frame(cam, (denis, naz), subtitle=subtitle, checklist=1 if t < 5.1 else 2, dogs=(mark,))


def pocket_route(t):
    start = (-15.15, 0., 182.10)
    end = (-16.33, 0., 188.1)
    denis = walk('denis', start, end, t, .08, 5.95)
    tiny, rim = pocket(denis, t, pointing=1.0 < t < 4.4)
    eye = local(denis.at, denis.yaw, -.77 - .45 * smooth(t, 2.9, 5.7), 1.38, -1.64)
    aim = local(denis.at, denis.yaw, -.10, 1.22, -.15)
    subtitle = line(t, (2.19, 'Серёга\nЗахвати все «ВкусВиллы» и «Ozon Fresh».'),
                    (3.27, 'Денис\nА если не захвачу?'),
                    (5.23, 'Серёга\nУволят. И меня из кармана вытряхнут.'),
                    (6.2, 'Серёга\nСтой, я перепутал поворот.'))
    return Frame(Camera(eye, aim, fov=50, near=.024), (denis, tiny), (rim,), subtitle=subtitle, checklist=3)


def clinic_set():
    yaw = pi / 2
    props = [
        Prop('box', shift(CLINIC, 0., .462), (2.13, .08, .59), WALNUT, yaw=yaw),
        Prop('box', shift(CLINIC, -.26, .76), (2.13, .31, .065), '#82614b', yaw=yaw),
    ]
    for z in (-.81, .81):
        props.append(Prop('box', shift(CLINIC, .04, .235, z), (.43, .46, .08), METAL))
        props.append(Prop('box', shift(CLINIC, -.25, .64, z), (.065, .72, .064), METAL))
    return tuple(props)


def loaf(at, *, yaw=0, scale=1):
    body = Prop('sphere', at, (.36 * scale, .166 * scale, .22 * scale), '#c88a43', yaw=yaw, shine=.06)
    scores = tuple(Prop('sphere', local(at, yaw, x * scale, .070 * scale, 0.),
                        (.019 * scale, .022 * scale, .129 * scale), '#f1bf75',
                        yaw=yaw + .31, shine=.03) for x in (-.08, .00, .08))
    return (body, *scores)


def sleeping_artem():
    return Actor('artem', shift(CLINIC, .006, .702, -.57), yaw=0., motion='sleep',
                 pitch=-1.458, head_pitch=.14, arms=(-.20, -.55, -.24, -.61), legs=(.2, .27, .15, .42),
                 shadow=False, jacket=(0., 0.))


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
    cam = camera(t, 5.8, shift(CLINIC, 4.65, 1.67, -2.43), shift(CLINIC, 3.67, 1.50, -2.02),
                 shift(CLINIC, .39, .81, .56), fov=50)
    if t < 1.04:
        cam = artem_closeup()
    subtitle = line(t, (1.01, ''), (2.41, 'Денис\nАртём? Ты меня слышишь?'),
                    (3.81, 'Медсестра\nОн так всё утро лежит.'),
                    (5.76, 'Серёга\nУ Хлебника возьми хлеб. На запах проснётся.'))
    return Frame(cam, (sleeping_artem(), denis, tiny, nurse, passer), (*clinic_set(), rim),
                 subtitle=subtitle, checklist=3)


def bakery_liza(t):
    front = shift(BAKERY, 1.38, 0., .25)
    liza_at = shift(BAKERY, .09, 0., -.09)
    handoff = smooth(t, 4.35, 4.90)
    approach = walk('denis', shift(front, 1.31, 0., -1.9), front, t, 0., .90)
    if .90 <= t < 2.30:
        denis = looked('denis', front, liza_at, arms=(-.52, -.70, -.25, -.5))
    elif 2.30 <= t < 4.25:
        at = shift(front, .13 * sin(t * 8.), 0., .21 * sin(t * 7.1))
        denis = looked('denis', at, liza_at, motion='dance', phase=(t - 2.30) * 8.2, power=.92)
    elif t >= 4.25:
        denis = looked('denis', front, liza_at, arms=(-1.08, -.58, -.69, -.45))
    else:
        denis = approach
    liza = looked('liza', liza_at, front, motion='point' if 4.25 < t < 4.95 else 'idle',
                  arms=(-1.31, -.26, -.48, -.7) if 4.25 < t < 4.95 else None)
    bread = mix(shift(BAKERY, .18, 1.15, .18), shift(front, -.48, 1.13, .02), handoff)
    props = (
        Prop('box', shift(BAKERY, -.20, 1.28, -.07), (.098, 2.52, 2.72), '#86674f'),
        Prop('box', shift(BAKERY, -.10, 1.59, -.07), (.14, 1.40, 2.42), '#4c4640'),
        Prop('box', shift(BAKERY, -.01, 2.24, -.08), (.18, .44, 2.82), '#9c6439'),
        Prop('box', shift(BAKERY, .40, .46), (.60, .92, 1.94), '#76614b'),
        Prop('box', shift(BAKERY, .40, .955), (.70, .095, 2.02), '#c9a778'),
        Prop('box', shift(BAKERY, .705, .47), (.03, .38, 1.82), '#866548'),
        Prop('sign', shift(BAKERY, .123, 2.25, -.08), (2.63, .42, .085), '#f0d4a0',
             yaw=pi / 2, text='ХЛЕБНИК'),
        *loaf(shift(BAKERY, .34, 1.043, -.67), yaw=.18, scale=.83),
        *loaf(shift(BAKERY, .37, 1.043, -.30), yaw=-.22, scale=.90),
        *loaf(bread, yaw=pi / 2),
    )
    cam = camera(t, 6.7, shift(BAKERY, 3.97, 1.64, -2.65), shift(BAKERY, 3.52, 1.63, -1.98),
                 shift(BAKERY, .32, 1.30, .03), fov=49)
    subtitle = line(t, (1.25, 'Денис\nЛиза, дай хлеб для Артёма.'),
                    (2.37, 'Лиза\nКомплимент и танец.'),
                    (3.55, 'Денис\nУ тебя улыбка теплее свежего хлеба!'),
                    (4.41, ''),
                    (6.56, 'Лиза\nДержи. Мы с Артёмом вообще-то встречаемся.'))
    return Frame(cam, (denis, liza), props, subtitle=subtitle, checklist=3)


def wake_hand(actor, point, weight):
    """Convert the world-space prop contact to the hero's palm target."""
    dx, y, dz = (target - root for target, root in zip(point, actor.at))
    c, s = cos(actor.yaw), sin(actor.yaw)
    return c*dx+s*dz, y, -s*dx+c*dz, weight


def artem_wakes(t):
    slide = smooth(t, 4.14, 4.99)
    lift = smooth(t, 3.90, 4.34) * (1. - smooth(t, 4.44, 5.02))
    awake = smooth(t, 2.76, 3.28)
    sit = smooth(t, 6.41, 7.71)
    resting = sleeping_artem()
    seated = shift(CLINIC, .085, .045, .29)
    nod = smooth(t,4.56,5.12)
    artem = replace(resting, at=mix(resting.at, seated, sit), yaw=pi/2*sit,
                    pitch=(resting.pitch+.071*nod)*(1.-sit), jacket=(slide,lift),
                    motion='sit' if sit > 0. else 'sleep', drop=.326*sit,
                    head_pitch=(.14+.036*awake-.418*nod)*(1.-sit)-.09*sit,
                    head_lift=.126*nod*(1.-sit),
                    gaze=-.16*slide*(1.-sit)+.16*sin(t*2.4)*sit,
                    legs=mix(resting.legs, (1.42,-.25,1.37,-.26), sit),
                    arms=mix(resting.arms, (.42,.91,.52,.96), sit))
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
        view = camera(t-6.31,4.59,shift(CLINIC,2.58,1.55,1.53),shift(CLINIC,2.32,1.58,1.31),
                      shift(CLINIC, .11, .98, .42),shift(CLINIC, .23,1.08,.31),fov=47)
    subtitle = line(t,(.66,''),(2.36,'Денис\nАртём, я хлеб принёс.'),(3.29,''),
                    (4.07,'Артём\nПоднимите мои сиськи.'),(5.36,''),
                    (6.30,'Артём\nВот. Теперь вижу.'),(7.68,''),
                    (9.10,'Артём\nПройду медкомиссию и навайбкодю зелье.'),
                    (10.82,'Артём\nНа день рождения привезу его Серёге.'))
    tiny,rim = pocket(denis,t,pointing=t>=9.09)
    bread_turn = mix(heading-.30,pi/2,smooth(t,3.21,3.86))
    return Frame(view,(denis,artem,tiny),(*clinic_set(),*loaf(bread,yaw=bread_turn,scale=.83),rim),
                 subtitle=subtitle,checklist=3 if t<10.30 else 4)


def grisha_call(t):
    at = GRISHA_CALL
    denis = Actor('denis', at, yaw=.54 + .21 * smooth(t, 3.45, 4.7),
                  arms=(1.70, 4.19, .15, .43), gaze=-.16)
    denis = replace(denis, pocket_seryoga=True)
    phone = Prop('box', local(denis.at, denis.yaw, .251, 1.615, -.117),
                 (.070, .142, .020), COAL, yaw=denis.yaw, roll=.23, shine=.38)
    cam = camera(t, 4.9, shift(at, .83, 1.58, -2.02), shift(at, .51, 1.55, -1.64),
                 shift(at, -.09, 1.39, 0.), fov=44)
    subtitle = line(t, (1.12, 'Денис\nГриша, ты где?'),
                    (3.22, 'Гриша\nЧерокова, 22. Подъезд 5, этаж 6.'),
                    (4.79, 'Серёга\nВыходи быстрее. Ветер уши раздует!'))
    return Frame(cam, (denis,), (phone,), subtitle=subtitle, checklist=4)


def grisha_wait(t):
    denis = looked('denis', GRISHA_HOME, GRISHA_ENTRY, arms=(-.16, -.79, -.45, -.91),
                  head_pitch=.15 if t < 1.4 else -.11)
    denis = replace(denis, pocket_seryoga=True)
    start, finish = shift(GRISHA_HOME, -3.1, 0., 1.84), shift(GRISHA_HOME, 3.2, 0., -.3)
    mark = walk('mark', start, finish, t, 1.0, 5.2)
    senior = walk('elder', shift(GRISHA_HOME, -3.30, 0., -1.71), shift(GRISHA_HOME, 2.32, 0., -.75),
                  t, .10, 5.6)
    if 2.0 < t < 4.25:
        senior = looked('elder', senior.at, GRISHA_HOME, motion='walk',
                        arms=(-.61, -1.02, -.41, -.33), phase=t * 4.8)
    cam = camera(t, 6.5, shift(GRISHA_HOME, 2.13, 1.54, 4.24), shift(GRISHA_HOME, 1.35, 1.62, 3.04),
                 shift(GRISHA_HOME, -.37, 1.07, .05), fov=50)
    subtitle = line(t, (1.49, '15 минут спустя'), (3.13, 'Марк\nЯ отмылся. А вы всё стоите?'),
                    (5.21, 'Соседка\nОн так всю жизнь выходит.'),
                    (6.36, 'Серёга\nИдём в пятый подъезд, на шестой этаж.'))
    return Frame(cam, (denis, mark, senior), dusk=.28, subtitle=subtitle, checklist=4)


def hallway_set():
    def place(x, y, z):
        return shift(HALL, x, y, z)

    plaster = '#b4aa91'
    props = [
        Prop('box', place(0., -.09, -.04), (3.28, .18, 7.80), '#766e61'),
        Prop('box', place(0., 2.64, -.04), (3.28, .13, 7.80), '#c2bca8'),
        Prop('box', place(-1.65, 1.31, -.04), (.19, 2.69, 7.80), plaster),
        Prop('box', place(1.65, 1.31, -.04), (.19, 2.69, 7.80), '#c3b9a3'),
        Prop('box', place(0., 1.31, -3.94), (3.28, 2.69, .21), plaster),
        Prop('box', place(0., 1.31, 3.88), (3.28, 2.69, .21), plaster),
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
    for x in (-1.54, 1.54):
        props.append(Prop('box', place(x, .28, .01), (.048, .45, 7.64), '#848474'))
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
    return Frame(cam, (denis, *sentries), hallway_set(), world=False, dusk=.35,
                 subtitle=subtitle, checklist=4)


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
                 subtitle=subtitle, checklist=4)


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
    shrink = smooth(t, 4.78, 5.52)
    coil_scale = mix(1.27, .125, shrink)
    props = list(serpent(t, coil_scale))
    mark_at = shift(CANAL, 2.57, 0., .97)
    denis_at = shift(CANAL, -.73, 0., 1.25)
    if t < 2.17:
        flex = smooth(t, .42, .91) * (1. - smooth(t, 1.58, 2.17))
        denis = looked('denis', denis_at, CANAL, motion='crouch', drop=.30 * flex, lean=.32 * flex,
                       arms=(-.78 - .27 * flex, -.44, -.72 - .30 * flex, -.52))
    else:
        denis = looked('denis', denis_at, CANAL, arms=(-.45, -.77, -.21, -.49))
    mark = looked('mark', mark_at, shift(CANAL, 2.44, .65, 0.), motion='crouch',
                  drop=.08, lean=.62 * (1. - smooth(t, 3.02, 3.51)), head_pitch=.28)
    fisherman_at = shift(CANAL, 3.67, 0., -1.55)
    fisherman = looked('fisher', fisherman_at, CANAL, arms=(-.61, -.45, -.24, -.62))
    props.append(beam(shift(fisherman_at, -.18, 1., -.03), shift(fisherman_at, -.88, 1.95, -.82),
                      .020, '#52483d'))
    other = looked('grisha', shift(CANAL, -2.36, 0., 1.44), CANAL)
    vlad = looked('vlad', shift(CANAL, -3.36, 0., .88), CANAL)
    if 3.55 <= t < 4.46:
        denis = looked('denis', shift(CANAL_BUCKET, .49, 0., .64), CANAL, motion='crouch',
                       drop=.25, lean=.34, arms=(-1.08, -.46, -.76, -.43))
        bucket_at = shift(CANAL_BUCKET, 0., .25 + .64 * smooth(t, 3.79, 4.24), -.04)
        cam = camera(t - 3.55, .91, shift(CANAL_BUCKET, -1.22, 1.20, 2.12),
                     shift(CANAL_BUCKET, -1.06, 1.12, 1.78), shift(CANAL_BUCKET, .22, .77, .17), fov=45)
    else:
        bucket_at = shift(CANAL, -.30, .87 + .43 * smooth(t, 4.46, 4.81),
                          1.34 - .63 * smooth(t, 4.46, 4.81)) if t >= 4.46 else shift(CANAL_BUCKET, 0., .25, 0.)
        if t < 3.55:
            cam = camera(t, 3.55, shift(CANAL, 1.85, 2.08, 7.52), shift(CANAL, 2.16, 1.87, 6.43),
                         shift(CANAL, -.36, .83, .01), shift(CANAL, .46, .89, .03), fov=50)
        elif t < 5.63:
            cam = camera(t - 4.46, 1.17, shift(CANAL, 1.65, 1.80, 5.34), shift(CANAL, 1.34, 1.55, 4.53),
                         shift(CANAL, .25, .59, .26), shift(CANAL, .16, .48, .16), fov=52)
        else:
            cam = camera(t - 5.63, 1.32, shift(CANAL, .95, .53, 1.71), shift(CANAL, .83, .39, 1.30),
                         shift(CANAL, .10, .24, -.05), shift(CANAL, .07, .18, -.06), fov=45)
    if t < 5.36:
        tilt = .92 * smooth(t, 4.48, 4.87)
        props.append(Prop('cylinder', bucket_at, (.44, .48, .44), '#557984', pitch=-tilt, shine=.38))
        props.append(Prop('torus', shift(bucket_at, 0., .214), (.49, .061, .49), '#a1b0a3', pitch=-tilt))
    if 4.55 < t < 5.21:
        for i in range(16):
            h = progress(t, 4.53 + .012 * i, 5.004 + .014 * i)
            center = mix(bucket_at, shift(CANAL, sin(i * 3.1) * .41, .07, .25 + .34 * sin(i * 2.6)), h)
            center = shift(center, 0., .41 * sin(pi * h))
            size = .049 + .025 * (i % 4)
            props.append(Prop('sphere', center, (size, size * 1.38, size), '#9bd1dd', shine=.45, alpha=.86))
    tiny, rim = pocket(denis, t, pointing=t < .36)
    props.append(rim)
    subtitle = line(t, (1.17, 'Серёга\nЭто Ёрмунганд. Ты сильный, подними его.'),
                    (2.18, 'Денис\nОн вообще не двигается!'), (3.34, 'Марк\nПахнет каналом.'),
                    (4.47, 'Денис\nХолодной воды ему!'), (5.45, ''),
                    (6.87, 'Рыбак\nВот теперь его на удочку можно.'))
    return Frame(cam, (denis, tiny, mark, fisherman, other, vlad), tuple(props), dusk=.41,
                 subtitle=subtitle, checklist=5)


def apartment_set(*, full=True):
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
        props.extend((
            Prop('cylinder', place(0., 1.052, -.72), (.55, .18, .55), '#c48d5b'),
            Prop('cylinder', place(0., 1.148, -.72), (.56, .047, .56), '#edc89c'),
            Prop('cylinder', place(0., 1.173, -.72), (.302, .022, .302), '#ab6d4d'),
            Prop('sign', place(2.85, 1.91, -3.47), (1.64, .45, .038), '#605d55',
                 yaw=pi, text='С ДНЁМ РОЖДЕНИЯ'),
        ))
        for i in range(5):
            x, z = .138 * sin(i * tau / 5.), -.72 + .138 * cos(i * tau / 5.)
            props.append(Prop('cylinder', place(x, 1.233, z), (.023, .104, .023), '#e6d4aa'))
            props.append(Prop('sphere', place(x, 1.301, z), (.029, .055, .029), '#ffcb66', glow=.88))
    else:
        props.extend(loaf(place(.31, 1.054, -.73), yaw=.33, scale=.80))
        props.append(Prop('cylinder', place(.31, 1.179, -.73), (.030, .18, .030), CREAM))
        props.append(Prop('sphere', place(.31, 1.296, -.73), (.035, .060, .033), GOLD, glow=.67))
    return tuple(props)


def party_cast(t, *, full=True, dance=False):
    center = shift(DENIS_HOME, 0., 0., -.75)
    slots = (
        ('denis', -1.95, -.07), ('grisha', .71, -1.83),
        ('mark', -1.48, -2.01), ('vlad', 2.17, -.69),
        ('artem', -.35, -1.91), ('nastya', 1.50, 1.04), ('liza', -1.92, 1.00),
    )
    cast = []
    for i, (name, x, z) in enumerate(slots):
        if i > 4 and not full:
            continue
        at = shift(DENIS_HOME, x, 0., z)
        if dance and name in ('vlad', 'nastya', 'liza'):
            cast.append(looked(name, at, center, motion='dance', phase=t * 6.5 + i * .41, power=.73))
        else:
            cast.append(looked(name, at, center, gaze=.15 * sin(t * 1.5 + i),
                               arms=(-.85, -.55, -.35, -.78) if name == 'denis' else None))
    return tuple(cast)


def denis_party(t):
    if t < 1.69:
        denis = walk('denis', shift(DENIS_ENTRY, -.78, 0., 3.47), DENIS_ENTRY, t, .05, 1.65)
        vlad = walk('vlad', shift(DENIS_ENTRY, .99, 0., 4.03), shift(DENIS_ENTRY, .92, 0., .21),
                    t, .05, 1.65)
        mark = walk('mark', shift(DENIS_ENTRY, -.22, 0., 4.56), shift(DENIS_ENTRY, -.04, 0., 1.02),
                    t, .05, 1.65)
        cam = camera(t, 1.69, shift(DENIS_ENTRY, 2.68, 1.90, 7.22), shift(DENIS_ENTRY, 2., 1.72, 6.82),
                     shift(DENIS_ENTRY, .07, 1.61, -.64), fov=51)
        return Frame(cam, (denis, vlad, mark), dusk=.68, subtitle='Квартира Дениса', checklist=5)
    cast = party_cast(t, dance=True)
    tiny, rim = pocket(cast[0], t)
    cam = camera(t - 1.69, 4.51, shift(DENIS_HOME, -2.67, 1.64, 3.08), shift(DENIS_HOME, -1.25, 1.69, 2.63),
                 shift(DENIS_HOME, .04, 1.18, -.87), shift(DENIS_HOME, -.28, 1.22, -.67), fov=57)
    subtitle = line(t, (3.44, 'Денис\nВсе собрались. Теперь можно праздновать!'),
                    (5.19, 'Гриша\nЯ даже уши не задел в дверях.'), (6.02, 'Все\nС днём рождения!'))
    return Frame(cam, (*cast, tiny), (*apartment_set(), rim), dusk=.38, subtitle=subtitle, checklist=5)


def ending_director(t):
    cast = party_cast(t, dance=True)
    at = shift(DENIS_HOME, -1.75, 0., .08)
    denis = looked('denis', at, shift(DENIS_HOME, 0., 0., -.57), motion='point',
                   arms=(-1.28, -.44, -.34, -.74), head_pitch=-.12)
    plaque = Prop('box', shift(DENIS_HOME, 0., 2.410, -3.416), (2.75, .255, .052), '#68533d')
    card = Prop('sign', shift(DENIS_HOME, 0., 2.407, -3.385), (2.64, .218, .012), '#dfba62',
                yaw=pi, text='ЯНДЕКС ЛАВКА', glow=.34)
    cheer = smooth(t, 2.05, 2.67)
    confetti = []
    for i in range(34 if cheer > 0 else 0):
        x = 3.4 * sin(i * 7.37 + t * .29)
        y = 2.55 - (t * (.31 + i % 5 * .11) + i * .19) % 2.32
        z = .50 + 2.24 * cos(i * 2.54)
        confetti.append(Prop('box', shift(DENIS_HOME, x, y, z), (.027, .016, .051),
                             ('#cfad59', '#b67b6f', '#77918a')[i % 3],
                             yaw=t * 1.2 + i, roll=t * 1.46 + i, alpha=cheer))
    tiny, rim = pocket(denis, t, pointing=3.4 < t < 5.04)
    cam = camera(t, 5.9, shift(DENIS_HOME, -1.69, 1.71, 2.87), shift(DENIS_HOME, -.76, 1.56, 2.63),
                 shift(DENIS_HOME, .03, 1.36, -.76), fov=57)
    subtitle = line(t, (1.61, 'Все территории собраны'),
                    (3.17, 'Денис\nТеперь это «Яндекс Лавка». Я всё ещё директор!'),
                    (5.77, 'Хор\nМистер бизнес!'))
    return Frame(cam, (denis, *cast[1:], tiny), (*apartment_set(), plaque, card, *confetti, rim),
                 dusk=.34, subtitle=subtitle, checklist=5)


def ending_fired(t):
    cast = party_cast(t, full=False)
    denis = looked('denis', shift(DENIS_HOME, -.72, .02, .46), shift(DENIS_HOME, 0., 0., -.58), motion='sit',
                   drop=.23, head_pitch=.26, arms=(-.50, -.98, -.39, -1.07))
    stool = Prop('box', shift(DENIS_HOME, -.72, .30, .46), (.44, .60, .42), WALNUT)
    tiny, rim = pocket(denis, t, pointing=1.83 <= t < 4.40)
    vlad_at = shift(DENIS_HOME, 1.91, 0., .13)
    vlad = looked('vlad', vlad_at, denis.at, motion='dance' if t > 3.08 else 'idle',
                 phase=t * 5.7, power=.46)
    mark = looked('mark', shift(DENIS_HOME, -1.52, 0., -.23), shift(DENIS_HOME, .31, .96, -.73),
                  head_pitch=.22, lean=.39)
    cam = camera(t, 5.9, shift(DENIS_HOME, -2.14, 1.45, 2.75), shift(DENIS_HOME, -1.22, 1.38, 2.37),
                 shift(DENIS_HOME, -.21, 1.03, -.28), fov=52)
    subtitle = line(t, (1.74, 'Территории собраны не все'),
                    (3.19, 'Денис\nМеня уволили. Праздничный бюджет — один батон.'),
                    (5.78, 'Влад\nЗато танцы бесплатные.'))
    return Frame(cam, (denis, tiny, cast[1], mark, vlad, cast[4]),
                 (*apartment_set(full=False), stool, rim), dusk=.57, subtitle=subtitle, checklist=5)


def epilogue(t):
    props = list(apartment_set())
    table = shift(DENIS_HOME, .29, .98, -.24)
    if t < 2.59:
        artem_at = shift(DENIS_HOME, -1.53, 0., -.42)
        denis_at = shift(DENIS_HOME, 1.25, 0., .16)
        increase = smooth(t, 1.20, 2.27)
        hop = smooth(t, .57, 1.14)
        at = mix(table, shift(DENIS_HOME, .74, 0., .83), hop)
        height = mix(.98, 0., smooth(t, .86, 1.30)) + .20 * sin(pi * hop)
        at = (at[0], DENIS_HOME[1] + height, at[2])
        artem = looked('artem', artem_at, at, arms=(-1.11, -.47, -.45, -.66), jacket=(1., 0.))
        seryoga = looked('seryoga', at, artem_at, scale=mix(.23, 1.0, increase), motion='point',
                         arms=(-.7, -.55, -.42, -.51), shadow=t > 1.1)
        denis = looked('denis', denis_at, at)
        bottle = shift(DENIS_HOME, -.73 + .46 * smooth(t, .30, .76), 1.238, -.42)
        props.extend((Prop('cylinder', bottle, (.134, .25, .134), '#5b9b79', shine=.44, glow=.19),
                      Prop('box', shift(bottle, 0., .136), (.068, .043, .073), '#b29863')))
        cam = camera(t, 2.59, shift(DENIS_HOME, .59, 1.48, 2.37), shift(DENIS_HOME, .14, 1.63, 2.61),
                     shift(DENIS_HOME, -.18, 1.13, -.24), fov=48)
        cast = (artem, seryoga, denis)
    elif t < 4.7:
        grisha_at = shift(DENIS_HOME, .46, 0., .24)
        denis_at = shift(DENIS_HOME, -.67, 0., -.09)
        grisha = Actor('grisha', grisha_at, yaw=pi + .28, arms=(-.69, -.42, -.45, -.65))
        denis = looked('denis', denis_at, grisha_at, gaze=.21)
        mark = quadruped('mark', shift(DENIS_HOME, 1.45, 0., .63), shift(grisha_at, 0., .16),
                          t, amount=.91)
        patch = local(grisha_at, grisha.yaw, -.265, 1.53, -.040)
        props.append(Prop('box', patch, (.147, .109, .036), CREAM, yaw=grisha.yaw, roll=-.18))
        cam = camera(t - 2.59, 2.11, shift(DENIS_HOME, 1.24, 1.52, 2.82), shift(DENIS_HOME, .96, 1.48, 2.61),
                     shift(DENIS_HOME, .47, 1.08, .24), fov=49)
        cast = (grisha, mark, denis)
    else:
        liza_at = shift(DENIS_HOME, 1.07, 0., .51)
        vlad_at = shift(DENIS_HOME, -.05, 0., -.98)
        nastya_at = shift(DENIS_HOME, -1.78, 0., .26)
        denis_at = shift(DENIS_HOME, -.34, 0., .91)
        liza = looked('liza', liza_at, denis_at, arms=(-1.04, -.46, -.98, -.57))
        vlad = Actor('vlad', vlad_at, yaw=pi, motion='dance', phase=t * 6.4, power=.85)
        nastya = looked('nastya', nastya_at, vlad_at, arms=(-.36, -.79, -.27, -.74))
        denis = looked('denis', denis_at, liza_at, arms=(-.86, -.67, -.40, -.60))
        cast = (liza, vlad, nastya, denis,
                Actor('woman2', shift(vlad_at, -1.1, 0., -.55), yaw=pi, motion='dance', phase=t * 6.4 + .43),
                Actor('woman4', shift(vlad_at, 1.16, 0., -.31), yaw=pi, motion='dance', phase=t * 6.4 + 1.23))
        props.extend(loaf(local(liza.at, liza.yaw, 0., 1.09, -.48), yaw=liza.yaw))
        cam = camera(t - 4.7, 2.25, shift(DENIS_HOME, .70, 1.61, 3.11), shift(DENIS_HOME, .31, 1.67, 2.83),
                     shift(DENIS_HOME, -.19, 1.17, .05), fov=55)
    subtitle = line(t, (1.04, 'Артём\nКак и обещал, зелье для Серёги.'),
                    (2.50, 'Серёга\nНаконец-то карман не нужен!'),
                    (4.58, 'Гриша\nУхо заклеили. Марк, отойди от ботинка.'),
                    (5.54, 'Настя\nА Влад всё танцует.'), (6.84, 'Лиза\nКто просил хлеб?'))
    return Frame(cam, cast, tuple(props), dusk=.38, subtitle=subtitle, checklist=5)


def credits(t):
    cast = (Actor('vlad', VLAD, yaw=.12, motion='dance', phase=t * 6.35), *vlad_group(t))
    view = camera(t, 6.7, shift(VLAD, 1.21, 1.84, -5.44), shift(VLAD, -1.68, 2.34, -6.41),
                  shift(VLAD, .05, 1.23, .64), shift(VLAD, .03, 1.31, .88), fov=53)
    subtitle = line(t, (1.47, 'Жемчужная Плаза\nСобрать пацанов'),
                    (2.76, 'Хор\nКороль свитипса!'), (4.02, 'Хор\nМясная дубина!'),
                    (5.35, 'Хор\nМистер бизнес!'),
                    (6.62, 'Денис, Влад, Марк, Серёга, Артём, Гриша\nНастя и Лиза'))
    return Frame(view, cast, dusk=.75, subtitle=subtitle)


def post_credits(t):
    cam = camera(t, 4.8, shift(ASHTRAY, -.67, 1.404, .31), shift(ASHTRAY, -.56, 1.397, .25),
                 shift(ASHTRAY, .025, 1.132, .000), fov=43, near=.022)
    tiny = ashtray_sergei(t, yaw=facing(ASHTRAY, cam.eye))
    props = (*ashtray_set(), *cigarette(tiny, t, cam))
    subtitle = line(t, (.74, ''), (4.54, 'Серёга\nНу что, до встречи во второй части!'))
    return Frame(cam, (tiny,), props, night=.16, dusk=.56, subtitle=subtitle)


SHOTS = {
    'arrival': (5.0, arrival),
    'vlad_dance': (6.8, vlad_dance),
    'park_mark': (6.4, park_mark),
    'park_nastya': (6.6, park_nastya),
    'pocket_route': (6.2, pocket_route),
    'clinic_bench': (5.8, clinic_bench),
    'bakery_liza': (6.7, bakery_liza),
    'artem_wakes': (10.9, artem_wakes),
    'grisha_call': (4.9, grisha_call),
    'grisha_wait': (6.5, grisha_wait),
    'grisha_hall': (6.8, grisha_hall),
    'vlad_again': (5.9, vlad_again),
    'canal_snake': (6.95, canal_snake),
    'denis_party': (6.2, denis_party),
    'ending_director': (5.9, ending_director),
    'ending_fired': (5.9, ending_fired),
    'epilogue': (6.95, epilogue),
    'credits': (6.7, credits),
    'post_credits': (4.8, post_credits),
}
