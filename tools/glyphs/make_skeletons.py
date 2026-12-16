"""Builds app/src/main/assets/glyphs/skeletons.txt: the stroke skeletons of the key letters (#487).

Every letter and digit the shipped layouts show on a key (their labels and long-press letters, in
small and capital form) is drawn in an ordinary font, thinned to its one-pixel skeleton and traced
into polylines: the middle lines of its strokes. The keyboard redraws those lines in a key letter
style (Dial, Blade, Block, Circuit, Organic; ui/letters in the app), so the letters stay the real
letters. A character the asset has no skeleton for is drawn in the normal font.

Run (Python 3.11+ with numpy, scipy, scikit-image and Pillow; see README.md for the fonts):
  python -I tools/glyphs/make_skeletons.py --font-latin NotoSans-Regular.ttf \\
      --font-hebrew NotoSansHebrew-Regular.ttf

Output, one line per character (UTF-8, tab-separated):
  <char> <stroke width> <smallest counter> <strokes> <dots> <joints>
Units are 1/1000 of the Latin font's em; x runs right from the middle of the character's advance,
y down from the baseline. <strokes> are ';'-separated, each "<start><end> x,y x,y ...", where an end
is F (free), J (a junction with other strokes) or L (a closed loop, both ends). <dots> and <joints>
are space-separated points. <smallest counter> is the radius of the smallest enclosed counter
(the hole of o, e, a), 0 for none: styles keep it open.
"""
from __future__ import annotations

import argparse
import unicodedata
import xml.etree.ElementTree as ET
from dataclasses import dataclass
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFont
from scipy import ndimage
from skimage.measure import approximate_polygon
from skimage.morphology import skeletonize

ROOT = Path(__file__).resolve().parents[2]
LAYOUTS = ROOT / "app" / "src" / "main" / "res" / "xml"
OUT = ROOT / "app" / "src" / "main" / "assets" / "glyphs" / "skeletons.txt"

TILE = 256           # the tile a glyph is drawn in, px
CAP_PX = 100.0       # cap height of H (and the height of Hebrew he) in the tile
BASELINE = 172.0
SPUR_K = 1.6         # junction->free branches shorter than this x the local radius are pruned
END_EXTEND = 0.35    # free ends lost by thinning grow back by this x the stroke width
SMOOTH_WIN = 5       # moving average along the traced pixels, px
KEEP_TOL = 0.6       # simplification kept in the asset, px; each style simplifies further


# ----------------------------------------------------------------- fonts ---
def is_hebrew(ch: str) -> bool:
    return "֐" <= ch <= "׿"


def sized_font(path: Path, ref: str) -> ImageFont.FreeTypeFont:
    probe = ImageFont.truetype(str(path), 200)
    _, top, _, bottom = probe.getbbox(ref, anchor="ls")
    return ImageFont.truetype(str(path), round(200 * CAP_PX / (bottom - top)))


@dataclass
class Fonts:
    latin: ImageFont.FreeTypeFont
    hebrew: ImageFont.FreeTypeFont
    latin_cmap: set
    hebrew_cmap: set

    def font_for(self, ch: str) -> ImageFont.FreeTypeFont:
        return self.hebrew if is_hebrew(ch) else self.latin

    def has(self, ch: str) -> bool:
        return ord(ch) in (self.hebrew_cmap if is_hebrew(ch) else self.latin_cmap)

    @property
    def unit(self) -> float:
        """Pixels per output unit's thousand: the Latin font's em in the tile."""
        return float(self.latin.size)


def cmap(path: Path) -> set:
    from fontTools.ttLib import TTFont
    return set(TTFont(str(path)).getBestCmap())


def render(fonts: Fonts, ch: str) -> np.ndarray:
    """The glyph as a bool mask, centred on its advance, on the fixed baseline."""
    font = fonts.font_for(ch)
    x0 = (TILE - font.getlength(ch)) / 2
    img = Image.new("L", (TILE, TILE), 0)
    ImageDraw.Draw(img).text((x0, BASELINE), ch, font=font, fill=255, anchor="ls")
    return np.asarray(img) > 127


