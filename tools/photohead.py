"""Build the continuous head, ears, beard and neck in registered portrait space."""
import math
import numpy as np


# Orthographic contours digitised in the supplied 2048-wide portrait sheet.
# The side portrait faces camera left. Width excludes the separately sculpted ear.
# y, frontal half-width, frontmost profile x, rearmost skull/neck x
CONTOURS = np.array([
    (192, 1, 1044, 1046), (197, 45, 1012, 1090), (209, 99, 966, 1142),
    (225, 150, 923, 1183), (250, 198, 874, 1223), (285, 233, 837, 1271),
    (312, 251, 818, 1294), (340, 262, 815, 1311), (369, 270, 809, 1327),
    (397, 276, 795, 1341), (432, 279, 779, 1353), (473, 278, 766, 1365),
    (507, 275, 751, 1371), (526, 274, 749, 1373), (548, 273, 743, 1373),
    (558, 272, 746, 1374), (578, 271, 751, 1374), (595, 270, 741, 1374),
    (625, 268, 718, 1372), (650, 266, 696, 1367), (669, 265, 677, 1362),
    (685, 263, 673, 1356), (696, 263, 676, 1352), (705, 262, 683, 1350),
    (714, 262, 695, 1348), (724, 261, 718, 1346), (739, 259, 707, 1341),
    (750, 258, 704, 1338), (763, 258, 708, 1332), (780, 258, 713, 1327),
    (789, 259, 717, 1324), (800, 260, 708, 1320), (810, 259, 706, 1317),
    (825, 257, 706, 1313), (845, 253, 705, 1309), (859, 252, 698, 1306),
    (877, 249, 686, 1300), (900, 242, 677, 1299), (918, 232, 675, 1296),
    (940, 222, 681, 1292), (959, 215, 690, 1288), (978, 215, 708, 1285),
    (990, 215, 727, 1284), (1000, 215, 758, 1284), (1011, 215, 783, 1283),
    (1021, 216, 809, 1282), (1029, 216, 849, 1282), (1041, 215, 876, 1282),
    (1065, 212, 899, 1280), (1095, 208, 916, 1279), (1169, 196, 914, 1277)
], dtype=float)

FACE_PLANE = np.vstack([CONTOURS[CONTOURS[:,0]<=507][:,[0,2]],
    [(532,749),(557,750),(594,762),(635,766),(677,762),(708,754),
     (743,741),(780,735),(818,735),(847,732),(882,725),(915,726),
     (945,748),(970,785),(994,833),(1020,869),(1051,895),
     (1095,916),(1169,914)]])
Y_MIN, Y_MAX = CONTOURS[[0, -1], 0]
STRIP_WIDTH = 1024
GUTTER = 12
VERTEX = np.dtype([('p', '<f4', (3,)), ('uv', '<f4', (2,)), ('c', 'u1', (4,))])


def curve(y, points, values):
    """Monotone cubic interpolation, with horizontal tangents at extrema."""
    y = np.clip(y, points[0], points[-1])
    slopes = np.diff(values) / np.diff(points)
    tangent = np.zeros_like(values)
    tangent[0], tangent[-1] = slopes[0], slopes[-1]
    monotone = slopes[1:] * slopes[:-1] > 0
    tangent[1:-1][monotone] = 2 / (1/slopes[1:][monotone] + 1/slopes[:-1][monotone])
    i = np.clip(np.searchsorted(points, y, side='right') - 1, 0, len(points)-2)
    span = points[i+1] - points[i]
    t = (y - points[i]) / span
    return ((1+2*t)*(1-t)**2*values[i] + t*(1-t)**2*span*tangent[i] +
            t*t*(3-2*t)*values[i+1] - t*t*(1-t)*span*tangent[i+1])


