"""The knots of the knowledge base. K[id]() returns the frames, one per step; a frame is the arguments of rope.picture()."""
from rope import *
K = {}
def knot(f): K[f.__name__] = f; return f
def ends(P): return (0, len(P) - 1)
def frame(ropes, poles=(), box=(220, 165), arrow=None, **kw): return dict(ropes=ropes, poles=poles, box=box, arrow=arrow, **kw)
def whole(ro): return [(q, 0, len(q.p) - 1, None) for q in ro]
def part(q, a, b, start=0):
    """Rope q up to control point b; what was added after control point a is new."""
    return (q, q.marks[start], q.marks[b], q.marks[a])
def cyl(cx, cy, axis='x'):
    """Points around a bar: along it, the angle (0 = front, 90 = top or right side, 180 = behind), distance from the axis."""
    def P(s, th, ro):
        a, b = ro * math.sin(math.radians(th)), ro * math.cos(math.radians(th))
        return (cx + s, cy - a, b) if axis == 'x' else (cx + a, cy + s, b)
    return P
def pin_range(q, a, b): q.pin = q.pin | set(range(q.marks[a], q.marks[b] + 1)); return q

def flat_arrow(a, b):
    a, b = np.array(a, float), np.array(b, float); t = (b - a) / np.linalg.norm(b - a); n = np.array([-t[1], t[0]])
    def go(d, XY, f):
        d.polygon([XY(v) for v in (a + n * 3, b - t * 13 + n * 3, b - t * 13 + n * 9, b, b - t * 13 - n * 9, b - t * 13 - n * 3, a - n * 3)], fill=NEW, outline=(255, 255, 255), width=4)
    return go


@knot
def reef():
    top = [(8, 66), (50, 66), (88, 64), (110, 51), (128, 37), (152, 34), (174, 48), (182, 75)]
    A = [(x, y + 7) for x, y in top + [(x, 150 - y) for x, y in reversed(top[:-1])]]
    B = [(220.7 - x, y + .3) for x, y in A]
    ro = flat([A, B], 'UOUUOU OUOOUO', pins=[ends(A), ends(B)])
    a, b = relax(ro, it=50); t = relax(ro, it=900)
    # A half knot is the lower half of the picture: the upper ends still stand apart
    n, m = 7, 7
    s1 = [(8, 88), (50, 88), (84, 92), (106, 106), (128, 121), (156, 118), (176, 96), (186, 62), (190, 25)]
    s2 = [(220 - x, y + .3) for x, y in s1]
    h = relax(flat([s1, s2], 'UOU OUO', pins=[ends(s1), ends(s2)]), it=40)
    return [frame([part(h[0], 2, 8), part(h[1], 2, 8)]),
            frame([(a, 0, len(a.p) - 1, a.marks[8]), (b, 0, len(b.p) - 1, b.marks[8])]),
            frame(whole((a, b))), frame(whole(t))]


E8 = [(8, 82), (50, 82), (92, 82), (128, 80), (152, 67), (155, 45), (134, 31), (108, 41), (90, 61), (74, 85), (58, 109), (40, 117), (26, 103), (25, 77), (38, 55), (62, 48), (88, 54), (108, 65), (122, 83), (134, 107), (142, 129)]

@knot
def eight():
    P = [(x + 25, y) for x, y in E8]
    ro = flat([P], 'OUOUOUOU', pins=[ends(P)]); q = relax(ro, it=40)[0]
    P2 = P[:-2] + [(170, 82), (212, 82)]
    t = relax(ro, it=1500)
    return [frame([part(q, 3, 10)], arrow=(q, q.marks[10])), frame([part(q, 10, 14)], arrow=(q, q.marks[14])),
            frame([part(q, 14, 20)], arrow=(q, q.marks[20])), frame(whole(t))]


