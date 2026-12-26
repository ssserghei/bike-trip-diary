"""A small rope model for the knot pictures: 3D centre lines, relaxation with collisions, a z-buffer renderer.

x goes right, y down, z towards the viewer. R is the default rope radius.
A knot is checked while it is drawn: every crossing must be "over" on one strand and "under" on the other,
and after relaxation no two pieces of rope may run through each other (report()).
"""
import math
import numpy as np
from PIL import Image, ImageDraw, ImageFilter

R = 5.0
ORANGE, BLUE, NEW, WOOD, METAL = (236, 150, 62), (72, 148, 196), (214, 60, 48), (150, 104, 62), (150, 158, 166)
PAPER = (251, 243, 226)


def spline(P, n=16):
    P = np.asarray(P, float)
    Q = np.vstack([2 * P[0] - P[1], P, 2 * P[-1] - P[-2]])
    t = np.linspace(0, 1, n, endpoint=False)[:, None]
    out = []
    for i in range(1, len(Q) - 2):
        # Centripetal knots: no loops and overshoots on uneven control points
        a, b, c, d = Q[i - 1:i + 3]
        k = [0.0]
        for u, v in ((a, b), (b, c), (c, d)):
            k.append(k[-1] + max(1e-3, np.linalg.norm(v - u)) ** 0.5)
        s = k[1] + t * (k[2] - k[1])
        A1 = (k[1] - s) / (k[1] - k[0]) * a + (s - k[0]) / (k[1] - k[0]) * b
        A2 = (k[2] - s) / (k[2] - k[1]) * b + (s - k[1]) / (k[2] - k[1]) * c
        A3 = (k[3] - s) / (k[3] - k[2]) * c + (s - k[2]) / (k[3] - k[2]) * d
        B1 = (k[2] - s) / (k[2] - k[0]) * A1 + (s - k[0]) / (k[2] - k[0]) * A2
        B2 = (k[3] - s) / (k[3] - k[1]) * A2 + (s - k[1]) / (k[3] - k[1]) * A3
        out.append((k[2] - s) / (k[2] - k[1]) * B1 + (s - k[1]) / (k[2] - k[1]) * B2)
    return np.vstack(out + [P[-1:]])


class Rope:
    """marks[i] = the node of control point i, so that a step can end at a control point."""

    def __init__(self, pts, color=ORANGE, r=R, ds=None, pin=(), dense=False):
        self.color, self.r = color, r
        ds = ds or r * 0.55
        if dense:
            C, per = np.asarray(pts, float), 1
        else:
            C, per = spline(pts), 16
        s = np.r_[0, np.cumsum(np.linalg.norm(np.diff(C, axis=0), axis=1))]
        n = max(4, int(s[-1] / ds))
        u = np.linspace(0, s[-1], n + 1)
        self.p = np.stack([np.interp(u, s, C[:, k]) for k in range(3)], 1)
        self.marks = [int(round(s[min(i * per, len(s) - 1)] / s[-1] * n)) for i in range(len(pts))]
        self.pin = {0, n} | {self.marks[i] for i in pin}

    def copy(self):
        o = object.__new__(Rope); o.__dict__.update(self.__dict__); o.p = self.p.copy(); return o


def seg_cross(a, b, c, d):
    r, s = b - a, d - c
    den = r[0] * s[1] - r[1] * s[0]
    if abs(den) < 1e-9: return None
    t = ((c - a)[0] * s[1] - (c - a)[1] * s[0]) / den
    u = ((c - a)[0] * r[1] - (c - a)[1] * r[0]) / den
    return (t, u) if 0 <= t < 1 and 0 <= u < 1 else None


