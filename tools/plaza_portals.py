"""Ground-floor Pearl Plaza portals in the bake's OSM coordinate system.

The visitor plan (https://pearlplaza.ru/scheme/) and OSM locate four entrance
groups. The two south drums are visible in facade photos. Their axis centres
and the clear dimensions are estimates. S_MAIN keeps the existing model opening.
"""

from dataclasses import dataclass
import math

from shapely.geometry import LineString, Point, Polygon


@dataclass(frozen=True)
class Portal:
    id: str
    group: str
    kind: str
    osm_node: int | None
    axis: tuple[tuple[float, float], tuple[float, float], tuple[float, float]]
    width: float
    height: float
    lateral_offset: float = 0.

    @property
    def outside(self):
        return self.axis[0]

    @property
    def anchor(self):
        return self.axis[1]

    @property
    def inside(self):
        return self.axis[2]

    def throat(self, outside=.60, inside=.65):
        """A local opening centred at the facade, across the inner route leg."""
        x, z = self.anchor
        dx, dz = self.inside[0] - x, self.inside[1] - z
        length = math.hypot(dx, dz)
        dx, dz = dx / length, dz / length
        left = self.lateral_offset - self.width * .5
        right = self.lateral_offset + self.width * .5
        return Polygon([
            (x + along * dx - across * dz, z + along * dz + across * dx)
            for along, across in ((-outside, left), (-outside, right),
                                  (inside, right), (inside, left))
        ])


PORTALS = (
    Portal('S_MAIN', 'S_MAIN', 'sliding', 2445335527,
           ((-48.157, 463.269), (-48.089, 456.770), (-48.089, 450.770)),
           3.60, 2.58, -.011),
    Portal('S_EAST', 'S_EAST', 'revolving', 2525414446,
           ((38.991, 471.563), (37.237, 465.304), (34.808, 459.818)),
           1.60, 2.70),
    Portal('N_MAIN', 'N_MAIN', 'sliding', 2502554983,
           ((-48.035, 372.305), (-48.094, 378.805), (-48.094, 384.805)),
           3.60, 2.76),
    Portal('N_WEST', 'N_WEST', 'sliding', 8198894263,
           ((-130.795, 368.218), (-130.541, 372.210), (-127.946, 377.619)),
           2.40, 2.76),
    Portal('S_MAIN_DRUM_W', 'S_MAIN', 'revolving', None,
           ((-51.889, 459.75), (-51.889, 456.75), (-51.889, 450.75)),
           1.65, 2.68),
    Portal('S_MAIN_DRUM_E', 'S_MAIN', 'revolving', None,
           ((-44.289, 459.79), (-44.289, 456.79), (-44.289, 450.79)),
           1.65, 2.68),
)
BY_ID = {portal.id: portal for portal in PORTALS}
_THROATS = tuple((portal, portal.throat()) for portal in PORTALS)


def wall_gaps(start, end):
    """Return opening intervals (start fraction, end fraction, portal) on one mall wall.

    Fractions preserve the input segment direction, including along subdivided
    walls and on both sides of an OSM vertex.
    """
    if start == end:
        return []
    segment = LineString([start, end])
    gaps = []
    for portal, throat in _THROATS:
        gap = segment.intersection(throat)
        if gap.geom_type != 'LineString' or gap.length < 1.e-6:
            continue
        a = segment.project(Point(gap.coords[0]), normalized=True)
        b = segment.project(Point(gap.coords[-1]), normalized=True)
        gaps.append((min(a, b), max(a, b), portal))
    return sorted(gaps, key=lambda gap: gap[0])


def metadata():
    """Serialize the same thresholds used by the bake to interior.portals."""
    return [{
        'id': portal.id,
        'group': portal.group,
        'kind': portal.kind,
        'osm_node': portal.osm_node,
        'position_basis': 'osm' if portal.osm_node is not None else 'photo_estimate',
        'dimension_basis': 'existing_model' if portal.id == 'S_MAIN' else 'estimate',
        'floor': 'F1',
        'y': 0.,
        'axis': portal.axis,
        'width': portal.width,
        'height': portal.height,
    } for portal in PORTALS]
