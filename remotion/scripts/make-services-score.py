"""Original score for the Careva+ services film (35 s). Fully synthesised → owned outright.

68.57 BPM, 1 beat = 0.875 s (26.25 frames at 30 fps). Bars of 4 beats (3.5 s).
Beats 0–6: intro (opener) · beat 6 onward: one bar per service (D A Bm G D A),
then G→A build under "why Careva+", resolve to D on the end card.
Usage: python3 remotion/scripts/make-services-score.py public/audio/careva-services-score.wav
"""
import sys, wave
import numpy as np

SR, DUR = 48000, 35.0
N = int(SR * DUR)
BEAT = 0.875
t = np.arange(N) / SR
rng = np.random.default_rng(11)
hz = lambda m: 440.0 * 2 ** ((m - 69) / 12)

def add(buf, sig, at):
    i = int(at * SR)
    if i >= len(buf): return
    j = min(len(buf), i + len(sig)); buf[i:j] += sig[: j - i]

def piano(m, length=2.2, vel=1.0):
    n = int(length * SR); tt = np.arange(n) / SR; f = hz(m)
    s = sum((1 / k ** 1.7) * np.sin(2 * np.pi * f * k * tt * (1 + 0.0004 * k * k)) * np.exp(-tt * (1.6 + 0.9 * k)) for k in range(1, 8))
    s += 0.25 * np.sin(2 * np.pi * f * tt) * np.exp(-tt * 0.6)          # sustain body
    hammer = rng.standard_normal(n) * np.exp(-tt * 140) * 0.04
    return (s + hammer) * np.minimum(1, tt / 0.004) * vel

def pad(ms, length, att=0.9, rel=1.2):
    n = int(length * SR); tt = np.arange(n) / SR
    s = np.zeros(n)
    for m in ms:
        for d in (-0.0035, 0, 0.0035):
            f = hz(m) * (1 + d)
            s += sum((1 / k ** 2.2) * np.sin(2 * np.pi * f * k * tt + k * 0.7) for k in range(1, 6))
    env = np.minimum(1, tt / att) * np.minimum(1, (length - tt) / rel)
    lfo = 1 + 0.06 * np.sin(2 * np.pi * 0.21 * tt)
    return s * env * lfo / (len(ms) * 3)

def bell(m, length=3.0):
    n = int(length * SR); tt = np.arange(n) / SR; f = hz(m)
    s = np.sin(2 * np.pi * f * tt) + 0.5 * np.sin(2 * np.pi * f * 2.76 * tt) * np.exp(-tt * 3) + 0.3 * np.sin(2 * np.pi * f * 5.4 * tt) * np.exp(-tt * 6)
    return s * np.exp(-tt * 1.4) * np.minimum(1, tt / 0.002)

def whoosh(length=0.9):
    n = int(length * SR); tt = np.arange(n) / SR
    noise = rng.standard_normal(n)
    # crude band shaping: difference + smoothing → airy swish rising then falling
    k = 40; sm = np.convolve(noise, np.ones(k) / k, "same"); air = noise - sm
    env = np.sin(np.pi * np.clip(tt / length, 0, 1)) ** 2
    return air * env * 0.06

CH = {  # (bass, voicing)
    "D": (38, [62, 66, 69, 74]), "A": (33, [61, 64, 69, 73]), "Bm": (35, [62, 66, 71, 74]),
    "G": (31, [62, 67, 71, 74]), "Em": (40, [62, 67, 71, 76]),
}
mus = np.zeros(N); padbus = np.zeros(N); fx = np.zeros(N)

# Intro (beats 0–6): sustained Dadd9 pad swelling, sparse piano motif, opener sparkle
padbus += 0  # placeholder for clarity
add(padbus, pad([62, 66, 69, 76], 6 * BEAT + 1.0, att=2.2, rel=1.0) * 0.9, 0.0)
for b, m in [(0.5, 74), (1.5, 78), (2.5, 81), (3.5, 76), (4.5, 78)]:
    add(mus, piano(m, 2.6, 0.55), b * BEAT)
add(fx, bell(86, 3.5) * 0.10, 1.25)          # logo resolves
add(fx, bell(93, 2.5) * 0.05, 1.9)           # light sweep glint

