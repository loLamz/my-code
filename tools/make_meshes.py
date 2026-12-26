"""Sculpts GillaCraft's original ape and monster from signed distance fields.

Run: python3 tools/make_meshes.py   (needs numpy scikit-image fast-simplification trimesh)
Writes src/main/resources/assets/gillacraft/mesh/{ape,listener}.bin
Model space: blocks, +Y up, facing +Z, left side at +X.
"""
import struct, sys, pathlib
import numpy as np
from skimage.measure import marching_cubes
import fast_simplification, trimesh

OUT = pathlib.Path(__file__).resolve().parent.parent / "src/main/resources/assets/gillacraft/mesh"

# ---------- SDF toolbox ----------
def V(*a): return np.array(a, float)
def ell(c, r):
    c, r = V(*c), V(*r)
    def f(p):
        q = (p - c) / r
        k = np.linalg.norm(q, axis=-1)
        return (k - 1) * k / np.maximum(np.linalg.norm(q / r, axis=-1), 1e-6)
    return f
def cap(a, b, r0, r1=None):
    a, b = V(*a), V(*b); r1 = r0 if r1 is None else r1
    d = b - a; L = d @ d
    def f(p):
        t = np.clip(((p - a) @ d) / L, 0, 1)
        return np.linalg.norm(p - a - t[..., None] * d, axis=-1) - (r0 + (r1 - r0) * t)
    return f
def box(c, h, r=0.0):
    c, h = V(*c), V(*h) - r
    def f(p):
        q = np.abs(p - c) - h
        return np.linalg.norm(np.maximum(q, 0), axis=-1) + np.minimum(q.max(-1), 0) - r
    return f
def U(k, *fs):
    def f(p):
        d = fs[0](p)
        for g in fs[1:]:
            e = g(p); d = np.minimum(d, e) - np.maximum(k - np.abs(d - e), 0) ** 2 / (4 * k)
        return d
    return f
def sub(k, a, b):
    def f(p):
        x, y = a(p), -b(p)
        return np.maximum(x, y) + np.maximum(k - np.abs(x - y), 0) ** 2 / (4 * k)
    return f
def inter(a, b): return lambda p: np.maximum(a(p), b(p))
def inflate(a, r): return lambda p: a(p) - r
def mirror(f):
    def g(p):
        q = p.copy(); q[..., 0] = np.abs(q[..., 0]); return f(q)
    return g

def mesh(f, lo, hi, tris, paint, res=0.0125, ao=0.07):
    """paint(points, normals) -> (rgb 0..1 array, tint 0..1 array)"""
    lo, hi = V(*lo), V(*hi)
    n = np.ceil((hi - lo) / res).astype(int) + 1
    ax = [lo[i] + np.arange(n[i]) * res for i in range(3)]
    P = np.stack(np.meshgrid(*ax, indexing="ij"), -1)
    v, t, _, _ = marching_cubes(f(P), 0.0, spacing=(res,) * 3)
    v = (v + lo).astype(np.float32)
    if len(t) > tris:
        v, t = fast_simplification.simplify(v, t.astype(np.uint32), target_count=tris)
    e = 0.004
    g = np.stack([f(v + V(*(np.eye(3)[i] * e))) - f(v - V(*(np.eye(3)[i] * e))) for i in range(3)], -1)
    nrm = g / np.maximum(np.linalg.norm(g, axis=1, keepdims=True), 1e-9)
    # keep winding consistent with the field gradient
    fn = np.cross(v[t[:, 1]] - v[t[:, 0]], v[t[:, 2]] - v[t[:, 0]])
    flip = (fn * nrm[t].mean(1)).sum(1) < 0
    t = t.copy(); t[flip] = t[flip][:, ::-1]
    occ = np.clip(f(v + nrm * ao) / ao, 0, 1)
    rgb, tint = paint(v, nrm)
    rgb = rgb * (0.5 + 0.5 * occ)[:, None]
    return v, nrm, rgb, tint, t

def solid(c, tint=0.0):
    c = V(*c)
    return lambda v, n: (np.tile(c, (len(v), 1)), np.full(len(v), tint))
def join(*ms):
    off, out = 0, [[], [], [], [], []]
    for v, n, c, w, t in ms:
        for o, x in zip(out, (v, n, c, w, t + off)): o.append(x)
        off += len(v)
    return tuple(np.concatenate(o) for o in out)
