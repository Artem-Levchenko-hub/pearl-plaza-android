"""The two branches of the birthday finale, staged in Denis's apartment."""
from dataclasses import replace
from functools import lru_cache
from math import cos, pi, sin, tau

from cast import _poses, actor_point, npc_hand
from mark_dog import DogActor
from stagekit import Actor, Camera, Frame, Prop, beam, facing, local, mix, progress, smooth


DIRECTOR_DURATION, FIRED_DURATION = 14.6, 15.0

DIRECTOR_DIALOGUE = (
    (.20, 1.85, 'Все территории собраны'),
    (2.15, 5.78, 'Денис\nВсе точки наши. Я всё ещё директор «Яндекс Лавки»!'),
    (7.16, 9.78, 'Влад\nМистер бизнес! Поднимем бокалы за Дениса.'),
    (11.12, 13.56, 'Лиза\nДеньги в сторону. Тут ещё полный стол!'),
)

FIRED_DIALOGUE = (
    (.20, 2.12, 'Территории собраны не все'),
    (2.34, 5.44, 'Денис\nМеня уволили. Из запасов батон и водка.'),
    (6.40, 8.65, 'Влад\nЗа наше новоселье на картонке.'),
    (11.14, 14.20, 'Денис\nМарк! Я не про это занюхивать говорил.'),
)


def at(origin, x=0., y=0., z=0.):
    return origin[0] + x, origin[1] + y, origin[2] + z


def caption(t, dialogue):
    return next((text for start, stop, text in dialogue if start <= t < stop), '')


def envelope(t, start, full, release, end):
    return smooth(t, start, full) * (1. - smooth(t, release, end))


def bottle(center, *, spirit=False, yaw=0.):
    tint = '#bfd3d2' if spirit else '#544230'
    band = '#c7d5df' if spirit else '#dec287'
    return (
        Prop('cylinder', center, (.093, .218, .093), tint, yaw=yaw, shine=.75),
        Prop('cone', at(center, 0., .122), (.091, .054, .091), tint, shine=.62),
        Prop('cylinder', at(center, 0., .163), (.037, .065, .037), tint, shine=.73),
        Prop('cylinder', at(center, 0., .200), (.040, .030, .040), '#8a4238' if spirit else '#af9a54', shine=.63),
        Prop('cylinder', at(center, 0., -.012), (.095, .065, .095), band, shine=.22),
    )


def glass(center, axis=(0., 1., 0.), *, amber=False):
    return (
        Prop('cup', center, (.064, .077, .064), '#9ab1b5', axis=axis, alpha=.60, shine=.94),
        Prop('cylinder', at(center, 0., -.013), (.050, .034, .050),
             '#c48d43' if amber else '#c2d6d9', axis=axis, alpha=.77, shine=.47),
    )


