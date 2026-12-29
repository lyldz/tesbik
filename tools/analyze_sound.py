#!/usr/bin/env python3
"""Numerical acoustic analysis for tesbik collision WAV files.

Pure standard-library Python (no numpy/scipy). Measures duration, peak, RMS,
crest factor, DC offset, hard-clip count and spectral band energy ratios.

Usage:
    python3 tools/analyze_sound.py <wav-or-dir> [...]
    python3 tools/analyze_sound.py --markdown <wav-or-dir> [...]
    python3 tools/analyze_sound.py --summary --markdown <dir>  # average old/new groups
"""
from __future__ import annotations

import cmath
import math
import os
import re
import struct
import sys
import wave

BANDS = [
    ("<200", 0.0, 200.0),
    ("200-600", 200.0, 600.0),
    ("600-1500", 600.0, 1500.0),
    ("1500-4000", 1500.0, 4000.0),
    (">4000", 4000.0, float("inf")),
]


def read_wav(path: str):
    with wave.open(path, "rb") as w:
        if w.getnchannels() != 1 or w.getsampwidth() != 2:
            raise ValueError(f"{path}: expected 16-bit mono PCM")
        rate = w.getframerate()
        raw = w.readframes(w.getnframes())
    count = len(raw) // 2
    samples = [s / 32768.0 for s in struct.unpack(f"<{count}h", raw)]
    return samples, rate


def _fft(values):
    n = len(values)
    if n <= 1:
        return values[:]
    # Iterative radix-2 Cooley-Tukey (n must be a power of two).
    j = 0
    a = list(values)
    for i in range(1, n):
        bit = n >> 1
        while j & bit:
            j ^= bit
            bit >>= 1
        j |= bit
        if i < j:
            a[i], a[j] = a[j], a[i]
    length = 2
    while length <= n:
        angle = -2.0 * math.pi / length
        wlen = cmath.exp(complex(0, angle))
        half = length // 2
        for start in range(0, n, length):
            w = 1 + 0j
            for k in range(start, start + half):
                u = a[k]
                v = a[k + half] * w
                a[k] = u + v
                a[k + half] = u - v
                w *= wlen
        length <<= 1
    return a


def analyze(path: str):
    samples, rate = read_wav(path)
    n = len(samples)
    duration_ms = 1000.0 * n / rate
    peak = max(abs(x) for x in samples)
    rms = math.sqrt(sum(x * x for x in samples) / n)
    crest = peak / rms if rms > 1e-12 else float("inf")
    dc = sum(samples) / n
    # Hard clipping: sample at or beyond full scale (+/-32767 or +/-32768).
    clip_count = sum(1 for x in samples if abs(x) >= 32767.0 / 32768.0)

    size = 1
    while size < n:
        size <<= 1
    spectrum = _fft([complex(x, 0.0) for x in samples] + [0j] * (size - n))
    half = size // 2
    freq_step = rate / size
    bin_power = [abs(spectrum[i]) ** 2 for i in range(1, half + 1)]
    total = sum(bin_power) or 1e-30

    band_ratio = {}
    for name, lo, hi in BANDS:
        energy = 0.0
        for idx, power in enumerate(bin_power):
            freq = (idx + 1) * freq_step
            if lo <= freq < hi:
                energy += power
        band_ratio[name] = 100.0 * energy / total

    # Envelope: time until waveform decays below -40 dB of its peak.
    threshold = peak * 0.01
    last = 0
    for i, x in enumerate(samples):
        if abs(x) >= threshold:
            last = i
    effective_ms = 1000.0 * (last + 1) / rate

    return {
        "file": os.path.basename(path),
        "rate": rate,
        "samples": n,
        "duration_ms": duration_ms,
        "effective_ms": effective_ms,
        "peak": peak,
        "peak_dbfs": 20.0 * math.log10(peak) if peak > 0 else -999.0,
        "rms": rms,
        "rms_dbfs": 20.0 * math.log10(rms) if rms > 0 else -999.0,
        "crest": crest,
        "dc": dc,
        "clip_count": clip_count,
        "bands": band_ratio,
    }


def collect(paths):
    files = []
    for p in paths:
        if os.path.isdir(p):
            for name in sorted(os.listdir(p)):
                if name.lower().endswith(".wav"):
                    files.append(os.path.join(p, name))
        else:
            files.append(p)
    return [analyze(f) for f in files]


GROUP_RE = re.compile(r"^(old|new)_([a-z]+)_(v\d+|milestone)\.wav$")
MATERIAL_ORDER = ["kuka", "kehribar", "oltu", "inci", "yesim"]


def summarize(rows):
    """Average files named old/new_<material>_vN|milestone.wav into groups."""
    groups = {}
    for r in rows:
        match = GROUP_RE.match(r["file"])
        if not match:
            continue
        variant, material, kind = match.groups()
        key = (material, variant, "milestone" if kind == "milestone" else "normal")
        groups.setdefault(key, []).append(r)
    summary = []
    for key in sorted(
        groups,
        key=lambda k: (
            MATERIAL_ORDER.index(k[0]) if k[0] in MATERIAL_ORDER else 99,
            0 if k[1] == "old" else 1,
            1 if k[2] == "milestone" else 0,
        ),
    ):
        items = groups[key]
        count = len(items)
        summary.append(
            {
                "file": f"{key[1]}_{key[0]}_{key[2]} (n={count})",
                "duration_ms": sum(x["duration_ms"] for x in items) / count,
                "effective_ms": sum(x["effective_ms"] for x in items) / count,
                "peak": max(x["peak"] for x in items),
                "rms": sum(x["rms"] for x in items) / count,
                "rms_dbfs": sum(x["rms_dbfs"] for x in items) / count,
                "crest": sum(x["crest"] for x in items) / count,
                "dc": sum(x["dc"] for x in items) / count,
                "clip_count": sum(x["clip_count"] for x in items),
                "bands": {
                    name: sum(x["bands"][name] for x in items) / count
                    for name, _, _ in BANDS
                },
            }
        )
    return summary


def format_table(rows):
    header = (
        "| Dosya | Süre ms | Etkin ms | Peak | RMS | RMS dBFS | Crest | DC | Clip | "
        + " | ".join(f"{name} Hz %" for name, _, _ in BANDS)
        + " |"
    )
    sep = "|" + "---|" * (10 + len(BANDS))
    lines = [header, sep]
    for r in rows:
        lines.append(
            "| {file} | {duration_ms:.1f} | {effective_ms:.1f} | {peak:.3f} | {rms:.4f} | "
            "{rms_dbfs:.1f} | {crest:.2f} | {dc:+.4f} | {clip_count} | ".format(**r)
            + " | ".join(f"{r['bands'][name]:.1f}" for name, _, _ in BANDS)
            + " |"
        )
    return "\n".join(lines)


def main(argv):
    markdown = "--markdown" in argv
    summary = "--summary" in argv
    paths = [a for a in argv[1:] if not a.startswith("--")]
    if not paths:
        print(__doc__)
        return 2
    rows = collect(paths)
    if summary:
        rows = summarize(rows)
    if markdown:
        print(format_table(rows))
    else:
        for r in rows:
            print(
                f"{r['file']}: dur={r['duration_ms']:.1f}ms eff={r['effective_ms']:.1f}ms "
                f"peak={r['peak']:.3f} rms={r['rms']:.4f} ({r['rms_dbfs']:.1f}dBFS) "
                f"crest={r['crest']:.2f} dc={r['dc']:+.4f} clip={r['clip_count']} "
                + " ".join(f"{n}={r['bands'][n]:.1f}%" for n, _, _ in BANDS)
            )
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
