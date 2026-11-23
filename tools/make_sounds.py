"""Builds res/raw/*.wav from the two CC0 freesound recordings (see build/sound-sources.md in the factory).

Usage: python make_sounds.py <mokugyo-hq.mp3> <temple-blocks-hq.mp3> <out res/raw dir>
Needs numpy, scipy, miniaudio (mp3 decode). Steps per clip (design sound.sources.processing): band-pass 120 Hz-6 kHz,
cut from 2 ms before the onset, <= 1.2 s with a 30 ms fade, optional pitch micro-shift (resample), side clips low-passed
at 2.2 kHz and shortened (dull, short), peak normalised to -1 dBFS (centre) / -4 dBFS (side) / -1 dBFS tick.
"""
import sys, wave
import numpy as np, miniaudio
from scipy.signal import butter, sosfiltfilt, resample

SR = 48000

def load(path):
    d = miniaudio.decode_file(path, output_format=miniaudio.SampleFormat.FLOAT32, nchannels=1, sample_rate=SR)
    return np.frombuffer(d.samples, dtype=np.float32).astype(np.float64)

def band(x, lo=120, hi=6000):
    return sosfiltfilt(butter(4, [lo, hi], btype='band', fs=SR, output='sos'), x)

def lowpass(x, hz):
    return sosfiltfilt(butter(4, hz, btype='low', fs=SR, output='sos'), x)

def onsets(x, n):
    env = np.array([np.abs(x[i:i + 480]).max() for i in range(0, len(x), 480)])
    thr = env.max() * 0.25
    on = []
    for i in range(len(env)):
        if env[i] > thr and (i == 0 or env[i - 1] <= thr * 0.6) and (not on or i - on[-1] > 15):
            on.append(i)
    out = []
    for i in on[:n]:
        s = i * 480
        seg = np.abs(x[s:s + 960])
        first = s + int(np.argmax(seg > seg.max() * 0.2))  # sample where the strike rises
        out.append(max(0, first - int(0.002 * SR)))
    return out

def cut(x, start, ms):
    y = x[start:start + int(ms / 1000 * SR)].copy()
    f = int(0.03 * SR)
    y[-f:] *= np.linspace(1, 0, f)
    return y

def shift(x, rate):
    return x if rate == 1.0 else resample(x, int(round(len(x) / rate)))

def norm(x, dbfs):
    return x / np.abs(x).max() * 10 ** (dbfs / 20)

def write(path, x):
    pcm = np.clip(np.round(x * 32767), -32768, 32767).astype('<i2')
    with wave.open(path, 'wb') as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(SR); w.writeframes(pcm.tobytes())

def main(moku, blocks, out):
    m = band(load(moku))
    b = band(load(blocks))
    mo = onsets(m, 1)[0]
    bo = onsets(b, 5)
    take = {'moku': cut(m, mo, 900)}
    for k, s in enumerate(bo):
        take[f'b{k + 1}'] = cut(b, s, 1000)
    # centre: bright, full; side: dull (low-passed), shorter, quieter
    plan = {
        'small': {'center': [('moku', 1.0), ('moku', 0.985), ('moku', 1.015)], 'side': [('moku', 0.97), ('b4', 1.0)]},
        'mid': {'center': [('b3', 1.0), ('b3', 0.985), ('b2', 1.0)], 'side': [('b3', 0.97), ('b2', 0.99)]},
        'large': {'center': [('b1', 1.0), ('b1', 0.985), ('b1', 1.015)], 'side': [('b1', 0.97), ('b2', 0.93)]},
    }
    rows = []
    for size, zones in plan.items():
        for zone, items in zones.items():
            for i, (src, rate) in enumerate(items, 1):
                x = shift(take[src], rate)
                if zone == 'side':
                    x = lowpass(x, 2200)[: int(0.45 * SR)]
                    f = int(0.03 * SR); x[-f:] *= np.linspace(1, 0, f)
                    x = norm(x, -4.0)
                else:
                    x = norm(x[: int(1.2 * SR)], -1.0)
                name = f'fish_{size}_{zone}_{i}'
                write(f'{out}/{name}.wav', x)
                rows.append((name, src, rate, len(x) / SR))
    t = take['b5'][: int(0.09 * SR)].copy(); f = int(0.03 * SR); t[-f:] *= np.linspace(1, 0, f)
    write(f'{out}/tick.wav', norm(t, -1.0)); rows.append(('tick', 'b5', 1.0, len(t) / SR))
    for r in rows:
        print('%-20s src=%-4s rate=%.3f %.3fs' % r)

if __name__ == '__main__':
    main(*sys.argv[1:4])
