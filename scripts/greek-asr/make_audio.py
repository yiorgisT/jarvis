#!/usr/bin/env python3
"""Synthesises the Greek command corpus (commands.tsv) as 16 kHz mono WAV files.

Two different synthetic speakers are used, so a model is not tuned to one voice:
  piper  - neural VITS voice el_GR-rapunzelina-low (sherpa-onnx release "tts-models")
  espeak - espeak-ng's formant Greek voice ("el"), a very different, robotic timbre
Each is also written with additive noise (white noise at 10 dB SNR) and faster speech.

Usage: make_audio.py <piper model dir> <out dir>
These are synthetic recordings. They cannot replace tests with real human Greek speech on a phone.
"""
import subprocess, sys, os, tempfile
import numpy as np
import sherpa_onnx
import soundfile as sf

def resample(x, sr, to=16000):
    if sr == to:
        return x.astype(np.float32)
    n = int(round(len(x) * to / sr))
    return np.interp(np.linspace(0, len(x) - 1, n), np.arange(len(x)), x).astype(np.float32)

def pad(x, sr=16000, lead=0.4, tail=0.6):
    return np.concatenate([np.zeros(int(lead * sr)), x, np.zeros(int(tail * sr))]).astype(np.float32)

def with_noise(x, snr_db, seed):
    rng = np.random.default_rng(seed)
    p = np.mean(x ** 2) + 1e-12
    noise = rng.standard_normal(len(x)) * np.sqrt(p / 10 ** (snr_db / 10))
    return np.clip(x + noise, -1, 1).astype(np.float32)

def main(piper_dir, out):
    os.makedirs(out, exist_ok=True)
    here = os.path.dirname(os.path.abspath(__file__))
    rows = [l.rstrip("\n").split("\t") for l in open(os.path.join(here, "commands.tsv"), encoding="utf-8") if l.strip() and not l.startswith("#")]
    tts = sherpa_onnx.OfflineTts(sherpa_onnx.OfflineTtsConfig(model=sherpa_onnx.OfflineTtsModelConfig(
        vits=sherpa_onnx.OfflineTtsVitsModelConfig(
            model=os.path.join(piper_dir, "el_GR-rapunzelina-low.onnx"),
            tokens=os.path.join(piper_dir, "tokens.txt"),
            data_dir=os.path.join(piper_dir, "espeak-ng-data")),
        num_threads=2)))
    with open(os.path.join(out, "manifest.tsv"), "w", encoding="utf-8") as m:
        for i, (cid, text) in enumerate(rows):
            for speed in (1.0, 1.2):
                a = tts.generate(text, sid=0, speed=speed)
                x = pad(resample(np.array(a.samples), a.sample_rate))
                tag = "piper" if speed == 1.0 else "piper-fast"
                sf.write(os.path.join(out, f"{cid}.{tag}.wav"), x, 16000, subtype="PCM_16")
                m.write(f"{cid}.{tag}.wav\t{text}\n")
                if speed == 1.0:
                    sf.write(os.path.join(out, f"{cid}.piper-noise10.wav"), with_noise(x, 10, i), 16000, subtype="PCM_16")
                    m.write(f"{cid}.piper-noise10.wav\t{text}\n")
            with tempfile.NamedTemporaryFile(suffix=".wav") as tmp:
                subprocess.run(["espeak-ng", "-v", "el", "-s", "150", "-w", tmp.name, text], check=True)
                y, sr = sf.read(tmp.name, dtype="float32")
            x = pad(resample(y, sr))
            sf.write(os.path.join(out, f"{cid}.espeak.wav"), x, 16000, subtype="PCM_16")
            m.write(f"{cid}.espeak.wav\t{text}\n")

if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
