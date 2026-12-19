"""Generate 'style' slap sounds for slapmod from the real CC0 recording.

Source: Freesound #204805 "Spanking" by Ezcah (CC0), downloaded as
204805_1900515-hq.ogg into %TEMP%/slap_sounds/.

Iteration 3: every style is built around the real loud slap recording (dry crack
dominant). Sprint and Ultra use slow-motion pitched-down slap layers, a couple of
cinematic slap echoes and a long hall tail instead of explosive noise blasts.
Ultra is a ~3.6 s slow-motion slap with a soft deep sub drop underneath.

Outputs (44.1 kHz mono OGG Vorbis):
  slap_jump_1..3.ogg   - heavier jump slap, ~0.7 s, short hall tail
  slap_sprint_1..3.ogg - running slap with echo + long hall, ~1.9 s
  slap_ultra_1..2.ogg  - slow-motion slap + soft bass drop + echoes, ~3.6 s

Usage: py make_style_sounds.py [output_dir]
"""
import os
import sys
import numpy as np
import soundfile as sf

BASE = os.path.join(os.environ['TEMP'], 'slap_sounds')
SRC = os.path.join(BASE, '204805_1900515-hq.ogg')
OUT = sys.argv[1] if len(sys.argv) > 1 else os.path.join(BASE, 'out5')
SR = 44100

d, r = sf.read(SRC)
m = d.mean(axis=1) if d.ndim > 1 else d


def lanczos_resample(x, r_in, r_out, a=12):
    n_out = int(round(len(x) * r_out / r_in))
    ratio = r_in / r_out
    out = np.zeros(n_out)
    radius = a
    for i in range(n_out):
        center = i * ratio
        lo = max(0, int(np.floor(center - radius)))
        hi = min(len(x), int(np.ceil(center + radius)) + 1)
        idx = np.arange(lo, hi)
        t = center - idx
        w = np.sinc(t) * np.sinc(t / radius)
        w[(t <= -radius) | (t >= radius)] = 0.0
        s = w.sum()
        if s != 0:
            out[i] = (x[lo:hi] * w).sum() / s
    return out


def find_onset(t_approx, search=0.12, hi_thr=0.03, lo_thr=0.006):
    a = int((t_approx - search) * r)
    b = int((t_approx + search) * r)
    seg = np.abs(m[a:b])
    idx = int(np.argmax(seg > hi_thr))
    j = idx
    while j > 0 and seg[j - 1] > lo_thr:
        j -= 1
    return a + j


def fft_band(x, lo=None, hi=None):
    n = len(x)
    X = np.fft.rfft(x)
    f = np.fft.rfftfreq(n, 1.0 / SR)
    g = np.ones_like(f)
    if lo:
        g *= (f / lo) ** 2 / np.sqrt(1.0 + (f / lo) ** 4)
    if hi:
        g *= 1.0 / np.sqrt(1.0 + (f / hi) ** 4)
    return np.fft.irfft(X * g, n)


def fft_convolve(a, b):
    n = 1 << (len(a) + len(b) - 2).bit_length()
    return np.fft.irfft(np.fft.rfft(a, n) * np.fft.rfft(b, n), n)[:len(a) + len(b) - 1]


def slap_slice(t_approx, pitch=1.0, trim=0.36, fade=0.05):
    """Real slap transient from the source recording, optionally pitched down.

    Lower `pitch` = slower / heavier (resampling). `trim` is in source seconds,
    so the final length is roughly trim / pitch. A short fade-out removes hard cuts.
    """
    on = find_onset(t_approx)
    pre = int(0.004 * r)
    post = int(trim * r)
    seg = m[max(0, on - pre):on + post].astype(float).copy()
    fi = int(0.0015 * r)
    if fi > 0:
        seg[:fi] *= np.linspace(0, 1, fi)
    fo = int(fade * r)
    if fo > 0:
        seg[-fo:] *= np.linspace(1, 0, fo) ** 1.5
    y = lanczos_resample(seg, r, SR)
    if pitch != 1.0:
        y = lanczos_resample(y, SR, max(1, int(round(SR / pitch))), a=8)
    last = len(y) - 1
    while last > 0 and abs(y[last]) < 0.002 * np.max(np.abs(y)):
        last -= 1
    y = y[:last + int(0.025 * SR)]
    y[-min(len(y), int(0.03 * SR)):] *= np.linspace(1, 0, min(len(y), int(0.03 * SR))) ** 1.3
    y = y / (np.max(np.abs(y)) + 1e-9)
    return y


