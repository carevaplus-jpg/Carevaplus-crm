#!/usr/bin/env python3
"""Host check for the "Hey Jarvis" wake word.

Runs the bundled keyword-spotting model (PyPI sherpa-onnx, same files as the app) over
  - positives: "Hey Jarvis" spoken by three Piper English voices at normal speed, and
  - negatives: at least 60 s of other speech ("Hey Travis", "a service",
    "hey there, what time is it" and a news-style paragraph) from the same voices,
and prints how many positives were detected and how many false triggers fired.
Passes (exit code 0) only with every positive detected and no false trigger.
Runtime note: the app uses the sherpa-onnx 1.12.21 Android runtime; this check was run with PyPI
sherpa-onnx 1.12.26, the closest version with a Python 3.13 wheel (same model files and keywords).

Needs: pip install sherpa-onnx numpy scipy ; git and curl (to fetch the voices).
Usage: python3 -I scripts/kws_check.py app/src/main/assets/kws [--voices-dir DIR]
The Piper voices are cloned from Hugging Face into --voices-dir (default ~/.cache/jarvis-kws-voices),
one repository per sub-folder, on first use. Nothing from them is executed.
"""
import argparse
import os
import subprocess
import sys
from math import gcd
from pathlib import Path

import numpy as np
import sherpa_onnx
from scipy.signal import resample_poly

SAMPLE_RATE = 16000  # the app records at 16 kHz
# Piper voices from https://huggingface.co/csukuangfj (repository name, model file).
VOICES = [
    ("vits-piper-en_GB-alan-medium", "en_GB-alan-medium.onnx"),
    ("vits-piper-en_US-lessac-medium", "en_US-lessac-medium.onnx"),
    ("vits-piper-en_US-amy-low", "en_US-amy-low.onnx"),
]
POSITIVE = "Hey Jarvis"
NEGATIVES = [
    "Hey Travis.",
    "A service.",
    "Hey there, what time is it?",
    "Good evening. City officials announced on Tuesday that the new bridge across the river "
    "will open to traffic next month, two years after construction began. The project, which "
    "cost more than four hundred million dollars, is expected to cut travel times for thousands "
    "of commuters. Meanwhile, forecasters are warning of heavy rain over the weekend, with "
    "flood alerts issued for several coastal towns.",
]
MIN_NEGATIVE_SECONDS = 60.0
# KeywordSpotterConfig defaults of the Kotlin API used by the app (sherpa-onnx v1.12.21).
MAX_ACTIVE_PATHS = 4
NUM_TRAILING_BLANKS = 2


def fetch_voice(voices_dir: Path, repo: str, model: str) -> Path:
    """Clones csukuangfj/<repo> from Hugging Face into its own folder (once) and returns it.

    Large files are skipped by the clone (they are Git LFS pointers); only the voice model is
    then downloaded, so the unused Chinese and Russian espeak dictionaries are never fetched."""
    url = f"https://huggingface.co/csukuangfj/{repo}"
    dest = voices_dir / repo
    if not (dest / "tokens.txt").is_file():
        voices_dir.mkdir(parents=True, exist_ok=True)
        env = dict(os.environ, GIT_TERMINAL_PROMPT="0", GIT_LFS_SKIP_SMUDGE="1")
        subprocess.run(["git", "clone", "--quiet", "--depth", "1", url, str(dest)], check=True, env=env)
    model_path = dest / model
    if model_path.stat().st_size < 1024:  # still a Git LFS pointer
        subprocess.run(
            ["curl", "-fsSL", "--retry", "3", "-o", str(model_path), f"{url}/resolve/main/{model}"], check=True
        )
    return dest


def make_tts(voice_dir: Path, model: str) -> sherpa_onnx.OfflineTts:
    config = sherpa_onnx.OfflineTtsConfig(
        model=sherpa_onnx.OfflineTtsModelConfig(
            vits=sherpa_onnx.OfflineTtsVitsModelConfig(
                model=str(voice_dir / model),
                tokens=str(voice_dir / "tokens.txt"),
                data_dir=str(voice_dir / "espeak-ng-data"),
            ),
            num_threads=2,
            provider="cpu",
        ),
        max_num_sentences=1,
    )
    if not config.validate():
        sys.exit(f"Invalid TTS config for {voice_dir}")
    return sherpa_onnx.OfflineTts(config)