def flipx(m):
    v, n, c, w, t = m; s = V(-1, 1, 1)
    return v * s, n * s, c, w, t[:, ::-1]
def write(name, parts):
    OUT.mkdir(parents=True, exist_ok=True)
    total = 0
    with open(OUT / f"{name}.bin", "wb") as fh:
        fh.write(struct.pack(">i", len(parts)))
        for k, (v, n, c, w, t) in parts.items():
            b = k.encode(); fh.write(struct.pack(">H", len(b)) + b)
            fh.write(struct.pack(">ii", len(v), len(t))); total += len(t)
            fh.write(np.asarray(v, ">f4").tobytes()); fh.write(np.asarray(n, ">f4").tobytes())
            fh.write(np.asarray(np.clip(c, 0, 1), ">f4").tobytes()); fh.write(np.asarray(w, ">f4").tobytes())
            fh.write(np.asarray(t, ">i4").tobytes())
    print(name, len(parts), "parts", total, "tris")

SKIN, FLESH, BONE = V(.80, .62, .50), V(.52, .04, .05), V(.90, .86, .74)
def smooth(x, a, b): t = np.clip((x - a) / (b - a), 0, 1); return t * t * (3 - 2 * t)
def blend(mask, a, b): return a * (1 - mask[:, None]) + b * mask[:, None]
WHITE = V(1, 1, 1)

# ---------- shared gore pieces ----------
def stump(r, bone=True):
    """Ragged meat cap facing -Y, sits where a limb was."""
    rng = np.random.default_rng(int(r * 1000))
    bits = [ell((0, .01, 0), (r, r * .45, r))]
    for i in range(7):
        a = i / 7 * 6.283 + rng.uniform(-.3, .3)
        bits.append(cap((np.cos(a) * r * .75, 0, np.sin(a) * r * .75), (np.cos(a) * r * .8, -r * rng.uniform(.5, 1.0), np.sin(a) * r * .8), r * .22, r * .06))
    L = r * 1.5
    m = mesh(U(.02, *bits), (-L, -L, -L), (L, L, L), 170, solid(FLESH), res=r / 11)
    if bone:
        m = join(m, mesh(U(.01, cap((0, 0, 0), (0, -r * 1.05, 0), r * .26), ell((0, -r * 1.05, 0), (r * .36, r * .2, r * .36))), (-L, -L, -L), (L, L, L), 60, solid(BONE), res=r / 11))
    return m
def heart():
    f = U(.03, ell((0, 0, 0), (.075, .095, .07)), ell((.035, .06, 0), (.05, .05, .045)), ell((-.04, .055, .01), (.045, .05, .045)))
    pipes = U(.01, cap((.01, .08, 0), (.03, .16, 0), .022), cap((-.03, .08, 0), (-.07, .14, .02), .017), cap((.03, .15, 0), (.08, .15, 0), .02))
    return join(mesh(f, (-.12,) * 3, (.12,) * 3, 260, solid((.62, .05, .07)), res=.008),
                mesh(pipes, (-.12, 0, -.08), (.12, .2, .08), 120, solid((.35, .12, .35)), res=.008))
def guts():
    pts = [(-.12, 0, .02), (.02, -.05, .10), (.13, -.03, 0), (.03, -.09, -.09), (-.10, -.10, -.02), (.0, -.15, .07), (.10, -.17, .0), (.02, -.24, -.02), (-.03, -.33, .03)]
    return mesh(U(.012, *[cap(pts[i], pts[i + 1], .034) for i in range(len(pts) - 1)]), (-.22, -.42, -.2), (.22, .08, .2), 420, solid((.74, .30, .30)), res=.011)