def sub_boom(n, f_start=90.0, f_end=40.0, sweep_tau=0.2, decay=0.4, amp=0.15,
             attack=0.01, drive=1.1, start=0.0):
    """Soft, low sine-sweep bass. Low level, mostly felt as weight under the slap."""
    t = np.arange(n) / SR - start
    t = np.clip(t, 0.0, None)
    f = f_end + (f_start - f_end) * np.exp(-t / sweep_tau)
    ph = 2 * np.pi * np.cumsum(f) / SR
    env = (1.0 - np.exp(-t / attack)) * np.exp(-t / decay)
    env *= (np.arange(n) / SR >= start)
    y = np.sin(ph)
    y = np.tanh(y * drive) / np.tanh(drive)
    return amp * y * env


def hall(x, decay=0.6, mix=0.4, damp=3000.0, seed=1, predelay=0.02, tail=None, lo=170.0):
    """Bright-damped hall/plate tail for the slap layers (keeps the dry crack punchy)."""
    rng = np.random.default_rng(seed)
    n_out = tail or len(x)
    n_ir = int(SR * decay * 2.8)
    t = np.arange(n_ir) / SR
    ir = rng.normal(size=n_ir) * np.exp(-t / decay)
    ir = fft_band(ir, lo=lo, hi=damp)
    pre = int(predelay * SR)
    ir[:pre] *= np.linspace(0.0, 0.30, pre)
    ir /= np.sqrt(np.sum(ir ** 2)) + 1e-9
    wet = fft_convolve(x, ir)
    out = np.zeros(n_out)
    L = min(n_out, len(x))
    out[:L] += x[:L]
    W = min(n_out, len(wet))
    out[:W] += mix * wet[:W]
    return out


def add(dst, src, at, amp=1.0):
    start = int(at * SR)
    if start >= len(dst) or amp == 0.0:
        return
    end = min(len(dst), start + len(src))
    dst[start:end] += amp * src[:end - start]


def finish(y, peak=0.88, fade_out=0.3):
    fo = min(len(y), int(fade_out * SR))
    if fo > 0:
        y[-fo:] *= np.linspace(1, 0, fo) ** 1.6
    y = y / (np.max(np.abs(y)) + 1e-9) * peak
    return y


def make_jump(t_src, pitch=0.94, seed=1):
    n = int(0.72 * SR)
    dry = slap_slice(t_src, pitch=pitch, trim=0.33)
    body = slap_slice(t_src, pitch=0.82, trim=0.38)
    slap = np.zeros(n)
    add(slap, dry, 0.0, 1.0)
    add(slap, body, 0.012, 0.55)
    y = hall(slap, decay=0.24, mix=0.24, damp=2800, seed=seed + 9, predelay=0.010, tail=n, lo=150)
    y += sub_boom(n, f_start=102, f_end=56, sweep_tau=0.07, decay=0.11, amp=0.18, drive=1.15, attack=0.005, start=0.005)
    return finish(y, peak=0.74, fade_out=0.14)


def make_sprint(t_src, pitch=0.90, seed=1):
    n = int(1.90 * SR)
    dry = slap_slice(t_src, pitch=pitch, trim=0.33)
    slow = slap_slice(t_src, pitch=0.70, trim=0.45)
    echo1 = slap_slice(t_src, pitch=0.64, trim=0.40)
    echo2 = slap_slice(t_src, pitch=0.72, trim=0.32)
    slap = np.zeros(n)
    add(slap, dry, 0.0, 1.0)
    add(slap, slow, 0.012, 0.72)
    add(slap, echo1, 0.32, 0.38)
    add(slap, echo2, 0.60, 0.22)
    y = hall(slap, decay=0.68, mix=0.42, damp=3000, seed=seed + 9, predelay=0.018, tail=n, lo=170)
    y += sub_boom(n, f_start=90, f_end=44, sweep_tau=0.15, decay=0.42, amp=0.16, drive=1.1, attack=0.014, start=0.02)
    return finish(y, peak=0.75, fade_out=0.48)