def stroke_width(fonts: Fonts, hebrew: bool) -> float:
    mask = render(fonts, "ה" if hebrew else "H")
    return 2.0 * float(np.median(ndimage.distance_transform_edt(mask)[skeletonize(mask)]))


def smallest_counter(mask: np.ndarray) -> float:
    """Radius of the largest disc in the smallest enclosed hole, px; 0 when there is none."""
    labels, n = ndimage.label(~mask)
    if n == 0:
        return 0.0
    edge = set(np.unique(np.concatenate([labels[0], labels[-1], labels[:, 0], labels[:, -1]])))
    dist = ndimage.distance_transform_edt(~mask)
    radii = [float(dist[labels == k].max()) for k in range(1, n + 1) if k not in edge]
    return min(radii) if radii else 0.0


# -------------------------------------------------------- skeleton graph ---
@dataclass(eq=False)
class Edge:
    a: int | None
    b: int | None
    pts: np.ndarray          # (N, 2) x, y
    closed: bool = False


@dataclass(eq=False)
class Graph:
    nodes: dict
    edges: list
    dots: list
    sw: float
    dt: np.ndarray

    def degree(self) -> dict:
        deg = {n: 0 for n in self.nodes}
        for e in self.edges:
            if not e.closed:
                deg[e.a] += 1
                deg[e.b] += 1
        return deg


NB4 = ((-1, 0), (1, 0), (0, -1), (0, 1))
DIAG = ((-1, -1), (-1, 1), (1, -1), (1, 1))


def neighbor_map(skel: np.ndarray) -> dict:
    """8-neighbourhood without redundant diagonals (avoids fake junctions on stairs)."""
    pix = {(int(y), int(x)) for y, x in zip(*np.nonzero(skel))}
    nb = {}
    for y, x in pix:
        n = [(y + dy, x + dx) for dy, dx in NB4 if (y + dy, x + dx) in pix]
        n += [(y + dy, x + dx) for dy, dx in DIAG
              if (y + dy, x + dx) in pix and (y + dy, x) not in pix and (y, x + dx) not in pix]
        nb[(y, x)] = n
    return nb


def flood(start, allowed: set, nb: dict) -> list:
    seen, stack = {start}, [start]
    while stack:
        for q in nb[stack.pop()]:
            if q in allowed and q not in seen:
                seen.add(q)
                stack.append(q)
    return list(seen)


def classify_nodes(nb: dict):
    """Endpoints and junction clusters become graph nodes; lone pixels become dots."""
    pix2node, node_pos, dots = {}, {}, []
    for p, n in sorted(nb.items()):
        if not n:
            dots.append((p[1], p[0]))
        elif len(n) == 1:
            pix2node[p] = len(node_pos)
            node_pos[len(node_pos)] = (p[1], p[0])
    junction = {p for p, n in nb.items() if len(n) >= 3}
    for p in sorted(junction):
        if p in pix2node:
            continue
        cluster = flood(p, junction, nb)
        nid = len(node_pos)
        for q in cluster:
            pix2node[q] = nid
        node_pos[nid] = (float(np.mean([q[1] for q in cluster])), float(np.mean([q[0] for q in cluster])))
    return pix2node, node_pos, dots


def walk(nb, pix2node, start, first, used) -> list:
    path, prev, cur = [start, first], start, first
    used.add(frozenset((start, first)))
    while cur not in pix2node:
        nxt = [q for q in nb[cur] if q != prev and frozenset((cur, q)) not in used]
        if not nxt:
            break
        prev, cur = cur, nxt[0]
        used.add(frozenset((prev, cur)))
        path.append(cur)
    return path


def to_xy(path) -> np.ndarray:
    return np.array([(p[1], p[0]) for p in path], dtype=float)


def trace_edges(nb, pix2node, node_pos):
    used, edges = set(), []
    for s in sorted(pix2node):
        for q in nb[s]:
            if pix2node.get(q) == pix2node[s] or frozenset((s, q)) in used:
                continue
            path = walk(nb, pix2node, s, q, used)
            if path[-1] not in pix2node:
                continue
            pts = to_xy(path)
            a, b = pix2node[s], pix2node[path[-1]]
            pts[0], pts[-1] = node_pos[a], node_pos[b]
            edges.append(Edge(a, b, pts))
    return edges, {p for e in used for p in e}