BOW = [(100, 4), (100, 26), (100, 46), (120, 56), (126, 74), (116, 92), (100, 98), (84, 92), (74, 74), (80, 56), (103, 45), (120, 34), (138, 40), (150, 62), (154, 95), (145, 125), (110, 144), (75, 140), (60, 122), (70, 108), (88, 102), (96, 88), (98, 74), (93, 60), (88, 48), (84, 34), (88, 20), (97, 12), (118, 18), (128, 30), (129, 44), (122, 58), (112, 68), (106, 84), (104, 98), (104, 120)]
BOX = (-35, 0, 290, 217)

@knot
def bowline():
    P = [((x - 100) * 1.45 + 110, y * 1.4 + 4) for x, y in BOW]
    ro = flat([P], 'OUUOOUOUUOUOOU', pins=[ends(P)]); q = relax(ro, it=40)[0]
    pin_range(ro[0], 13, 18)
    t = relax(ro, it=1200)
    return [frame([part(q, 2, 11)], box=BOX, arrow=(q, q.marks[11])), frame([part(q, 11, 24)], box=BOX, arrow=(q, q.marks[24])),
            frame([part(q, 24, 30)], box=BOX, arrow=(q, q.marks[30])), frame([part(q, 30, 35)], box=BOX, arrow=(q, q.marks[35])),
            frame(whole(t), box=BOX)]


def hitch(P, rad, r, n=1, k=1.0):
    """n turns around a bar, a riding turn back over them and the end tucked under it: a clove hitch (n=1), a rolling hitch (n=2)."""
    p = 2.35 * r * k; lo, hi = rad + 1.1 * r, rad + 3.4 * r; out = []
    x = -.5 * p
    for i in range(n):
        out += [P(x, -60, lo), P(x - .12 * p, 0, lo), P(x - .3 * p, 70, lo), P(x - .55 * p, 130, lo), P(x - .8 * p, 200, lo)]
        x -= 1.1 * p
    L, Rr = x, 1.25 * p
    out += [P(L, -80, lo), P(L + .22 * (Rr - L), -38, hi), P((L + Rr) / 2, 0, hi), P(L + .78 * (Rr - L), 38, hi), P(Rr, 80, lo)]
    out += [P(Rr + .2 * p, 150, lo), P(Rr + .25 * p, 220, lo), P(Rr + .1 * p, 285, lo), P(Rr - .5 * p, 340, lo), P(.35 * p, 385, lo), P(.3 * p, 430, lo)]
    return out


@knot
def clove():
    c = cyl(110, 82); r = 6
    P = [(116, 162, 8), (106, 125, 24)] + hitch(c, 22, r, 1, 1.25) + [(114, 40, 14), (116, 4, 6)]
    q = Rope(P, r=r, pin=ends(P)); po = [Pole((-5, 82), (225, 82), 22)]
    a = relax([q], po, it=60)[0]; t = relax([q], po, it=700)
    return [frame([part(a, 0, 6)], po, arrow=(a, a.marks[6])), frame([part(a, 6, 12)], po, arrow=(a, a.marks[12])),
            frame([part(a, 12, len(P) - 1)], po, arrow=None), frame(whole(t), po)]


@knot
def constrictor():
    c = cyl(110, 82); r = 6; p = 2.9 * r; R0 = 22; lo, mid, hi = R0 + 1.1 * r, R0 + 3.2 * r, R0 + 5.2 * r
    P = [(116, 162, 8), (108, 125, 24), c(-.35 * p, -50, lo + 1), c(-.6 * p, 0, lo + 5), c(-1.0 * p, 60, lo), c(-1.2 * p, 130, lo), c(-1.35 * p, 200, lo)]
    P += [c(-1.5 * p, -85, lo), c(-1.0 * p, -40, hi), c(0, 0, hi), c(.9 * p, 45, mid), c(1.35 * p, 85, lo), c(1.5 * p, 150, lo), c(1.5 * p, 220, lo)]
    P += [c(1.3 * p, 285, lo), c(.4 * p, 302, mid), c(-.5 * p, 312, mid + 3), c(-1.0 * p, 338, mid - 4), c(-.75 * p, 365, lo - 1), c(0, 392, lo), c(.35 * p, 430, lo), (118, 40, 14), (120, 4, 6)]
    q = Rope(P, r=r, pin=ends(P)); po = [Pole((-5, 82), (225, 82), R0)]
    a = relax([q], po, it=45)[0]; t = relax([q], po, it=900)
    return [frame([part(a, 0, 6)], po, arrow=(a, a.marks[6])), frame([part(a, 6, 13)], po, arrow=(a, a.marks[13])),
            frame([part(a, 13, len(P) - 1)], po), frame(whole(t), po)]


