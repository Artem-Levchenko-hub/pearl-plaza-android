"""Photograph-referenced south entrance on Admiral Tributsa 7 (OSM r2954300)."""
from PIL import Image, ImageDraw, ImageFont
from shapely.geometry import box


DOOR_X = 6.22  # 2GIS entrance arrow, projected onto the mapped south wall
SIGN_CELL = (1028, 994, 1300, 1022)
DOOR_CELL = (1310, 994, 1338, 1022)
HOURS_CELL = (1344, 994, 1372, 1022)


def paint_signs(atlas):
    # This band sits below the last Katernikov sign. Draw original lettering
    # and decals using the photographs as references for colours and layout.
    panel = Image.new('RGB', (272, 28), (104, 89, 82))
    draw = ImageDraw.Draw(panel)
    font = ImageFont.truetype('DejaVuSerif-Bold.ttf', 23)
    red = 'Красное'
    white = '&Белое'
    total = draw.textlength(red + white, font=font)
    left = (panel.width - total) / 2
    split = left + draw.textlength(red, font=font)
    draw.text((left + 1, 16), red + white, anchor='lm', font=font,
              fill=(69, 37, 34), stroke_width=2, stroke_fill=(69, 37, 34))
    draw.text((left, 14), red, anchor='lm', font=font,
              fill=(181, 29, 44), stroke_width=1, stroke_fill=(248, 237, 225))
    draw.text((split, 14), white, anchor='lm', font=font,
              fill=(249, 241, 229), stroke_width=1, stroke_fill=(180, 40, 53))
    atlas.paste(panel, SIGN_CELL[:2])
    for cell, label, size in ((DOOR_CELL, 'К&Б', 9), (HOURS_CELL, '9–22', 8)):
        decal = Image.new('RGB', (28, 28), (48, 57, 59))
        draw = ImageDraw.Draw(decal)
        draw.rounded_rectangle((1, 1, 26, 26), radius=5, fill=(172, 35, 45))
        draw.ellipse((4, 4, 23, 23), fill=(239, 230, 215))
        draw.text((14, 14), label, anchor='mm', font=ImageFont.truetype('DejaVuSerif-Bold.ttf', size),
                  fill=(151, 25, 37))
        atlas.paste(decal, cell[:2])


def build(mesh, footprint, block):
    points = list(footprint.exterior.coords)
    edge = next(((a, b) for a, b in zip(points, points[1:])
                 if min(a[0], b[0]) < DOOR_X < max(a[0], b[0]) and min(a[1], b[1]) > 196), None)
    if edge is None:
        return
    a, b = edge

    def plane(x):
        return a[1] + (b[1] - a[1]) * (x - a[0]) / (b[0] - a[0])

    def face(left, low, right, high, depth, color, material=0, uv=None):
        left += DOOR_X
        right += DOOR_X
        mesh.quad((left, low, plane(left) + depth), (right, low, plane(right) + depth),
                  (right, high, plane(right) + depth), (left, high, plane(left) + depth),
                  color, material, uv)

    def decal(left, low, right, high, depth, cell):
        x0, y0, x1, y1 = cell
        u0, u1 = (x0 + .5) / 2048, (x1 - .5) / 2048
        v0, v1 = (y0 + .5) / 1024, (y1 - .5) / 1024
        face(left, low, right, high, depth, (255, 255, 255), 29, ((u0, v1), (u1, v1), (u1, v0), (u0, v0)))

    # Extend the photographed dark plinth and brown belt across this facade.
    # The window bays above follow the visible window and cladding proportions.
    left, right = sorted((a[0] - DOOR_X, b[0] - DOOR_X))
    face(left, .02, right, 3.13, .012, (54, 53, 52))
    face(left, 2.97, right, 4.00, .082, (105, 90, 83))
    face(left, 3.97, right, 4.035, .108, (160, 156, 147))
    face(left, 4.03, right, 7.04, .018, (196, 190, 176))
    pane_uv = ((3.012, 0.), (3.986, 0.), (3.986, 1.), (3.012, 1.))
    for offset in (-6.76, -5.53, -3.38, -2.12, -.86, .40, 1.66, 3.68, 4.91, 6.14):
        face(offset, 4.08, offset + 1.19, 6.91, .029, (57, 64, 68))
        face(offset + .047, 4.132, offset + 1.142, 6.857, .036, (255, 255, 255), 39, pane_uv)
        face(offset + .038, 5.03, offset + 1.151, 5.08, .044, (69, 77, 81))
    for seam in (-4.36, -1.08, 2.89, 7.12):
        face(seam, 4.037, seam + .010, 7.036, .023, (153, 147, 136))

    face(-4.35, .02, 2.70, 3.13, .025, (49, 54, 54))
    face(-4.37, 2.96, 2.72, 4.00, .094, (105, 90, 83))
    face(-4.37, 3.97, 2.72, 4.03, .106, (160, 156, 147))
    for seam in (-4.34, -3.16, -1.99, 1.14, 2.32):
        face(seam, 2.97, seam + .010, 3.97, .100, (69, 61, 57))
    decal(-2.20, 3.17, 1.57, 3.74, .108, SIGN_CELL)

    # Left display bay and original mullions. The house's existing upper
    # elevation remains the visual context of this commercial ground floor.
    face(-4.13, .16, -1.39, .48, .054, (88, 81, 72))
    face(-4.16, .46, -1.35, 2.63, .060, (53, 55, 55))
    for left, right in ((-4.11, -3.30), (-3.26, -2.47), (-2.43, -1.44)):
        face(left, .51, right, 2.54, .072, (255, 255, 255), 39, pane_uv)
        face(left, 1.88, right, 1.92, .082, (46, 51, 51))
    face(-1.36, .09, -1.18, 2.96, .079, (100, 87, 77))
    face(1.34, .09, 1.50, 2.96, .079, (100, 87, 77))

    face(-.70, .10, .70, 2.31, .061, (226, 228, 217))
    face(-.605, .11, .605, 2.216, .073, (48, 57, 59))
    face(-.488, 1.00, .490, 2.08, .086, (255, 255, 255), 39,
         ((8.01, 0.), (8.98, 0.), (8.98, 1.), (8.01, 1.)))
    face(-.43, 1.01, -.400, 1.23, .106, (145, 148, 139))
    face(.58, .20, .597, 2.12, .103, (37, 42, 42))
    decal(-.21, .29, .34, .84, .091, DOOR_CELL)
    decal(-1.065, 1.41, -.732, 1.744, .065, HOURS_CELL)
    face(-.58, 2.45, -.40, 2.55, .082, (172, 165, 144))
    face(.06, 2.51, .18, 2.60, .084, (166, 74, 60))
    face(1.59, 1.97, 2.44, 2.49, .114, (164, 162, 149))
    face(1.67, 2.04, 2.36, 2.42, .126, (90, 94, 91))
    for index in range(9):
        low = 2.063 + index * .039
        face(1.67, low, 2.36, low + .006, .132, (157, 156, 144))

    z = plane(DOOR_X)
    landing = box(DOOR_X - 4.35, z + .006, DOOR_X + 1.59, z + 1.03)
    mesh.slab(landing, .105, (162, 155, 140))
    mesh.walls(landing, .006, .104, (116, 109, 97))
    block(landing, .105)
