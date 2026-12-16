#!/usr/bin/env python3
"""Transcribes the Greek corpus with one multilingual Whisper model through sherpa-onnx and reports
accuracy (WER/CER after normalisation), speed (real-time factor) and memory (resident set size).

Usage: eval_whisper.py <model dir> <tiny|base|small> <audio dir> <threads> <out.tsv>
"""
import os, sys, time, unicodedata, re
import numpy as np, soundfile as sf, psutil, sherpa_onnx

def norm(s):
    s = unicodedata.normalize("NFD", s.lower())
    s = "".join(c for c in s if unicodedata.category(c) != "Mn").replace("ς", "σ")
    return re.sub(r"[^\w\s]", " ", s).split()

def edits(a, b):
    d = list(range(len(b) + 1))
    for i in range(1, len(a) + 1):
        p, d[0] = d[0], i
        for j in range(1, len(b) + 1):
            p, d[j] = d[j], min(d[j] + 1, d[j - 1] + 1, p + (a[i - 1] != b[j - 1]))
    return d[len(b)]

def main(mdir, size, audio, threads, out):
    proc = psutil.Process()
    rss0 = proc.memory_info().rss
    t = time.time()
    rec = sherpa_onnx.OfflineRecognizer.from_whisper(
        encoder=os.path.join(mdir, f"{size}-encoder.int8.onnx"),
        decoder=os.path.join(mdir, f"{size}-decoder.int8.onnx"),
        tokens=os.path.join(mdir, f"{size}-tokens.txt"),
        language="el", task="transcribe", num_threads=int(threads))
    load_s = time.time() - t
    rss_loaded = proc.memory_info().rss
    peak = rss_loaded
    rows = [l.rstrip("\n").split("\t") for l in open(os.path.join(audio, "manifest.tsv"), encoding="utf-8")]
    we = wn = ce = cn = 0
    exact = 0
    audio_s = dec_s = 0.0
    with open(out, "w", encoding="utf-8") as f:
        for name, ref in rows:
            x, sr = sf.read(os.path.join(audio, name), dtype="float32")
            s = rec.create_stream()
            s.accept_waveform(sr, x)
            t = time.time()
            rec.decode_stream(s)
            dt = time.time() - t
            hyp = s.result.text.strip()
            peak = max(peak, proc.memory_info().rss)
            audio_s += len(x) / sr
            dec_s += dt
            r, h = norm(ref), norm(hyp)
            we += edits(r, h); wn += len(r)
            ce += edits(" ".join(r), " ".join(h)); cn += len(" ".join(r))
            exact += r == h
            f.write(f"{name}\t{ref}\t{hyp}\t{dt:.3f}\n")
    mb = 1024 * 1024
    print(f"{size}\tthreads={threads}\tWER={100*we/wn:.1f}%\tCER={100*ce/cn:.1f}%\texact={exact}/{len(rows)}\t"
          f"RTF={dec_s/audio_s:.3f}\tmean_decode={dec_s/len(rows):.2f}s\tload={load_s:.1f}s\t"
          f"RSS_model={(rss_loaded-rss0)/mb:.0f}MB\tRSS_peak={(peak-rss0)/mb:.0f}MB")

if __name__ == "__main__":
    main(*sys.argv[1:])