@lru_cache(maxsize=2)
def director_set(origin, apartment_set):
    props = list(apartment_set())
    props.extend((
        Prop('box', at(origin, 0., .978, -.62), (2.84, .027, 1.20), '#ddd0b1'),
        Prop('box', at(origin, 0., .841, -.036), (2.80, .288, .035), '#c7b393'),
        Prop('sign', at(origin, .08, 2.44, -3.32), (2.00, .25, .018), '#eed092',
             yaw=pi, text='ЯНДЕКС ЛАВКА', glow=.35),
    ))
    for x, tint in ((-2.36, '#264460'), (2.36, '#50325d')):
        props.extend((
            Prop('box', at(origin, x, 1.83, -3.20), (2.49, 1.42, .110), '#151a23', shine=.52),
            Prop('box', at(origin, x, 1.83, -3.131), (2.36, 1.28, .028), tint, glow=.74, shine=.88),
            Prop('box', at(origin, x, 1.229, -3.106), (2.22, .027, .016), '#5ca8b9', glow=.72),
            Prop('box', at(origin, x, 1.107, -3.135), (.23, .035, .025), '#4c5260', shine=.84),
            Prop('box', at(origin, x, .405, -3.02), (2.51, .81, .63), '#4d3b45', shine=.45),
            Prop('box', at(origin, x, .824, -3.02), (2.55, .065, .65), '#88745d', shine=.49),
        ))
        for j in range(3):
            px = x - .52 + .46 * j
            py = 1.53 + .09 * (j % 3)
            props.append(Prop('box', at(origin, px, py, -3.106), (.195, .25 + .16 * (j % 3), .014),
                              ('#5387c4', '#b986b8', '#4b93aa')[j % 3], glow=.57))
    for i, (x, z) in enumerate(((-2.91, -2.98), (-2.54, -2.90), (-2.15, -3.03), (-1.83, -2.90),
                                (1.82, -2.90), (2.23, -3.02), (2.54, -2.91), (2.88, -2.98),
                                (-1.14, -.62), (1.11, -.85))):
        base = .870 if i < 8 else 1.000
        size = .069 + .016 * (i % 3)
        yaw = -.13 + .14 * (i % 3)
        props.extend((
            Prop('box', at(origin, x, base + .5 * size, z), (.247, size, .133), '#68816a', yaw=yaw),
            Prop('box', at(origin, x, base + .5 * size, z), (.054, size + .022, .139), '#ede2b0', yaw=yaw),
        ))
    for x, y, z in ((-2.54, .915, -2.819), (2.54, .904, -2.831), (-1.14, 1.051, -.539)):
        props.append(Prop('sign', at(origin, x, y, z), (.054, .050, .009), '#26392c', yaw=pi, text='₽'))
    for i, (x, z) in enumerate(((-1.19, -1.02), (-.62, -.33), (.67, -.40), (1.23, -1.05))):
        props.append(Prop('cylinder', at(origin, x, 1.015, z), (.285, .024, .235), '#eee0c4', shine=.47))
        props.append(Prop('sphere', at(origin, x, 1.065, z), (.183, .078, .150),
                          ('#b94733', '#ca8c3d', '#578355', '#984338')[i], shine=.23))
    for x, z in ((-.85, -.76), (.94, -.63), (.65, -1.01)):
        props.extend(bottle(at(origin, x, 1.113, z)))
    for x, z in ((-.94, -.27), (.30, -.34), (1.12, -.34)):
        props.extend(glass(at(origin, x, 1.047, z), amber=True))
    return tuple(props)


def attendant(origin, t, name, start, end, window):
    walk = progress(t, *window)
    position = at(origin, *mix(start, end, smooth(walk)))
    yaw = facing(start, end)
    gait = envelope(walk, 0., .12, .88, 1.)
    actor = Actor(name, position, yaw, scale=.68, motion='walk' if gait else 'idle',
                  power=.48 * gait, phase=walk * 3.4 * tau,
                  arms=(.43, 1.54, .43, 1.54), head_pitch=.11)
    palms = mix(npc_hand(actor, t, right=False), npc_hand(actor, t, right=True), .5)
    tray = at(palms, 0., .025)
    return actor, (
        Prop('box', tray, (.357, .023, .244), '#a6b7bd', yaw=yaw, shine=.90),
        Prop('box', at(tray, 0., .013), (.316, .010, .206), '#3e4956', yaw=yaw, shine=.46),
        Prop('sphere', local(tray, yaw, -.070, .027, -.007), (.153, .027, .067), '#e5e4e0', shine=.15),
        Prop('sphere', local(tray, yaw, .058, .024, .039), (.077, .020, .052), '#eeefea', shine=.18),
    )


