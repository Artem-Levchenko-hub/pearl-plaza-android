"""Export the gameplay steel from tools/art/tide-blades.blend.

Run Blender in background mode with the project open, then pass this script
with --python. The grips and moving chain links are built by TideBladeMesh.
"""

from pathlib import Path

import bpy


MATERIALS = ("Blackened spine", "Satin steel", "Honed edge", "Fuller", "Bronze collar")


def export():
    source = bpy.data.objects["Tide blade steel"]
    mesh = source.data
    materials = [MATERIALS.index(material.name) for material in mesh.materials]
    mesh.calc_loop_triangles()
    coordinates = [tuple(vertex.co) for vertex in mesh.vertices]
    if len(mesh.loop_triangles) > 190 or not coordinates:
        raise ValueError("Keep the steel within the mobile triangle budget")
    if round(max(point[1] for point in coordinates), 3) != .590:
        raise ValueError("The tip must remain at the 0.590 m attack endpoint")

    points = ["            {" + ", ".join(f"{coordinate:.6f}f" for coordinate in point) + "},"
              for point in coordinates]
    faces = ["            {" + ", ".join(str(value) for value in (*triangle.vertices,
              materials[triangle.material_index])) + "}," for triangle in mesh.loop_triangles]
    package = Path(__file__).resolve().parents[1] / "app/src/main/java/ru/pearl/walk"
    text = [
        "package ru.pearl.walk;",
        "",
        "/** Steel exported from tools/art/tide-blades.blend by tools/export_tide_blade.py. */",
        "final class TideBladeGeometry {",
        "    private TideBladeGeometry() {}",
        "",
        "    static final float[][] POINTS = {", *points, "    };",
        "",
        "    // Three vertex indices and the material index.",
        "    static final int[][] FACES = {", *faces, "    };",
        "}", "",
    ]
    (package / "TideBladeGeometry.java").write_text("\n".join(text), encoding="utf-8")
    print(f"Exported {len(points)} vertices and {len(faces)} triangles from {bpy.data.filepath}")


if __name__ == "__main__":
    export()