def make_ultra(t_src, f_hi=84, f_lo=33, seed=1):
    n = int(3.65 * SR)
    # loud crisp slap crack on top
    dry = slap_slice(t_src, pitch=0.92, trim=0.32)
    # slow-motion real slap, pitched far down: the body of the hit is still the recording
    slow = slap_slice(t_src, pitch=0.60, trim=0.50)
    echo1 = slap_slice(t_src, pitch=0.52, trim=0.46)
    echo2 = slap_slice(t_src, pitch=0.45, trim=0.42)
    slap = np.zeros(n)
    add(slap, dry, 0.0, 1.0)
    add(slap, slow, 0.015, 0.90)
    add(slap, echo1, 0.44, 0.44)
    add(slap, echo2, 1.00, 0.22)
    y = hall(slap, decay=1.05, mix=0.44, damp=3300, seed=seed + 30, predelay=0.028, tail=n, lo=170)
    # soft deep bass drop, long release вЂ” weight, not an explosion
    y += sub_boom(n, f_start=f_hi, f_end=f_lo, sweep_tau=0.38, decay=1.10, amp=0.17, drive=1.08, attack=0.045, start=0.03)
    t = np.arange(n) / SR
    start = 0.26
    t2 = np.clip(t - start, 0.0, None)
    sw_env = (1.0 - np.exp(-t2 / 0.20)) * np.exp(-t2 / 1.15) * (t >= start)
    y += 0.075 * np.sin(2 * np.pi * np.cumsum(f_lo * 1.25 + (f_lo - f_lo * 1.25) * np.exp(-t2 / 0.5)) / SR) * sw_env
    return finish(y, peak=0.74, fade_out=0.65)


os.makedirs(OUT, exist_ok=True)

jobs = {
    'slap_jump_1.ogg': make_jump(0.53, pitch=0.94, seed=11),
    'slap_jump_2.ogg': make_jump(4.31, pitch=0.92, seed=21),
    'slap_jump_3.ogg': make_jump(7.45, pitch=0.95, seed=31),
    'slap_sprint_1.ogg': make_sprint(1.81, pitch=0.90, seed=12),
    'slap_sprint_2.ogg': make_sprint(5.77, pitch=0.88, seed=22),
    'slap_sprint_3.ogg': make_sprint(2.93, pitch=0.92, seed=32),
    'slap_ultra_1.ogg': make_ultra(2.93, f_hi=84, f_lo=33, seed=13),
    'slap_ultra_2.ogg': make_ultra(5.77, f_hi=80, f_lo=31, seed=23),
}

def write_ogg(path, y):
    sf.write(path, y, SR, format='OGG', subtype='VORBIS')
    dec, _ = sf.read(path)
    if dec.ndim > 1:
        dec = dec.mean(axis=1)
    return dec


def write_until_target(path, y, target=0.93, ceiling=0.97, floor=0.87, max_tries=40):
    """Vorbis quantisation makes the decoded peak jump a few percent non-linearly
    with gain, so search gains until the final OGG decodes inside [floor, ceiling]:
    loud (~0.9-0.97) with zero clipping."""
    base = y / (np.max(np.abs(y)) + 1e-9) * 0.80
    target = float(np.clip(target, floor, ceiling))
    gain = target / 0.80 / 1.04
    best_gain = gain
    best_pk = None
    for _ in range(max_tries):
        dec = write_ogg(path, base * gain)
        pk = float(np.max(np.abs(dec)))
        if floor <= pk <= ceiling:
            return dec, gain
        # prefer the loudest non-clipping take; if all clip, keep the quietest
        if best_pk is None or (pk <= ceiling and (best_pk > ceiling or pk > best_pk)) \
                or (pk > ceiling and best_pk > ceiling and pk < best_pk):
            best_gain, best_pk = gain, pk
        if pk > ceiling:
            gain *= 0.96
        else:
            gain *= 1.04
    dec = write_ogg(path, base * best_gain)
    return dec, best_gain


for name, y in jobs.items():
    path = os.path.join(OUT, name)
    dec, gain = write_until_target(path, y)
    Y = np.abs(np.fft.rfft(y))
    fr = np.fft.rfftfreq(len(y), 1 / SR)
    cent = (Y * fr).sum() / (Y.sum() + 1e-9)
    low = (Y[fr < 250] ** 2).sum() / ((Y ** 2).sum() + 1e-9)
    rms = np.sqrt(np.mean(dec ** 2))
    # envelope per 200 ms (up to 2 s) to verify slap attack up front and a long audible tail
    segs = []
    w = int(0.2 * SR)
    for i in range(0, min(len(dec), int(2.0 * SR)) - w + 1, w):
        segs.append(np.sqrt(np.mean(dec[i:i + w] ** 2)))
    print('%-20s dur %.2fs gain %.2f decPeak %.2f rms %.3f centroid %.0fHz low %.2f env200ms: %s' % (
        name, len(y) / SR, gain, np.max(np.abs(dec)), rms, cent, low,
        ' '.join('%.2f' % v for v in segs)))