def director_scene(t, origin, apartment_set, cast, dog, pocket):
    # Begin on the party's last camera, then pan across the table and the room.
    lap = smooth(t, .30, DIRECTOR_DURATION - .28)
    right = sin(pi * lap)
    eye = at(origin, mix(-1.25, 1.70, lap), 1.69 + .15 * right, 2.63 + .36 * right)
    target = at(origin, mix(-.28, .04, lap), 1.22 - .08 * right, mix(-.67, -.79, lap))
    camera = Camera(eye, target, fov=57 + 3 * right)

    toast = envelope(t, 6.82, 7.70, 9.62, 10.38)
    denis = replace(cast[0], arms=mix((-.22, .24, .28, .90), (.28, 1.08, .84, 1.74), toast),
                    head_pitch=-.05 - .09 * toast)
    tiny, pocket_rim = pocket(denis, t, pointing=2.27 <= t < 4.98)
    extras = (
        attendant(origin, t, 'man', (-2.88, 0., 1.22), (-.62, 0., .72), (.8, 5.7)),
        attendant(origin, t, 'woman4', (2.94, 0., .97), (.48, 0., .57), (5.14, 11.76)),
    )
    confetti = tuple(
        Prop('box', at(origin, 2.9 * sin(i * 7.37 + t * .29),
                       2.53 - (t * (.35 + i % 4 * .08) + i * .25) % 2.46,
                       .17 + 1.57 * sin(i * 2.54)),
             (.027, .016, .051), ('#cfad59', '#c38394', '#659baa')[i % 3],
             yaw=t * 1.2 + i, roll=t * 1.46 + i, alpha=.75)
        for i in range(20)
    )
    props = (*director_set(origin, apartment_set), pocket_rim,
             *(prop for _, tray in extras for prop in tray), *confetti)
    return Frame(camera, (denis, *cast[1:], tiny, *(actor for actor, _ in extras)), props,
                 world=False, dusk=.37, subtitle=caption(t, DIRECTOR_DIALOGUE), checklist=4, dogs=(dog,))


@lru_cache(maxsize=2)
def fired_set(origin, apartment_set, loaf):
    shell = apartment_set(full=False, dessert=False)
    props = [*shell[:6], *(prop for prop in shell[6:] if prop.at[2] < origin[2] - 3.25)]
    for i, tint in ((0, '#686357'), (1, '#878a76'), (2, '#858576'), (4, '#777269'), (5, '#898276')):
        props[i] = replace(props[i], color=tint)
    props.extend((
        Prop('box', at(origin, -1.24, .016, .28), (2.87, .027, 1.46), '#a78964', yaw=.07),
        Prop('box', at(origin, -1.61, .031, -.09), (1.87, .021, 1.05), '#947454', yaw=-.10),
        Prop('box', at(origin, -.88, .037, .43), (1.80, .021, .96), '#ad8a60', yaw=.13),
        Prop('box', at(origin, -1.16, .049, .71), (.052, .008, .41), '#775e43', yaw=.13),
        Prop('box', at(origin, -.87, .228, .057), (.43, .385, .40), '#7a684c', yaw=.07),
        Prop('box', at(origin, -.87, .428, .057), (.46, .034, .43), '#9b8059', yaw=.07),
        Prop('box', at(origin, -.10, .216, -.02), (.56, .367, .38), '#897150', yaw=-.16),
        Prop('box', at(origin, -.10, .402, -.02), (.56, .043, .41), '#a88c66', yaw=-.16),
        Prop('box', at(origin, -2.70, .133, -1.37), (1.62, .205, .83), '#658079', yaw=-.12),
        Prop('box', at(origin, -2.74, .244, -1.34), (1.12, .106, .67), '#735b58', yaw=-.10),
        Prop('capsule', at(origin, -3.31, .284, -1.36), (.27, .46, .30), '#9b806c', roll=.94),
        Prop('box', at(origin, -2.51, .046, -2.74), (1.02, .074, 1.10), '#83704f', yaw=.16),
        Prop('capsule', at(origin, -2.63, .158, -2.89), (.30, .83, .31), '#554e4c', roll=1.40),
        Prop('cylinder', at(origin, .89, .043, .83), (.061, .107, .061), '#4f5853', roll=1.47, shine=.25),
        Prop('cylinder', at(origin, -2.00, .031, 1.11), (.053, .108, .053), '#9f9980', roll=-1.50, shine=.16),
        Prop('box', at(origin, -.18, .089, 1.04), (.66, .145, .500), '#886846', yaw=-.05),
        Prop('box', at(origin, -.18, .151, 1.04), (.35, .018, .025), '#b79873', yaw=-.05),
        *loaf(at(origin, -.23, .237, 1.14), yaw=.27, scale=.77),
        *bottle(at(origin, -.04, .274, .92), spirit=True),
        Prop('sign', at(origin, -.04, .262, .973), (.076, .049, .009), '#322e39', yaw=pi,
             text='ВОДКА'),
        Prop('sphere', at(origin, -1.05, 2.42, .55), (.229, .157, .234), '#cfb18a', glow=.40),
    ))
    for x, z, yaw in ((-.86, 1.39, -.5), (-2.24, .77, .26), (1.21, -.71, .89), (-2.03, -1.07, .44)):
        props.append(Prop('box', at(origin, x, .020, z), (.19, .032, .27), '#aa9e81', yaw=yaw, roll=.08))
    for x, y, width, height, color in (
        (-3.33, .46, .86, .38, '#747365'), (-3.08, .35, .60, .27, '#6c6a5f'),
        (-1.83, .93, .37, .79, '#777468'), (1.62, .68, 1.01, .53, '#747365'),
        (1.90, .46, .88, .37, '#69695f'), (2.92, 1.53, .43, .57, '#79786b'),
    ):
        props.append(Prop('sphere', at(origin, x, y, -3.511), (width, height, .024), color, roll=.26))
    return tuple(props)


