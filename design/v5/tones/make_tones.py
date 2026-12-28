"""Synthesizes Nudge's 5 reminder tones (no samples, no licences). Run: python3 make_tones.py <res/raw dir>"""
import sys, wave, numpy as np
SR = 22050
def t(d): return np.arange(int(SR * d)) / SR

def bell(f0, dur, partials, amp=1.0):
    x = t(dur); y = np.zeros_like(x)
    for ratio, a, decay in partials:
        y += a * np.sin(2 * np.pi * f0 * ratio * x + ratio) * np.exp(-x * decay)
    att = np.minimum(1, x / 0.004)            # 4 ms attack, no click
    return amp * y * att

TEMPLE = [(0.5, .55, 1.1), (1.0, 1.0, 1.6), (1.19, .45, 2.2), (1.56, .35, 3.0), (2.0, .30, 3.6), (2.51, .22, 4.5), (2.66, .18, 5.2), (3.01, .12, 6.0)]
CHIME = [(1.0, 1.0, 3.2), (2.0, .25, 5.0), (3.0, .08, 7.0)]
SOFTBELL = [(1.0, 1.0, 3.5), (2.0, .3, 5.5), (2.76, .15, 7.0), (5.4, .06, 12.0)]

def mix(total, parts):
    out = np.zeros(int(SR * total))
    for start, sig in parts:
        i = int(SR * start); n = min(len(sig), len(out) - i)
        out[i:i + n] += sig[:n]
    return out

def knock(dur=0.12):
    x = t(dur); rng = np.random.default_rng(7)
    body = np.sin(2 * np.pi * 820 * x) * np.exp(-x * 60) + 0.6 * np.sin(2 * np.pi * 1340 * x) * np.exp(-x * 80)
    click = rng.standard_normal(len(x)) * np.exp(-x * 400) * 0.35
    return body + click

TONES = {
    "tone_bell": mix(2.6, [(0, bell(330, 2.6, TEMPLE))]),
    "tone_chime": mix(1.3, [(0, bell(1318.5, 1.3, CHIME))]),
    "tone_knock": mix(0.45, [(0, knock()), (0.18, knock() * .85)]),
    "tone_two": mix(1.4, [(0, bell(784, 0.9, SOFTBELL)), (0.42, bell(1046.5, 1.0, SOFTBELL))]),
    "tone_rise": mix(4.0, [(0.0, bell(523.3, 1.6, SOFTBELL, .30)), (0.6, bell(659.3, 1.6, SOFTBELL, .45)),
                           (1.2, bell(784, 1.6, SOFTBELL, .65)), (1.8, bell(1046.5, 2.2, SOFTBELL, 1.0))]),
}

out = sys.argv[1]
for name, y in TONES.items():
    fade = np.ones_like(y); n = int(SR * .05); fade[-n:] = np.linspace(1, 0, n)
    y = y * fade
    y = y / np.max(np.abs(y)) * 10 ** (-1 / 20)          # peak -1 dBFS
    with wave.open(f"{out}/{name}.wav", "wb") as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(SR)
        w.writeframes((y * 32767).astype("<i2").tobytes())
    print(name, f"{len(y) / SR:.1f}s")
