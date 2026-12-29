#!/usr/bin/env python3
"""Turn CC0 Freesound preview recordings into the 43 mono OGG clips shipped in res/raw.

The raw CC0 previews are NOT stored in this repository. Download them into a
local directory (see SOUNDS_SOURCES.md for URLs) under their Freesound IDs, e.g.
565027.ogg, then run:

    python3 tools/process_real_sounds.py --sources /tmp/tesbik_raw_sources/raw \
        --out app/src/main/res/raw --metrics /tmp/tesbik_sound_metrics.json \
        --markdown /tmp/tesbik_sound_metrics.md

Requirements: ffmpeg/ffprobe on PATH (libvorbis encoder) and Python 3 stdlib.
The script uses only the Python standard library.
"""
import argparse
import array
import json
import math
import os
import subprocess
import sys
import tempfile
import wave

SR = 48000
TARGET_PEAK_DBFS = -3.0
TARGET_PEAK = 10.0 ** (TARGET_PEAK_DBFS / 20.0)
PRE_ROLL_MS = 1.0
FADE_IN_MS = 0.6
FADE_OUT_MS = 4.0
MIN_CLIP_MS = 60.0
MAX_CLIP_MS = 320.0

# Each event is (envelope-peak time in seconds, optional hard end offset in ms).
# The optional end offset keeps marble bounces out of the oltu "single strike"
# clips; every other clip ends on its own natural decay.
SETS = [
    {
        "key": "kuka",
        "prefix": "bead_kuka",
        "label": "Kuka Agaci (wooden sticks click)",
        "source_id": "855313",
        "highpass_hz": 0,
        "end_floor_db": -52.0,
        "events": [(0.112, None), (0.609, None), (1.113, None), (1.618, None),
                   (2.119, None), (2.618, None), (3.112, None), (3.623, None)],
    },
    {
        "key": "kehribar",
        "prefix": "bead_kehribar",
        "label": "Sikma Kehribar (resin/plastic)",
        "source_id": "383863",
        "highpass_hz": 70,
        "end_floor_db": -52.0,
        "events": [(6.783, None), (8.414, None), (13.400, None), (16.319, None),
                   (16.683, None), (17.900, None), (22.183, None), (24.177, None)],
    },
    {
        "key": "inci",
        "prefix": "bead_inci",
        "label": "Doga Inci (pearl/glass bead taps)",
        "source_id": "347928",
        "highpass_hz": 70,
        "end_floor_db": -52.0,
        "events": [(1.976, None), (2.634, None), (3.297, None), (3.918, None),
                   (4.404, None), (5.807, None), (6.178, None), (6.585, None)],
    },
    {
        "key": "oltu",
        "prefix": "bead_oltu",
        "label": "Oltu Tasi (black marble)",
        "source_id": "593486",
        "highpass_hz": 0,
        "end_floor_db": -52.0,
        "events": [(0.910, 48), (3.080, 52), (3.923, 56), (5.266, 77),
                   (6.535, 49), (7.995, 92), (9.004, 86), (10.256, 90)],
    },
    {
        "key": "yesim",
        "prefix": "bead_yesim",
        "label": "Zumrut Yesim (stone)",
        "source_id": "858891",
        "highpass_hz": 70,
        "end_floor_db": -44.0,
        "events": [(2.517, None), (4.599, None), (5.281, None), (6.303, None),
                   (9.459, None), (11.372, None), (13.448, None), (17.010, None)],
    },
    {
        "key": "durak",
        "prefix": "durak_hit",
        "label": "Durak / tur gecisi (metal tap)",
        "source_id": "450874",
        "highpass_hz": 70,
        "end_floor_db": -52.0,
        "events": [(1.699, None), (2.481, None), (4.028, None)],
    },
]


def decode_to_pcm(path, tmpdir):
    """Decode any ffmpeg-readable file to 48 kHz mono float samples (-1..1)."""
    wav_path = os.path.join(tmpdir, "decoded.wav")
    subprocess.run(
        ["ffmpeg", "-y", "-loglevel", "error", "-i", path,
         "-ar", str(SR), "-ac", "1", "-c:a", "pcm_s16le", wav_path],
        check=True,
    )
    return read_wav_mono(wav_path)


def read_wav_mono(path):
    with wave.open(path, "rb") as w:
        assert w.getframerate() == SR, "expected 48 kHz"
        assert w.getnchannels() == 1, "expected mono"
        assert w.getsampwidth() == 2, "expected 16-bit PCM"
        raw = array.array("h")
        raw.frombytes(w.readframes(w.getnframes()))
    return [v / 32768.0 for v in raw]


