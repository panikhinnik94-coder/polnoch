"""The enemies of «Протокол «Полночь»» as models and textures (stage 8). The art guide is docs/ART.md: every design here
follows it — a silhouette of its own, a palette of its own, one glowing feature.

Each ``build_<body>()`` returns a packed ``entitylib.Model``; ``entitylib.paint`` gives its texture and glow sheet.
Proportions are pixels (16 to a block), y up from the ground; the entity looks to -z, its right side is -x.
"""

from __future__ import annotations

from dataclasses import dataclass

from entitylib import Face, Model, hash2, mix, pack, rgba, shade

# --- Painting helpers ------------------------------------------------------------------------------------------------


def fill(color):
    return lambda f: f.fill(color)


def chain(*painters):
    def p(f: Face):
        for painter in painters:
            if painter is not None:
                painter(f)
    return p


def cloth(base, light=None, dark=None, seed: int = 1, every: int = 9, hem=None, top=None, bottom=None):
    """Cloth or skin: the base colour worn unevenly — blotches of the darker colour two pixels across, a few lighter
    pixels (fewer, the larger ``every``); a hem row at the bottom of the side faces."""
    def p(f: Face):
        if f.name == "top" and top is not None:
            f.fill(top)
        elif f.name == "bottom" and bottom is not None:
            f.fill(bottom)
        else:
            f.fill(base)
            if dark is not None:
                for y in range(f.h):
                    for x in range(f.w):
                        if hash2((f.x0 + x) // 2, (f.y0 + y) // 2, seed) % 8 < 2:
                            f.px(x, y, mix(base, dark, 2, 3))
            if light is not None:
                f.speckle(light, None, seed + 7, every + 6)
            if hem is not None and f.name not in ("top", "bottom"):
                f.row(f.h - 1, hem)
    return p


def sides(painter):
    """Only the four sides of a cube."""
    return lambda f: painter(f) if f.name not in ("top", "bottom") else None


def only(names, painter):
    return lambda f: painter(f) if f.name in names else None


def band(y0: int, y1: int, color, faces=("front", "back", "left", "right")):
    """A band round the sides (a belt, a cuff), rows y0 <= y < y1."""
    return lambda f: f.rect(0, y0, f.w, y1, color) if f.name in faces else None


def dots(points, color):
    return lambda f: [f.px(x, y, color) for x, y in points]


def worn_bottom(color, seed: int, rows: int = 2, every: int = 3):
    """Dirt and wear along the bottom rows of the side faces (hems, boots)."""
    def p(f: Face):
        if f.name in ("top", "bottom"):
            return
        for y in range(max(0, f.h - rows), f.h):
            for x in range(f.w):
                if hash2(f.x0 + x, f.y0 + y, seed) % every == 0:
                    f.px(x, y, color)
    return p


def outline_sides(color):
    """A darker one-pixel edge down both sides of the side faces (reads as the cube's silhouette edge)."""
    def p(f: Face):
        if f.name in ("front", "back", "left", "right"):
            f.col(0, mix(f.get(0, f.h // 2), color, 1, 2))
            f.col(f.w - 1, mix(f.get(f.w - 1, f.h // 2), color, 1, 2))
    return p


# --- Humanoid skeleton -------------------------------------------------------------------------------------------------

@dataclass
class Build:
    """Proportions of a humanoid (pixels). The skeleton is the same for every humanoid enemy, so one set of animations
    moves them all: body (hips) > torso > head; arms with forearms; legs with shins; a coat skirt on the hips."""
    hip: float = 13.0
    thigh: int = 6
    shin: int = 6
    foot: int = 1
    toe: int = 1
    leg_w: int = 3
    leg_d: int = 3
    leg_gap: float = 0.5
    torso_w: int = 8
    torso_h: int = 10
    torso_d: int = 4
    neck: tuple[int, int, int] = (2, 2, 2)
    neck_up: float = 1.5
    head: tuple[int, int, int] = (6, 7, 6)
    head_z: float = 0.0
    arm_w: int = 3
    arm_d: int = 3
    upper: int = 7
    fore: int = 9
    arm_drop: float = 1.0
    coat: tuple[int, int, int] | None = (9, 9, 5)
    coat_z: float = 0.0
    legs: bool = True
    mirror: bool = True


def humanoid(m: Model, b: Build, p: dict) -> dict:
    """The standard skeleton with cubes painted by ``p`` (keys: head, neck, torso, upper, fore, thigh, shin, foot, coat,
    and left_* versions; a missing painter leaves the cube out). Returns the bones."""
    shoulder = b.hip + b.torso_h
    body = m.bone("body", pivot=(0, b.hip, 0))
    torso = m.bone("torso", parent="body", pivot=(0, b.hip, 0))
    torso.cube((-b.torso_w / 2, b.hip, -b.torso_d / 2), (b.torso_w, b.torso_h, b.torso_d), p["torso"], glow=p.get("torso_glow"))
    head = m.bone("head", parent="torso", pivot=(0, shoulder, b.head_z))
    if p.get("neck") is not None:
        nw, nh, nd = b.neck
        head.cube((-nw / 2, shoulder - 0.5, b.head_z - nd / 2), b.neck, p["neck"])
    hw, hh, hd = b.head
    head.cube((-hw / 2, shoulder + b.neck_up, b.head_z - hd / 2), b.head, p["head"], glow=p.get("head_glow"))
    bones = {"body": body, "torso": torso, "head": head}
    right: dict = {}
    ax = b.torso_w / 2 + b.arm_w / 2
    for side, sign in (("right", -1), ("left", 1)):
        arm = m.bone(f"{side}_arm", parent="torso", pivot=(sign * ax, shoulder - b.arm_drop, 0))
        x0 = sign * ax - b.arm_w / 2
        def twin(key: str, sign=sign):
            # The left limb wears the right one's pixels, mirrored, unless it has a painter of its own.
            if sign < 0 or not b.mirror or f"left_{key}" in p:
                return {}
            return {"share": right.get(key), "mirror": True} if right.get(key) is not None else {}

        upper_paint = p.get(f"{side}_upper", p["upper"])
        c = arm.cube((x0, shoulder - b.upper, -b.arm_d / 2), (b.arm_w, b.upper, b.arm_d), upper_paint, **twin("upper"))
        right.setdefault("upper", c)
        fore = m.bone(f"{side}_forearm", parent=f"{side}_arm", pivot=(sign * ax, shoulder - b.upper, 0))
        fore_paint = p.get(f"{side}_fore", p["fore"])
        c = fore.cube((x0, shoulder - b.upper - b.fore, -b.arm_d / 2), (b.arm_w, b.fore, b.arm_d), fore_paint, glow=p.get(f"{side}_fore_glow"),
                      **twin("fore"))
        right.setdefault("fore", c)
        bones[f"{side}_arm"] = arm
        bones[f"{side}_forearm"] = fore
        if b.legs:
            lx = sign * (b.leg_gap + b.leg_w / 2)
            l0 = lx - b.leg_w / 2
            leg = m.bone(f"{side}_leg", parent="body", pivot=(lx, b.hip, 0))
            c = leg.cube((l0, b.hip - b.thigh, -b.leg_d / 2), (b.leg_w, b.thigh, b.leg_d), p.get(f"{side}_thigh", p["thigh"]), **twin("thigh"))
            right.setdefault("thigh", c)
            shin = m.bone(f"{side}_shin", parent=f"{side}_leg", pivot=(lx, b.hip - b.thigh, 0))
            c = shin.cube((l0, b.foot, -b.leg_d / 2), (b.leg_w, b.shin, b.leg_d), p.get(f"{side}_shin", p["shin"]), **twin("shin"))
            right.setdefault("shin", c)
            if b.foot > 0 and p.get("foot") is not None:
                c = shin.cube((l0, 0, -b.leg_d / 2 - b.toe), (b.leg_w, b.foot, b.leg_d + b.toe), p["foot"], **twin("foot"))
                right.setdefault("foot", c)
            bones[f"{side}_leg"] = leg
            bones[f"{side}_shin"] = shin
    if b.coat is not None:
        cw, ch, cd = b.coat
        coat = m.bone("coat", parent="body", pivot=(0, b.hip, 0))
        coat.cube((-cw / 2, b.hip - ch - 0.1, b.coat_z - cd / 2), b.coat, p["coat"])
        bones["coat"] = coat
    return bones


# --- Санитар: the hospital's white, and the four zones' dress -----------------------------------------------------------

ORDERLY_BUILD = Build(hip=13, thigh=6, shin=6, foot=1, toe=1, leg_w=3, leg_d=3, leg_gap=0.5, torso_w=7, torso_h=10, torso_d=4,
                      neck=(2, 3, 2), neck_up=2.0, head=(6, 6, 5), arm_w=2, arm_d=3, upper=8, fore=11, arm_drop=1.0, coat=(9, 9, 5))
"""The orderly is a head taller than he should be: a small head on a long neck, a narrow chest, arms so long the hands
hang below the knees."""

MANNEQUIN = "#aaa59b"
MANNEQUIN_LIGHT = "#b9b4aa"
MANNEQUIN_DARK = "#8a857b"
SOCKET = "#2e2a26"
EYE_WHITE = "#cfe8ff"
DRIED = "#6e3b2e"
DRIED_DARK = "#4a2219"


def mottle(f: Face, a, b, seed: int, cell: int = 2, share: int = 3) -> None:
    """Low, uneven blotches of colour ``b`` over the face (cloth worn unevenly, damp, dirt): ``share`` in 8 cells."""
    for y in range(f.h):
        for x in range(f.w):
            gx, gy = (f.x0 + x) // cell, (f.y0 + y) // cell
            if hash2(gx, gy, seed) % 8 < share:
                f.px(x, y, b)


def smear(points, color, core=None):
    """A stain: the pixels of ``points``; the first third of them in the darker ``core``."""
    def p(f: Face):
        for i, (x, y) in enumerate(points):
            f.px(x, y, core if core is not None and i < max(1, len(points) // 3) else color)
    return p


def porcelain_face(skin=MANNEQUIN, light=MANNEQUIN_LIGHT, dark=MANNEQUIN_DARK, socket=SOCKET, mouth: str = "sewn", crack: bool = True,
                   seam: bool = True):
    """The face of the Institute's mannequins on a 6-wide head: deep sockets with a point of light in each, a hairline crack
    running down from under the cap past the left eye, and where a mouth would be a seam across the whole face, stitched
    shut. Back of the head: the seam of the mould."""
    def p(f: Face):
        f.fill(skin)
        mottle(f, skin, light, 301, 2, 2)
        if f.name == "front":
            f.row(1, dark, 1, 5)
            for x in (1, 4):
                f.px(x, 2, socket)
                f.px(x, 3, dark)
            f.px(0, 3, dark); f.px(5, 3, dark)
            if crack:
                for x, y in ((5, 0), (5, 1), (4, 1), (5, 3), (4, 4)):
                    f.px(x, y, "#5b564d")
            if mouth == "sewn":
                # A seam where the lips were, stitched shut: dark thread across a faint line.
                for x in range(1, 5):
                    f.px(x, 4, "#4a423a" if x % 2 else "#7a7066")
            elif mouth == "x":
                # Sewn shut with thick black thread, the stitches crossing.
                for x in range(0, 6):
                    f.px(x, 4, "#151212" if x % 2 == 0 else "#5a5048")
                for x in (1, 4):
                    f.px(x, 3, "#151212"); f.px(x, 5, "#151212")
            elif mouth == "slack":
                f.rect(1, 4, 5, 6, "#2a1a18")
            f.px(2, 5, dark); f.px(3, 5, dark)
        elif f.name == "back" and seam:
            f.col(f.w // 2, dark, 0, f.h)
        elif f.name in ("left", "right"):
            f.col(0 if f.name == "left" else f.w - 1, dark)
        elif f.name == "bottom":
            f.fill(dark)
    return p


def eyes_glow(points, color):
    return lambda f: [f.px(x, y, color) for x, y in points] if f.name == "front" else None


def hand(skin, dark, rows: int = 3, tips=None):
    """The bottom rows of a forearm: a hand, fingers marked on the front and back; ``tips`` colours the fingertips."""
    def p(f: Face):
        if f.name == "bottom":
            f.fill(tips or dark)
            return
        if f.name == "top":
            return
        f.rect(0, f.h - rows, f.w, f.h, skin)
        if f.name in ("front", "back") and f.w >= 3:
            for x in range(1, f.w, 2):
                f.px(x, f.h - 1, dark)
        if tips is not None:
            f.row(f.h - 1, tips)
    return p


def build_orderly() -> Model:
    """«Санитар» of the hospital: a head taller than a man, a white coat to the shins, arms so long the hands hang below
    the knees; a small porcelain head on a long neck under a surgical cap — two points of cold light in the sockets, a crack,
    a mouth stitched shut. Dried blood on the cuffs and fingertips, a smear down the coat, a handprint on its skirt."""
    coat, coat_light, coat_shade, coat_edge = "#d6d4c9", "#e3e1d7", "#c4c2b7", "#9a988e"
    trousers, trousers_dark, shoes = "#3c444d", "#2f363e", "#1f1f1f"
    m = Model("orderly")

    def torso(f: Face):
        f.fill(coat)
        mottle(f, coat, coat_shade, 311, 2, 2)
        if f.name == "front":
            f.px(2, 0, coat_edge); f.px(4, 0, coat_edge); f.px(3, 0, MANNEQUIN_DARK); f.px(3, 1, coat_edge)
            f.col(3, coat_shade, 2, f.h)
            for y in (3, 5, 8):
                f.px(3, y, "#8a887e")
            f.px(1, 2, "#d9cf9a"); f.px(1, 3, "#b8ad78")  # a name badge with no name on it
            f.rect(4, 3, 6, 5, coat_shade); f.row(3, coat_edge, 4, 6)
            smear([(5, 5), (5, 6), (4, 6), (5, 7), (4, 8), (5, 9)], DRIED, DRIED_DARK)(f)
        elif f.name == "back":
            f.col(3, coat_shade, 3, f.h)
            f.row(6, coat_edge, 1, 6)
        elif f.name in ("left", "right"):
            f.col(1, coat_shade)
        elif f.name == "top":
            f.rect(2, 1, 5, 3, MANNEQUIN_DARK)

    def coat_skirt(f: Face):
        f.fill(coat)
        mottle(f, coat, coat_shade, 312, 2, 2)
        if f.name == "front":
            f.col(4, coat_edge)
            f.px(3, 1, "#8a887e")
            f.rect(1, 2, 3, 4, coat_shade); f.row(2, coat_edge, 1, 3)
            # A handprint where someone held on.
            smear([(6, 3), (7, 3), (6, 4), (7, 4), (8, 3), (6, 2), (7, 1), (8, 2), (5, 5)], DRIED)(f)
        elif f.name == "back":
            f.col(4, coat_edge, 5, f.h)
        elif f.name == "bottom":
            f.fill("#4d4c46")
            return
        elif f.name == "top":
            f.fill(coat_shade)
            return
        f.row(f.h - 1, coat_edge)
        for x in range(f.w):
            if hash2(f.x0 + x, f.y0, 5) % 3 == 0:
                f.px(x, f.h - 2, mix(coat, DRIED, 1, 3))

    def cap(f: Face):
        f.fill(coat_light)
        mottle(f, coat_light, coat_shade, 313, 2, 1)
        if f.name in ("front", "left", "right", "back"):
            f.row(f.h - 1, coat_edge)
        if f.name == "top":
            f.col(f.w // 2, coat_shade); f.row(f.h // 2, coat_shade)

    sleeve = lambda f: (f.fill(coat), mottle(f, coat, coat_shade, 314, 2, 2))  # noqa: E731
    fore = chain(sleeve, band(6, 8, mix(coat, DRIED, 1, 2)), band(7, 8, DRIED), hand(MANNEQUIN, MANNEQUIN_DARK, 3, tips=DRIED_DARK))
    trouser = lambda f: (f.fill(trousers), mottle(f, trousers, trousers_dark, 315, 2, 3))  # noqa: E731
    bones = humanoid(m, ORDERLY_BUILD, {
        "torso": torso, "neck": fill(MANNEQUIN_DARK), "head": porcelain_face(), "head_glow": eyes_glow(((1, 2), (4, 2)), EYE_WHITE),
        "upper": sleeve, "fore": fore, "thigh": trouser, "shin": trouser, "foot": chain(fill(shoes), only(("top",), dots([(1, 1)], "#3a3a3a"))),
        "coat": coat_skirt,
    })
    bones["torso"].rotation = (5, 0, 0)
    bones["head"].rotation = (9, 0, 5)
    bones["head"].cube((-3.5, 29.4, -3), (7, 2, 6), cap, name="cap")
    pack(m)
    return m


def build_orderly_rust() -> Model:
    """The worker of «Ржавчина»: a scorched hard hat, welding goggles glowing amber over the porcelain face, soot to the
    eyes, a canvas jacket, a heavy leather apron burnt through in places; one forearm in a filthy bandage."""
    jacket, jacket_dark = "#6a573a", "#54442d"
    apron, apron_dark, apron_edge = "#4b3424", "#3a281b", "#2c1e14"
    soot, helmet, helmet_dark = "#262120", "#a9502a", "#7e3a1d"
    trousers, boots = "#38332b", "#1c1916"
    burn = "#1a1210"
    m = Model("orderly_rust")
    canvas = lambda f: (f.fill(jacket), mottle(f, jacket, jacket_dark, 321, 2, 3))  # noqa: E731

    def torso(f: Face):
        canvas(f)
        if f.name == "front":
            f.rect(1, 2, 6, f.h, apron)
            mottle(f, apron, apron_dark, 322, 2, 2)
            f.rect(0, 0, 1, 2, jacket); f.rect(6, 0, 7, 2, jacket)
            f.row(2, apron_edge, 1, 6)
            f.px(1, 1, apron_edge); f.px(5, 1, apron_edge)
            for x, y in ((2, 5), (4, 7), (3, 8)):
                f.px(x, y, burn)
            f.px(4, 6, "#7a3a1e")
        elif f.name == "back":
            f.col(1, apron_edge, 0, 4); f.col(5, apron_edge, 0, 4)
            f.row(6, apron_edge)
        elif f.name in ("left", "right"):
            f.row(6, apron_edge)

    def apron_skirt(f: Face):
        if f.name == "front":
            f.fill(apron)
            mottle(f, apron, apron_dark, 323, 2, 3)
            f.row(f.h - 1, apron_edge)
            f.col(0, apron_edge); f.col(f.w - 1, apron_edge)
            for x, y in ((2, 2), (5, 5), (3, 7), (6, 3)):
                f.px(x, y, burn)
                f.px(x + 1, y, "#6a2a14")
        else:
            f.fill(apron_dark)

    def goggles(f: Face):
        f.fill("#242424")
        if f.name == "front":
            f.rect(0, 0, 3, 2, "#3a2a14"); f.rect(4, 0, 7, 2, "#3a2a14")
            f.px(3, 1, "#151515")

    def hat(f: Face):
        f.fill(helmet)
        mottle(f, helmet, helmet_dark, 324, 2, 3)
        if f.name in ("front", "left", "right", "back"):
            f.row(f.h - 1, helmet_dark)
            for x in range(f.w):
                if hash2(f.x0 + x, f.y0, 35) % 2 == 0:
                    f.px(x, 0, soot)

    def face(f: Face):
        porcelain_face(mouth="sewn", crack=False)(f)
        if f.name == "front":
            for x in range(6):
                f.px(x, 3, soot if x % 2 == 0 else "#4a403a")
            f.rect(0, 1, 6, 3, soot)

    bandage = chain(canvas, lambda f: (f.rect(0, 2, f.w, 8, "#bdb39a"), f.row(3, "#9a8f75"), f.row(6, "#9a8f75"),
                                      f.px(0, 5, "#6a4030") if f.name in ("front", "back") else None) if f.name not in ("top", "bottom") else None,
                    hand("#3a2e24", "#241b14"))
    bones = humanoid(m, ORDERLY_BUILD, {
        "torso": torso, "neck": fill(MANNEQUIN_DARK), "head": face,
        "upper": canvas, "fore": chain(canvas, band(7, 8, jacket_dark), hand("#3a2e24", "#241b14")), "left_fore": bandage,
        "thigh": lambda f: (f.fill(trousers), mottle(f, trousers, "#2a261f", 325, 2, 3)), "shin": chain(fill(boots), band(0, 1, "#2e2a25")),
        "foot": fill(boots), "coat": apron_skirt,
    })
    bones["torso"].rotation = (6, 0, 0)
    bones["head"].rotation = (8, 0, -4)
    apron_cube = bones["coat"].cubes[0]
    apron_cube.origin = (-3.5, 3.9, -2.9)
    apron_cube.size = (7, 9, 1)
    head = bones["head"]
    head.cube((-3.5, 27.0, -3.0), (7, 2, 6), goggles, glow={"front": lambda f: (f.rect(0, 0, 3, 2, "#ff9a30"), f.rect(4, 0, 7, 2, "#ff9a30"),
                                                                                f.px(1, 0, "#ffd08a"), f.px(5, 0, "#ffd08a"))}, name="goggles")
    head.cube((-4, 29.5, -3.5), (8, 3, 7), hat, name="hard_hat")
    head.cube((-4, 29.5, -4.5), (8, 1, 1), fill(helmet_dark), name="hat_brim")
    pack(m)
    return m


def build_orderly_silence() -> Model:
    """The archivist of «Тишина»: a grey cardigan buttoned wrong, black satin sleeve protectors, a long dark skirt, hair
    scraped into a bun; round spectacles whose lenses glow a sickly yellow; the mouth sewn shut with thick black thread.
    A catalogue card is pinned to its chest, a number in red."""
    cardigan, cardigan_dark = "#666d78", "#555b65"
    skirt, skirt_dark = "#32353c", "#272a2f"
    hair, hair_dark = "#4f4c47", "#3b3935"
    satin = "#1b1b20"
    m = Model("orderly_silence")
    knit = lambda f: (f.fill(cardigan), mottle(f, cardigan, cardigan_dark, 331, 1, 2))  # noqa: E731

    def torso(f: Face):
        knit(f)
        if f.name == "front":
            f.rect(2, 0, 5, 2, "#d6d1c4")
            f.col(3, cardigan_dark, 2, f.h)
            for y in (3, 5, 7):
                f.px(2 if y != 5 else 4, y, "#c8b98a")  # the buttons do not line up
            f.rect(0, 3, 2, 6, "#d8cfb0"); f.px(0, 4, "#a83a2a"); f.px(1, 4, "#a83a2a"); f.row(5, "#9a917a", 0, 2)
        if f.name in ("front", "back", "left", "right"):
            f.row(f.h - 1, cardigan_dark)

    def head(f: Face):
        porcelain_face(mouth="x", crack=False, seam=False)(f)
        if f.name in ("left", "right", "back"):
            f.rect(0, 0, f.w, 3, hair)
            mottle(f, hair, hair_dark, 332, 1, 2)
        if f.name == "back":
            f.rect(0, 0, f.w, 5, hair)
        if f.name == "front":
            f.rect(0, 0, f.w, 1, hair)
            f.px(0, 1, hair); f.px(5, 1, hair)
        if f.name == "top":
            f.fill(hair)
            f.col(f.w // 2, hair_dark)

    def glasses(f: Face):
        f.fill("#3a3328")
        if f.name == "front":
            f.rect(0, 0, 2, 2, "#cfc8a0"); f.rect(4, 0, 6, 2, "#cfc8a0")

    def bun(f: Face):
        f.fill(hair)
        mottle(f, hair, hair_dark, 333, 1, 3)
        if f.name == "back":
            f.px(1, 1, "#8b7a52")

    protector = chain(lambda f: (f.fill(satin), mottle(f, satin, "#2a2a31", 334, 1, 2)), hand(MANNEQUIN, MANNEQUIN_DARK, 3, tips="#3a3a40"))
    bones = humanoid(m, ORDERLY_BUILD, {
        "torso": torso, "neck": fill(MANNEQUIN_DARK), "head": head,
        "upper": knit, "fore": protector, "thigh": fill(skirt_dark), "shin": lambda f: (f.fill("#55534f"), mottle(f, "#55534f", "#46443f", 335, 1, 2)),
        "foot": fill("#1b1a1a"),
        "coat": chain(lambda f: (f.fill(skirt), mottle(f, skirt, skirt_dark, 336, 2, 3)), only(("front",), lambda f: f.col(f.w // 2, skirt_dark, 2, f.h)),
                      only(("bottom",), fill("#1b1c20"))),
    })
    bones["torso"].rotation = (7, 0, 0)
    bones["head"].rotation = (12, 0, 0)
    head = bones["head"]
    head.cube((-3, 27.0, -3.0), (6, 2, 1), glasses, glow={"front": lambda f: (f.rect(0, 0, 2, 2, "#f4e88a"), f.rect(4, 0, 6, 2, "#f4e88a"))},
              name="spectacles")
    head.cube((-1.5, 28.0, 2.2), (3, 3, 2), bun, name="bun")
    pack(m)
    return m


def build_orderly_depth() -> Model:
    """The track walker of «Глубина»: drowned. A signal vest gone the colour of rust over a sodden uniform, dark with water
    to the chest, green with slime; the skin grey-blue and swollen, the eyes milky and glowing; a helmet lamp that still
    gives a weak light; the long-handled hammer of a track walker."""
    uniform, uniform_dark, wet = "#2a323d", "#20262e", "#161b21"
    vest, vest_dark, stripe = "#a8562e", "#874424", "#9c9c90"
    helmet, helmet_dark = "#b8a85a", "#928546"
    slime = "#4d5a34"
    skin, skin_light, skin_dark = "#8e9ea4", "#a0afb4", "#738389"
    m = Model("orderly_depth")

    def drenched(f: Face, base, dark):
        f.fill(base)
        mottle(f, base, dark, 341, 2, 3)
        if f.name in ("front", "back", "left", "right"):
            for y in range(f.h // 2, f.h):
                for x in range(f.w):
                    if hash2(f.x0 + x, f.y0 + y, 342) % 3 != 0:
                        f.px(x, y, mix(f.get(x, y), wet, 1, 2))
            for x in range(f.w):
                if hash2(f.x0 + x, f.y0, 343) % 4 == 0:
                    f.px(x, f.h - 1 - hash2(x, f.y0, 344) % 3, slime)

    def torso(f: Face):
        drenched(f, uniform, uniform_dark)
        if f.name in ("front", "back"):
            f.rect(1, 1, f.w - 1, 7, vest)
            mottle(f, vest, vest_dark, 345, 1, 2)
            f.rect(0, 0, 1, f.h, uniform); f.rect(f.w - 1, 0, f.w, f.h, uniform)
            f.row(3, stripe, 1, f.w - 1); f.row(6, stripe, 1, f.w - 1)
            if f.name == "front":
                f.col(3, vest_dark, 1, 7)
        elif f.name in ("left", "right"):
            f.rect(0, 1, f.w, 7, vest)
            f.row(3, stripe); f.row(6, stripe)

    def face(f: Face):
        porcelain_face(skin=skin, light=skin_light, dark=skin_dark, mouth="slack", crack=False)(f)
        if f.name == "front":
            f.px(0, 5, slime); f.px(5, 4, slime)

    def hat(f: Face):
        f.fill(helmet)
        mottle(f, helmet, helmet_dark, 346, 2, 2)
        if f.name in ("front", "left", "right", "back"):
            f.row(f.h - 1, helmet_dark)
            f.px(1, 0, slime)

    sleeve = lambda f: drenched(f, uniform, uniform_dark)  # noqa: E731
    bones = humanoid(m, ORDERLY_BUILD, {
        "torso": torso, "neck": fill(skin_dark), "head": face, "head_glow": eyes_glow(((1, 2), (4, 2)), "#d8eaf0"),
        "upper": sleeve, "fore": chain(sleeve, hand(skin, skin_dark, 3, tips="#4a5a5f")),
        "thigh": sleeve, "shin": chain(fill("#191b1e"), band(0, 1, "#2a2d31"), only(("front", "left", "right", "back"), dots([(1, 2)], slime))),
        "foot": fill("#141618"),
        "coat": lambda f: (drenched(f, uniform, uniform_dark), f.rect(0, 0, f.w, 2, vest_dark) if f.name not in ("top", "bottom") else None),
    })
    bones["torso"].rotation = (8, 0, 0)
    bones["head"].rotation = (14, 0, 8)
    coat_cube = bones["coat"].cubes[0]
    coat_cube.origin = (-4.5, 9.9, -2.5)
    coat_cube.size = (9, 3, 5)
    head = bones["head"]
    head.cube((-3.5, 29.4, -3), (7, 3, 6), hat, name="helmet")
    head.cube((-1, 29.8, -4.0), (2, 2, 1), chain(fill("#3b3f44"), only(("front",), fill("#8f8a70"))), glow={"front": fill("#ffe9b0")}, name="helmet_lamp")
    tool = m.bone("tool", parent="right_forearm", pivot=(-4.5, 6, 0))
    tool.cube((-5, -5, -0.5), (1, 12, 1), lambda f: (f.fill("#5e4730"), mottle(f, "#5e4730", "#4a3824", 347, 1, 3)), name="hammer_handle")
    tool.cube((-6.5, -6, -1), (4, 2, 2), chain(fill("#44474c"), only(("top",), fill("#5a5e64"))), name="hammer_head")
    pack(m)
    return m


def build_orderly_pines() -> Model:
    """The forester of «Сосны»: frozen through. A quilted jacket rimed with frost, an ushanka with the flaps down, felt
    boots; the face blue-white with frostbite black at the nose and lips; eyes glowing a pale green; a hatchet with a dark
    edge."""
    jacket, jacket_dark, frost = "#555c3d", "#444a30", "#d8e2e4"
    fur, fur_dark = "#463728", "#35291d"
    felt, felt_dark = "#666661", "#53534f"
    skin, skin_light, skin_dark = "#b9c4c8", "#c8d2d5", "#94a0a4"
    m = Model("orderly_pines")

    def quilt(f: Face):
        f.fill(jacket)
        mottle(f, jacket, jacket_dark, 351, 1, 2)
        if f.name in ("front", "back", "left", "right"):
            for y in range(2, f.h, 3):
                f.row(y, jacket_dark)
            for x in range(f.w):
                if hash2(f.x0 + x, f.y0, 352) % 3 == 0:
                    f.px(x, 0, frost)
        if f.name == "top":
            for y in range(f.h):
                for x in range(f.w):
                    if hash2(f.x0 + x, f.y0 + y, 353) % 3 == 0:
                        f.px(x, y, frost)
        if f.name == "front" and f.w >= 7:
            f.col(3, jacket_dark)

    def face(f: Face):
        porcelain_face(skin=skin, light=skin_light, dark=skin_dark, mouth="none", crack=True)(f)
        if f.name == "front":
            f.px(2, 3, "#3a2a2e"); f.px(3, 3, "#3a2a2e")
            f.rect(1, 4, 5, 5, "#2e2226")
            f.px(0, 1, frost); f.px(5, 2, frost)

    def hat(f: Face):
        f.fill(fur)
        mottle(f, fur, fur_dark, 354, 1, 3)
        for x in range(f.w):
            if hash2(f.x0 + x, f.y0, 355) % 3 == 0:
                f.px(x, 0, frost)
        if f.name == "front":
            f.px(f.w // 2, 1, "#a68a3a")

    def flap(f: Face):
        f.fill(fur)
        mottle(f, fur, fur_dark, 356, 1, 3)

    bones = humanoid(m, ORDERLY_BUILD, {
        "torso": quilt, "neck": fill(skin_dark), "head": face, "head_glow": eyes_glow(((1, 2), (4, 2)), "#c8ffb0"),
        "upper": quilt, "fore": chain(quilt, hand("#4f4436", "#3a3128")),
        "thigh": lambda f: (f.fill("#3c3c34"), mottle(f, "#3c3c34", "#32322b", 357, 2, 2)),
        "shin": lambda f: (f.fill(felt), mottle(f, felt, felt_dark, 358, 1, 3)), "foot": fill(felt_dark),
        "coat": chain(quilt, only(("bottom",), fill("#282b1c"))),
    })
    bones["torso"].rotation = (6, 0, 0)
    bones["head"].rotation = (6, 0, 7)
    coat_cube = bones["coat"].cubes[0]
    coat_cube.origin = (-4.5, 8.9, -2.5)
    coat_cube.size = (9, 4, 5)
    head = bones["head"]
    head.cube((-3.5, 29.0, -3), (7, 3, 6), hat, name="ushanka")
    head.cube((-4, 25.5, -1.5), (1, 4, 3), flap, name="flap_right")
    head.cube((3, 25.5, -1.5), (1, 4, 3), flap, name="flap_left")
    tool = m.bone("tool", parent="right_forearm", pivot=(-4.5, 5, 0))
    tool.cube((-5, -1, -3.5), (1, 1, 7), fill("#5e4228"), name="hatchet_handle")
    tool.cube((-5, -2.5, -5.5), (1, 3, 2), chain(fill("#55585c"), only(("front", "left", "right"), lambda f: f.col(0, "#4a1a14"))), name="hatchet_head")
    pack(m)
    return m


# --- Громила ------------------------------------------------------------------------------------------------------------

def build_brute() -> Model:
    """«Громила»: a wedge of a body — shoulders a block wide, a hump, forearms like hams with fists near the floor; a
    small bald head sunk forward, a leather muzzle, ember-red eyes; a leather apron, short bowed legs."""
    skin, skin_light, skin_dark = "#b9a99a", "#c9b9aa", "#9a8a7c"
    stitch = "#6b3b33"
    apron, apron_dark, apron_edge = "#5a3b28", "#4a301f", "#33200f"
    trousers, boots = "#3a3530", "#1f1b18"
    muzzle, rivet = "#2d2420", "#8a8a85"
    m = Model("brute")
    body = m.bone("body", pivot=(0, 13, 0))
    torso = m.bone("torso", parent="body", pivot=(0, 13, 0), rotation=(12, 0, 0))

    def chest(f: Face):
        f.fill(skin)
        f.speckle(skin_light, skin_dark, 71, 6)
        if f.name == "front":
            f.rect(3, 3, 11, f.h, apron)
            f.speckle(None, apron_dark, 72, 5)
            f.row(3, apron_edge, 3, 11)
            f.px(3, 2, apron_edge); f.px(10, 2, apron_edge); f.px(4, 1, apron_edge); f.px(9, 1, apron_edge)
            for x, y in ((1, 4), (1, 5), (2, 6), (12, 6), (12, 7)):
                f.px(x, y, stitch)
        elif f.name == "back":
            f.col(7, skin_dark, 0, f.h)
            for y in range(1, f.h, 2):
                f.px(6, y, stitch); f.px(8, y, stitch)
            f.row(5, apron_edge)
        elif f.name in ("left", "right"):
            f.row(5, apron_edge)
        elif f.name == "bottom":
            f.fill(trousers)

    def hump(f: Face):
        f.fill(skin)
        f.speckle(skin_light, skin_dark, 73, 5)
        if f.name == "back":
            for x in range(1, f.w - 1, 3):
                f.px(x, 1, stitch); f.px(x + 1, 2, stitch)

    torso.cube((-7, 13, -4), (14, 11, 8), chest, name="chest")
    torso.cube((-6, 20, -1), (12, 5, 6), hump, name="hump")
    head = m.bone("head", parent="torso", pivot=(0, 22.5, -2))

    def skull(f: Face):
        f.fill(skin)
        f.speckle(skin_light, skin_dark, 74, 5)
        if f.name == "front":
            f.rect(1, 1, 4, 2, "#2a1a16")
            f.px(1, 1, "#2a1a16"); f.px(3, 1, "#2a1a16")
            f.row(0, skin_dark)
        elif f.name == "top":
            f.col(2, stitch)
            f.px(1, 1, stitch); f.px(3, 3, stitch)

    head.cube((-2.5, 22, -6.5), (5, 5, 5), skull, glow={"front": dots([(1, 1), (3, 1)], "#ff4a2a")}, name="skull")

    def muzzle_paint(f: Face):
        f.fill(muzzle)
        if f.name == "front":
            f.row(1, "#3d322c")
            f.px(0, 0, rivet); f.px(f.w - 1, 0, rivet); f.px(f.w // 2, 2, rivet)

    head.cube((-2, 22, -7.1), (4, 3, 1), muzzle_paint, name="muzzle")
    head.cube((-2.6, 23.5, -6.6), (5, 1, 5), fill(muzzle), inflate=0.1, name="muzzle_strap")
    ax = 9
    limbs: dict = {}
    for side, sign in (("right", -1), ("left", 1)):
        arm = m.bone(f"{side}_arm", parent="torso", pivot=(sign * ax, 22, 0), rotation=(-16, 0, sign * -4))
        twin = {} if sign < 0 else {"share": limbs["upper"], "mirror": True}
        limbs.setdefault("upper", arm.cube((sign * ax - 2, 15, -2.5), (4, 8, 5), cloth(skin, skin_light, skin_dark, 75, 6), name=f"{side}_upper", **twin))
        fore = m.bone(f"{side}_forearm", parent=f"{side}_arm", pivot=(sign * ax, 15, 0))

        def forearm(f: Face, sign=sign):
            f.fill(skin)
            f.speckle(skin_light, skin_dark, 77, 5)
            if f.name in ("front", "back", "left", "right"):
                f.rect(0, 0, f.w, 2, "#4a3a2e")  # a leather band
                f.rect(0, f.h - 4, f.w, f.h, shade(skin, 92))  # the fist
                for x in range(1, f.w, 2):
                    f.px(x, f.h - 4, skin_dark)
                f.px(f.w // 2, 4, stitch); f.px(f.w // 2, 5, stitch)
            if f.name == "bottom":
                f.fill(skin_dark)

        twin = {} if sign < 0 else {"share": limbs["fist"], "mirror": True}
        limbs.setdefault("fist", fore.cube((sign * ax - 2.5, 3.5, -3), (5, 11, 6), forearm, name=f"{side}_fist", **twin))
        lx = sign * 3.5
        leg = m.bone(f"{side}_leg", parent="body", pivot=(lx, 13, 0))
        twin = (lambda key: {} if sign < 0 else {"share": limbs[key], "mirror": True})
        limbs.setdefault("thigh", leg.cube((lx - 2.5, 7, -2.5), (5, 6, 5), cloth(trousers, None, "#2d2925", 78, 6), name=f"{side}_thigh", **twin("thigh")))
        shin = m.bone(f"{side}_shin", parent=f"{side}_leg", pivot=(lx, 7, 0))
        limbs.setdefault("boot", shin.cube((lx - 2, 0, -2), (4, 7, 4), chain(fill(boots), band(0, 2, trousers)), name=f"{side}_boot", **twin("boot")))
        limbs.setdefault("toe", shin.cube((lx - 2, 0, -3), (4, 2, 1), fill(boots), name=f"{side}_toe", **twin("toe")))
    coat = m.bone("coat", parent="body", pivot=(0, 13, 0))

    def apron_paint(f: Face):
        f.fill(apron)
        f.speckle(shade(apron, 112), apron_dark, 79, 5)
        if f.name == "front":
            f.row(f.h - 1, apron_edge)
            f.col(0, apron_edge); f.col(f.w - 1, apron_edge)
            for x, y in ((3, 2), (4, 3), (6, 6), (2, 7)):
                f.px(x, y, "#3a1a14")

    coat.cube((-5, 2.9, -4.4), (10, 10, 1), apron_paint, name="apron")
    pack(m)
    return m


# --- Слухач --------------------------------------------------------------------------------------------------------------

def build_listener() -> Model:
    """«Слухач»: gaunt, in a hospital gown, the eyes bound with a bandage; black bakelite headphones with a cable down the
    back to a valve amplifier strapped there — its valves are what glows. The head is cocked to listen."""
    gown, gown_dark, gown_light = "#9db4c0", "#7f97a3", "#b1c6d0"
    skin, skin_dark, skin_light = "#b7b9a8", "#9a9c8c", "#c7c9b8"
    bandage, bandage_dark, blood = "#e2ded0", "#c9c4b4", "#8f6a4a"
    bakelite, leather = "#2a1f1a", "#3b2e26"
    box, box_dark = "#4c5a52", "#3a4640"
    m = Model("listener")
    b = Build(hip=14, thigh=7, shin=6, foot=1, toe=1, leg_w=2, leg_d=2, leg_gap=0.5, torso_w=7, torso_h=10, torso_d=3,
              head=(5, 7, 5), neck=(2, 2, 2), neck_up=1.0, head_z=-0.5, arm_w=2, arm_d=2, upper=7, fore=10, arm_drop=1.0, coat=(8, 6, 4))

    def gown_paint(f: Face):
        f.fill(gown)
        for y in range(f.h):
            for x in range(f.w):
                if (x + 2 * y + f.x0) % 4 == 0 and (y + f.y0) % 2 == 0:
                    f.px(x, y, gown_dark)
        if f.name == "back":
            f.col(f.w // 2, skin, 0, f.h)  # the gown is open at the back
            f.col(f.w // 2 - 1, gown_light, 0, f.h)
        if f.name == "bottom":
            f.fill(skin_dark)

    def head(f: Face):
        f.fill(skin)
        f.speckle(skin_light, skin_dark, 81, 6)
        if f.name in ("front", "left", "right", "back"):
            f.rect(0, 2, f.w, 4, bandage)
            f.speckle(None, bandage_dark, 82, 4)
            if f.name == "front":
                f.px(1, 2, blood); f.px(3, 3, blood); f.px(1, 3, mix(bandage, blood, 1, 2))
                f.rect(1, 5, 4, 6, "#5a3a34")  # the mouth, slack
                f.px(2, 6, skin_dark)
        if f.name == "top":
            f.speckle(None, "#8d8f80", 83, 3)
        if f.name == "bottom":
            f.fill(skin_dark)

    bones = humanoid(m, b, {
        "torso": gown_paint, "neck": fill(skin_dark), "head": head,
        "upper": cloth(skin, skin_light, skin_dark, 84, 6), "fore": chain(cloth(skin, skin_light, skin_dark, 85, 6), hand(skin_dark, "#7c7e70", 2)),
        "thigh": cloth(skin, skin_light, skin_dark, 86, 6), "shin": cloth(skin, skin_light, skin_dark, 87, 6),
        "foot": chain(fill(skin), only(("top",), dots([(0, 0), (1, 0)], skin_dark))), "coat": chain(gown_paint),
    })
    bones["torso"].rotation = (14, 0, 0)
    bones["head"].rotation = (12, 0, 16)
    head = bones["head"]
    for x in (-3.5, 2.5):
        head.cube((x, 26.0, -2.0), (1, 3, 3), chain(fill(bakelite), only(("left", "right"), dots([(1, 1)], "#4a3a30"))), name="cup")
    head.cube((-3.5, 31.2, -1.0), (7, 1, 1), fill(leather), name="headband")
    torso = bones["torso"]

    def amp(f: Face):
        f.fill(box)
        f.speckle(None, box_dark, 88, 5)
        if f.name == "back":
            for y in range(1, f.h - 1, 2):
                f.row(y, box_dark, 1, f.w - 1)
            f.px(1, f.h - 2, "#8a8a85")
        if f.name == "top":
            for x in (1, 3, 5):
                f.px(x, 1, "#5a3a20")

    torso.cube((-3, 15, 1.5), (6, 7, 3), amp, glow={"top": dots([(1, 1), (3, 1), (5, 1)], "#ffb050"), "back": dots([(4, 1)], "#ff8a3a")},
               name="amplifier")
    torso.cube((-3.5, 18, 1.4), (7, 1, 1), fill(leather), inflate=0.05, name="strap")
    torso.cube((-2.5, 21.5, 2.5), (1, 2, 1), fill("#6a5236"), glow=fill("#ffb050"), name="valve_1")
    torso.cube((1.5, 21.5, 2.5), (1, 2, 1), fill("#6a5236"), glow=fill("#ffcc70"), name="valve_2")
    head.cube((-3.4, 19.5, 0.6), (1, 7, 1), fill("#1e1e1e"), name="cable")
    pack(m)
    return m


# --- Ползун -------------------------------------------------------------------------------------------------------------

def build_crawler() -> Model:
    """«Ползун»: a pale starved body on all fours, the limbs folded high like a crane's; an old rubber gas mask with round
    eyepieces glowing a sickly green and a corrugated hose swinging under it; rags."""
    skin, skin_light, skin_dark, vein = "#c8c4b4", "#d6d2c3", "#a39f90", "#8f9a8a"
    rags, rags_dark = "#5d5448", "#4a4339"
    rubber, rubber_light = "#2b2f2c", "#3b403c"
    m = Model("crawler")
    body = m.bone("body", pivot=(0, 6, 0))

    def back(f: Face):
        f.fill(skin)
        f.speckle(skin_light, skin_dark, 91, 6)
        if f.name == "top":
            for y in range(1, f.h, 2):
                f.px(f.w // 2, y, skin_dark)  # the spine
                f.px(f.w // 2 - 1, y, skin_light)
            for y in range(3, f.h - 2, 2):
                f.px(0, y, skin_dark); f.px(f.w - 1, y, skin_dark)  # ribs
        elif f.name in ("left", "right"):
            for x in range(2, f.w - 2, 2):
                f.px(x, 1, skin_dark)
            f.rect(0, f.h - 2, f.w, f.h, rags)
            f.speckle(None, rags_dark, 92, 3)
        elif f.name == "bottom":
            f.fill(rags)
            f.speckle(None, rags_dark, 93, 3)
        elif f.name == "back":
            f.rect(0, f.h - 2, f.w, f.h, rags)

    torso = m.bone("torso", parent="body", pivot=(0, 6, 0))
    torso.cube((-3, 4, -6), (6, 4, 12), back, name="trunk")
    head = m.bone("head", parent="torso", pivot=(0, 7, -6))

    def mask(f: Face):
        f.fill(rubber)
        f.speckle(rubber_light, None, 94, 7)
        if f.name == "front":
            f.rect(0, 1, 2, 3, "#5a6a4a"); f.rect(3, 1, 5, 3, "#5a6a4a")
            f.px(2, 3, rubber_light)
        elif f.name == "top":
            f.rect(1, 0, 4, f.h, skin_dark)  # straps over the bald scalp
            f.col(2, skin)

    head.cube((-2.5, 4.5, -11), (5, 5, 5), mask, glow={"front": lambda f: (f.rect(0, 1, 2, 3, "#9cff6a"), f.rect(3, 1, 5, 3, "#9cff6a"))},
              name="mask")
    head.cube((-1, 3.5, -12.5), (2, 2, 2), chain(fill("#4f5a46"), only(("front",), dots([(0, 0), (1, 1)], "#2f362a"))), name="canister")
    hose = m.bone("hose", parent="head", pivot=(0, 4, -11.5))
    hose.cube((-0.5, -1, -12), (1, 5, 1), chain(fill("#262a27"), lambda f: [f.px(0, y, "#3a403b") for y in range(0, f.h, 2)]), name="hose")

    def limb(f: Face):
        f.fill(skin)
        f.speckle(skin_light, skin_dark, 95, 7)
        if f.name in ("front", "back"):
            f.px(0, 1, vein)

    def lower(f: Face):
        limb(f)
        if f.name in ("front", "back", "left", "right"):
            f.rect(0, f.h - 2, f.w, f.h, skin_dark)  # fingers
            f.px(0, f.h - 1, "#7c786c")
        if f.name == "top":
            f.fill(rags)

    # Arms (front) and legs (back): each limb hangs in the model's rest, folded by its rotation (the elbows and knees up).
    limbs: dict = {}
    for side, sign in (("right", -1), ("left", 1)):
        twin = (lambda key: {} if sign < 0 else {"share": limbs[key], "mirror": True})
        arm = m.bone(f"{side}_arm", parent="torso", pivot=(sign * 3, 7, -4), rotation=(0, sign * 42, sign * -112))
        limbs.setdefault("upper", arm.cube((sign * 3 - 1, 0, -5), (2, 7, 2), limb, name=f"{side}_upper", **twin("upper")))
        fore = m.bone(f"{side}_forearm", parent=f"{side}_arm", pivot=(sign * 3, 0, -4), rotation=(-12, 0, sign * 140))
        limbs.setdefault("fore", fore.cube((sign * 3 - 1, -10, -5), (2, 10, 2), lower, name=f"{side}_fore", **twin("fore")))
        leg = m.bone(f"{side}_leg", parent="body", pivot=(sign * 3, 6, 4.5), rotation=(0, sign * -40, sign * -116))
        limbs.setdefault("thigh", leg.cube((sign * 3 - 1, -1, 3.5), (2, 7, 2), chain(limb, sides(band(0, 3, rags))), name=f"{side}_thigh",
                                           **twin("thigh")))
        shin = m.bone(f"{side}_shin", parent=f"{side}_leg", pivot=(sign * 3, -1, 4.5), rotation=(14, 0, sign * 142))
        limbs.setdefault("shin", shin.cube((sign * 3 - 1, -11, 3.5), (2, 10, 2), lower, name=f"{side}_shin", **twin("shin")))
    pack(m)
    return m


# --- Шептун --------------------------------------------------------------------------------------------------------------

def build_whisperer() -> Model:
    """«Шептун»: a tall stooped shape in a black coat to the floor — no feet show — a hood over a pale blank face with a
    dark slit of a mouth and two violet pinpoints for eyes; very long pale fingers. Seen only through night vision."""
    coat, coat_light, coat_dark, lining = "#1b1b20", "#2a2a31", "#121216", "#3b2b33"
    face, face_dark = "#d8d4cc", "#b9b5ad"
    m = Model("whisperer")
    body = m.bone("body", pivot=(0, 12, 0))
    torso = m.bone("torso", parent="body", pivot=(0, 12, 0), rotation=(13, 0, 0))
    wool = cloth(coat, coat_light, coat_dark, 101, 7)

    def torso_paint(f: Face):
        wool(f)
        if f.name == "front":
            f.col(3, coat_dark)
            for y in (2, 5, 8):
                f.px(2, y, "#3a3a40")
            f.px(3, 0, lining); f.px(2, 0, lining)
        if f.name == "back":
            f.row(4, coat_dark)

    torso.cube((-3, 12, -2), (6, 11, 4), torso_paint, name="torso")
    head = m.bone("head", parent="torso", pivot=(0, 23, -0.5), rotation=(14, 0, 0))

    def hood(f: Face):
        wool(f)
        if f.name == "front":
            f.rect(1, 1, 5, 6, "#0b0b0e")  # the opening, dark inside
        if f.name == "bottom":
            f.fill(coat_dark)

    head.cube((-3, 22.5, -3.5), (6, 7, 6), hood, name="hood")

    def face_paint(f: Face):
        f.fill(face)
        f.speckle(None, face_dark, 102, 5)
        if f.name == "front":
            f.px(1, 1, "#2b2430"); f.px(2, 1, "#2b2430")
            f.rect(1, 3, 3, 4, "#1a0f12")

    head.cube((-1.5, 23.5, -3.8), (3, 5, 1), face_paint, glow={"front": dots([(0, 1), (2, 1)], "#e8d6ff")}, name="face")
    for side, sign in (("right", -1), ("left", 1)):
        arm = m.bone(f"{side}_arm", parent="torso", pivot=(sign * 3.8, 22, 0))
        arm.cube((sign * 3.8 - 1, 14, -1), (2, 8, 2), wool, name=f"{side}_sleeve")
        fore = m.bone(f"{side}_forearm", parent=f"{side}_arm", pivot=(sign * 3.8, 14, 0))
        fore.cube((sign * 3.8 - 1, 8, -1), (2, 6, 2), chain(wool, band(5, 6, coat_dark)), name=f"{side}_cuff")

        def fingers(f: Face):
            f.fill(face)
            if f.name in ("front", "back"):
                f.col(0, face_dark)
            if f.name == "bottom":
                f.fill("#5a5650")

        fore.cube((sign * 3.8 - 1, 2, -0.5), (2, 6, 1), fingers, name=f"{side}_fingers")
    coat_bone = m.bone("coat", parent="body", pivot=(0, 12, 0))

    def skirt(f: Face):
        wool(f)
        if f.name == "front":
            f.col(f.w // 2, coat_dark)
            f.col(f.w // 2 - 1, lining, 6, f.h)
        if f.name in ("front", "back", "left", "right"):
            for x in range(f.w):
                if hash2(f.x0 + x, f.y0, 103) % 2 == 0:
                    f.px(x, f.h - 1, coat_dark)
        if f.name == "bottom":
            f.fill("#09090b")

    coat_bone.cube((-3.5, 0.4, -2.5), (7, 12, 5), skirt, inflate=0.2, name="coat")
    pack(m)
    return m


# --- Доктор Шелест ----------------------------------------------------------------------------------------------------

def build_shelest() -> Model:
    """Доктор Шелест: the orderly's height and blank face, in a sea-green gown and cap, a mask over the mouth, rubber gloves
    to the elbows; a head mirror on his brow glows white; he pushes his operating lamp on its pole — its glass glows."""
    gown, gown_dark, gown_light, gown_edge = "#6f8f86", "#5d7a72", "#80a097", "#4c655e"
    glove, glove_dark = "#c9b98a", "#a99a6f"
    mask_c = "#cfe0d8"
    m = Model("shelest")

    def torso(f: Face):
        f.fill(gown)
        f.speckle(gown_light, gown_dark, 111, 7)
        if f.name == "front":
            f.px(3, 0, gown_edge); f.px(4, 0, gown_edge)
            f.rect(2, 6, 6, 8, mix(gown, "#5a3a32", 1, 3))  # an old stain
        if f.name == "back":
            f.row(4, gown_edge); f.row(8, gown_edge)
            f.px(3, 4, gown_dark); f.px(4, 8, gown_dark)

    def head(f: Face):
        porcelain_face(mouth="none", crack=False, seam=False)(f)
        if f.name == "front":
            f.rect(0, 3, f.w, f.h, mask_c)
            f.row(3, "#b8cbc2")
            f.px(0, 4, "#9fb4aa"); f.px(5, 4, "#9fb4aa")
            smear([(2, 5), (3, 5), (3, 4)], "#8a6a5a")(f)
        elif f.name in ("left", "right"):
            f.rect(0, 3, f.w, 4, "#9fb4aa")  # the mask's ties

    def cap(f: Face):
        f.fill(gown)
        f.speckle(gown_light, gown_dark, 112, 5)
        if f.name in ("front", "left", "right", "back"):
            f.row(f.h - 1, gown_edge)

    gown_sleeve = cloth(gown, gown_light, gown_dark, 113, 7)
    glove_fore = chain(cloth(glove, None, glove_dark, 114, 6), band(0, 1, gown_edge), hand(glove, glove_dark))
    bones = humanoid(m, ORDERLY_BUILD, {
        "torso": torso, "neck": fill(MANNEQUIN_DARK), "head": head, "head_glow": eyes_glow(((1, 2), (4, 2)), "#e8fff4"),
        "upper": gown_sleeve, "fore": glove_fore, "thigh": cloth(gown_dark, None, gown_edge, 115, 6),
        "shin": cloth(gown_dark, None, gown_edge, 116, 6), "foot": fill("#e0e0d8"),
        "coat": chain(cloth(gown, gown_light, gown_dark, 117, 7, hem=gown_edge, bottom="#2f3d39"),
                      only(("back",), lambda f: f.col(f.w // 2, gown_edge))),
    })
    bones["coat"].cubes[0].origin = (-4.5, 3.9, -2.5)
    bones["coat"].cubes[0].size = (9, 9, 5)
    head = bones["head"]
    head.cube((-3.5, 29.9, -3.5), (7, 2, 7), cap, name="cap")
    head.cube((-1, 28.8, -3.9), (2, 2, 1), fill("#8a8a85"), glow={"front": dots([(0, 0), (1, 0), (0, 1), (1, 1)], "#fff6d8")},
              name="head_mirror")
    lamp = m.bone("lamp", parent="body", pivot=(-6, 13, -7))

    def chrome(f: Face):
        f.fill("#9aa3a8")
        if f.name in ("front", "back", "left", "right"):
            f.speckle("#b9c2c7", "#7b8388", 118, 4)

    lamp.cube((-8, 0, -9), (4, 1, 4), chain(fill("#4a5156"), only(("top",), lambda f: (f.col(1, "#6a7176"), f.row(1, "#6a7176")))), name="lamp_foot")
    lamp.cube((-6.5, 1, -7.5), (1, 25, 1), chrome, name="lamp_pole")
    lamp.cube((-6.5, 25, -12.5), (1, 1, 5), chrome, name="lamp_arm")

    def lamp_head(f: Face):
        f.fill("#c9cfd2")
        if f.name == "bottom":
            f.fill("#e9edd8")
            f.rect(1, 1, f.w - 1, f.h - 1, "#f6f2d0")
        if f.name in ("front", "back", "left", "right"):
            f.row(0, "#a7aeb2")

    lamp.cube((-9, 22.5, -16), (6, 2, 6), lamp_head, glow={"bottom": lambda f: f.rect(1, 1, f.w - 1, f.h - 1, "#fff6d8")}, name="lamp_head")
    pack(m)
    return m


# --- Ведущие этапов 16–19: базовые модели ----------------------------------------------------------------------------

def build_stoker() -> Model:
    """Кочегар (stage 16): a hunched giant in a soot-black leather coat; for a face, the riveted iron door of a stove with a
    grate the fire glows through; gauntlets; a long poker red-hot at the tip, dragged along the floor."""
    leather, leather_light, leather_dark = "#2e2622", "#3d332d", "#221b18"
    iron, iron_light, iron_dark, rust = "#4a4b4e", "#5d5e62", "#36373a", "#7a3b22"
    m = Model("stoker")
    b = Build(hip=13, thigh=6, shin=6, foot=1, toe=1, leg_w=5, leg_d=5, leg_gap=1.0, torso_w=14, torso_h=11, torso_d=7,
              head=(7, 6, 7), neck=(4, 2, 4), neck_up=-1.0, head_z=-1.5, arm_w=5, arm_d=5, upper=8, fore=11, arm_drop=1.5,
              coat=(14, 9, 8))
    coat_paint = cloth(leather, leather_light, leather_dark, 121, 6)

    def torso(f: Face):
        coat_paint(f)
        if f.name == "front":
            f.col(7, leather_dark)
            for y in (2, 5, 8, 11):
                f.px(6, y, iron_light)
            f.rect(2, 0, 12, 2, iron)  # the iron collar
            f.speckle(None, rust, 122, 4)
        if f.name == "back":
            f.rect(3, 0, 11, 2, iron)
            f.row(6, leather_dark)

    def stove(f: Face):
        f.fill(iron)
        f.speckle(iron_light, iron_dark, 123, 5)
        if f.name == "front":
            f.rect(1, 2, 6, 6, "#1a1210")
            for y in (2, 4):
                f.row(y, iron_dark, 1, 6)
            for x, y in ((0, 0), (6, 0), (0, 6), (6, 6)):
                f.px(x, y, "#8a8b8e")
            f.speckle(None, rust, 124, 6)
        else:
            f.speckle(None, rust, 125, 5)

    def gauntlet(f: Face):
        f.fill(iron_dark)
        f.speckle(iron, None, 126, 4)
        if f.name in ("front", "back", "left", "right"):
            f.rect(0, 0, f.w, 3, leather)
            for x in range(0, f.w, 2):
                f.px(x, f.h - 3, iron_light)

    bones = humanoid(m, b, {
        "torso": torso, "neck": fill(iron_dark), "head": stove,
        "head_glow": lambda f: (f.rect(1, 3, 6, 4, "#ffa030"), f.rect(1, 5, 6, 6, "#ff7a20"), f.px(3, 3, "#ffd070")) if f.name == "front" else None,
        "upper": coat_paint, "fore": gauntlet, "thigh": cloth("#2b2622", None, "#1f1b18", 127, 5),
        "shin": chain(fill("#1c1816"), band(0, 1, iron_dark)), "foot": fill("#141210"),
        "coat": chain(cloth(leather, leather_light, leather_dark, 128, 6, hem=leather_dark, bottom="#141110"), worn_bottom(rust, 129, 2, 4)),
    })
    bones["torso"].rotation = (14, 0, 0)
    poker = m.bone("poker", parent="right_forearm", pivot=(-9.5, 6, 0), rotation=(-68, 0, 0))
    poker.cube((-10, -14, -0.5), (1, 20, 1), chain(fill(iron_dark), lambda f: f.rect(0, f.h - 3, f.w, f.h, "#7a2a14")),
               glow=lambda f: (f.rect(0, f.h - 3, f.w, f.h, "#ff6020"), f.px(0, f.h - 1, "#ffb060")) if f.name != "top" else None, name="poker")
    poker.cube((-10, -14, -2.5), (1, 1, 2), fill("#7a2a14"), glow=fill("#ff6020"), name="poker_hook")
    pack(m)
    return m


def build_librarian() -> Model:
    """Библиотекарша (stages 8, 17): tall and thin, a long dark dress to the floor in two tiers — the hips and a heavy hem that
    trails behind them —, a grey cardigan, a clerk's black oversleeves, a tight grey bun with a pencil through it.
    Spectacles on a chain, their lenses milky and glowing: she is blind. The index finger of her right hand is too long —
    she lays it to her lips («hush»); from her left hand hangs a bundle of books tied with a strap, and one of them is in
    her right hand when she lays it on the floor (``loose_book``: shown by the clip «scatter» only)."""
    dress, dress_dark, dress_light = "#2f3b34", "#26302a", "#3a473f"
    cardigan, cardigan_dark, cardigan_light = "#6d6a63", "#57554f", "#7b7870"
    satin, satin_dark, satin_light = "#23232a", "#191920", "#34343e"
    skin, skin_dark, skin_light = "#c9c2b4", "#a39c8d", "#d8d2c5"
    hair, hair_dark, hair_light = "#8c8a86", "#6e6c68", "#a3a19c"
    m = Model("librarian")
    b = Build(hip=13, thigh=6, shin=6, foot=1, toe=0, leg_w=2, leg_d=2, leg_gap=0.5, torso_w=6, torso_h=11, torso_d=3,
              head=(5, 7, 5), neck=(2, 3, 2), neck_up=2.0, arm_w=2, arm_d=2, upper=7, fore=8, arm_drop=1.0, coat=(7, 6, 5))
    shoulder = 13 + 11
    top = shoulder + 2.0 + 7

    def torso(f: Face):
        cloth(cardigan, cardigan_light, cardigan_dark, 131, 7)(f)
        if f.name == "front":
            f.rect(2, 0, 4, f.h, dress)
            f.col(1, cardigan_dark, 2); f.col(4, cardigan_dark, 2)  # the edges of the cardigan
            f.rect(2, 0, 4, 2, "#d9d4c7"); f.px(2, 1, "#b8b2a2")  # the collar of the dress
            f.px(3, 2, "#7a3a34")  # a brooch
            for y in (4, 6, 8):
                f.px(1, y, "#9a9484")  # buttons
            f.row(8, cardigan_dark, 4, 6); f.px(5, 7, "#d8cfb0"); f.px(4, 7, "#d8cfb0")  # a slip out of the pocket
        if f.name == "back":
            f.row(0, cardigan_dark)
        if f.name in ("front", "back", "left", "right"):
            f.row(f.h - 1, cardigan_dark, 0, 2 if f.name == "front" else None)

    def head(f: Face):
        f.fill(skin)
        f.speckle(skin_light, skin_dark, 132, 9)
        if f.name == "front":
            f.rect(0, 0, f.w, 1, hair)
            f.px(0, 1, hair); f.px(4, 1, hair)
            f.px(2, 0, hair_dark)  # the parting
            f.px(2, 4, skin_dark)  # the nose
            f.px(0, 4, skin_dark); f.px(4, 4, skin_dark); f.px(0, 5, skin_dark); f.px(4, 5, skin_dark)  # hollow cheeks
            f.row(5, "#6b564e", 1, 4)  # thin lips pressed together
            f.px(1, 6, skin_dark); f.px(3, 6, skin_dark)
        elif f.name in ("left", "right"):
            f.rect(0, 0, f.w, 4, hair)
            back = 0 if f.name == "right" else f.w - 1
            for y in range(4):
                f.px(abs(back - 1), y, hair_dark if y % 2 else hair)
            f.px(2, 4, skin_dark)  # the ear: large, she hears with it
            f.px(2, 3, skin_light); f.px(2, 2, skin_dark)
        elif f.name == "back":
            f.rect(0, 0, f.w, 6, hair)
            f.speckle(hair_light, hair_dark, 133, 4)
        elif f.name == "top":
            f.fill(hair)
            f.speckle(hair_light, None, 138, 6)
            f.col(f.w // 2, hair_dark)

    def folds(f: Face, seed: int, first: int, hem: bool):
        """The dress: deep folds from the waist down, dust and wear along the hem."""
        f.fill(dress)
        f.speckle(dress_light, dress_dark, seed, 8)
        if f.name in ("front", "back", "left", "right"):
            for x in range(first, f.w, 3):
                f.col(x, dress_dark)
                f.col(x + 1, dress_light, 1, f.h, ) if hem and x + 1 < f.w and hash2(x, seed, 7) % 2 else None
            if hem:
                f.row(f.h - 1, "#1c2420")
                worn_bottom("#6a675c", seed + 1, 3, 5)(f)
        if f.name == "bottom":
            f.fill("#141a17")

    sleeve = chain(cloth(satin, satin_light, satin_dark, 136, 6), band(0, 1, satin_light), band(5, 6, satin_light), hand(skin, skin_dark, 2))
    bones = humanoid(m, b, {
        "torso": torso, "neck": fill(skin_dark), "head": head,
        "upper": cloth(cardigan, cardigan_light, cardigan_dark, 135, 7), "fore": sleeve,
        "thigh": fill(dress_dark), "shin": fill(dress_dark), "coat": lambda f: folds(f, 134, 1, False),
    })
    bones["coat"].cubes[0].inflate = 0.35
    hem = m.bone("hem", parent="coat", pivot=(0, 7.6, 0))
    hem.cube((-4.5, 0.2, -3.5), (9, 8, 7), lambda f: folds(f, 139, 1, True), name="hem")

    head_bone = bones["head"]
    head_bone.cube((-1.5, top - 2.4, 1.7), (3, 3, 3), chain(fill(hair), lambda f: f.speckle(hair_light, hair_dark, 137, 3)), name="bun")
    # A pencil through the bun.
    head_bone.cube((-3.5, top - 1.4, 2.7), (7, 1, 1), chain(fill("#8f7636"), only(("front", "back", "top", "bottom"), lambda f: (
        f.px(0, 0, "#2a2620"), f.px(1, 0, "#c4b084"), f.px(6, 0, "#7a3a30")))), rotation=(0, 0, 20), pivot=(0, top - 0.9, 3.2), inflate=-0.2,
                   name="pencil")

    def spectacles(f: Face):
        f.fill("#3a3328")
        if f.name == "front":
            for x in (0, 3):
                f.rect(x, 0, x + 2, 2, "#cdd6e2")
                f.px(x + 1, 1, "#9aa8ba")

    def lenses(f: Face):
        """Milky glass: brightest in the upper corner, dimmer below — a blind eye behind it."""
        for x in (0, 3):
            f.px(x, 0, "#f6faff"); f.px(x + 1, 0, "#dbe6f4"); f.px(x, 1, "#dbe6f4"); f.px(x + 1, 1, "#9fb2c8")

    head_bone.cube((-2.5, shoulder + 2.0 + 3.6, -3.0), (5, 2, 1), spectacles, glow={"front": lenses}, name="spectacles")

    def links(f: Face):
        """A chain: every second pixel, the gaps left empty."""
        for y in range(f.h):
            for x in range(f.w):
                if (x + y) % 2 == 0:
                    f.px(x, y, "#8f7d50")

    for side in (-1, 1):
        head_bone.cube((side * 3.0 - 0.5, shoulder - 0.5, -1.6), (1, 6, 1), links, rotation=(8, 0, side * 4), pivot=(side * 3.0, shoulder + 5.5, -1.1),
                       inflate=-0.25, name="chain_" + ("right" if side < 0 else "left"))

    # The finger of silence: a third longer than a finger has any right to be, ink on its tip.
    finger = m.bone("finger", parent="right_forearm", pivot=(-3.5, 9, -0.5))
    finger.cube((-4.0, 5.6, -1.0), (1, 4, 1), chain(fill(skin), sides(lambda f: (f.px(0, 1, skin_dark), f.px(0, 3, "#3a3d5c"))),
                                                    only(("bottom",), fill("#3a3d5c"))), name="finger")

    # A bundle of books hanging from her left hand by a strap: three spines from the front, page edges from behind.
    books = m.bone("books", parent="left_forearm", pivot=(4.6, 9, 0))
    covers = ("#6a2f2a", "#3f4a5c", "#8a7440")

    def bundle(f: Face):
        if f.name in ("front", "back"):
            for x, cover in enumerate(covers):
                f.col(x, cover if f.name == "front" else "#cfc6a8")
            if f.name == "front":
                f.px(0, 1, "#d8cfb0"); f.px(1, 1, "#c9a64a"); f.px(1, 2, "#c9a64a"); f.px(2, 1, "#d8cfb0")
            f.row(3, "#4a3424")
        elif f.name in ("left", "right"):
            f.fill(covers[2] if f.name == "left" else covers[0])
            f.speckle(None, shade(covers[2] if f.name == "left" else covers[0], 78), 159, 5)
            f.row(3, "#4a3424"); f.col(3, "#4a3424")
        else:
            for x, cover in enumerate(covers):
                f.col(x, "#cfc6a8" if x != 1 else "#b8ae90")
            f.row(3, "#4a3424")

    books.cube((4.1, 1.4, -3.5), (3, 6, 7), bundle, name="bundle")
    books.cube((5.1, 7.4, -1.0), (1, 2, 1), fill("#4a3424"), name="strap")
    # The book she lays down: in her right hand, seen only while she does.
    loose = m.bone("loose_book", parent="right_forearm", pivot=(-4, 9, 0))
    loose.cube((-5.5, 7.4, -4.0), (3, 1, 5), chain(fill("#3f5a58"), only(("front", "back", "left", "right"), fill("#cfc6a8")),
                                                   only(("top",), lambda f: (f.rect(1, 1, 2, 4, "#c9a64a"),))), name="loose_book")
    pack(m)
    return m


def build_machinist() -> Model:
    """Машинист (stage 18): a stocky driver in a black railway tunic with brass buttons and a peaked cap with a badge; the
    face lost in the shadow of the visor, two small eyes glowing there; a round searchlight strapped to the chest — its
    lens glows; a whistle on a chain."""
    tunic, tunic_light, tunic_dark = "#1f2330", "#2a2f3e", "#171a24"
    brass, brass_dark = "#b08d3a", "#8a6d2a"
    skin, skin_dark = "#b9ab9a", "#9a8c7c"
    m = Model("machinist")
    b = Build(hip=13, thigh=6, shin=6, foot=1, toe=1, leg_w=3, leg_d=3, leg_gap=0.7, torso_w=9, torso_h=11, torso_d=5,
              head=(6, 6, 6), neck=(2, 2, 2), neck_up=1.0, arm_w=3, arm_d=3, upper=7, fore=8, arm_drop=1.0, coat=(10, 4, 6))
    wool = cloth(tunic, tunic_light, tunic_dark, 141, 7)

    def torso(f: Face):
        wool(f)
        if f.name == "front":
            for y in (1, 4, 7, 10):
                f.px(2, y, brass); f.px(6, y, brass)
            f.row(8, "#3a2a1a", 0, f.w)
            f.px(4, 8, brass)
            f.px(7, 2, brass_dark); f.px(7, 3, brass_dark)
        if f.name == "back":
            f.row(8, "#3a2a1a")

    def head(f: Face):
        f.fill(skin)
        f.speckle(None, skin_dark, 142, 5)
        if f.name == "front":
            f.rect(0, 0, f.w, 2, "#3a352e")
            f.rect(1, 2, 5, 3, "#4a4038")
            f.rect(1, 4, 5, 5, "#6a5a4a")  # a moustache
        if f.name == "bottom":
            f.fill(skin_dark)

    bones = humanoid(m, b, {
        "torso": torso, "neck": fill(skin_dark), "head": head, "head_glow": eyes_glow(((1, 2), (4, 2)), "#ffe6a0"),
        "upper": wool, "fore": chain(wool, band(5, 6, tunic_dark), hand("#2a2420", "#1a1612")),
        "thigh": chain(cloth(tunic, None, tunic_dark, 143, 7), only(("left", "right"), lambda f: f.col(1, "#3a3a4a"))),
        "shin": chain(fill("#141418"), band(0, 1, "#26262e")), "foot": fill("#101012"),
        "coat": cloth(tunic, tunic_light, tunic_dark, 144, 7, hem=tunic_dark, bottom="#0f1117"),
    })
    head = bones["head"]
    top = 13 + 11 + 1.0 + 6

    def cap(f: Face):
        f.fill("#1a1d27")
        f.speckle(None, "#12141b", 145, 5)
        if f.name == "front":
            f.px(f.w // 2, 0, "#c9a64a"); f.px(f.w // 2 - 1, 0, "#c9a64a")
            f.row(f.h - 1, "#2a2a2a")

    head.cube((-3.5, top - 1.5, -3.5), (7, 2, 7), cap, name="cap")
    head.cube((-3.5, top - 1.5, -5.0), (7, 1, 2), fill("#0e0f14"), name="visor")
    torso_bone = bones["torso"]

    def searchlight(f: Face):
        f.fill("#3f4448")
        f.speckle("#555b60", None, 146, 4)
        if f.name == "front":
            f.rect(1, 1, 4, 4, "#d9d2b0")

    torso_bone.cube((-2.5, 17, -4.5), (5, 5, 2), searchlight, glow={"front": lambda f: (f.rect(1, 1, 4, 4, "#fff2c0"), f.px(2, 2, "#ffffff"))},
                    name="searchlight")
    torso_bone.cube((-4.6, 19, -2.6), (9, 1, 5), fill("#3a2a1a"), inflate=0.05, name="strap")
    torso_bone.cube((1.5, 22, -2.8), (1, 2, 1), fill(brass), name="whistle")
    pack(m)
    return m


def build_huntsman() -> Model:
    """Егерь (stage 19): a long waxed raincoat with the hood up, the face only a dark hollow with two amber eyes like an
    animal's; a rifle slung across the back, a leather bandolier, a flare pistol in the right hand; tall boots."""
    coat, coat_light, coat_dark = "#4b4a35", "#5a5940", "#3a392a"
    leather, wood, metal = "#5a3e28", "#6b4a2b", "#3a3a3a"
    m = Model("huntsman")
    b = Build(hip=13, thigh=6, shin=6, foot=1, toe=1, leg_w=3, leg_d=3, leg_gap=0.5, torso_w=8, torso_h=11, torso_d=4,
              head=(6, 6, 6), neck=(2, 2, 2), neck_up=1.0, arm_w=3, arm_d=3, upper=7, fore=8, arm_drop=1.0, coat=(10, 10, 6))
    wax = cloth(coat, coat_light, coat_dark, 151, 7)

    def torso(f: Face):
        wax(f)
        if f.name == "front":
            f.col(4, coat_dark)
            for i in range(0, 8):
                f.px(i, i + 1, leather)  # the bandolier
                if i % 2 == 0:
                    f.px(i, i + 2, "#8a7a4a")
        if f.name == "back":
            for i in range(0, 8):
                f.px(7 - i, i + 1, leather)

    def head(f: Face):
        f.fill("#2b2a1f")
        if f.name == "front":
            f.rect(1, 1, 5, 5, "#141410")

    def hood(f: Face):
        wax(f)
        if f.name == "front":
            f.rect(1, 1, 6, 7, "#100f0c")
            f.row(0, coat_dark)
        if f.name == "bottom":
            f.fill(coat_dark)

    bones = humanoid(m, b, {
        "torso": torso, "neck": fill("#2b2a1f"), "head": head,
        "upper": wax, "fore": chain(wax, band(5, 6, coat_dark), hand("#4a3a2a", "#3a2a1c")),
        "thigh": cloth("#3a3a2c", None, "#2e2e23", 152, 6), "shin": chain(fill("#2a2420"), band(0, 1, "#3a3028")), "foot": fill("#1e1a17"),
        "coat": chain(wax, worn_bottom("#2e2b20", 153, 3, 3), only(("front",), lambda f: f.col(f.w // 2, coat_dark))),
    })
    head = bones["head"]
    top = 13 + 11 + 1.0 + 6
    head.cube((-3.5, top - 6.5, -3.5), (7, 7, 7), hood, glow={"front": dots([(2, 3), (4, 3)], "#ffc040")}, name="hood")
    rifle = m.bone("rifle", parent="torso", pivot=(0, 18, 2.8))
    rifle.cube((-0.5, 9, 2.5), (1, 18, 1), fill(metal), rotation=(0, 0, 38), pivot=(0, 18, 3), name="rifle_barrel")
    rifle.cube((-1, 11, 2.3), (2, 6, 2), chain(fill(wood), lambda f: f.speckle(None, "#5a3c22", 154, 3)), rotation=(0, 0, 38), pivot=(0, 18, 3),
               name="rifle_stock")
    pistol = m.bone("flare_pistol", parent="right_forearm", pivot=(-5.5, 9, 0))
    pistol.cube((-6.5, 8, -4), (2, 2, 5), chain(fill("#c2472a"), only(("front",), fill("#1a1a1a"))), name="pistol")
    pistol.cube((-6, 6, -1.5), (1, 2, 1), fill("#4a3020"), name="grip")
    pack(m)
    return m


def build_hound() -> Model:
    """Собака Егеря (stage 19): gaunt and hairless, the spine arched high, the ribs showing through mangy grey-pink skin;
    a long snout, a jaw that opens, ears laid back, a spiked collar; red-orange eyes; a thin tail hanging."""
    skin, skin_light, skin_dark = "#a8958c", "#b8a59c", "#8a776e"
    mange = "#6b5953"
    m = Model("hound")
    body = m.bone("body", pivot=(0, 9, 0), rotation=(-8, 0, 0))

    def trunk(f: Face):
        f.fill(skin)
        f.speckle(skin_light, mange, 161, 5)
        if f.name in ("left", "right"):
            for x in range(3, 9, 2):
                f.col(x, skin_dark, 1, 4)  # ribs
        if f.name == "top":
            for y in range(0, f.h, 2):
                f.px(f.w // 2, y, skin_dark)
        if f.name == "bottom":
            f.fill(skin_dark)

    body.cube((-2.5, 7, -6), (5, 5, 12), trunk, name="trunk")
    head = m.bone("head", parent="body", pivot=(0, 11, -6))

    def skull(f: Face):
        f.fill(skin)
        f.speckle(None, mange, 162, 4)
        if f.name == "front":
            f.px(0, 1, "#2a1a16"); f.px(3, 1, "#2a1a16")

    head.cube((-2, 9.5, -10), (4, 4, 4), skull, glow={"front": dots([(0, 1), (3, 1)], "#ff7030")}, name="skull")

    def snout(f: Face):
        f.fill(skin)
        f.speckle(None, skin_dark, 163, 4)
        if f.name == "front":
            f.rect(0, 0, f.w, 1, "#3a2a26")
            f.px(1, 0, "#1a1010")
        if f.name in ("left", "right"):
            f.row(f.h - 1, "#e0d8c0")  # teeth
            for x in range(0, f.w, 2):
                f.px(x, f.h - 1, "#3a1a1a")

    head.cube((-1.5, 10, -14), (3, 2, 4), snout, name="snout")
    jaw = m.bone("jaw", parent="head", pivot=(0, 10, -10))

    def lower(f: Face):
        f.fill(skin_dark)
        if f.name in ("left", "right"):
            f.row(0, "#e0d8c0")
            for x in range(1, f.w, 2):
                f.px(x, 0, "#3a1a1a")
        if f.name == "top":
            f.fill("#5a2a2a")

    jaw.cube((-1.5, 9, -13.6), (3, 1, 4), lower, name="jaw")
    for x in (-2, 1):
        head.cube((x, 13, -8), (1, 2, 1), fill(skin_dark), rotation=(-35, 0, 0), pivot=(x + 0.5, 13, -7.5), name="ear")
    head.cube((-2.6, 8.8, -7.4), (5, 4, 1), chain(fill("#3a2a20"), only(("front",), dots([(0, 1), (2, 2), (4, 1)], "#9a9a92"))), name="collar")
    for name, x, z in (("front_right_leg", -1.8, -4.5), ("front_left_leg", 1.8, -4.5)):
        leg = m.bone(name, parent="body", pivot=(x, 8, z))
        leg.cube((x - 1, 0, z - 1), (2, 8, 2), chain(cloth(skin, None, skin_dark, 164, 4), sides(band(6, 8, skin_dark))), name=name)
    for name, x in (("hind_right_leg", -1.8), ("hind_left_leg", 1.8)):
        leg = m.bone(name, parent="body", pivot=(x, 9, 4.5), rotation=(-20, 0, 0))
        leg.cube((x - 1, 4, 3.5), (2, 5, 2), cloth(skin, None, mange, 165, 4), name=name)
        shin = m.bone(name.replace("_leg", "_shin"), parent=name, pivot=(x, 4, 4.5), rotation=(26, 0, 0))
        shin.cube((x - 1, -0.6, 3.5), (2, 5, 2), chain(cloth(skin, None, skin_dark, 166, 4), sides(band(3, 5, skin_dark))), name=name + "_shin")
    tail = m.bone("tail", parent="body", pivot=(0, 11, 6), rotation=(38, 0, 0))
    tail.cube((-0.5, 4, 5.5), (1, 7, 1), fill(skin_dark), name="tail")
    pack(m)
    return m


# The bodies, the models of each (looks of the orderly) and their animation sets.
MODELS = {
    "orderly": build_orderly,
    "orderly_rust": build_orderly_rust,
    "orderly_silence": build_orderly_silence,
    "orderly_depth": build_orderly_depth,
    "orderly_pines": build_orderly_pines,
    "brute": build_brute,
    "listener": build_listener,
    "crawler": build_crawler,
    "whisperer": build_whisperer,
    "shelest": build_shelest,
    "stoker": build_stoker,
    "librarian": build_librarian,
    "machinist": build_machinist,
    "huntsman": build_huntsman,
    "hound": build_hound,
}