def surface(y, angle):
    """Return horizontal front and profile positions in the sheet's pixel units."""
    y = np.asarray(y)
    sin, cos = np.sin(angle), np.cos(angle)
    w, front, back = [curve(y, CONTOURS[:, 0], col) for col in CONTOURS[:, 1:].T]
    x = w*sin
    plane = curve(y,*FACE_PLANE.T)
    # The cheek and orbital planes sit behind the nose and forward of the ears.
    mid = (plane + back)*.5
    face = np.maximum(cos, 0)
    z = np.where(cos >= 0, mid - face**.80*(mid-plane),
                 mid + np.maximum(-cos, 0)*(back-mid))

    def bump(cx, cy, wx, wy):
        return np.exp(-((x-cx)/wx)**2-((y-cy)/wy)**2)

    # Keep each changing profile feature local to its anatomical width. Applying a
    # nose or lip profile to a whole horizontal ring leaves ridges across the cheek.
    feature_width = np.interp(y,[507,548,580,650,682,705,723,740,780,818,845,889,960,1010,1060],
                                [75,57,33,32,38,26,17,58,82,80,90,139,166,128,98])
    relief = (front-plane)*np.exp(-(x/feature_width)**2)
    relief -= 28*(bump(43,696,20,20) + bump(-43,696,20,20))  # alae
    relief += 12*(bump(36,709,10,7) + bump(-36,709,10,7))    # nostrils
    relief -= 6*(bump(-14,744,8,23)+bump(14,744,8,23))       # philtrum
    relief -= 5*(bump(-24,779,21,10)+bump(24,779,21,10))     # Cupid's bow
    relief += 4*bump(0,792,89,4)
    relief -= 16*(bump(-134,676,65,58)+bump(134,676,65,58))
    for eye, cy in [(-98,598), (98,594)]:
        # Inner and outer canthi converge to a pointed almond rather than a ring.
        dx = (x-eye)/51
        arch = np.clip(1-dx*dx, 0, 1)
        lid_y = cy + 1.8*dx*np.sign(eye)
        relief += 16*bump(eye,cy,63,34)
        relief -= 14*bump(eye,cy,44,16)
        relief -= 10*np.exp(-((y-(lid_y-13*arch))/5.0)**2)*arch
        relief -= 6*np.exp(-((y-(lid_y+10*arch))/4.7)**2)*arch
        relief -= 14*bump(eye,cy-43,66,16)
    relief -= 7*(bump(137,863,70,65)+bump(-137,863,70,65))
    z += face**1.6*relief

    # Project the side-view pinna onto the surface as a continuous volume.
    # Positive lateral displacement builds the helix, lobe, antihelix and tragus.
    ey = (y-678)/101
    ez = (z-(1097-15*ey))/(62*(1-.13*np.clip(ey,-1,1)))
    radius = np.sqrt(ez*ez + ey*ey)
    bowl = np.exp(-((ez+.09)/.47)**2-((ey+.03)/.55)**2)
    pinna = 18*np.exp(-(radius/.89)**4) + 26*np.exp(-((radius-.82)/.16)**2)
    pinna -= 13*bowl
    pinna += 11*np.exp(-((ez-.17-.20*ey)/.17)**2-((ey+.14)/.54)**2)
    pinna += 12*np.exp(-((ez+.60)/.23)**2-((ey-.03)/.22)**2)
    pinna += 9*np.exp(-(ez/.62)**2-((ey-.76)/.24)**2)
    x = x + np.sign(sin)*np.abs(sin)**3*pinna
    return x, z


def append_head(mesh, scale):
    # Finer sampling at the lids and lips. The remaining rings cover hair and neck.
    heights = np.unique(np.r_[np.linspace(Y_MIN,520,32), np.linspace(520,848,83),
                              np.linspace(848,1042,34), np.linspace(1042,Y_MAX,10)])
    segments = 120
    angles = np.linspace(-math.pi,math.pi,segments+1)
    y, a = heights[:, None], angles[None, :]
    x, z = surface(y,a)
    points = np.stack([(-x/5.05+1)*scale, np.broadcast_to((1243-(y-143)/4.65)*scale,x.shape),
                       (z-1040)/4.45*scale], axis=-1)
    da = np.roll(points[:,:-1],-1,axis=1) - np.roll(points[:,:-1],1,axis=1)
    da = np.concatenate([da, da[:,:1]],axis=1)
    normal = np.cross(da,-np.gradient(points,heights,axis=0))
    normal /= np.maximum(1e-14,np.linalg.norm(normal, axis=2, keepdims=True))
    grid = np.empty(x.shape,dtype=VERTEX)
    grid['p'] = points
    grid['c'][...,:3] = np.rint((normal+1)*127.5).clip(0,255).astype('u1')
    grid['c'][...,3] = 40
    grid['uv'][...,0] = .5 + (GUTTER+.5+(a+math.pi)/math.tau*(STRIP_WIDTH-2*GUTTER-1))/(2*STRIP_WIDTH)
    grid['uv'][...,1] = np.clip((y-Y_MIN)/(Y_MAX-Y_MIN),0,1)
    faces = np.stack([grid[1:,:-1],grid[1:,1:],grid[:-1,1:],
                      grid[1:,:-1],grid[:-1,1:],grid[:-1,:-1]],axis=2)
    mesh.parts[(0,0)].extend(faces.tobytes())
    for row, ny in [(0,1),(-1,-1)]:
        cap=np.stack([grid[row,:-1],grid[row,1:],grid[row,:-1]],axis=1)
        cap[:,2]['p'] = points[row,:-1].mean(axis=0)
        cap['c'][...,:3] = (128,255 if ny>0 else 0,128)
        mesh.parts[(0,0)].extend(cap.tobytes())