def _denis_point(denis, t, x, y, z, *, head=False):
    """Place a contact on the seated hero using the shader's chest and neck pivots."""
    drop, lean, _, _ = _poses(denis, t)
    if head:
        neck = smooth(y, 1.505, 1.63)
        tilt = (denis.head_pitch - .42 * lean) * neck
        height = y - 1.59
        y = 1.59 + cos(tilt) * height - sin(tilt) * z
        z = sin(tilt) * height + cos(tilt) * z
        turn = denis.gaze * neck
        x, z = cos(turn) * x - sin(turn) * z, sin(turn) * x + cos(turn) * z
    angle = lean * smooth(y, .92, 1.36)
    return local(denis.at, denis.yaw, x, .90 - drop + cos(angle) * (y - .90) - sin(angle) * z,
                 sin(angle) * (y - .90) + cos(angle) * z)


def _drinking_glass(denis, t, sip):
    tilt = 1.08 * sip
    up = local((0., 0., 0.), denis.yaw, 0., cos(tilt), sin(tilt))
    near_edge = local((0., 0., 0.), denis.yaw, 0., -sin(tilt), cos(tilt))
    mouth = _denis_point(denis, t, .002, 1.633, -.106, head=True)
    touch = tuple(lip - .048 * u - .040 * edge for lip, u, edge in zip(mouth, up, near_edge))
    rest = local(denis.at, denis.yaw, .239, .647, -.365)
    center = mix(rest, touch, sip)
    palm = tuple(base - .019 * u for base, u in zip(local(center, denis.yaw, .043, 0., 0.), up))
    rim = tuple(base + .047 * u for base, u in zip(center, up))
    fill = tuple(base - .022 * u for base, u in zip(center, up))
    return palm, (
        Prop('cup', center, (.081, .096, .081), '#9bb7bc', axis=up, alpha=.76, shine=.90),
        Prop('torus', rim, (.083, .010, .083), '#c2dbdf', axis=up, shine=.86),
        Prop('cylinder', fill, (.065, .031 * (1. - .76 * smooth(t, 6.04, 6.44)), .065),
             '#cedad6', axis=up, alpha=.67, shine=.47),
    )


