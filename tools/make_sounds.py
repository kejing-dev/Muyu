"""Builds res/raw/*.wav and platform/SoundBank.kt from CC0 recordings (sources: factory apps/muyu-fish/build/sound-sources.md).

Usage: python make_sounds.py <takes.json> <res/raw dir> <SoundBank.kt path>
takes.json: {"small": [{"file": "...mp3", "hit": 0, "note": "..."}, ...], "mid": [...], "large": [...],
             "tick": {"file": "...", "hit": 4}}
Needs numpy, scipy, miniaudio (mp3 decode; no ffmpeg on the factory PCs).

v0.1.3 (QA #3 q3-1): pitch is read from the whole sound and every take must keep >= 55 % of its energy within
±1 semitone of the fish's pitch (else the script stops); each fish gets the same gentle +6 dB body resonance at its pitch.

v0.1.2 (QA #2 q2-1「每只木鱼听着是同一件乐器」): every take of a fish is resampled so its dominant mode sits on the
fish's own pitch (takes.json "pitch": small 1850 / mid 1150 / large 700 Hz; takes are assigned so the shifts stay small),
so the variety is timbre, attack and decay, the ±5 % jitter and strike strength, never a pitch jump.

Per take (v0.1.1, user 2026-11-22「声音不好听，不真实，也没有 variation」): cut from 2 ms before the strike, <= 0.9 s
with a 60 ms fade; warm EQ: 140 Hz high-pass, -3 dB at 320 Hz (boxy low end), -5 dB at 3.8 kHz (harsh click), 6 kHz
low-pass; then two renders: hard (as is) and soft (2.6 kHz low-pass, the darker sound of a lighter strike). All takes of
a fish are matched on the RMS of their first 120 ms, then the whole fish is scaled so the loudest hard take peaks at
-1 dBFS and lifted 2 dB, takes that would pass -1 dBFS get a soft tanh knee (soft renders keep their relative level, they play at lower volume anyway).
"""
import json
import os
import sys
import wave

import miniaudio
import numpy as np
from scipy.signal import butter, sosfiltfilt, lfilter, resample

SR = 48000


def load(path):
    d = miniaudio.decode_file(path, output_format=miniaudio.SampleFormat.FLOAT32, nchannels=1, sample_rate=SR)
    return np.frombuffer(d.samples, dtype=np.float32).astype(np.float64)


def onsets(x):
    env = np.array([np.abs(x[i:i + 480]).max() for i in range(0, len(x), 480)])
    thr = env.max() * 0.18
    on = []
    for i in range(len(env)):
        if env[i] > thr and (i == 0 or env[i - 1] <= thr * 0.6) and (not on or i - on[-1] > 12):
            on.append(i)
    out = []
    for i in on:
        s = i * 480
        seg = np.abs(x[max(0, s - 480):s + 960])
        first = max(0, s - 480) + int(np.argmax(seg > seg.max() * 0.2))
        out.append(max(0, first - int(0.002 * SR)))
    return out


def peaking(x, f0, gain_db, q=1.0):
    a = 10 ** (gain_db / 40)
    w = 2 * np.pi * f0 / SR
    al = np.sin(w) / (2 * q)
    b = [1 + al * a, -2 * np.cos(w), 1 - al * a]
    aa = [1 + al / a, -2 * np.cos(w), 1 - al / a]
    return lfilter(np.array(b) / aa[0], np.array(aa) / aa[0], x)


def warm(x):
    x = sosfiltfilt(butter(2, 140, btype='high', fs=SR, output='sos'), x)
    x = peaking(x, 320, -3.0, 0.9)
    x = peaking(x, 3800, -5.0, 1.0)
    return sosfiltfilt(butter(4, 6000, btype='low', fs=SR, output='sos'), x)


def soft(x):
    return sosfiltfilt(butter(2, 2600, btype='low', fs=SR, output='sos'), x)


def cut(x, start, ms):
    y = x[start:start + int(ms / 1000 * SR)].copy()
    # stop at the next strike (multi-hit files) and at the noise floor
    f = int(0.06 * SR)
    y[-f:] *= np.linspace(1, 0, f)
    return y


LIFT = 10 ** (2 / 20)
CEIL = 10 ** (-1 / 20)


def limit(x):
    """Soft limiter: only takes that would pass -1 dBFS get a tanh knee scaled so their peak lands on -1 dBFS."""
    p = np.abs(x).max()
    if p <= CEIL:
        return x
    c = CEIL
    for _ in range(40):  # c * tanh(p / c) = CEIL
        c *= CEIL / (c * np.tanh(p / c))
    return c * np.tanh(x / c)


def write(path, x):
    pcm = np.clip(np.round(x * 32767), -32768, 32767).astype('<i2')
    with wave.open(path, 'wb') as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(SR)
        w.writeframes(pcm.tobytes())


def f0(x):
    """v0.1.3 (QA #3 q3-1): the pitch of the WHOLE sound — the peak of the full clip's energy spectrum, 300-4000 Hz.
    (v0.1.2 read only the first 150 ms; a woodblock whose attack rang at 1850 Hz but whose body rang at 1346 Hz slipped
    through.)"""
    S = np.abs(np.fft.rfft(x, n=1 << 17)) ** 2
    fr = np.fft.rfftfreq(1 << 17, 1 / SR)
    band = (fr >= 300) & (fr <= 4000)
    return float(fr[band][np.argmax(S[band])])


