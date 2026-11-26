"""Smoke the south entry mesh and registry cuts against the bundled OSM."""
import argparse
import gzip
from pathlib import Path
import xml.etree.ElementTree as ET

import numpy as np
from shapely.geometry import LineString, MultiPoint, Point, Polygon
from shapely.ops import unary_union

from geometry import Mesh
import plaza
import plaza_interior
import plaza_south


VERTEX = np.dtype([("xyz", "<f4", 3), ("uv", "<f4", 2), ("color", "u1", 4)])
ACTOR_RADIUS = .28


def mapped_areas():
    with gzip.open(Path(__file__).with_name("sector.osm.gz"), "rb") as stream:
        osm = ET.parse(stream)
    nodes = {}
    for node in osm.findall("node"):
        x = (float(node.get("lon")) - 30.145) * 55995.
        z = (59.853 - float(node.get("lat"))) * 111410.
        nodes[node.get("id")] = x, z
    keys = ("168301122", "346263472", "346259640")
    return {w.get("id"): Polygon([nodes[nd.get("ref")] for nd in w.findall("nd")]).buffer(0)
            for w in osm.findall("way") if w.get("id") in keys}


def mesh_clear(vertices, passage, low, high):
    """Project the part of every nearby triangle between the sill and lintel."""
    x0, z0, x1, z1 = passage.bounds
    lo, hi = vertices.min(axis=1), vertices.max(axis=1)
    near = ((hi[:, 0] >= x0) & (lo[:, 0] <= x1) & (hi[:, 2] >= z0) & (lo[:, 2] <= z1)
            & (hi[:, 1] >= low) & (lo[:, 1] <= high))
    for face in vertices[near]:
        points = [(float(x), float(z)) for x, y, z in face if low <= y <= high]
        for a, b in zip(face, np.roll(face, -1, axis=0)):
            for height in (low, high):
                if min(a[1], b[1]) < height < max(a[1], b[1]):
                    t = (height - a[1]) / (b[1] - a[1])
                    p = a + (b - a) * t
                    points.append((float(p[0]), float(p[2])))
        if points and passage.intersects(MultiPoint(points).convex_hull):
            return False
    return True


def check(*, integrated=False):
    areas = mapped_areas()
    footprint = areas["168301122"]
    scenery, blockers = Mesh(tiled=False), []

    def block(shape, height=None):
        if height is None:
            blockers.append(shape)

    plaza.south_front(scenery, footprint, block, open_entry=True, open_drums=True)
    cuts = plaza_south.drum_portals()
    decks, lintels = plaza.entry_surfaces(open_drums=True)
    if integrated:
        interior = plaza_interior.build(scenery, footprint, ground_portals=cuts,
                                        ground_mouths=plaza_south.drum_mouths(cuts))
        shell, *holes = interior["region"]
        public_floor = Polygon(shell, holes)
        for wall, low, high in interior["walls"]:
            if low < plaza.ENTRY_HEAD - .005 and high > .085:
                blockers.append(Polygon(wall[0], wall[1:]))
    else:
        # Run on a standalone feature branch before the interior owner wires
        # the real deck and wall generation. --integrated checks both meshes.
        public_floor = plaza_interior._layouts(footprint)[0].union(unary_union(list(cuts.values())))
    vertices = np.frombuffer(scenery.parts[(0, 0)], VERTEX)["xyz"].reshape(-1, 3, 3)
    assert np.isfinite(vertices).all()
    solid = unary_union([plaza.collision_footprint(footprint).difference(public_floor), *blockers])

    for portal_id, route in plaza_south.PORTAL_ROUTES.items():
        cut = cuts[portal_id] if portal_id in cuts else plaza_interior.PORTAL
        width = round(cut.bounds[2] - cut.bounds[0], 2)
        assert width == (1.8 if portal_id in cuts else 3.6)
        assert public_floor.covers(Point(route[-1])), portal_id
        assert cut.covers(Point(route[1])), portal_id
        for direction, waypoints in (("in", route), ("out", route[::-1])):
            axis = LineString(waypoints)
            body = axis.buffer(ACTOR_RADIUS, cap_style="flat")
            assert not body.intersects(solid), (portal_id, direction, "collision")
            assert mesh_clear(vertices, body, .085, plaza.ENTRY_HEAD - .005), (portal_id, direction, "mesh")
            assert {h for rings, h in decks if Polygon(rings[0]).intersects(axis)} == {.035, .07}
            assert {y for rings, y, _ in lintels if Polygon(rings[0]).intersects(axis)} == {2.58}
            print(portal_id, direction, width, "m", waypoints)

    for x in plaza_south.DRUM_CENTERS:
        legacy = plaza_south.drum_collision(x, plaza.ENTRY_Z + .48, False)
        assert legacy.covers(Point(x, plaza.ENTRY_Z))

    drain = Mesh(tiled=False)
    plaza_south.drainage(drain, [(None, poly, key) for key, poly in areas.items()])
    raw = np.frombuffer(drain.parts[(0, 0)], VERTEX)["xyz"]
    assert np.isfinite(raw).all()
    assert 22.2 < np.ptp(raw[:, 0]) < 22.7
    assert np.allclose(raw[:, 1], plaza_south.APRON_Y)
    print("South routes, registry cuts and drain passed", "(integrated)" if integrated else "(exterior mesh)")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--integrated", action="store_true", help="include the interior generated through registry hooks")
    check(integrated=parser.parse_args().integrated)