def desolate_blocking(t, origin, wake_hand):
    turn = envelope(t, 8.48, 9.12, 9.82, 10.51)
    grip = envelope(t, 8.79, 9.16, 9.88, 10.31)
    inhale = (.82 + .18 * sin((t - 9.22) * 22.)) * envelope(t, 9.14, 9.34, 9.81, 10.02)
    sip = envelope(t, 5.45, 6.01, 6.33, 6.79)
    denis_at = at(origin, -.91 - .098 * turn, .050, .147 + .070 * turn)
    denis = Actor('denis', denis_at, mix(2.88, 4.67, turn), motion='sit', drop=.40, power=.35,
                  arms=(.46, 1.13, .34, .91), lean=.29 * turn + .10 * inhale - .065 * sip,
                  head_pitch=.04 + .23 * sip - .12 * inhale, gaze=.053 * turn)

    start, place = (-2.31, 0., -.75), (-1.79, .042, .073)
    step = smooth(t, 7.48, 8.62)
    weight = envelope(t, 7.48, 7.78, 8.38, 8.62)
    bow = envelope(t, 8.58, 9.12, 9.89, 10.98)
    artem = Actor('artem', at(origin, *mix(start, place, step)),
                  yaw=mix(facing(start, place), 2.17, smooth(t, 8.23, 9.05)),
                  motion='walk', power=weight, phase=1.31 * tau * step,
                  drop=.482 * bow, lean=.452 * bow, head_pitch=.09 + .18 * bow,
                  arms=(.22 + .34 * bow, .53 + .45 * bow, .30 + .40 * bow, .50 + .45 * bow))
    nape = actor_point(artem, (.026, 1.616, .123), t, head=True)
    palm, denis_glass = _drinking_glass(denis, t, sip)
    denis = replace(denis, hands=(wake_hand(denis, palm, 1.), wake_hand(denis, nape, grip)))

    toast = envelope(t, 6.40, 6.94, 8.03, 8.43)
    vlad = Actor('vlad', at(origin, -.064, .048, .045), -2.58, motion='crouch', drop=.36,
                 arms=mix((.48, .91, .52, 1.18), (.48, .91, 1.04, 2.37), toast),
                 head_pitch=.14, gaze=-.38 * turn)
    vlad_hand = npc_hand(vlad, t, right=True)
    return denis, vlad, artem, (*denis_glass, *glass(at(vlad_hand, 0., .023)))


def sniffing_mark(t, origin):
    start, brace = (2.79, 0., 2.11), (2.176, 0., 1.45)
    approach = smooth(t, 9.47, 10.90)
    back_off = smooth(t, 13.19, 14.26)
    recoil = smooth(t, 12.30, 12.69)
    sniff = envelope(t, 10.86, 11.45, 12.28, 12.59)
    position = at(at(origin, *mix(start, brace, approach)), .23 * back_off, 0., .25 * back_off)
    yaw = mix(facing(start, brace), -.97, smooth(t, 10.18, 10.90)) - .41 * back_off
    head_yaw = (.26 + .070 * sin((t - 11.2) * 14.)) * sniff - .77 * recoil
    head_pitch = .035 - (.60 + .060 * sin((t - 11.2) * 19.)) * sniff + .205 * recoil
    if 10.86 <= t < 13.20:
        paw_lift = envelope(t, 10.86, 11.43, 12.56, 13.20)
        dog = DogActor(position, yaw, 'Brace', paw_lift, head_yaw, head_pitch)
    else:
        walk = max(envelope(t, 9.47, 9.80, 10.58, 10.86), envelope(t, 13.19, 13.49, 14.03, 14.26))
        # Meet the authored brace on the same idle pose at both transitions.
        clock = .25 + 1.58 * (approach - 1.) - .99 * back_off
        dog = DogActor(position, yaw, 'Walk', clock, head_yaw, head_pitch, walk)
    return dog