def write_wav_mono(path, samples):
    out = array.array("h")
    for v in samples:
        s = int(round(v * 32768.0))
        s = max(-32768, min(32767, s))
        out.append(s)
    with wave.open(path, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(SR)
        w.writeframes(out.tobytes())


def moving_rms(samples, hop=48):
    """1 ms RMS envelope at 48 kHz."""
    out = []
    for i in range(0, len(samples) - hop + 1, hop):
        s = 0.0
        for v in samples[i:i + hop]:
            s += v * v
        out.append(math.sqrt(s / hop))
    return out


def find_onset_and_end(samples, hint, hard_end_ms, next_hint, end_floor_db):
    """Locate the attack start and natural decay end around an approximate hit time."""
    win_start = max(0, int((hint - 0.030) * SR))
    win_end = min(len(samples), int((hint + 0.040) * SR))
    window = samples[win_start:win_end]
    if not window:
        raise ValueError("empty hit window")
    env = moving_rms(window)
    peak_frame = max(range(len(env)), key=lambda i: env[i])
    peak_rms = env[peak_frame]
    local_peak = max(abs(v) for v in window)
    if local_peak <= 0:
        raise ValueError("silent hit")
    # Walk back from the local envelope peak until the 1 ms RMS drops below 5%
    # of the peak (or 25 dB below); that frame is the start of the attack.
    onset_threshold = max(peak_rms * 0.05, local_peak * 0.02, 10 ** (-55 / 20))
    frame = peak_frame
    while frame > 0 and env[frame] > onset_threshold:
        frame -= 1
    onset = win_start + frame * 48
    onset -= int(round(PRE_ROLL_MS * SR / 1000.0))
    onset = max(0, onset)

    # Natural decay end: first stretch of 4 ms under -48 dBFS, capped at 320 ms,
    # at the per-hit cap that excludes a following marble bounce, and before
    # the next trigger in the same source recording.
    floor = 10 ** (end_floor_db / 20)
    rel_floor = peak_rms * 0.0018
    threshold = max(floor, rel_floor)
    env2 = moving_rms(samples[onset:])
    cap_ms = min(MAX_CLIP_MS, hard_end_ms or MAX_CLIP_MS)
    if next_hint is not None:
        cap_ms = min(cap_ms, (next_hint - 0.003 - onset / SR) * 1000.0)
    max_frames = int(cap_ms)
    max_frames = max(20, min(max_frames, len(env2) - 4))
    below = 0
    end_frame = max_frames
    for i in range(1, max_frames):
        if env2[i] < threshold:
            below += 1
            if below >= 4 and i >= 20:  # at least 20 ms long
                end_frame = i - below + 1
                break
        else:
            below = 0
    # Keep the natural low-level decay and guarantee a usable minimum length,
    # but never cross a hard cap (e.g. a marble bounce) or the next trigger.
    end_frame = max(end_frame, int(MIN_CLIP_MS))
    end_frame = min(end_frame, max_frames)
    end = onset + end_frame * 48
    end = min(end, len(samples), onset + int(cap_ms * SR / 1000.0))
    return onset, end


def highpass_biquad(samples, fc, q=0.70710678):
    """Second-order Butterworth high-pass (RBJ cookbook), 48 kHz."""
    if fc <= 0:
        return samples
    w0 = 2.0 * math.pi * fc / SR
    alpha = math.sin(w0) / (2.0 * q)
    cosw = math.cos(w0)
    b0 = (1.0 + cosw) / 2.0
    b1 = -(1.0 + cosw)
    b2 = (1.0 + cosw) / 2.0
    a0 = 1.0 + alpha
    a1 = -2.0 * cosw
    a2 = 1.0 - alpha
    b0 /= a0
    b1 /= a0
    b2 /= a0
    a1 /= a0
    a2 /= a0
    x1 = x2 = y1 = y2 = 0.0
    out = []
    for x in samples:
        y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
        x2, x1 = x1, x
        y2, y1 = y1, y
        out.append(y)
    return out


def remove_dc(samples):
    if not samples:
        return samples
    mean = sum(samples) / len(samples)
    return [v - mean for v in samples]


def apply_fades(samples):
    out = list(samples)
    n = len(out)
    fade_in = max(1, min(n // 2, int(round(FADE_IN_MS * SR / 1000.0))))
    if fade_in > 1:
        span = fade_in - 1
        for i in range(fade_in):
            out[i] *= 0.5 * (1.0 - math.cos(math.pi * i / span))
    else:
        out[0] = 0.0
    fade_out = max(2, min(n // 2, int(round(FADE_OUT_MS * SR / 1000.0))))
    span = fade_out - 1
    for j in range(fade_out):
        out[n - fade_out + j] *= 0.5 * (1.0 + math.cos(math.pi * j / span))
    out[0] = 0.0
    out[-1] = 0.0
    return out


def extract_clip(samples, hint, hard_end_ms, highpass_hz, next_hint, end_floor_db):
    onset, end = find_onset_and_end(samples, hint, hard_end_ms, next_hint, end_floor_db)
    clip = samples[onset:end]
    clip = remove_dc(clip)
    if highpass_hz:
        clip = highpass_biquad(clip, highpass_hz)
        clip = remove_dc(clip)
    clip = apply_fades(clip)
    clip = remove_dc(clip)
    # Final 2 ms tail fade + 0.1 ms head fade keep DC tiny and edges at zero.
    n = len(clip)
    tail = max(2, min(n // 4, int(round(2.0 * SR / 1000.0))))
    span = tail - 1
    for j in range(tail):
        clip[n - tail + j] *= 0.5 * (1.0 + math.cos(math.pi * j / span))
    head = max(2, min(n // 4, int(round(0.1 * SR / 1000.0))))
    span = head - 1
    for i in range(head):
        clip[i] *= 0.5 * (1.0 - math.cos(math.pi * i / span))
    clip[0] = 0.0
    clip[-1] = 0.0
    return clip, onset, end


def encode_ogg(pcm, tmpdir, out_path):
    wav_path = os.path.join(tmpdir, "clip.wav")
    write_wav_mono(wav_path, pcm)
    subprocess.run(
        ["ffmpeg", "-y", "-loglevel", "error", "-i", wav_path,
         "-c:a", "libvorbis", "-q:a", "5", "-ar", str(SR), "-ac", "1", out_path],
        check=True,
    )


def fft_inplace(a):
    n = len(a)
    j = 0
    for i in range(1, n):
        bit = n >> 1
        while j & bit:
            j ^= bit
            bit >>= 1
        j ^= bit
        if i < j:
            a[i], a[j] = a[j], a[i]
    length = 2
    while length <= n:
        ang = -2.0 * math.pi / length
        wlen = complex(math.cos(ang), math.sin(ang))
        half = length // 2
        for i in range(0, n, length):
            w = 1 + 0j
            for k in range(half):
                u = a[i + k]
                v = a[i + k + half] * w
                a[i + k] = u + v
                a[i + k + half] = u - v
                w *= wlen
        length <<= 1


def spectral_centroid(samples):
    """Magnitude-weighted spectral centroid of the whole clip (Hann window)."""
    if not samples:
        return 0.0
    n = 1
    while n < max(len(samples), 4096):
        n <<= 1
    win = [samples[i] * (0.5 - 0.5 * math.cos(2.0 * math.pi * i / (len(samples) - 1)))
           if len(samples) > 1 else 0.0 for i in range(len(samples))]
    buf = [complex(v, 0.0) for v in win] + [0j] * (n - len(win))
    fft_inplace(buf)
    num = 0.0
    den = 0.0
    for k in range(1, n // 2):
        mag = abs(buf[k])
        num += (k * SR / n) * mag
        den += mag
    return num / den if den > 0 else 0.0


def measure(path, tmpdir):
    samples = decode_to_pcm(path, tmpdir)
    n = len(samples)
    peak = max(abs(v) for v in samples) if n else 0.0
    rms = math.sqrt(sum(v * v for v in samples) / n) if n else 0.0
    dc = sum(samples) / n if n else 0.0
    clipped = sum(1 for v in samples if abs(v) >= 32767.0 / 32768.0)
    centroid = spectral_centroid(samples)
    return {
        "duration_ms": round(n / SR * 1000.0, 1),
        "peak_dbfs": round(20.0 * math.log10(max(peak, 1e-12)), 2),
        "rms_dbfs": round(20.0 * math.log10(max(rms, 1e-12)), 2),
        "dc_offset": round(dc, 6),
        "clipped_samples": clipped,
        "spectral_centroid_hz": round(centroid, 1),
    }


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--sources", required=True,
                    help="directory containing <freesound_id>.ogg previews")
    ap.add_argument("--out", required=True, help="res/raw output directory")
    ap.add_argument("--metrics", help="write per-clip metrics JSON here")
    ap.add_argument("--markdown", help="write per-clip metrics markdown table here")
    args = ap.parse_args()

    os.makedirs(args.out, exist_ok=True)
    all_metrics = []
    with tempfile.TemporaryDirectory(prefix="tesbik_sounds_") as tmpdir:
        for spec in SETS:
            src_path = os.path.join(args.sources, spec["source_id"] + ".ogg")
            if not os.path.exists(src_path):
                sys.exit("missing source preview: " + src_path)
            samples = decode_to_pcm(src_path, tmpdir)
            extracted = []
            for index, (hint, hard_end_ms) in enumerate(spec["events"]):
                next_hint = (spec["events"][index + 1][0]
                             if index + 1 < len(spec["events"]) else None)
                clip, onset, end = extract_clip(
                    samples, hint, hard_end_ms, spec["highpass_hz"], next_hint,
                    spec["end_floor_db"])
                extracted.append((index, clip, onset, end))

            # Set-wide normalization so the loudest *decoded OGG* peak lands at
            # -3 dBFS while natural hit-to-hit level differences are preserved.
            set_peak = max(max(abs(v) for v in clip) for _, clip, _, _ in extracted)
            scale = TARGET_PEAK / set_peak if set_peak > 0 else 1.0
            paths = []
            for index, _, _, _ in extracted:
                name = f"{spec['prefix']}_{index}.ogg"
                paths.append(os.path.join(args.out, name))
            # Vorbis quantization makes the decoded peak jitter slightly, so
            # iterate and keep the scale whose decoded set peak is closest to
            # -3 dBFS.
            best_scale = scale
            best_error = float("inf")
            for _pass in range(10):
                for (index, clip, onset, end), out_path in zip(extracted, paths):
                    encode_ogg([v * scale for v in clip], tmpdir, out_path)
                decoded_peaks = []
                for out_path in paths:
                    pcm = decode_to_pcm(out_path, tmpdir)
                    decoded_peaks.append(max(abs(v) for v in pcm))
                loudest = max(decoded_peaks)
                loudest_db = 20.0 * math.log10(max(loudest, 1e-12))
                error = abs(loudest_db - TARGET_PEAK_DBFS)
                if error < best_error:
                    best_error = error
                    best_scale = scale
                if error < 0.05:
                    break
                scale *= TARGET_PEAK / loudest
            if best_scale != scale:
                for (index, clip, onset, end), out_path in zip(extracted, paths):
                    encode_ogg([v * best_scale for v in clip], tmpdir, out_path)

            for (index, clip, onset, end), out_path in zip(extracted, paths):
                metrics = measure(out_path, tmpdir)
                metrics.update({
                    "file": os.path.basename(out_path),
                    "set": spec["key"],
                    "source_id": spec["source_id"],
                    "source_hit_s": round(spec["events"][index][0], 3),
                    "source_onset_s": round(onset / SR, 4),
                    "source_end_s": round(end / SR, 4),
                    "highpass_hz": spec["highpass_hz"],
                    "bytes": os.path.getsize(out_path),
                })
                all_metrics.append(metrics)
                print(f"{metrics['file']:22} {metrics['duration_ms']:6.1f} ms "
                      f"peak {metrics['peak_dbfs']:6.2f} dBFS "
                      f"rms {metrics['rms_dbfs']:6.2f} "
                      f"dc {metrics['dc_offset']:+.6f} "
                      f"clip {metrics['clipped_samples']} "
                      f"centroid {metrics['spectral_centroid_hz']:7.1f} Hz "
                      f"{metrics['bytes']:5d} B")

    if args.metrics:
        with open(args.metrics, "w", encoding="utf-8") as f:
            json.dump(all_metrics, f, ensure_ascii=False, indent=2)
    if args.markdown:
        lines = ["| Dosya | Kaynak / vuruş | Süre (ms) | Peak (dBFS) | RMS (dBFS) | DC offset | Kırpılan örnek | Spektral merkez (Hz) | HPF |",
                 "|---|---|---:|---:|---:|---:|---:|---:|---:|"]
        for m in all_metrics:
            lines.append(
                f"| `{m['file']}` | {m['source_id']} @ {m['source_hit_s']:.3f}s | "
                f"{m['duration_ms']:.1f} | {m['peak_dbfs']:.2f} | {m['rms_dbfs']:.2f} | "
                f"{m['dc_offset']:+.6f} | {m['clipped_samples']} | "
                f"{m['spectral_centroid_hz']:.1f} | "
                f"{(str(m['highpass_hz']) + ' Hz') if m['highpass_hz'] else '—'} |")
        with open(args.markdown, "w", encoding="utf-8") as f:
            f.write("\n".join(lines) + "\n")

    total = sum(m["bytes"] for m in all_metrics)
    print(f"Wrote {len(all_metrics)} clips, total {total} bytes ({total / 1024.0:.1f} KB)")


if __name__ == "__main__":
    main()