def tree_hitch(n, box):
    """The line goes round a tree and the end is hitched to the line itself."""
    r = 5; T = Pole((36, -10), (36, 200), 24); t = cyl(36, 0, 'y'); y = 78
    c = cyl(138 if n == 1 else 146, y)
    S = [(262, y, 0), (200, y, 0), (90, y, 0), (68, y, 14), t(y, 35, 30), t(y, -20, 30), t(y + 3, -70, 30), t(y + 8, -120, 30), t(y + 14, 180, 30), t(y + 18, 130, 30), (72, y + 24, -14), (98, y + 24, 2)]
    H = hitch(c, r, r, n, 1.25)
    E = [(c(0, 0, 0)[0] + 5, y - 24, 4), (c(0, 0, 0)[0] + 12, y - 46, 2)]
    P = S + H + E
    q = Rope(P, r=r, pin=ends(P)); pin_range(q, 0, 2)
    a = relax([q], [T], it=45)[0]; g = relax([q], [T], it=420)[0]
    return a, g, [T], len(S), len(P) - 1

@knot
def halfhitch():
    box = (0, 18, 180, 135); a, g, po, s, e = tree_hitch(1, box)
    return [frame([part(a, 2, s - 1)], po, box, (a, a.marks[s - 1])), frame([part(a, s - 1, s + 6)], po, box, (a, a.marks[s + 6])),
            frame([part(a, s + 6, e)], po, box), frame(whole([g]), po, box)]

@knot
def tautline():
    box = (0, 18, 187, 140); a, g, po, s, e = tree_hitch(2, box)
    return [frame([part(a, 2, s - 1)], po, box, (a, a.marks[s - 1])), frame([part(a, s - 1, s + 9)], po, box, (a, a.marks[s + 9])),
            frame([part(a, s + 9, e)], po, box), frame(whole([g]), po, box)]


def prusik_loop(n, it, y=48):
    """A loop of thin cord with n turns on a thick rope."""
    R0, r = 7.5, 3.4; c = cyl(110, y); lo, hi = R0 + 1.05 * r, R0 + 3.6 * r; p = 2.12 * r
    side = [(103.5, y + 70, 3), (105.5, y + 38, 6), c(-1.1 * r, -55, lo + 2)]
    for i in range(n):
        x = -1.1 * r - i * p
        side += [c(x, 0, lo), c(x, 90, lo), c(x, 180, lo)] + ([c(x - p * .5, 270, lo)] if i < n - 1 else [])
    x = -1.1 * r - (n - 1) * p
    side += [c(x - .9 * p, 262, lo + 1), c(x - .7 * p, 300, hi), c(x * .5, 312, hi)]
    mir = [(220 - a, b, z) for a, b, z in reversed(side)]
    P = side + mir; q = Rope(P, BLUE, r=r, ds=1.7, pin=ends(P)); m = Rope([(-5, y, 0), (110, y, 0), (225, y, 0)], r=R0)
    m.pin = set(range(len(m.p)))
    return relax([m, q], it=it)