def flat(ropes, spec, h=1.25, r=R, colors=None, pins=None):
    """Ropes drawn flat: 2D control points and the over/under string along all the ropes in turn (every crossing twice)."""
    pins = pins or [()] * len(ropes)
    ro = [Rope([(x, y, 0) for x, y in P], (colors or [ORANGE, BLUE])[k], r, pin=pins[k]) for k, P in enumerate(ropes)]
    vis = []
    for a, A in enumerate(ro):
        for b, B in enumerate(ro):
            for i in range(len(A.p) - 1):
                for j in range(len(B.p) - 1):
                    if a == b and abs(i - j) < 3: continue
                    c = seg_cross(A.p[i, :2], A.p[i + 1, :2], B.p[j, :2], B.p[j + 1, :2])
                    if c: vis.append(((a, i + c[0]), frozenset([(a, i), (b, j)])))
    vis.sort(key=lambda v: v[0])
    where = [(v[0][0], round(v[0][1]), tuple(int(q) for q in ro[v[0][0]].p[int(v[0][1]), :2])) for v in vis]
    spec = spec.replace(' ', '')
    assert len(vis) == len(spec), f'{len(vis)} crossings for {len(spec)} signs: {where}'
    seen = {}
    for (pos, key), ch in zip(vis, spec): seen.setdefault(key, []).append(ch)
    bad = [k for k, v in seen.items() if sorted(v) != ['O', 'U']]
    assert not bad, f'one strand must be over, the other under: {[(where[n], spec[n]) for n in range(len(vis)) if vis[n][1] in bad]}'
    for a, A in enumerate(ro):
        at = [(v[0][1], h * r * (1 if ch == 'O' else -1)) for v, ch in zip(vis, spec) if v[0][0] == a]
        if not at: continue
        xs = [0] + [q[0] for q in at] + [len(A.p) - 1]
        zs = [at[0][1] * .0] + [q[1] for q in at] + [0]
        # smooth steps between crossings
        i = np.arange(len(A.p)); z = np.zeros(len(i))
        for k in range(len(xs) - 1):
            m = (i >= xs[k]) & (i <= xs[k + 1]); t = (i[m] - xs[k]) / max(1e-6, xs[k + 1] - xs[k])
            z[m] = zs[k] + (zs[k + 1] - zs[k]) * (3 * t ** 2 - 2 * t ** 3)
        A.p[:, 2] = z
    return ro


class Pole:
    """A round bar between two points of the picture plane (z = 0)."""

    def __init__(self, a, b, rad, color=WOOD, kind='wood'):
        self.a, self.b, self.rad, self.color, self.kind = np.array([*a, 0.]), np.array([*b, 0.]), rad, color, kind
        self.d = (self.b - self.a) / np.linalg.norm(self.b - self.a)


def relax(ropes, poles=(), it=200, k=0.25, free_ends=False, gap=1.0):
    """Smooths the ropes (which also shortens them) and pushes apart what touches. it: 60 = tidy, 1500 = pulled tight."""
    idx = []; off = 0
    P = np.vstack([q.p for q in ropes]); rad = np.concatenate([np.full(len(q.p), q.r) for q in ropes])
    own = np.concatenate([np.full(len(q.p), n) for n, q in enumerate(ropes)]); num = np.concatenate([np.arange(len(q.p)) for q in ropes])
    ds = np.concatenate([np.full(len(q.p), np.linalg.norm(np.diff(q.p, axis=0), axis=1).mean()) for q in ropes])
    pinned = np.zeros(len(P), bool); inner = np.ones(len(P), bool)
    for q in ropes:
        for j in q.pin: pinned[off + j] = True
        inner[off] = inner[off + len(q.p) - 1] = False; off += len(q.p)
    keep = P[pinned].copy()
    I, J = np.triu_indices(len(P), 1)
    near = (own[I] == own[J]) & (np.abs(num[I] - num[J]) * ds[I] < 3.4 * rad[I])
    I, J = I[~near], J[~near]; want = (rad[I] + rad[J]) * gap
    act = None
    for n in range(it):
        L = np.zeros_like(P); L[1:-1] = (P[:-2] + P[2:]) / 2 - P[1:-1]
        L[~inner] = 0
        P += k * L
        if n % 12 == 0:
            d = P[I] - P[J]; act = np.einsum('ij,ij->i', d, d) < (want + 8) ** 2
            i, j, w = I[act], J[act], want[act]
        for _ in range(3):
            d = P[i] - P[j]; l = np.sqrt(np.einsum('ij,ij->i', d, d)) + 1e-9
            hit = l < w
            if hit.any():
                a, b = i[hit], j[hit]; c = (d[hit] / l[hit, None]) * ((w[hit] - l[hit]) * .5)[:, None]
                S = np.zeros_like(P); C = np.zeros(len(P))
                np.add.at(S, a, c); np.add.at(S, b, -c); np.add.at(C, a, 1); np.add.at(C, b, 1)
                P += S / np.maximum(1, C)[:, None] * 1.3
            for q in poles:
                v = P - q.a; t = v @ q.d; v = v - t[:, None] * q.d; l = np.linalg.norm(v, axis=1) + 1e-9
                need = q.rad + rad; m = (l < need) & (t > 0) & (t < np.linalg.norm(q.b - q.a))
                P[m] += (v[m] / l[m, None]) * (need[m] - l[m])[:, None]
        P[pinned] = keep
    off = 0; out = []
    for q in ropes:
        o = q.copy(); o.p = P[off:off + len(q.p)]; off += len(q.p); out.append(o)
    return out