# Services (beats 6..30): one chord per bar + 8th-note piano arpeggio + soft pulse
prog = ["D", "A", "Bm", "G", "D", "A", "G", "A"]   # 6 services, then 'why' (G→A split)
for k, name in enumerate(prog[:6]):
    b0 = 6 + 4 * k; bass, voc = CH[name]
    add(padbus, pad(voc, 4 * BEAT + 0.8), b0 * BEAT)
    add(mus, piano(bass + 12, 3.2, 0.6) + piano(bass, 3.2, 0.5), b0 * BEAT)
    arp = [voc[0], voc[1], voc[2], voc[3] + (0 if k % 2 else 0), voc[2], voc[1], voc[2], voc[3]]
    for j, m in enumerate(arp):
        add(mus, piano(m + 12, 1.4, 0.32 + 0.06 * (j % 2 == 0)), (b0 + j * 0.5) * BEAT)
    add(fx, whoosh(0.8), b0 * BEAT - 0.35)     # wipe
    add(fx, bell(voc[3] + 12, 2.2) * 0.05, b0 * BEAT)
# soft heartbeat pulse on beats 1 & 3 of each service bar
for b in range(6, 30):
    if (b - 6) % 2 == 0:
        n = int(0.4 * SR); tt = np.arange(n) / SR
        kick = np.sin(2 * np.pi * np.cumsum(48 + 60 * np.exp(-tt * 28)) / SR) * np.exp(-tt * 10)
        add(mus, kick * 0.32, b * BEAT)

# Why Careva+ (beats 30–34): G then A, rising arpeggio and a gentle swell
for half, name in enumerate(["G", "A"]):
    b0 = 30 + 2 * half; bass, voc = CH[name]
    add(padbus, pad(voc, 2 * BEAT + 0.8), b0 * BEAT)
    add(mus, piano(bass + 12, 2.0, 0.6), b0 * BEAT)
    for j, m in enumerate(voc + [voc[1] + 12]):
        add(mus, piano(m + 12, 1.2, 0.34), (b0 + j * 0.4) * BEAT)
add(fx, whoosh(0.8), 30 * BEAT - 0.35)
sw = np.linspace(0, 1, int(2.0 * SR)) ** 2
add(fx, (rng.standard_normal(len(sw)) - np.convolve(rng.standard_normal(len(sw)), np.ones(30) / 30, "same")) * sw * 0.035, 34 * BEAT - 2.0)

# End card (beat 34 → end): resolve to D, full chord, bell, long tail
b0 = 34; bass, voc = CH["D"]
add(fx, whoosh(0.9), b0 * BEAT - 0.4)
add(padbus, pad(voc + [78], DUR - b0 * BEAT, att=0.4, rel=2.2) * 1.2, b0 * BEAT)
for j, m in enumerate([bass, bass + 12] + voc + [78, 81]):
    add(mus, piano(m + (12 if m > 50 else 0), 5.0, 0.55), b0 * BEAT + j * 0.045)
add(fx, bell(86, 4.0) * 0.12, b0 * BEAT)
add(mus, piano(86, 3.0, 0.4), (b0 + 2) * BEAT)

mix = mus * 0.9 + padbus * 0.55 + fx
# room: short convolution reverb
ir_n = int(1.8 * SR); ir = rng.standard_normal(ir_n) * np.exp(-np.arange(ir_n) / (0.42 * SR)); ir /= np.sqrt((ir ** 2).sum())
nfft = 1 << int(np.ceil(np.log2(N + ir_n)))
wet = np.fft.irfft(np.fft.rfft(mus * 0.6 + padbus * 0.5 + fx, nfft) * np.fft.rfft(ir, nfft), nfft)[:N]
mix = mix + wet * 0.28
mix -= np.convolve(mix, np.ones(1024) / 1024, "same")   # remove DC/rumble
d = int(0.011 * SR)
L = mix.copy(); R = mix.copy(); R[d:] = 0.85 * mix[d:] + 0.15 * mix[:-d]
st = np.stack([L, R], 1)
st = np.tanh(st * 1.15)
st /= np.max(np.abs(st)) / 0.89
st *= np.clip((DUR - t) / 1.2, 0, 1)[:, None] * np.clip(t / 0.05, 0, 1)[:, None]
out = sys.argv[1] if len(sys.argv) > 1 else "score.wav"
with wave.open(out, "wb") as w:
    w.setnchannels(2); w.setsampwidth(2); w.setframerate(SR); w.writeframes((st * 32767).astype("<i2").tobytes())
print("wrote", out)
