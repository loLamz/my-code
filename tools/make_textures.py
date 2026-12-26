"""Generates GillaCraft's textures. Run: python3 tools/make_textures.py"""
import pathlib
import numpy as np
from PIL import Image
T = pathlib.Path(__file__).resolve().parent.parent / "src/main/resources/assets/gillacraft"
rng = np.random.default_rng(7)
def noise(n, *octaves):
    out = np.zeros((n, n))
    for cells, amp in octaves:
        g = rng.random((cells, cells)); x = np.arange(n) * cells / n; i = x.astype(int); f = x - i; f = f * f * (3 - 2 * f)
        a, b = g[np.ix_(i, i)], g[np.ix_(i, (i + 1) % cells)]; c, d = g[np.ix_((i + 1) % cells, i)], g[np.ix_((i + 1) % cells, (i + 1) % cells)]
        out += amp * ((a * (1 - f) + b * f) * (1 - f[:, None]) + (c * (1 - f) + d * f) * f[:, None])
    return out / sum(a for _, a in octaves)
def save(rgb, name, alpha=None):
    a = np.clip(rgb, 0, 255).astype("uint8")
    if alpha is not None: a = np.dstack([a, np.clip(alpha, 0, 255).astype("uint8")])
    p = T / "textures" / name; p.parent.mkdir(parents=True, exist_ok=True); Image.fromarray(a).save(p)
def grey(x): return np.repeat(x[..., None], 3, 2)

# fur / hide grain, multiplied with vertex colours
g = .74 + .26 * noise(64, (8, 1), (32, 1.2), (64, 1.5)); g[:, ::1] *= .97 + .03 * rng.random((1, 64))
save(grey(g * 255), "entity/grain.png")
# round blood splats, 4 in a 2x2 atlas
S = np.zeros((64, 64)); yy, xx = np.mgrid[0:32, 0:32] - 15.5
for k in range(4):
    ang = np.arctan2(yy, xx); r = np.hypot(xx, yy); w = sum(np.sin(ang * m + rng.uniform(0, 6)) * a for m, a in ((3, 1.6), (5, 1.3), (9, 1.1)))
    s = r < 8.5 + w
    for _ in range(9):
        a, d, q = rng.uniform(0, 6.28), rng.uniform(9, 14), rng.uniform(.7, 1.9); s |= np.hypot(xx - np.cos(a) * d, yy - np.sin(a) * d) < q
    S[(k // 2) * 32:(k // 2) * 32 + 32, (k % 2) * 32:(k % 2) * 32 + 32] = s
n = noise(64, (8, 1), (32, .6))
save(np.dstack([72 + 48 * n, 3 + 6 * n, 5 + 6 * n]), "entity/blood.png", S * 235)

# Backrooms blocks, 16x16
n = noise(16, (4, 1), (16, .8)); base = np.array([196, 176, 88.])
w = base * (.9 + .16 * n[..., None]); w[:, ::4] *= .90; w[3::8, 1::4] *= 1.08; w[7::8, 3::4] *= 1.08
save(w, "block/backrooms_wallpaper.png")
n = noise(16, (8, 1), (16, 2)); save(np.array([150, 132, 74.]) * (.78 + .36 * n[..., None]), "block/backrooms_carpet.png")
c = np.array([206, 200, 170.]) * (.92 + .12 * noise(16, (16, 1))[..., None]); c[0] *= .72; c[:, 0] *= .72; save(c, "block/backrooms_ceiling.png")
l = np.full((16, 16, 3), 250.) * [1, 1, .9]; l[0] = l[:, 0] = l[-1] = l[:, -1] = [150, 146, 122]; l[:, 5] *= .93; l[:, 10] *= .93; save(l, "block/backrooms_light.png")
m = np.array([150, 154, 160.]) * (.88 + .16 * noise(16, (2, 1), (16, .5))[..., None]); m[:, 0] *= .6; m[:, 15] *= .7; m[7] *= .85; save(m, "block/elevator_panel.png")
# ring the monster sees where it hears a sound
ry, rx = (np.mgrid[0:64, 0:64] - 31.5) / 31.5; q = np.hypot(rx, ry)
save(np.full((64, 64, 3), 255.), "entity/ping.png", 255 * np.clip(np.exp(-((q - .82) / .07) ** 2) + .5 * np.exp(-((q - .52) / .05) ** 2), 0, 1))
# mod icon: just the splat on the monster hide
i = np.array(Image.fromarray((S[:32, :32] * 255).astype("uint8")).resize((128, 128), 0)) / 255.
ic = grey(38 + 26 * noise(128, (8, 1), (32, 1))) * (1 - i[..., None]) + np.array([150, 14, 16.]) * i[..., None]
Image.fromarray(ic.astype("uint8")).save(T / "icon.png")