def report(ropes, poles=()):
    """The closest two pieces of rope come, in rope diameters (1 = they touch)."""
    best = 9
    for a, A in enumerate(ropes):
        for b, B in enumerate(ropes):
            if b < a: continue
            D = np.linalg.norm(A.p[:, None] - B.p[None], axis=2) / (A.r + B.r)
            if a == b:
                ds = np.linalg.norm(np.diff(A.p, axis=0), axis=1).mean()
                i = np.arange(len(A.p)); D[np.abs(i[:, None] - i[None]) * ds < 3.6 * A.r] = 9
            best = min(best, D.min())
    return best


def resample(p, step):
    s = np.r_[0, np.cumsum(np.linalg.norm(np.diff(p, axis=0), axis=1))]
    c = spline(p, 6); q = np.r_[0, np.cumsum(np.linalg.norm(np.diff(c, axis=0), axis=1))]
    u = np.linspace(0, q[-1], max(2, int(q[-1] / step)))
    return np.stack([np.interp(u, q, c[:, k]) for k in range(3)], 1), u / q[-1]


def tube(p, r, color, W, H, tr, twist=True, colors=None, cap=True):
    """Points of the rope surface seen by the viewer: pixel, depth, colour."""
    f, ox, oy = tr
    c, u = resample(p, 0.42 / f)
    T = np.gradient(c, axis=0); T /= np.linalg.norm(T, axis=1)[:, None] + 1e-9
    s = np.r_[0, np.cumsum(np.linalg.norm(np.diff(c, axis=0), axis=1))]
    # A frame around the axis: E is across the rope in the picture plane, F looks at the viewer
    E = np.stack([-T[:, 1], T[:, 0], np.zeros(len(T))], 1); l = np.linalg.norm(E, axis=1)
    for i in range(1, len(E)):
        if l[i] < 0.25: E[i] = E[i - 1]
    E /= np.linalg.norm(E, axis=1)[:, None] + 1e-9
    F = np.cross(T, E); F /= np.linalg.norm(F, axis=1)[:, None] + 1e-9; F[F[:, 2] < 0] *= -1
    m = max(9, int(math.pi * r * f / 0.42)); an = np.linspace(-math.pi * .56, math.pi * .56, m)
    ca, sa = np.cos(an), np.sin(an)
    N = F[:, None] * ca[None, :, None] + E[:, None] * sa[None, :, None]
    X = c[:, None] + r * N
    base = np.array(color, float)[None, None] if colors is None else colors(u)[:, None]
    light = np.array([-.38, -.55, .74]); dif = np.clip(N @ light, 0, 1)
    shade = .42 + .66 * dif
    if twist:
        ph = s[:, None] / (r * 1.05) + an[None] * 1.0
        g = np.abs(((ph / math.pi) % 1) - .5) * 2            # 0..1 across one strand
        shade = shade * (.74 + .30 * np.clip(g * 2.2, 0, 1))
    edge = np.abs(sa)[None]
    shade = shade * (1 - .45 * np.clip((edge - .86) / .14, 0, 1))
    col = base * shade[..., None] + 255 * .20 * (dif[..., None] ** 14)
    return X[..., 0] * f + ox, X[..., 1] * f + oy, X[..., 2], np.clip(col, 0, 255), 


def splat(img, dep, x, y, z, col):
    H, W = dep.shape
    xi, yi = np.rint(x).astype(int).ravel(), np.rint(y).astype(int).ravel(); z = z.ravel(); col = col.reshape(-1, 3)
    m = (xi >= 0) & (xi < W) & (yi >= 0) & (yi < H); xi, yi, z, col = xi[m], yi[m], z[m], col[m]
    o = np.argsort(z, kind='stable'); xi, yi, z, col = xi[o], yi[o], z[o], col[o]
    # the nearest of the new points in each pixel is the last one written
    k = yi * W + xi; last = np.full(H * W, -1); last[k] = np.arange(len(k)); s = last[last >= 0]
    better = z[s] > dep[yi[s], xi[s]]; s = s[better]
    dep[yi[s], xi[s]] = z[s]; img[yi[s], xi[s]] = col[s]