def loop_tail(q, y1=150):
    """Closes the lower ends of the cord into a loop with a small joining knot."""
    a, b = q.p[0], q.p[-1]
    return Rope([a + [0, -.5, 0], (a[0] - 1, a[1] + 8, 1), (102, y1 - 8, 0), (110, y1, 0), (118, y1 - 8, 0), (b[0] + 1, b[1] + 8, 1), b + [0, -.5, 0]], BLUE, r=q.r, ds=1.7)

@knot
def prusik():
    box = (18, -2, 192, 144); out = []
    y = 48; m = Rope([(-5, y, 0), (110, y, 0), (225, y, 0)], r=7.5)
    lp = [(103, y + 88, 0), (98, y + 40, -4), (97, y, -14), (99, y - 22, -10), (110, y - 32, -8), (121, y - 22, -10), (123, y, -14), (122, y + 40, -4), (117, y + 88, 0), (110, y + 94, 0), (103, y + 88, 0)]
    q0 = Rope(lp, BLUE, r=3.4, ds=1.7)
    out.append(frame(whole([m, q0]), box=box))
    for n, it in ((1, 60), (2, 40), (3, 40), (3, 260)):
        m2, q = prusik_loop(n, it, y); new = 0 if it != 260 else None
        t = loop_tail(q, y + 94)
        out.append(frame([(m2, 0, len(m2.p) - 1, None), (q, 0, len(q.p) - 1, None), (t, 0, len(t.p) - 1, None)], box=box))
    return out


@knot
def grapevine():
    r = 5; h = r * 1.02; cx = 40; q = 3.35 * r
    def half(sg, cx=cx):
        y0, z0 = -h, 0
        P = [(-150, y0, 0), (-60, y0, 0), (0, y0, 0), (cx - 14, y0, 0), (cx + 10, y0, 0), (cx + 24, y0 - 1, 1)]
        # coils back towards the start, around both ropes: over the front going down
        n = 2; N = 8 * n
        for i in range(1, N + 1):
            a = math.radians(-90 + 360 * i / 8); x = cx + 24 - 6 - (i / N) * (2.25 * r * n + 3)
            P.append((x, q * math.sin(a), 2.2 + q * math.cos(a)))
        P += [(cx - 16, -2, 9.4), (cx - 2, 0, 9.2), (cx + 14, 1, 9.2), (cx + 30, 2, 9.5), (cx + 52, 6, 8)]
        return [(110 + sg * x, 82 + sg * y, z) for x, y, z in P]
    A, B = half(1), half(-1)
    a, b = Rope(A, ORANGE, r), Rope(B, BLUE, r)
    a2, b2 = relax([a, b], it=60)
    t = relax([Rope(half(1, 21), ORANGE, r), Rope(half(-1, 21), BLUE, r)], it=500)
    box = (15, 11, 190, 142); e = len(A) - 1
    sa, sb = Rope([(-40, 77, 0), (60, 77, 0), (172, 77, 0)], ORANGE, r), Rope([(260, 87, 0), (160, 87, 0), (50, 87, 0)], BLUE, r)
    sB = Rope([(260, 87, 0), (160, 87, 0), (15, 87, 0)], BLUE, r)
    return [frame(whole([sa, sb]), box=box), frame([(b2, 0, b2.marks[4], None), (sB, 0, len(sB.p) - 1, None), part(a2, 4, 21)][1:], box=box, arrow=(a2, a2.marks[21])),
            frame([(sB, 0, len(sB.p) - 1, None), part(a2, 21, e)], box=box), frame([(a2, 0, len(a2.p) - 1, None), part(b2, 4, e)], box=box), frame(whole(t), box=box)]


