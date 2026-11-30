"""The two branches of the birthday finale, staged in Denis's apartment."""
from dataclasses import replace
from functools import lru_cache
from math import pi, sin, tau

from cast import npc_hand
from mark_dog import DogActor
from stagekit import Actor, Camera, Frame, Prop, facing, local, mix, progress, smooth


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
                 world=False, dusk=.37, subtitle=caption(t, DIRECTOR_DIALOGUE), checklist=5, dogs=(dog,))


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


def desolate_blocking(t, origin, wake_hand):
    sniff = envelope(t, 8.76, 9.23, 9.62, 10.24)
    inhale = (.77 + .23 * sin(17.5 * t)) * sniff
    drink = envelope(t, 5.46, 6.02, 6.32, 6.78)
    denis_at = at(origin, -.91 + .04 * sniff, .053, .14 + .09 * sniff)
    denis_yaw = mix(2.83, 1.44, sniff)
    denis = Actor('denis', denis_at, denis_yaw, motion='sit', drop=.40,
                  arms=(.44, 1.10, .37, .94), lean=.20 * sniff + .10 * inhale,
                  head_pitch=.13 - .23 * drink - .11 * inhale, gaze=.16 * sniff)
    hand = local(denis_at, denis_yaw, mix(.21, .018, drink), mix(.576, 1.161, drink),
                 mix(-.27, -.182, drink))
    steady = (0., 0., 0., 0.)
    denis = replace(denis, hands=(wake_hand(denis, hand, .97), steady))

    vlad_at = at(origin, .055 - .075 * sniff, .050, .08 - .080 * sniff)
    second_drink = envelope(t, 8.04, 8.45, 8.68, 8.94)
    toast = envelope(t, 6.40, 6.82, 8.02, 8.38)
    vlad = Actor('vlad', vlad_at, mix(-2.27, -1.48, sniff), motion='crouch', drop=.36,
                 arms=mix(mix((.48, .91, .53, 1.22), (.48, .91, 1.04, 2.47), toast),
                          (.42, .96, 1.54, 3.65), second_drink),
                 head_pitch=.13 - .19 * second_drink - .11 * inhale, gaze=.14 * sniff,
                 lean=.20 * sniff + .09 * inhale, spread=1.11 * second_drink)
    vlad_hand = npc_hand(vlad, t, right=True)
    cups = (*glass(at(hand, 0., .022), (0., 1., -.40 * drink)),
            *glass(at(vlad_hand, 0., .021), (.28 * second_drink, 1., -.24 * second_drink)))
    return denis, vlad, cups


def sniffing_mark(t, origin):
    approach = smooth(t, 8.72, 10.94)
    back_off = smooth(t, 12.87, 14.12)
    sniff = envelope(t, 10.86, 11.19, 12.66, 13.02)
    nose = .07 * (1. - sin(t * 19.0)) * sniff
    position = at(origin, 1.80 + .67 * (1. - approach) + .21 * back_off, 0.,
                  2.01 + .70 * (1. - approach) + .42 * back_off - nose)
    spot = at(origin, 1.79, .85, 1.11)
    moving = 1. - approach + back_off
    yaw = facing(position, spot) - 1.52 * smooth(t, 13.06, 14.15)
    return DogActor(position, yaw, 'Walk', clock=2.22 * approach + 1.37 * back_off,
                    head_yaw=.084 * sniff * sin(t * 16.0), head_pitch=.07 + .06 * sniff * sin(t * 19.0),
                    blend=min(1., .72 * moving))


def fired_scene(t, origin, apartment_set, pocket, wake_hand, loaf):
    denis, vlad, cups = desolate_blocking(t, origin, wake_hand)
    grisha = Actor('grisha', at(origin, 1.79, 0., 1.00), yaw=-.04,
                   gaze=-.48 * envelope(t, 11.17, 11.76, 13.44, 14.65), head_pitch=.04)
    artem = Actor('artem', at(origin, -2.13, .02, -1.47), yaw=pi - .22,
                  motion='crouch', drop=.26, head_pitch=.19)
    tiny, rim = pocket(denis, t)
    dog = sniffing_mark(t, origin)

    inspect = envelope(t, 9.65, 11.14, 13.29, 14.90)
    slide = smooth(t, .34, 4.90)
    wide_eye = (mix(-1.25, -.45, slide), mix(1.69, 1.52, slide), mix(2.63, 3.18, slide))
    wide_target = (mix(-.28, -.44, slide), mix(1.22, .91, slide), mix(-.67, .60, slide))
    eye = at(origin, *mix(wide_eye, (3.49, 1.16, 2.73), inspect))
    target = at(origin, *mix(wide_target, (1.79, .99, 1.49), inspect))
    camera = Camera(eye, target, fov=mix(mix(57., 53., slide), 47., inspect))
    return Frame(camera, (denis, vlad, grisha, artem, tiny), (*fired_set(origin, apartment_set, loaf), *cups, rim),
                 world=False, dusk=.57, subtitle=caption(t, FIRED_DIALOGUE), checklist=5, dogs=(dog,))