def _mark_reaction(t, dog):
    from extra_shots import _mark_head, _mark_round_eyes

    head = _mark_head(dog)
    crease = envelope(t, 11.31, 11.58, 12.45, 12.81)
    wide = envelope(t, 12.46, 12.81, 14.28, 14.96)
    props = list(_mark_round_eyes(head, wide))
    for side in (-1., 1.):
        if crease:
            props.append(beam(head(side * .012, 1.088, -.772), head(side * .032, 1.098, -.741),
                              .011 * crease, '#a06455', 'capsule', alpha=.86 * crease))
        if crease or wide:
            inside = head(side * .017, 1.149 - .016 * crease + .025 * wide, -.752)
            arch = head(side * .041, 1.150 + .022 * wide, -.750 + .004 * wide)
            outside = head(side * .066, 1.146 + .018 * wide, -.738 + .005 * wide)
            width = .012 * max(crease, wide)
            props.extend((beam(inside, arch, width, '#52332d', 'capsule'),
                          beam(arch, outside, width * .84, '#52332d', 'capsule')))
    return head, props


def fired_scene(t, origin, apartment_set, pocket, wake_hand, loaf):
    denis, vlad, artem, cups = desolate_blocking(t, origin, wake_hand)
    look = envelope(t, 11.52, 12.34, 13.76, 14.71)
    lift_arm = envelope(t, 10.86, 11.43, 12.68, 14.45)
    grisha = Actor('grisha', at(origin, 1.52, 0., .81), yaw=-.12,
                   gaze=.82 * look, head_pitch=.04 - .13 * look, ear_flap=.14 * look,
                   arms=(-.045, .13, .31 * lift_arm, .13 + 1.17 * lift_arm))
    tiny, rim = pocket(denis, t)
    tiny = replace(tiny, at=_denis_point(denis, t, -.136, 1.068, -.165))
    rim = replace(rim, at=_denis_point(denis, t, -.136, 1.141, -.191))
    dog = sniffing_mark(t, origin)
    head, expression = _mark_reaction(t, dog)

    if t < 10.56:
        slide = smooth(t, .34, 4.90)
        wide_eye = mix((-1.25, 1.69, 2.63), (-.45, 1.57, 2.94), slide)
        wide_target = mix((-.28, 1.22, -.67), (-.44, .92, .48), slide)
        drink_view = envelope(t, 5.15, 5.89, 6.43, 7.13)
        sniff_view = smooth(t, 8.36, 8.98)
        eye = mix(wide_eye, (-1.56, 1.41, 1.44), drink_view)
        target = mix(wide_target, (-.89, 1.087, .30), drink_view)
        lens = mix(mix(57., 53., slide), 43., drink_view)
        camera = Camera(at(origin, *mix(eye, (-2.78, 1.53, 1.46), sniff_view)),
                        at(origin, *mix(target, (-1.45, 1.12, .23), sniff_view)),
                        fov=mix(lens, 44., sniff_view))
    elif t < 12.46:
        # Stay on the side of the raised paw so the audience sees it reach the hip.
        move = smooth(t, 10.56, 12.42)
        eye = mix((2.86, 1.27, .33), (2.60, 1.26, .32), move)
        camera = Camera(at(origin, *eye), at(origin, 1.75, 1.015, 1.11), fov=mix(52., 49., move))
    else:
        # Mark turns to this camera as he lets go and backs away.
        reaction = smooth(t, 12.46, 13.15)
        eye = mix((.53, 1.33, 1.88), (.85, 1.27, 1.84), reaction)
        target = mix(at(origin, 1.77, 1.02, 1.21), head(.058, 1.086, -.70), .77 * reaction)
        camera = Camera(at(origin, *eye), target, fov=mix(48., 44., reaction), near=.038)
    props = (*fired_set(origin, apartment_set, loaf), *cups, rim, *expression)
    return Frame(camera, (denis, vlad, grisha, artem, tiny), props,
                 world=False, dusk=.57, subtitle=caption(t, FIRED_DIALOGUE), checklist=4, dogs=(dog,))