@knot
def timber():
    r = 5; R0 = 27; c = cyl(100, 96); lo = R0 + 1.05 * r; mid = R0 + 3.2 * r
    P = [(100, -8, 0), (100, 30, 0), c(0, 100, lo + 4), c(1, 140, lo), c(3, 190, lo), c(6, 240, lo), c(9, 285, lo + 3), c(11, 325, mid), c(12, 360, mid), c(12, 400, mid), c(11, 425, mid + 2)]
    P += [(108, 48, 26), (96, 42, 18), (88, 40, 2), (96, 38, -13), (112, 42, -10), (124, 50, 6)]
    n = 3; N = 8 * n; hel = []
    for i in range(N + 1):
        th = 62 - 128 * i / N; f = math.radians(60 + 360 * i / 8); d = 2.12 * r
        hel.append(c(12 + d * math.cos(f - 1.0), th, mid + d * math.sin(f - 1.0) * -1))
    P += hel + [c(26, -78, lo + 2), c(40, -84, lo)]
    q = Rope(P, r=r, pin=ends(P)); po = [Pole((-5, 96), (225, 96), R0)]
    a = relax([q], po, it=40)[0]; t = relax([q], po, it=350); e = len(P) - 1
    return [frame([part(a, 1, 10)], po, arrow=(a, a.marks[10])), frame([part(a, 10, 16)], po, arrow=(a, a.marks[16])),
            frame([part(a, 16, e)], po), frame(whole(t), po)]


def twin(c, r, gap=1.06):
    """Two strands side by side along the centre line c."""
    T = np.gradient(c, axis=0); n = np.stack([-T[:, 1], T[:, 0], 0 * T[:, 0]], 1); n /= np.linalg.norm(n, axis=1)[:, None] + 1e-9
    return c + n * r * gap, c - n * r * gap

def cap(a, b, d, k=5):
    m = (a + b) / 2; v = (a - b) / 2; d = d / np.linalg.norm(d) * np.linalg.norm(v)
    return [m + v * math.cos(t) + d * math.sin(t) for t in np.linspace(0, math.pi, k + 2)[1:-1]]

@knot
def fig8loop():
    r = 4.4; box = (0, 0, 290, 217); f = 1.42
    P = [(x * f - 2, y * f - 8) for x, y in E8[:-2]] + [(172, 128), (200, 122), (222, 116)]
    P[0] = (-12, P[0][1])
    ro = flat([P], 'OUOUOUOU', r=2.05 * r, h=1.1, pins=[ends(P)]); c = relax(ro, it=35)[0]
    def dbl(i, tip=False):
        L, Q = twin(c.p[:c.marks[i] + 1], r); d = L[-1] - L[-4]
        mid = cap(L[-1], Q[-1], d)
        if tip:
            e = c.p[-1]; mid = spline([L[-1], e + [14, 12, 0], e + [34, 18, 0], e + [54, 8, 0], e + [58, -14, 0], e + [42, -28, 0], e + [20, -22, 0], Q[-1]], 8)[2:-2]
        return Rope(np.vstack([L, mid, Q[::-1]]), ORANGE, r, dense=True), len(L)
    out = []; prev = 1
    for i in (3, 10, 14):
        q, n = dbl(i); out.append(frame(whole([q]), box=box))
    q, n = dbl(len(P) - 1, True); q.pin = {0, len(q.p) - 1}
    out.append(frame(whole(relax([q], it=15)), box=box))
    k = int(len(q.p) / 2); g = q.copy(); g.pin = {0, len(q.p) - 1} | set(range(k - 14, k + 15))
    out.append(frame(whole(relax([g], it=2500)), box=box)); return out


@knot
def sheetbend():
    r = 5.5
    B = [(18, 58), (40, 58), (90, 58), (126, 62), (140, 82), (126, 102), (90, 106), (40, 106), (-10, 106)]
    O = [(230, 74), (180, 74), (140, 76), (112, 74), (92, 62), (78, 44), (62, 36), (50, 48), (48, 82), (50, 116), (62, 130), (80, 124), (92, 106), (102, 86), (112, 62), (124, 40), (134, 14)]
    ro = flat([B, O], SHEET, r=r, colors=[BLUE, ORANGE], pins=[ends(B), ends(O)])
    b, o = relax(ro, it=40); t = relax(ro, it=700); W = (b, 0, len(b.p) - 1, None)
    return [frame([W, part(o, 1, 5)], arrow=(o, o.marks[5])), frame([W, part(o, 5, 11)], arrow=(o, o.marks[11])), frame([W, part(o, 11, 16)], arrow=(o, o.marks[16])), frame(whole(t))]
