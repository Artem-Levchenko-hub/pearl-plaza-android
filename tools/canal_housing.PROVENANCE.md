# Canal block facades

The source is Viktoriya Kirillova's own photograph, taken 28 August 2016,
**[Вид на Матисов канал](https://commons.wikimedia.org/wiki/File:Вид_на_Матисов_канал.jpg)**,
licensed **[CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/)**.
`canal-elevations.jpg` is a perspective-rectified, resized derivative. It is not a
new generated facade. Recreate it with:

```powershell
python tools/canal_housing.py path/to/original/Вид_на_Матисов_канал.jpg
```

OSM relation tags and the photograph's view north from Pearl Plaza identify:

| Bank | Relation | Address | Low canal-side member |
|---|---|---|---|
| West, near | r4045391 | Адмирала Черокова, 18 к3 | 1558871066 |
| West, far | r4045390 | Адмирала Черокова, 18 к2 | 1558871067 |
| East, near | r2954300 | Адмирала Трибуца, 7 | 1558871068 |
| East, far | r2954299 | Адмирала Трибуца, 5 | 1558871069 |

This address assignment follows the map and camera direction; the photographer
does not label individual addresses. The low front elevation visibly contains
six residential window rows above a commercial ground floor. Its height uses
seven 3.05 m storeys plus a 0.6 m roof allowance. The separate outer members
retain the relation's mapped nineteen-storey height.

The 512 x 512 source swatch has four 128-pixel rows in the order above. Within
each row the 256-pixel left cell is a south/front fragment, and the right cell is
a canal-facing fragment. Exact source quadrilaterals are the `end` and `side`
entries in `FACADES`, in image coordinates reduced to width 1948. Far buildings
are partly hidden: their crops are visible facade fragments rather than a
complete photographic survey of every bay. No facade crop is borrowed from a
different address.

Only the matched canal and south faces use the registered photo cells. The
unphotographed rear, courtyard and outer walls use a regularized window family:
cream cladding, brown plinths and bronze floor belts, grey roof caps, dark frames
and full-height glazed loggias. Their window layout is an interpretation of the
visible architectural family, not a claim of exact copying of unseen walls.

`uSign` keeps its existing 1024 x 1024 size. The original sign and lower shop
regions are unchanged; the eight cells occupy only its top-right quarter.
Material 35 samples those explicit atlas UVs. Material 36 is the conservative
unphotographed wall family. Material 34 belongs to the other house-facade work.
