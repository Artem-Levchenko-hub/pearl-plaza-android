"""Low stone landing at the south end of Matisov Canal.

© OpenStreetMap contributors (ODbL). The pier is a 22.70 m line. Its
4.38–4.57 m dry apron uses the common nodes of the footway and water:
https://www.openstreetmap.org/way/1002818275
https://www.openstreetmap.org/way/1002818274
https://www.openstreetmap.org/way/72064245

SashaNZ's November 2022 view down the stairs shows a broad level landing
in staggered ash-grey rectangular slabs, with an open, straight water edge:
https://pikabu.ru/story/matisov_kanal_sanktpeterburg_9627890
https://cs12.pikabu.ru/post_img/big/2022/11/08/11/166793054019577593.jpg
Viktoriya Kirillova's 2016 view from the edge shows its stone coping:
https://commons.wikimedia.org/wiki/File:Вид_на_Матисов_канал.jpg

Only the four footprint corners are surveyed. The existing central stair
sets the deck level. Joint spacing and wetted colour are visual estimates.
Geometry and UVs are original; the photos serve as visual references.
"""
import math

from shapely.geometry import Polygon


# Same projection as bake.local. Keep the original precision at the join
# with the canal polygon; rounding the corner metres creates tiny cracks.
def _project(lon, lat):
    return (lon - 30.145) * 55995., (59.853 - lat) * 111410.


FRONT_WEST = _project(30.1439281, 59.8498952)  # node 9254756229
FRONT_EAST = _project(30.1443335, 59.8498954)  # node 6580383035
BACK_EAST = _project(30.1443336, 59.8498544)   # node 9254756235
BACK_WEST = _project(30.1439281, 59.8498559)   # node 6580383027
LANDING = Polygon((FRONT_WEST, FRONT_EAST, BACK_EAST, BACK_WEST))
DECK = -3.65


def landing_factor(x, z, centre):
    """Widen the bottom of the existing relief only at the pier and its toes.

    The centre of the fifteen-step flight keeps its original profile. On
    each flank the grass blends back into the original sloping bank.
    GroundRelief.java evaluates this same expression for feet and tyres.
    """
    if not (340. < z < 358.1):
        return centre
    blend = min(1., (z - 340.) / 5.8, (358.1 - z) / 7.3)
    apron = max(0., min(1., (x + 72.418) / 12.38, (-25.747 - x) / 11.55))
    return centre + (apron - centre) * blend


def _mix(a, b, t):
    return a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t


def build(m, obstacles):
    """Replace the matching terrain cutout. Call on an absolute-height mesh.

    The water collision and the terrain below the feet already meet exactly
    on the surveyed pier edge. Crossing the landing adds no new obstacle.
    """
    if m.drape is not None:
        raise ValueError("Build the Matisov landing after resetting m.drape")

    def top(u, v):
        x, z = _mix(_mix(FRONT_WEST, FRONT_EAST, u),
                    _mix(BACK_WEST, BACK_EAST, u), v)
        return x, DECK, z

    # A narrow coping course fronts five deeper paving courses. The shader
    # provides a millimetre-scale joint and stone grain within each block.
    courses = (0., .11, .285, .465, .64, .82, 1.)
    tones = ((183, 181, 175), (174, 174, 170), (181, 179, 174),
             (169, 169, 166), (177, 176, 171))
    for row, (near, far) in enumerate(zip(courses, courses[1:])):
        count = 16 if row == 0 else 18
        offset = (0., .44, .13, .61, .22, .74)[row]
        for i in range(count + 1):
            left = max(0., (i - offset) / count)
            right = min(1., (i + 1 - offset) / count)
            if right <= left:
                continue
            u0, u1 = left * count - i + offset, right * count - i + offset
            m.quad(top(left, far), top(right, far), top(right, near), top(left, near),
                   tones[(3 * i + row + i // 5) % len(tones)], 24,
                   ((u0, .94), (u1, .94), (u1, .055), (u0, .055)))

    # Three exposed vertical edges follow the same U-shaped water boundary.
    # The fourth edge joins the stair approach at grade.
    for a, b in ((BACK_WEST, FRONT_WEST), (FRONT_WEST, FRONT_EAST),
                 (FRONT_EAST, BACK_EAST)):
        length = math.dist(a, b)
        blocks = max(1, round(length / 1.42))
        for lo, hi, color in ((-3.93, -3.79, (105, 112, 105)),
                              (-3.79, DECK, (152, 153, 147))):
            m.quad((b[0], lo, b[1]), (a[0], lo, a[1]),
                   (a[0], hi, a[1]), (b[0], hi, b[1]),
                   color, 23, ((blocks, .12), (0., .12), (0., .78), (blocks, .78)))