# ====================================================================== APE
def ape():
    P = {}
    # torso: origin = middle of the shoulders, hangs down to the pelvis
    torso = mirror(U(.09,
        ell((0, -.13, .01), (.215, .20, .165)), ell((.10, -.11, .10), (.105, .095, .07)),
        cap((.02, .0, -.02), (.185, -.03, 0), .095), ell((0, -.36, .0), (.165, .17, .145)),
        ell((0, -.52, -.01), (.15, .11, .135)), cap((0, 0, 0), (0, .07, .02), .08)))
    def pt(v, n):
        m = smooth(v[:, 2], .07, .12) * smooth(-np.abs(v[:, 0]), -.13, -.08) * smooth(-v[:, 1], .02, .08) * smooth(v[:, 1], -.52, -.42)
        return blend(m, np.tile(WHITE, (len(v), 1)), np.tile(SKIN, (len(v), 1))), 1 - m
    lo, hi = (-.36, -.68, -.24), (.36, .2, .26)
    P["torso"] = mesh(torso, lo, hi, 460, pt)
    cut = lambda s, y: (lambda p: s * (p[..., 1] - y))
    P["upper"] = mesh(inter(torso, cut(-1, -.30)), lo, hi, 380, pt)
    P["lower"] = mesh(inter(torso, cut(1, -.30)), lo, hi, 260, pt)

    # head: origin = neck pivot
    skull = mirror(U(.07, ell((0, .15, .0), (.165, .165, .165)), ell((0, .25, -.03), (.09, .10, .12)),
                     cap((0, .19, .13), (.075, .185, .115), .04), ell((0, .075, .135), (.10, .062, .085)), ell((.10, .10, .06), (.07, .07, .07))))
    skull = sub(.012, skull, mirror(ell((.062, .160, .172), (.036, .036, .04))))
    skull = sub(.01, skull, box((0, .028, .16), (.085, .018, .12), .01))
    ears = mirror(sub(.015, ell((.185, .15, -.01), (.045, .06, .03)), ell((.20, .15, .02), (.026, .038, .022))))
    def ph(v, n):
        m = np.clip(smooth(v[:, 2], .085, .12) * smooth(-v[:, 1], -.235, -.205) + smooth(np.abs(v[:, 0]), .172, .185), 0, 1)
        inside = smooth(-np.abs(v[:, 1] - .028), -.022, -.014) * smooth(v[:, 2], .06, .10)
        nos = np.maximum(0, 1 - np.linalg.norm((np.abs(v) * [1, 0, 0] + v * [0, 1, 1]) - [.026, .098, .218], axis=1) / .022)
        c = blend(m, np.tile(WHITE, (len(v), 1)), np.tile(SKIN, (len(v), 1)))
        c = blend(np.clip(inside + nos * 1.6, 0, 1), c, np.tile(V(.17, .05, .05), (len(v), 1)))
        return c, 1 - np.clip(m + inside, 0, 1)
    pupil = mesh(ell((.061, .159, .172), (.0165, .0175, .0125)), (.03, .13, .15), (.09, .19, .19), 90, solid((.03, .02, .02)), res=.003)
    e = mesh(ell((.062, .160, .148), (.032, .034, .034)), (.02, .11, .10), (.11, .21, .20), 200, solid((.97, .96, .93)), res=.004)
    e = join(e, pupil)
    teeth = mesh(U(.004, *[box((x, .038, .196 - abs(x) * .55), (.011, .012, .008), .004) for x in np.linspace(-.055, .055, 6)]), (-.09, .01, .12), (.09, .07, .23), 130, solid(BONE), res=.005)
    P["head"] = join(mesh(U(.02, skull, ears), (-.27, -.04, -.22), (.27, .39, .27), 760, ph, res=.0095), e, flipx(e), teeth)
    jaw = U(.03, ell((0, 0, .075), (.088, .032, .09)), ell((0, -.008, .13), (.055, .028, .035)))
    P["jaw"] = mesh(jaw, (-.12, -.07, -.05), (.12, .07, .2), 140, solid(SKIN), res=.01)

    # arms point down -Y from their joint
    fur = solid(WHITE, 1.0)
    P["upperarm"] = mesh(U(.05, cap((0, 0, 0), (0, -.36, 0), .085, .062), ell((0, -.13, .02), (.082, .12, .078))), (-.15, -.48, -.15), (.15, .13, .15), 190, fur)
    P["forearm"] = mesh(U(.04, cap((0, 0, 0), (0, -.36, 0), .064, .05), ell((0, -.13, 0), (.080, .13, .074))), (-.15, -.46, -.15), (.15, .1, .15), 190, fur)
    def hand(sz=1.0, claw=0.0, thin=1.0):
        fs, cl = [ell((0, -.06, 0), (.062 * thin, .06, .034))], []
        for i, x in enumerate((-.045, -.015, .015, .045)):
            L = (.075, .09, .085, .068)[i] * (1 + claw)
            a, b, c = (x * thin, -.10, 0), (x * 1.15 * thin, -.10 - L * .6, .012), (x * 1.15 * thin, -.10 - L, .045)
            fs += [cap(a, b, .019 * thin, .017 * thin), cap(b, c, .017 * thin, .013 * thin)]
            cl.append(cap(c, (c[0], c[1] - .055, c[2] + .035), .009, .001))
        fs += [cap((.05 * thin, -.045, .01), (.092 * thin, -.085, .035), .02 * thin, .016 * thin)]
        return U(.012, *fs), cl
    h, _ = hand()
    palm = lambda v, n: (lambda m: (blend(m, np.tile(WHITE, (len(v), 1)), np.tile(SKIN, (len(v), 1))), 1 - m))(np.clip(smooth(n[:, 2], .1, .5) + smooth(-v[:, 1], .09, .12), 0, 1))
    P["hand"] = mesh(h, (-.13, -.26, -.08), (.15, .03, .12), 420, palm, res=.0075)

    # armour shells, tinted by material in game
    metal = solid((.95, .95, .95), 1.0)
    P["armor_chest"] = mesh(inter(inflate(torso, .022), lambda p: np.maximum(-(p[..., 1] + .36), p[..., 1] - .035)), lo, hi, 300, metal)
    P["armor_legs"] = mesh(inter(inflate(torso, .026), lambda p: np.maximum(p[..., 1] + .40, -(p[..., 1] + .70))), (-.36, -.72, -.24), hi, 200, metal)
    P["armor_head"] = mesh(sub(.01, inter(inflate(skull, .028), lambda p: -(p[..., 1] - .13)), box((0, .13, .20), (.125, .075, .16), .01)), (-.27, .1, -.24), (.27, .42, .28), 260, metal)
    P["stump_arm"], P["stump_neck"], P["stump_waist"] = stump(.075), stump(.085), stump(.145)
    P["heart"], P["guts"] = heart(), guts()
    write("ape", P)
    return P