def speak(tts: sherpa_onnx.OfflineTts, text: str) -> np.ndarray:
    """Synthesises text at normal speed and returns 16 kHz float32 samples."""
    audio = tts.generate(text, sid=0, speed=1.0)
    samples = np.asarray(audio.samples, dtype=np.float32)
    if audio.sample_rate != SAMPLE_RATE:
        g = gcd(SAMPLE_RATE, audio.sample_rate)
        samples = resample_poly(samples, SAMPLE_RATE // g, audio.sample_rate // g).astype(np.float32)
    return samples


def silence(seconds: float) -> np.ndarray:
    return np.zeros(int(seconds * SAMPLE_RATE), dtype=np.float32)


def make_spotter(kws_dir: Path) -> sherpa_onnx.KeywordSpotter:
    def one(pattern: str) -> str:
        found = sorted(kws_dir.glob(pattern))
        if len(found) != 1:
            sys.exit(f"Expected exactly one {pattern} in {kws_dir}, found {len(found)}")
        return str(found[0])

    return sherpa_onnx.KeywordSpotter(
        tokens=str(kws_dir / "tokens.txt"),
        encoder=one("encoder-*.int8.onnx"),
        decoder=one("decoder-*.onnx"),
        joiner=one("joiner-*.int8.onnx"),
        keywords_file=str(kws_dir / "keywords.txt"),
        num_threads=1,
        sample_rate=SAMPLE_RATE,
        feature_dim=80,
        max_active_paths=MAX_ACTIVE_PATHS,
        num_trailing_blanks=NUM_TRAILING_BLANKS,
        provider="cpu",
    )


def count_detections(spotter: sherpa_onnx.KeywordSpotter, samples: np.ndarray) -> int:
    """Streams samples in 100 ms chunks, as the app does, and counts keyword hits."""
    stream = spotter.create_stream()
    hits = 0
    chunk = SAMPLE_RATE // 10
    audio = np.concatenate([samples, silence(1.0)])
    for start in range(0, len(audio), chunk):
        stream.accept_waveform(SAMPLE_RATE, audio[start:start + chunk])
        while spotter.is_ready(stream):
            spotter.decode_stream(stream)
            if spotter.get_result(stream):
                hits += 1
                spotter.reset_stream(stream)
    stream.input_finished()
    while spotter.is_ready(stream):
        spotter.decode_stream(stream)
        if spotter.get_result(stream):
            hits += 1
            spotter.reset_stream(stream)
    return hits


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("kws_dir", type=Path, help="folder with the KWS model and keywords.txt")
    parser.add_argument("--voices-dir", type=Path, default=Path.home() / ".cache" / "jarvis-kws-voices")
    args = parser.parse_args()

    print("keywords.txt:", (args.kws_dir / "keywords.txt").read_text(encoding="utf-8").strip())
    spotter = make_spotter(args.kws_dir)
    voices = [(repo, make_tts(fetch_voice(args.voices_dir, repo, model), model)) for repo, model in VOICES]

    detected = 0
    for repo, tts in voices:
        hits = count_detections(spotter, np.concatenate([silence(1.0), speak(tts, POSITIVE), silence(1.0)]))
        detected += 1 if hits >= 1 else 0
        print(f"positive  {repo:34s} '{POSITIVE}': {hits} detection(s)")

    negatives = []
    for repo, tts in voices:
        for text in NEGATIVES:
            negatives.append((repo, text, np.concatenate([silence(0.5), speak(tts, text), silence(0.5)])))
    total = sum(len(s) for _, _, s in negatives) / SAMPLE_RATE
    if total < MIN_NEGATIVE_SECONDS:
        sys.exit(f"Only {total:.1f} s of negative speech; need {MIN_NEGATIVE_SECONDS:.0f} s")
    false_triggers = 0
    for repo, text, samples in negatives:
        hits = count_detections(spotter, samples)
        false_triggers += hits
        if hits:
            print(f"FALSE     {repo:34s} '{text[:40]}': {hits} trigger(s)")

    print(f"Positives detected: {detected}/{len(voices)}")
    print(f"False triggers: {false_triggers} in {total:.1f} s of other speech")
    passed = detected == len(voices) and false_triggers == 0
    print("PASS" if passed else "FAIL")
    return 0 if passed else 1


if __name__ == "__main__":
    sys.exit(main())