SHEET = 'OUUOUO UOOUUOUO'


@knot
def girth():
    """A strap with a sewn loop goes round the tree and through its own loop."""
    r = 5; T = Pole((44, -10), (44, 200), 28); t = cyl(44, 0, 'y'); rr = 28 + 1.1 * r; box = (0, 10, 187, 140)
    def make(x0):
        eye = [(x0, 91, 10), (x0 + 12, 78, 5), (x0 + 28, 72, 1), (x0 + 44, 77, 0), (x0 + 50, 91, 0), (x0 + 44, 105, 0), (x0 + 28, 110, 1), (x0 + 12, 104, 5), (x0 - 1, 93, 11)]
        P = eye + [t(92, 55, rr), t(92, 0, rr), t(91, -50, rr), t(90, -100, rr), t(89, -150, rr), t(88, 160, rr), t(87, 120, rr), (x0 + 6, 87, -12), (x0 + 26, 90, -6), (x0 + 46, 92, 11), (x0 + 74, 90, 8), (230, 88, 2)]
        q = Rope(P, BLUE, r=r, pin=ends(P) + (0, 8)); sew = Rope([(x0 - 12, 92.5, 18), (x0 - 2, 92, 13), (x0 + 7, 91.5, 9)], (244, 240, 230), r=7.4)
        return relax([q], [T], it=10)[0], sew
    (a, w), (b, v) = make(90), make(80); S = (w, 0, len(w.p) - 1, None)
    return [frame([part(a, 0, 11), S], [T], box), frame([part(a, 11, 16), S], [T], box, (a, a.marks[16])),
            frame([part(a, 16, 20), S], [T], box, (a, a.marks[19])), frame(whole([b, v]), [T], box)]


def joined(*parts, color=ORANGE, r=R):
    """Pieces of 3D points one after another; .at(k, i) is the node of point i of piece k."""
    D = np.vstack(parts); q = Rope(D, color, r, dense=True); off = np.r_[0, np.cumsum([len(p) for p in parts])]
    q.at = lambda k, i: q.marks[int(off[k]) + (i if i >= 0 else len(parts[k]) + i)]
    q.marks = list(q.marks); return q


@knot
def runbowline():
    r = 4.4; box = (0, 30, 262, 196); T = Pole((38, -10), (38, 230), 24); rr = 24 + 1.08 * r; f = 1.1
    B = [(-(x - 100) * f + 176, -y * f + 220) for x, y in BOW[:-1] + [(104, 112)]]
    S = [(290, 82), (235, 82), (190, 82), (130, 83), (90, 88), (66, 93), (38, 97), (10, 104), (9, 110), (38, 118), (67, 126), (100, 160), (130, 196), (160, 216)]
    P = S + B[1:]; n = len(S) - 1
    q = flat([P], RUN, r=r, pins=[ends(P) + (1, 2, 5, 6, 7, 8, 9, 10)])[0]
    i = np.arange(len(q.p)); x = q.p[:, 0]; m = (x < 72) & (i < q.marks[11])
    turn = i[m][np.argmin(x[m])]
    z = np.sqrt(np.maximum(0, rr ** 2 - (x - 38) ** 2)); q.p[m, 2] = np.where(i[m] < turn, -z[m], z[m])
    a = relax([q], [T], it=30)[0]
    q.pin = {0, len(q.p) - 1} | {q.marks[1]}; t = relax([q], [T], it=450)[0]
    e = len(P) - 1
    return [frame([part(a, 1, 12)], [T], box, (a, a.marks[12])), frame([part(a, 12, n + 17)], [T], box, (a, a.marks[n + 17])),
            frame([part(a, n + 17, e)], [T], box), frame(whole([t]), [T], box)]