def concentration(x, pitch):
    """Share of the whole sound's energy (>= 100 Hz) within ±1 semitone of [pitch]."""
    S = np.abs(np.fft.rfft(x, n=1 << 17)) ** 2
    fr = np.fft.rfftfreq(1 << 17, 1 / SR)
    band = (fr >= pitch * 2 ** (-1 / 12)) & (fr <= pitch * 2 ** (1 / 12))
    return float(S[band].sum() / S[fr >= 100].sum())


MIN_CONCENTRATION = 0.55
BODY_DB = 6.0


def to_pitch(x, target):
    """Resamples a take so its dominant mode lands on [target] Hz (v0.1.2 q2-1: one fish = one pitch)."""
    ratio = target / f0(x)
    y = resample(x, max(16, int(round(len(x) / ratio))))
    return y, ratio


def take(spec, cache):
    x = cache.setdefault(spec['file'], load(spec['file']))
    ons = onsets(x)
    if 'at' in spec:  # a strike quieter than the onset threshold: its start in seconds
        seg = np.abs(x[int(spec['at'] * SR) - 480:int(spec['at'] * SR) + 960])
        start = max(0, int(spec['at'] * SR) - 480 + int(np.argmax(seg > seg.max() * 0.2)) - int(0.002 * SR))
        nxt = next((o for o in ons if o > start + 4800), len(x))
    else:
        i = spec.get('hit', 0)
        start = ons[i]
        nxt = ons[i + 1] if i + 1 < len(ons) else len(x)
    ms = min(spec.get('ms', 900), (nxt - start) / SR * 1000 - 5)
    return warm(cut(x, start, ms))


def main(spec_path, out_dir, kt_path):
    spec = json.load(open(spec_path, encoding='utf-8'))
    cache = {}
    counts = {}
    names = []
    report = []
    for size in ('small', 'mid', 'large'):
        target = spec['pitch'][size]
        hard = []
        for sp in spec[size]:
            raw = take(sp, cache)
            before = f0(raw)
            y, ratio = to_pitch(raw, target)
            y = y[: int(0.9 * SR)]
            fd = int(0.06 * SR)
            y[-fd:] *= np.linspace(1, 0, fd)
            # the fish's body: a gentle resonance at its own pitch, the same for every take of that fish
            y = peaking(y, target, BODY_DB, 2.5)
            after = f0(y)
            conc = concentration(y, target)
            if conc < MIN_CONCENTRATION or abs(12 * np.log2(after / target)) > 0.5:
                raise SystemExit(f'take {sp} for {size} rejected: {after:.0f} Hz, {conc:.2f} of its energy at {target} Hz')
            report.append((size, os.path.basename(sp['file']), sp.get('hit', sp.get('at')), before, after, 12 * np.log2(ratio), conc))
            hard.append(y)
        rms = [np.sqrt(np.mean(h[: int(0.12 * SR)] ** 2)) for h in hard]
        ref = np.median(rms)
        hard = [h * (ref / r) for h, r in zip(hard, rms)]
        k = 10 ** (-1 / 20) / max(np.abs(h).max() for h in hard)
        for n, h in enumerate(hard, 1):
            h = limit(h * k * LIFT)
            write(os.path.join(out_dir, f'fish_{size}_{n}_hard.wav'), h)
            write(os.path.join(out_dir, f'fish_{size}_{n}_soft.wav'), limit(soft(h)))
            names += [f'fish_{size}_{n}_hard', f'fish_{size}_{n}_soft']
            print('%-6s take %d  %.3fs  peak %.1f dBFS  <- %s hit %d' % (size, n, len(h) / SR, 20 * np.log10(np.abs(h).max()), os.path.basename(spec[size][n - 1]['file']), spec[size][n - 1].get('hit', 0)))
        counts[size] = len(hard)
    for r in report:
        print('PITCH %-6s %-55s hit %-5s %7.1f Hz -> %7.1f Hz (%+5.1f st) energy@pitch %.2f' % r)
    t = take(spec['tick'], cache)[: int(0.09 * SR)]
    f = int(0.03 * SR)
    t[-f:] *= np.linspace(1, 0, f)
    write(os.path.join(out_dir, 'tick.wav'), t / np.abs(t).max() * 10 ** (-1 / 20))
    names.append('tick')
    clips = ',\n'.join(f'                "{n}" to R.raw.{n}' for n in names)
    kt = f'''package io.embodit.muyufish.platform

import io.embodit.muyufish.R

/** Generated by tools/make_sounds.py: every clip and how many takes each fish has. Do not edit by hand. */
object SoundBank {{
    private val TAKES = mapOf("small" to {counts['small']}, "mid" to {counts['mid']}, "large" to {counts['large']})

    fun takes(size: String): Int = TAKES[size] ?: 1

    /** take is 0-based. */
    fun name(size: String, take: Int, hard: Boolean): String = "fish_${{size}}_${{take + 1}}_${{if (hard) "hard" else "soft"}}"

    val CLIPS: List<Pair<String, Int>> =
        listOf(
{clips},
        )
}}
'''
    open(kt_path, 'w', encoding='utf-8').write(kt)
    print(len(names), 'clips', counts)


if __name__ == '__main__':
    main(*sys.argv[1:4])