def draw_hand(img, dep, q, tr):
    """A hand as a height field: tapered capsules ((x, y), (x, y), r0, r1, z), softly joined."""
    f, ox, oy = tr; H, W = dep.shape; k = 2
    yy, xx = np.mgrid[0:H // k, 0:W // k]; X, Y = (xx * k - ox) / f, (yy * k - oy) / f
    h = np.full(X.shape, -60.); sd = np.full(X.shape, 99.)
    for a, b, r0, r1, z in q.caps:
        a, b = np.array(a, float), np.array(b, float); d = b - a; L = d @ d + 1e-9
        t = np.clip(((X - a[0]) * d[0] + (Y - a[1]) * d[1]) / L, 0, 1); R_ = r0 + (r1 - r0) * t
        l = np.hypot(X - a[0] - t * d[0], Y - a[1] - t * d[1]); sd = np.minimum(sd, l - R_)
        h = np.maximum(h, np.where(l < R_, z + np.sqrt(np.maximum(0, R_ ** 2 - l ** 2)), -60))
    m = sd < 0; w = m.astype(float); hz = np.where(m, h, 0)
    def G(v, s):
        for ax in (0, 1):
            n = np.arange(-3 * s, 3 * s + 1); g = np.exp(-n ** 2 / 2 / s ** 2); g /= g.sum(); v = np.apply_along_axis(lambda c: np.convolve(c, g, 'same'), ax, v)
        return v
    s_ = max(1, int(1.1 * f / k)); hs = G(hz * w, s_) / np.maximum(G(w, s_), 1e-3)
    gy, gx = np.gradient(hs, k / f); n = np.stack([-gx, -gy, np.ones_like(hs)], 2); n /= np.linalg.norm(n, axis=2)[..., None]
    dif = np.clip(n @ np.array([-.38, -.55, .74]), 0, 1); sh = .62 + .42 * dif; sh *= 1 - .42 * np.clip(1 + sd / 1.3, 0, 1)
    up = lambda v: np.asarray(Image.fromarray(v.astype(np.float32)).resize((W, H), Image.BILINEAR))
    M = up(np.where(sd < 50, sd, 50)) < 0; Z = up(hs); C = up(sh)
    M &= Z > dep; dep[M] = Z[M]; img[M] = np.clip(np.array(q.color, float) * C[..., None], 0, 255)[M]


def draw_pole(img, dep, q, tr):
    if q.kind == 'hand': return draw_hand(img, dep, q, tr)
    f, ox, oy = tr; H, W = dep.shape
    L = np.linalg.norm(q.b - q.a); n = np.array([-q.d[1], q.d[0]])
    yy, xx = np.mgrid[0:H, 0:W]; X, Y = (xx - ox) / f - q.a[0], (yy - oy) / f - q.a[1]
    t = X * q.d[0] + Y * q.d[1]; v = X * n[0] + Y * n[1]
    rad = q.rad + (np.clip((t - L + 34) / 44, 0, 1) ** 2 * 16 if q.kind == 'trunk' else 0)
    m = (t >= 0) & (np.abs(v) < rad) & (t <= L + (np.sqrt(np.maximum(0, rad ** 2 - v ** 2)) * .34 if q.kind == 'trunk' else 0))
    z = np.sqrt(np.maximum(0, rad ** 2 - v ** 2)); nz = z / rad; nn = v / rad
    dif = np.clip(nn * (n @ np.array([-.38, -.55])) + nz * .74, 0, 1)
    sh = .45 + .62 * dif
    if q.kind != 'metal':
        a = np.arcsin(np.clip(nn, -1, 1))
        sh = sh * (1 + .07 * np.sin(a * 23 + 1.3 * np.sin(t * .06)) + .05 * np.sin(a * 41 + 2 * np.sin(t * .11 + 2)))
    c = np.array(q.color, float)[None, None] * sh[..., None]
    if q.kind == 'metal': c = c + 90 * (dif ** 20)[..., None]
    m &= z > dep
    dep[m] = z[m]; img[m] = np.clip(c, 0, 255)[m]


def picture(ropes, poles=(), box=(220, 165), size=(640, 480), arrow=None, ghost=True, bg=None, over=None, extra=()):
    """ropes: list of (Rope, first node, last node, node from which the piece is new or None)."""
    S = 2; W, H = size[0] * S, size[1] * S
    x0, y0 = 0, 0
    if len(box) == 4: x0, y0, bw, bh = box
    else: bw, bh = box
    f = min(W / bw, H / bh); tr = (f, (W - bw * f) / 2 - x0 * f, (H - bh * f) / 2 - y0 * f)
    img = np.empty((H, W, 3)); img[:] = PAPER if bg is None else bg(W, H, tr); dep = np.full((H, W), -1e9)
    hid = img.copy(); hd = dep.copy()
    def put(im, de):
        for q, a, b, new in ropes:
            p = q.p[a:b + 1]
            if len(p) < 3: continue
            rg = new if isinstance(new, tuple) else (new, b); new = rg[0]; nf = None if new is None else (new - a) / max(1, b - a); ne = 2 if rg[1] >= b else (rg[1] - a) / max(1, b - a)
            def cols(u, c=np.array(q.color, float), nf=nf):
                k = np.zeros(len(u)) if nf is None else ((u >= nf) & (u <= ne)) * 1.0
                return c[None] * (1 - k[:, None]) + np.array(NEW, float)[None] * k[:, None]
            splat(im, de, *tube(p, q.r, q.color, W, H, tr, twist=not getattr(q,"plain",0), colors=cols))
            for e, nxt in ((p[0], p[1]), (p[-1], p[-2])):   # round ends
                g = np.linspace(0, 1, 70); an = np.linspace(0, 2 * math.pi, 360)
                rr = q.r * g[:, None]; x = e[0] + rr * np.cos(an); y = e[1] + rr * np.sin(an); z = e[2] + np.sqrt(np.maximum(0, q.r ** 2 - rr ** 2)) + 0 * x
                last = ne == 2 and (e == p[-1]).all()
                cc = np.array(NEW if (new is not None and last) else q.color, float) * .82
                splat(im, de, x * tr[0] + tr[1], y * tr[0] + tr[2], z - .3, np.broadcast_to(cc, x.shape + (3,)))
    put(img, dep)
    if poles:
        if ghost: hid[:] = img
        for q in poles: draw_pole(img, dep, q, tr)
        if ghost:   # the rope behind the pole shows through a little
            back = np.full((H, W), -1e9); tmp = np.empty((H, W, 3)); tmp[:] = PAPER; put(tmp, back)
            m = (back > -1e8) & (back < dep - 1e-6) & (np.abs(tmp - img).sum(2) > 1)
            pd = np.full((H, W), -1e9); pi = img.copy()
            for q in poles: draw_pole(pi, pd, q, tr)
            m &= pd >= dep - 1e-6
            g_ = np.full(m.shape, .26)
            for q in poles:
                if q.kind == 'hand': hp = np.full((H, W), -1e9); draw_pole(img.copy(), hp, q, tr); g_[hp >= dep - 1e-6] = .40
            g_ = g_[m][:, None]; img[m] = img[m] * (1 - g_) + tmp[m] * g_
    # Shadow: pixels that lie lower than what is just above-left of them
    lo = -30.0; D = np.maximum(dep, lo)
    dark = np.zeros((H, W))
    for dx, dy in ((3, 4), (5, 8), (7, 12)):
        sh = np.full((H, W), lo); sh[dy:, dx:] = D[:-dy, :-dx]
        dark += np.clip((sh - D) / 14, 0, 1)
    dark = np.asarray(Image.fromarray((dark / 3 * 255).astype(np.uint8)).filter(ImageFilter.GaussianBlur(3)), float) / 255
    img = img * (1 - .42 * dark[..., None])
    im = Image.fromarray(np.clip(img, 0, 255).astype(np.uint8)); d = ImageDraw.Draw(im)
    def XY(p): return (p[0] * f + tr[1], p[1] * f + tr[2])
    for A in ([arrow] if arrow else []):
        q, n = A; t = q.p[n] - q.p[max(0, n - 5)]; t = t[:2] / (np.linalg.norm(t[:2]) + 1e-9); nn = np.array([-t[1], t[0]])
        b = q.p[n][:2] + t * q.r * .5; r = min(q.r, 4.6)
        P = [b + nn * 2.1 * r, b + t * 3.6 * r, b - nn * 2.1 * r]
        d.polygon([XY(v) for v in P], fill=NEW, outline=(255, 255, 255), width=5)
    for e in extra: e(d, XY, f)
    return im.resize(size, Image.LANCZOS)