RUN = 'OU OUUOOUOU OU UOUOOU'


@knot
def trucker():
    r = 4.7; box = (0, 4, 298, 223); T = Pole((272, 0), (272, 260), 13); rr = 13 + 1.1 * r
    P = [(-10, 120), (50, 120), (96, 120), (134, 119), (152, 104), (150, 78), (132, 60), (104, 56), (78, 74), (69, 100), (68, 125), (72, 150), (90, 156), (102, 140), (107, 118), (118, 101), (138, 90), (165, 78), (190, 74), (203, 88), (192, 104), (166, 103), (142, 105), (130, 113), (124, 125), (123, 144), (138, 166), (180, 172), (230, 172), (255, 170), (272, 168), (288, 160), (288, 104), (272, 96), (255, 92), (235, 91), (212, 90), (192, 89), (178, 84), (172, 68), (184, 50), (208, 48), (222, 62)]
    q = flat([P], TRUCK, r=r, pins=[ends(P)])[0]; w = q.marks
    # round the post: behind it on the way there, in front on the way back
    x = q.p[:, 0]; i = np.arange(len(x)); m = (x > 252) & (i < w[35]); turn = (w[31] + w[32]) // 2
    z = np.sqrt(np.maximum(0, rr ** 2 - (x - 272) ** 2)); q.p[m, 2] = np.where(i[m] < turn, -z[m], z[m])
    def c(s, th, ro): return (232 + s, 91 + ro * math.sin(math.radians(th)), ro * math.cos(math.radians(th)))
    H = hitch(c, r, r, 1, 1.2)
    tail = spline([tuple(q.p[-1]), (228, 74, 8)] + H + [(238, 112, 4), (240, 134, 2)], 8)[1:]
    J = joined(q.p, tail, r=r); at = lambda k: J.at(0, w[k])
    J.pin = {0, len(J.p) - 1} | set(range(at(34), at(36)))
    a = relax([J], [T], it=30)[0]
    def upto(k0, k1): return (a, 0, k1, k0)
    return [frame([upto(at(3), at(11))], [], box, (a, at(11))), frame([upto(at(11), at(27))], [], box, (a, at(27))),
            frame([upto(at(27), at(35))], [T], box, (a, at(35))), frame([upto(at(35), at(41))], [T], box, (a, at(41))),
            frame([upto(at(41), len(a.p) - 1)], [T], box)]
TRUCK = 'OUUOO UOU UO UO UO'