def trace_cycles(nb, pix2node, seen) -> list:
    """Closed loops with no junction (O, 0, samekh) are never reached from a node."""
    cycles = []
    for p in sorted(nb):
        if p in seen or p in pix2node or len(nb[p]) != 2:
            continue
        path, prev, cur = [p], None, p
        while len(path) < 100000:
            seen.add(cur)
            nxt = [q for q in nb[cur] if q != prev]
            if not nxt or nxt[0] == p:
                break
            prev, cur = cur, nxt[0]
            path.append(cur)
        if len(path) > 2:
            cycles.append(Edge(None, None, to_xy(path), closed=True))
    return cycles


def path_len(pts: np.ndarray) -> float:
    return float(np.hypot(*np.diff(pts, axis=0).T).sum()) if len(pts) > 1 else 0.0


def prune_spurs(g: Graph) -> None:
    """Drop junction->free branches that stay inside the junction's inscribed disc."""
    changed = True
    while changed:
        changed = False
        deg = g.degree()
        for e in [e for e in g.edges if not e.closed and e.a != e.b]:
            for end, other in ((e.a, e.b), (e.b, e.a)):
                if deg[end] != 1 or deg[other] < 3:
                    continue
                x, y = g.nodes[other]
                yi, xi = int(round(y)), int(round(x))
                radius = float(g.dt[max(yi - 1, 0):yi + 2, max(xi - 1, 0):xi + 2].max())
                if path_len(e.pts) <= SPUR_K * max(radius, 1.0):
                    g.edges.remove(e)
                    changed = True
                    break
            if changed:
                break


def merge_degree2(g: Graph) -> None:
    """Join the two edges at every degree-2 node so strokes run through corners."""
    while True:
        deg = g.degree()
        node = next((n for n, k in deg.items() if k == 2), None)
        if node is None:
            return
        inc = [e for e in g.edges if not e.closed and node in (e.a, e.b)]
        if len(inc) == 1:                      # a self-loop alone: pure cycle
            e = inc[0]
            e.a = e.b = None
            e.closed, e.pts = True, e.pts[:-1]
            continue
        e1, e2 = inc
        p1, o1 = (e1.pts, e1.a) if e1.b == node else (e1.pts[::-1], e1.b)
        p2, o2 = (e2.pts, e2.b) if e2.a == node else (e2.pts[::-1], e2.a)
        g.edges.remove(e1)
        g.edges.remove(e2)
        g.edges.append(Edge(o1, o2, np.vstack([p1, p2[1:]])))


def extract_dots(g: Graph) -> None:
    deg, keep = g.degree(), []
    for e in g.edges:
        length = path_len(e.pts)
        tiny_open = not e.closed and deg[e.a] == 1 and deg[e.b] == 1 and length < 1.2 * g.sw
        tiny_loop = e.closed and length < 2.5 * g.sw
        if tiny_open or tiny_loop:
            g.dots.append(tuple(e.pts.mean(axis=0)))
        else:
            keep.append(e)
    g.edges = keep


def extended(end: np.ndarray, inner: np.ndarray, dist: float) -> np.ndarray:
    v = end - inner
    n = float(np.hypot(*v))
    return end if n < 1e-6 else end + v / n * dist


def extend_free_ends(g: Graph) -> None:
    deg, ext = g.degree(), END_EXTEND * g.sw
    for e in g.edges:
        if e.closed or len(e.pts) < 3:
            continue
        k = min(6, len(e.pts) - 1)
        if deg[e.a] == 1:
            e.pts = np.vstack([extended(e.pts[0], e.pts[k], ext), e.pts])
        if deg[e.b] == 1:
            e.pts = np.vstack([e.pts, extended(e.pts[-1], e.pts[-1 - k], ext)])


def rotate_to_top(pts: np.ndarray) -> np.ndarray:
    return np.roll(pts, -int(np.argmin(pts[:, 1] * 1000 + pts[:, 0])), axis=0)