# ================================================================= THE LISTENER
# Original creature: eyeless, bat-eared, jaw split down the middle, ribs outside, spine for a tail.
def listener():
    P = {}
    HIDE, RAW = V(.40, .37, .38), V(.40, .09, .10)
    def hide(v, n, k=22):
        vein = .5 + .5 * np.sin(v[:, 0] * k * 2.1 + np.sin(v[:, 1] * k * 1.7) * 2.2 + v[:, 2] * k)
        return HIDE * (0.72 + .4 * vein[:, None] ** 2)
    skin = lambda v, n: (hide(v, n), np.zeros(len(v)))
    body = [ell((0, -.20, .0), (.21, .28, .17)), ell((0, -.62, -.03), (.10, .20, .09)), ell((0, -.86, -.03), (.13, .10, .10)), cap((0, 0, 0), (0, .16, .10), .075)]
    body = mirror(U(.09, *body, cap((0, .0, -.02), (.27, -.02, 0), .09)))
    ribs = []
    for i in range(5):
        y = -.08 - i * .085; w = .215 - i * .012
        pts = [(np.sin(a) * w, y - .05 * np.sin(a * .8), np.cos(a) * (.185 - i * .008)) for a in np.linspace(.18, 2.5, 7)]
        ribs += [cap(pts[j], pts[j + 1], .0145) for j in range(6)]
    spine = [ell((0, .06 - i * .075, -.165 + (abs(i - 4) * .012)), (.022, .026, .045)) for i in range(14)]
    lo, hi = (-.42, -1.05, -.32), (.42, .3, .3)
    P["torso"] = join(mesh(body, lo, hi, 800, skin),
                      mesh(mirror(U(.01, *ribs)), lo, hi, 760, solid((.66, .60, .50)), res=.010),
                      mesh(U(.012, *spine), lo, hi, 300, solid((.62, .55, .46)), res=.011))
    tail, y, z = [], -.90, -.05
    for i in range(9):
        r = .038 * (1 - i / 11); tail += [cap((0, y, z), (0, y - .055, z - .035), r, r * .8), cap((0, y - .02, z - .01), (0, y - .02, z - .05 - r), r * .4, .004)]; y -= .06; z -= .045
    P["tail"] = mesh(U(.01, *tail), (-.1, -1.5, -.6), (.1, -.82, .08), 460, solid((.60, .50, .42)), res=.011)
    # head: tall blind skull, no eye sockets, just stretched hide
    skull = mirror(U(.06, ell((0, .20, .02), (.135, .19, .16)), ell((0, .33, -.05), (.10, .11, .12)), cap((0, .18, .10), (0, .06, .15), .085, .06), cap((.06, .14, .10), (.11, .02, .04), .035, .03)))
    skull = sub(.01, skull, U(.02, cap((0, .20, .23), (0, -.02, .20), .022, .06), ell((0, .03, .13), (.05, .07, .10))))
    ear = sub(.015, U(.03, ell((.23, .34, -.05), (.075, .17, .035)), cap((.10, .22, -.02), (.21, .29, -.04), .045)), ell((.235, .35, -.015), (.05, .135, .032)))
    def ph(v, n):
        c = hide(v, n); m = np.clip(smooth(-np.abs(v[:, 0]), -.075, -.03) * smooth(v[:, 2], .10, .15) * smooth(-v[:, 1], -.27, -.20), 0, 1)
        inner = smooth(np.abs(v[:, 0]), .18, .20) * smooth(n[:, 2], .1, .5)
        return blend(np.clip(m + inner * .7, 0, 1), c, np.tile(RAW, (len(v), 1))), np.zeros(len(v))
    P["head"] = mesh(U(.02, skull, mirror(ear)), (-.36, -.12, -.22), (.36, .58, .32), 1300, ph, res=.0105)
    # two half-jaws that swing sideways
    half = U(.03, cap((.03, .02, .0), (.045, -.05, .17), .042, .028), cap((.045, -.05, .17), (.02, -.035, .23), .028, .015))
    fangs = [cap((.022 + .006 * (i % 2), .0 - i * .012, .045 + i * .032), (-.022, .012 - i * .012, .052 + i * .032), .0095, .001) for i in range(6)]
    j = join(mesh(half, (-.06, -.13, -.07), (.13, .09, .28), 260, lambda v, n: (blend(smooth(-v[:, 0], -.03, .0), hide(v, n), np.tile(RAW, (len(v), 1))), np.zeros(len(v))), res=.009),
             mesh(U(.002, *fangs), (-.05, -.1, 0), (.06, .06, .27), 260, solid(BONE), res=.005))
    P["jaw_l"], P["jaw_r"] = j, flipx(j)
    P["upperarm"] = mesh(U(.03, cap((0, 0, 0), (0, -.62, 0), .062, .042), ell((0, -.16, 0), (.075, .17, .065)), ell((0, -.62, -.015), (.05, .05, .055))), (-.13, -.74, -.13), (.13, .12, .13), 320, skin)
    P["forearm"] = mesh(U(.02, cap((-.02, 0, 0), (-.018, -.64, 0), .036, .028), cap((.026, -.02, 0), (.02, -.62, 0), .030, .024), ell((0, -.14, 0), (.055, .13, .05))), (-.12, -.74, -.12), (.12, .1, .12), 340, skin)
    fs, cl = [ell((0, -.08, 0), (.075, .085, .035))], []
    for i, x in enumerate((-.055, .0, .055)):
        L = (.20, .25, .19)[i]; a, b, c = (x, -.13, 0), (x * 1.5, -.13 - L * .5, -.015), (x * 1.6, -.13 - L, .05)
        fs += [cap(a, b, .021, .016), ell(b, (.021, .021, .021)), cap(b, c, .016, .011)]; cl.append(cap(c, (c[0], c[1] - .10, c[2] + .07), .011, .001))
    a, b = (.07, -.06, .01), (.15, -.14, .05); fs += [cap(a, b, .021, .014)]; cl.append(cap(b, (.17, -.21, .10), .010, .001))
    P["hand"] = join(mesh(U(.014, *fs), (-.16, -.44, -.09), (.2, .04, .14), 620, skin, res=.0095),
                     mesh(U(.001, *cl), (-.16, -.54, -.05), (.22, -.1, .2), 260, solid((.10, .08, .07)), res=.0065))
    P["stump_arm"], P["stump_neck"] = stump(.06), stump(.085)
    write("listener", P)
    return P

if __name__ == "__main__":
    a, l = ape(), listener()
    if "--preview" in sys.argv:
        import pickle; pickle.dump((a, l), open("/tmp/meshes.pkl", "wb"))
