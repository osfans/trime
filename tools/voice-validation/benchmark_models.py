#!/usr/bin/env python3
"""Isolated CPU benchmark for SenseVoiceSmall vs Trime's current streaming Paraformer.

This intentionally does not import Android/Trime code and does not modify the IME.
It measures model initialization, repeated file decode latency and RTF on the same
official Sherpa sample WAVs. Results are a smoke/performance comparison, not a
claim about real-world Chinese dictation accuracy or Android-device performance.
"""
from __future__ import annotations

import argparse
import statistics
import time
from pathlib import Path

import numpy as np
import soundfile as sf
import sherpa_onnx


def load_audio(path: Path) -> tuple[np.ndarray, int]:
    audio, sample_rate = sf.read(str(path), dtype="float32", always_2d=True)
    audio = audio.mean(axis=1)
    if sample_rate != 16000:
        raise RuntimeError(f"{path}: expected 16 kHz, got {sample_rate}")
    if audio.size == 0:
        raise RuntimeError(f"{path}: empty audio")
    return audio, sample_rate


def decode_sensevoice(model: Path, tokens: Path, audio: np.ndarray, sample_rate: int, threads: int):
    recognizer = sherpa_onnx.OfflineRecognizer.from_sense_voice(
        model=str(model),
        tokens=str(tokens),
        num_threads=threads,
        sample_rate=sample_rate,
        language="auto",
        use_itn=True,
        debug=False,
    )
    stream = recognizer.create_stream()
    try:
        stream.accept_waveform(sample_rate, audio)
        recognizer.decode_stream(stream)
        return stream.result.text.strip()
    finally:
        stream.release()
        recognizer.release()


def decode_paraformer(encoder: Path, decoder: Path, tokens: Path, audio: np.ndarray, sample_rate: int, threads: int):
    recognizer = sherpa_onnx.OnlineRecognizer.from_paraformer(
        tokens=str(tokens),
        encoder=str(encoder),
        decoder=str(decoder),
        num_threads=threads,
        sample_rate=sample_rate,
        feature_dim=80,
        enable_endpoint_detection=False,
        provider="cpu",
    )
    stream = recognizer.create_stream()
    try:
        stream.accept_waveform(sample_rate, audio)
        stream.accept_waveform(sample_rate, np.zeros(int(0.5 * sample_rate), dtype=np.float32))
        stream.input_finished()
        while recognizer.is_ready(stream):
            recognizer.decode_stream(stream)
        return recognizer.get_result(stream).strip()
    finally:
        stream.release()
        recognizer.release()


def benchmark(label, decode, audio, sample_rate, repeats):
    # The first pass includes cold model construction; subsequent passes report warm decode.
    t0 = time.perf_counter()
    first_text = decode()
    cold_seconds = time.perf_counter() - t0
    warm_times = []
    texts = [first_text]
    for _ in range(repeats):
        t0 = time.perf_counter()
        texts.append(decode())
        warm_times.append(time.perf_counter() - t0)
    duration = len(audio) / sample_rate
    p50 = statistics.median(warm_times) if warm_times else cold_seconds
    return {
        "label": label,
        "audio_seconds": duration,
        "cold_seconds": cold_seconds,
        "warm_p50_seconds": p50,
        "warm_rtf": p50 / duration,
        "text": texts[-1],
        "stable_text": len(set(texts)) == 1,
    }


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--sense-model", type=Path, required=True)
    parser.add_argument("--sense-tokens", type=Path, required=True)
    parser.add_argument("--para-encoder", type=Path, required=True)
    parser.add_argument("--para-decoder", type=Path, required=True)
    parser.add_argument("--para-tokens", type=Path, required=True)
    parser.add_argument("--wav-dir", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--repeats", type=int, default=2)
    args = parser.parse_args()

    wav_names = ["zh.wav", "en.wav", "ja.wav", "ko.wav", "yue.wav"]
    rows = []
    for wav_name in wav_names:
        wav = args.wav_dir / wav_name
        if not wav.is_file():
            raise FileNotFoundError(wav)
        audio, sample_rate = load_audio(wav)
        for threads in (1, 2, 4):
            rows.append(benchmark(
                f"SenseVoice INT8 / {threads} thread(s) / {wav_name}",
                lambda t=threads: decode_sensevoice(
                    args.sense_model, args.sense_tokens, audio, sample_rate, t
                ),
                audio, sample_rate, args.repeats,
            ))
        if wav_name in ("zh.wav", "en.wav"):
            rows.append(benchmark(
                f"Current Paraformer INT8 / 4 threads / {wav_name}",
                lambda: decode_paraformer(
                    args.para_encoder, args.para_decoder, args.para_tokens,
                    audio, sample_rate, 4,
                ),
                audio, sample_rate, args.repeats,
            ))

    args.output.parent.mkdir(parents=True, exist_ok=True)
    lines = [
        "# Isolated ASR model benchmark",
        "",
        "- Runtime: sherpa-onnx Python 1.13.8",
        "- Platform: GitHub Actions Linux x86_64 CPU (not Android)",
        "- Candidate: Sherpa SenseVoiceSmall INT8, auto language, ITN enabled",
        "- Baseline: Trime's current streaming bilingual Paraformer INT8, 4 threads",
        "- Audio: official Sherpa model-package test clips, 16 kHz mono",
        "- Warm RTF = median warm decode time / clip duration; lower is faster.",
        "- This report does not establish real-world accuracy or phone performance.",
        "",
        "| Test | Audio (s) | Cold (s) | Warm p50 (s) | Warm RTF | Stable output |",
        "|---|---:|---:|---:|---:|:---:|",
    ]
    for row in rows:
        lines.append(
            f"| {row['label']} | {row['audio_seconds']:.2f} | "
            f"{row['cold_seconds']:.3f} | {row['warm_p50_seconds']:.3f} | "
            f"{row['warm_rtf']:.3f} | {'yes' if row['stable_text'] else 'NO'} |"
        )
    lines += ["", "## Recognized text", ""]
    for row in rows:
        lines += [f"### {row['label']}", "", row["text"] or "(empty result)", ""]
    args.output.write_text("\n".join(lines), encoding="utf-8")
    print("\n".join(lines))


if __name__ == "__main__":
    main()