@knot
def bunny():
    r = 3.9; box = (0, 6, 290, 217)
    P = [(-12, 120), (50, 120), (100, 121), (150, 119), (182, 104), (190, 75), (172, 46), (130, 35), (92, 48), (73, 80), (69, 120), (73, 150), (92, 168), (112, 152), (122, 120), (138, 92), (165, 74), (192, 68), (218, 68)]
    c = flat([P], 'OU O UO U', r=2 * r, h=1.15, pins=[ends(P)])[0]; w = c.marks
    n = len(P) - 1
    def pair(k): L, Q = twin(c.p[:w[k] + 1], r); return L, Q
    out = []
    for k in (3, 11):
        L, Q = pair(k); out.append(frame(whole([Rope(np.vstack([L, cap(L[-1], Q[-1], L[-1] - L[-4]), Q[::-1]]), ORANGE, r, dense=True)]), box=box))
    L, Q = pair(n); X = c.p[w[13]:]; U, V = twin(X, r, 3.3)
    e = c.p[-1]
    earA = spline([L[-1], e + [20, 8, 0], e + [48, 18, 0], e + [62, 36, 0], e + [46, 48, 0], e + [20, 34, 0], U[-1]], 8)[1:-1]
    earB = spline([V[-1], e + [16, -28, 0], e + [40, -46, 0], e + [58, -36, 0], e + [48, -16, 0], e + [20, -5, 0], Q[-1]], 8)[1:-1]
    up = 2.4 * r
    tip = spline([U[0], (128, 176, 0), (130, 198, 2), (112, 208, 6), (94, 198, 14), (92, 180, 18), V[0] + [0, 6, 12], V[4]], 8)[1:-1]
    def rope(tip, cut): return joined(L, earA, U[::-1], tip, V[cut:], earB, Q[::-1], r=r)
    q = rope(tip, 5); q.pin = {0, len(q.p) - 1}; a = relax([q], it=12)[0]
    out.append(frame([(a, 0, len(a.p) - 1, None)], box=box))
    # the tip goes over both ears and down to the neck of the knot
    x = 208
    ring = spline([U[0], (130, 166, 0), (150, 176, 4), (180, 168, 12), (x - 4, 130, 18), (x, 90, 17), (x, 62, 17), (x, 40, 6), (x, 38, -8), (x, 60, -17), (x, 90, -17), (x - 6, 126, -18), (178, 158, -16), (146, 168, -14), (118, 172, -10), (100, 168, 10), V[0] + [0, 6, 14], V[4]], 8)[1:-1]
    q = rope(ring, 5); q.pin = {0, len(q.p) - 1}; b = relax([q], it=12)[0]
    out.append(frame([(b, 0, len(b.p) - 1, None)], box=box))
    n1, n2 = b_ = len(L) + len(earA) // 2, 0
    g = q.copy(); A = g.at(1, len(earA) // 2); Bm = g.at(5, len(earB) // 2)
    g.pin = {0, len(q.p) - 1} | set(range(A - 7, A + 8)) | set(range(Bm - 7, Bm + 8))
    out.append(frame(whole(relax([g], it=900)), box=box)); return out


@knot
def whoopie():
    """Not a knot: the tail runs inside the hollow braid of the same rope."""
    r = 4.6; box = (0, 0, 290, 217)
    def make(x1, loop, tail, y=100):
        T = Pole((loop - 24, -10), (loop - 24, 230), 15)
        fixed = Rope([(48, y, 0), (38, y - 12, 0), (20, y - 15, 0), (8, y, 0), (20, y + 15, 0), (38, y + 12, 0), (50, y, 0), (70, y, 0)], ORANGE, r)
        out = Rope([(x1 - 5, y - 2, 0), (x1 + 12, y - 9, 0), ((x1 + loop) / 2, y - 18, 10), (loop - 24, y - 20, 21), (loop - 4, y - 14, 8), (loop + 1, y, 0), (loop - 4, y + 14, -8), (loop - 24, y + 20, -21), ((x1 + loop) / 2, y + 18, -10), (x1 + 12, y + 8, 0), (x1 - 5, y + 2, 0)], ORANGE, r)
        inner = Rope([(x1, y, 0), (100, y, 0), (88, y + 4, 5)], NEW, 3.2)
        tl = Rope([(96, y + 2, 4), (86, y + 14, 5), (80, y + 34, 3), (78, y + 34 + tail, 0)], NEW, r)
        return T, fixed, out, inner, tl
    res = []
    for x1, loop, tail, mode in ((170, 268, 30, 0), (170, 228, 68, 1), (160, 268, 30, 2)):
        T, fx, ou, inn, tl = make(x1, loop, tail)
        sleeve = Pole((66, 100), (x1, 100), 7.6, (240, 170, 92), 'sleeve')
        e = tl.p[-1]; stop = Rope([e + [-3, -4, 1], e + [1, -1, 2], e + [2, 4, 1]], NEW, 7.2)   # the stopper on the tail
        ex = [flat_arrow((30, 128), (58, 112)), flat_arrow((204, 60), (172, 86))] if mode == 2 else [flat_arrow((112, 140), (112, 192))] if mode == 1 else []
        res.append(frame(whole([fx, ou, inn, tl, stop]), [T, sleeve], box, None, extra=ex))
    return res