def smooth(pts: np.ndarray, closed: bool) -> np.ndarray:
    win = SMOOTH_WIN
    if len(pts) < win + 2:
        return pts
    k = np.ones(win) / win
    if closed:
        pad = np.vstack([pts[-win:], pts, pts[:win]])
    else:
        pad = np.vstack([np.repeat(pts[:1], win, 0), pts, np.repeat(pts[-1:], win, 0)])
    out = np.stack([np.convolve(pad[:, i], k, mode="same") for i in (0, 1)], axis=1)[win:-win]
    if not closed:
        out[0], out[-1] = pts[0], pts[-1]
    return out


def kept(pts: np.ndarray, closed: bool) -> np.ndarray:
    """Smoothed and lightly simplified; a closed loop ends where it starts."""
    pts = smooth(pts, closed)
    if closed:
        pts = np.vstack([pts, pts[:1]])
    out = approximate_polygon(pts, KEEP_TOL)
    return out if len(out) >= 2 else pts[[0, -1]]


# ------------------------------------------------------------- output ---
def glyph_line(fonts: Fonts, ch: str, sw: float) -> str:
    mask = render(fonts, ch)
    nb = neighbor_map(skeletonize(mask))
    pix2node, node_pos, dots = classify_nodes(nb)
    edges, seen = trace_edges(nb, pix2node, node_pos)
    edges += trace_cycles(nb, pix2node, seen)
    g = Graph(node_pos, edges, dots, sw, ndimage.distance_transform_edt(mask))
    prune_spurs(g)
    merge_degree2(g)
    extract_dots(g)
    extend_free_ends(g)

    unit = fonts.unit

    def num(v: float) -> str:
        return str(int(round(v / unit * 1000)))

    def point(x: float, y: float) -> str:
        return f"{num(x - TILE / 2)},{num(y - BASELINE)}"

    deg = g.degree()
    kind = {n: ("F" if k == 1 else "J") for n, k in deg.items()}
    strokes = []
    for e in g.edges:
        if e.closed:
            pts, ends = kept(rotate_to_top(e.pts), True), "LL"
        else:
            pts, ends = kept(e.pts, False), kind[e.a] + kind[e.b]
        strokes.append(ends + " " + " ".join(point(x, y) for x, y in pts))
    dot_text = " ".join(point(x, y) for x, y in g.dots)
    joints = " ".join(point(*g.nodes[n]) for n, k in sorted(deg.items()) if k >= 3)
    return "\t".join([ch, num(sw), num(smallest_counter(mask)), ";".join(strokes), dot_text, joints])


def layout_chars() -> list:
    """Letters and digits on the shipped layouts' keys and long presses, small and capital."""
    found = set()
    for path in sorted(LAYOUTS.glob("layout_*.xml")):
        for key in ET.parse(path).iter("key"):
            for attr in ("l", "lp"):
                found.update(key.get(attr, ""))
    chars = set()
    for c in found:
        if unicodedata.category(c).startswith("L") or c in "0123456789":
            chars.update(f for f in (c, c.lower(), c.upper()) if len(f) == 1)
    return sorted(chars)


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--font-latin", type=Path, required=True, help="Noto Sans Regular (Latin, Cyrillic, digits)")
    ap.add_argument("--font-hebrew", type=Path, required=True, help="Noto Sans Hebrew Regular")
    ap.add_argument("--out", type=Path, default=OUT)
    args = ap.parse_args()
    fonts = Fonts(sized_font(args.font_latin, "H"), sized_font(args.font_hebrew, "ה"),
                  cmap(args.font_latin), cmap(args.font_hebrew))
    widths = {False: stroke_width(fonts, False), True: stroke_width(fonts, True)}
    chars = [c for c in layout_chars() if fonts.has(c)]
    lines = [
        "# Key letter skeletons (#487), made by tools/glyphs/make_skeletons.py from Noto Sans and",
        "# Noto Sans Hebrew (SIL Open Font License 1.1, see NOTICE.txt). Do not edit by hand.",
        "# char, stroke width, smallest counter, strokes, dots, joints; 1/1000 em, y down from the baseline.",
    ]
    lines += [glyph_line(fonts, c, widths[is_hebrew(c)]) for c in chars]
    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text("\n".join(lines) + "\n", encoding="utf-8", newline="\n")
    print(f"{args.out}: {len(chars)} characters, {args.out.stat().st_size} bytes")


if __name__ == "__main__":
    main()
