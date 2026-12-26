"""Synthesises GillaCraft's sounds. Run: python3 tools/make_sounds.py   (needs numpy scipy ffmpeg)"""
import pathlib, subprocess
import numpy as np
from scipy.signal import butter, sosfilt
R = 44100
OUT = pathlib.Path(__file__).resolve().parent.parent / "src/main/resources/assets/gillacraft/sounds"
OUT.mkdir(parents=True, exist_ok=True)
rng = np.random.default_rng(3)
def t(s): return np.arange(int(R * s)) / R
def bp(x, lo, hi): return sosfilt(butter(3, [lo, hi], "band", fs=R, output="sos"), x)
def lp(x, f): return sosfilt(butter(3, f, "low", fs=R, output="sos"), x)
def wn(s): return rng.normal(size=int(R * s))
def env(s, a, d): x = t(s); return np.minimum(1, x / a) * np.exp(-np.maximum(0, x - a) / d)
def throat(f0, s, rough, formants):
    x = t(s); f = f0(x) * (1 + rough * lp(wn(s), 28) * 6); ph = np.cumsum(f) / R
    src = 2 * (ph % 1) - 1 + .6 * (2 * ((ph * .5) % 1) - 1) + .35 * wn(s)
    return sum(a * bp(src, c * .8, c * 1.25) for c, a in formants)
def save(x, name, peak=.89):
    x = np.tanh(x / (np.abs(x).max() + 1e-9) * 1.6); x *= peak / np.abs(x).max()
    n = min(400, len(x) // 4); x[-n:] *= np.linspace(1, 0, n)
    subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-f", "f32le", "-ar", str(R), "-ac", "1", "-i", "-", "-map_metadata", "-1", "-c:a", "libvorbis", "-q:a", "4", str(OUT / f"{name}.ogg")], input=x.astype("<f4").tobytes(), check=True)

for i in range(3):   # wet clicking breath: how a blind thing looks around
    s = 2.4; g = throat(lambda x: 46 + 9 * np.sin(x * (2 + i)), s, .05, [(210, 1), (480, .7), (1150, .25)])
    clicks = np.zeros(int(R * s)); q = .15
    while q < s - .1: clicks[int(q * R)] = rng.uniform(.5, 1); q += rng.uniform(.035, .10) if rng.random() < .8 else .35
    c = bp(np.convolve(clicks, np.exp(-t(.02) * 420) * np.sin(6.283 * 1500 * t(.02)))[:len(clicks)], 700, 5000)
    save(g / g.std() * np.sin(np.pi * t(s) / s) ** .7 + c / c.std() * .8, f"listener_idle{i + 1}", .7)
s = 2.6; g = throat(lambda x: 300 * np.exp(-x * .75) + 70 + 40 * np.sin(x * 38), s, .07, [(420, 1), (980, 1), (2300, .7), (3400, .4)])
save(g / g.std() * env(s, .05, 1.3) + bp(wn(s), 900, 6000) * env(s, .08, .7) * .5, "listener_scream")
for i in range(3):   # flesh tearing: crackle speeding up, then a wet snap
    s = 1.0; r = np.zeros(int(R * s)); q = .02
    while q < .62: r[int(q * R)] = rng.uniform(.4, 1); q += rng.uniform(.002, .016) * (1.25 - q)
    crack = bp(np.convolve(r, wn(.012) * np.exp(-t(.012) * 380))[:len(r)], 500, 7000)
    wet = bp(wn(s), 180, 1100) * (.4 + .6 * np.abs(lp(wn(s), 22)) * 25) * env(s, .3, .16)
    snap = np.zeros(int(R * s)); k = int(.6 * R); e = wn(.12) * np.exp(-t(.12) * 70); snap[k:k + len(e)] = e
    save(crack / crack.std() * env(s, .3, .22) + wet / wet.std() * .8 + bp(snap, 120, 5000) * 9, f"rip{i + 1}")
for i in range(3):
    s = .32; x = t(s); w = bp(wn(s), 250, 2400) * env(s, .012, .06); b = np.sin(6.283 * np.cumsum(170 + 340 * np.exp(-x * (24 + 6 * i))) / R) * env(s, .004, .05)
    save(w / w.std() + b * 2.2, f"squelch{i + 1}", .7)
for i in range(2):
    s = .22; x = t(s); save(np.sin(6.283 * np.cumsum(700 + 260 * i + 900 * (1 - np.exp(-x * 55))) / R) * env(s, .003, .035), f"drip{i + 1}", .5)
s = .9; x = t(s); beat = lambda q, f: np.where(x > q, np.sin(6.283 * f * (x - q)) * np.exp(-np.maximum(0, x - q) * 21), 0)
save(beat(.02, 52) + .7 * beat(.27, 44), "heartbeat")
s = 3.0; x = t(s); save(lp(wn(s), 120) * 22 + np.sin(6.283 * 58 * x) * .8 + np.sin(6.283 * 117 * x) * .3, "elevator_hum", .5)
s = 1.5; x = t(s); save((np.sin(6.283 * 830 * x) + .5 * np.sin(6.283 * 1662 * x)) * np.exp(-x * 3.2), "elevator_ding", .5)
for i in range(3):   # palm slap for gorilla hands
    s = .12; save(bp(wn(s), 140 + 40 * i, 1500) * env(s, .002, .018), f"slap{i + 1}", .6)
