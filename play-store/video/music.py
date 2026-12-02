import numpy as np, wave
SR, DUR, BPM = 44100, 30.0, 100
t = np.arange(int(SR * DUR)) / SR
beat = 60 / BPM
def hz(n): return 440 * 2 ** ((n - 69) / 12)
chords = [[62, 66, 69, 73], [59, 62, 66, 69], [55, 59, 62, 66, 69], [57, 61, 64, 68]]  # Dmaj7 Bm7 Gmaj9 A(maj7)
bar = 4 * beat; seg = 2 * bar
out = np.zeros((len(t), 2))
for ci in range(int(DUR / seg) + 1):
    ch = chords[ci % 4]; start = ci * seg
    env = np.clip((t - start) / 0.8, 0, 1) * np.clip((start + seg + 0.8 - t) / 0.8, 0, 1)
    for k, n in enumerate(ch):
        for det, pan in ((-0.15, 0.3), (0.15, 0.7)):
            w = np.sin(2 * np.pi * (hz(n) + det) * t) * env * 0.045
            out[:, 0] += w * (1 - pan); out[:, 1] += w * pan
    # bass
    b = np.sin(2 * np.pi * hz(ch[0] - 12) * t) * env * 0.09
    out += b[:, None] * 0.5
    # pluck arpeggio on eighth notes (starts after the hook)
    for e in range(16):
        on = start + e * beat / 2
        if on < 3.4 or on > DUR - 2.5: continue
        n = ch[[0, 2, 1, 3, 2, len(ch) - 1, 1, 2][e % 8]] + 12
        i0 = int(on * SR); L = int(0.6 * SR); tt = np.arange(L) / SR
        p = (np.sin(2 * np.pi * hz(n) * tt) + 0.3 * np.sin(4 * np.pi * hz(n) * tt)) * np.exp(-tt * 7) * 0.07
        seg_ = out[i0:i0 + L]; p = p[:len(seg_)]
        pan = 0.35 if e % 2 else 0.65
        seg_[:, 0] += p * (1 - pan); seg_[:, 1] += p * pan
    # soft kick on beats 1 and 3
    for bb in (0, 2, 4, 6):
        on = start + bb * beat
        if on < 3.4 or on > DUR - 2.5: continue
        i0 = int(on * SR); L = int(0.25 * SR); tt = np.arange(L) / SR
        k = np.sin(2 * np.pi * (55 + 90 * np.exp(-tt * 30)) * tt) * np.exp(-tt * 14) * 0.25
        out[i0:i0 + L] += k[:len(out[i0:i0 + L]), None]
# simple echo for space
d = int(0.32 * SR); out[d:] += out[:-d] * 0.22
fade = np.clip(t / 1.0, 0, 1) * np.clip((DUR - t) / 2.0, 0, 1)
out *= fade[:, None]
out = out / np.max(np.abs(out)) * 0.8
pcm = (out * 32767).astype(np.int16)
with wave.open("music.wav", "wb") as w:
    w.setnchannels(2); w.setsampwidth(2); w.setframerate(SR); w.writeframes(pcm.tobytes())
print("ok")
