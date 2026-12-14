#!/usr/bin/env python3
"""Isolated CPU benchmark for SenseVoiceSmall vs Trime's current streaming Paraformer.

This intentionally does not import Android/Trime code and does not modify the IME.
It measures model initialization, cold first decode, warm repeated decode latency
and RTF on identical official Sherpa sample WAVs. This is a smoke/performance
comparison, not a claim about real-world Chinese dictation accuracy or Android.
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


def sensevoice_runner(model: Path, tokens: Path, threads: int):
    started = time.perf_counter()
    recognizer = sherpa_onnx.OfflineRecognizer.from_sense_voice(
        model=str(model), tokens=str(tokens), num_threads=threads,
        sample_rate=16000, language="auto", use_itn=True, debug=False,
    )
    init_seconds = time.perf_counter() - started

    def decode(audio: np.ndarray, sample_rate: int) -> str:
        stream = recognizer.create_stream()
        try:
            stream.accept_waveform(sample_rate, audio)
            recognizer.decode_stream(stream)
            return stream.result.text.strip()
        finally:
            stream.release()

    return recognizer, init_seconds, decode


def paraformer_runner(encoder: Path, decoder: Path, tokens: Path, threads: int):
    started = time.perf_counter()
    recognizer = sherpa_onnx.OnlineRecognizer.from_paraformer(
        tokens=str(tokens), encoder=str(encoder), decoder=str(decoder),
        num_threads=threads, sample_rate=16000, feature_dim=80,
        enable_endpoint_detection=False, provider="cpu",
    )
    init_seconds = time.perf_counter() - started

    def decode(audio: np.ndarray, sample_rate: int) -> str:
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

    return recognizer, init_seconds, decode


def benchmark(label, recognizer, init_seconds, decode, audio, sample_rate, repeats):
    duration = len(audio) / sample_rate
    started = time.perf_counter()
    first_text = decode(audio, sample_rate)
    first_decode_seconds = time.perf_counter() - started
    warm_times = []
    texts = [first_text]
    for _ in range(repeats):
        started = time.perf_counter()
        texts.append(decode(audio, sample_rate))
        warm_times.append(time.perf_counter() - started)
    warm_p50 = statistics.median(warm_times) if warm_times else first_decode_seconds
    return {
        "label": label,
        "audio_seconds": duration,
        "init_seconds": init_seconds,
        "first_decode_seconds": first_decode_seconds,
        "warm_p50_seconds": warm_p50,
        "warm_rtf": warm_p50 / duration,
        "text": texts[-1],
        "stable_text": len(set(texts)) == 1,
        "recognizer": recognizer,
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

    rows = []
    try:
        for wav_name in ("zh.wav", "en.wav", "ja.wav", "ko.wav", "yue.wav"):
            audio, sample_rate = load_audio(args.wav_dir / wav_name)
            for threads in (1, 2, 4):
                recognizer, init_seconds, decode = sensevoice_runner(
                    args.sense_model, args.sense_tokens, threads
                )
                try:
                    rows.append(benchmark(
                        f"SenseVoice INT8 / {threads} thread(s) / {wav_name}",
                        recognizer, init_seconds, decode, audio, sample_rate, args.repeats,
                    ))
                finally:
                    recognizer.release()
            if wav_name in ("zh.wav", "en.wav"):
                recognizer, init_seconds, decode = paraformer_runner(
                    args.para_encoder, args.para_decoder, args.para_tokens, 4
                )
                try:
                    rows.append(benchmark(
                        f"Current Paraformer INT8 / 4 threads / {wav_name}",
                        recognizer, init_seconds, decode, audio, sample_rate, args.repeats,
                    ))
                finally:
                    recognizer.release()
    finally:
        args.output.parent.mkdir(parents=True, exist_ok=True)

    lines = [
        "# Isolated ASR model benchmark", "",
        "- Runtime: sherpa-onnx Python 1.13.8",
        "- Platform: GitHub Actions Linux x86_64 CPU (not Android)",
        "- Candidate: Sherpa SenseVoiceSmall INT8, auto language, ITN enabled",
        "- Baseline: Trime's current streaming bilingual Paraformer INT8, 4 threads",
        "- Audio: official Sherpa model-package test clips, 16 kHz mono",
        "- Warm RTF = median warm decode time / clip duration; lower is faster.",
        "- Model initialization and first decode are reported separately.",
        "- This report does not establish real-world accuracy or phone performance.",
        "",
        "| Test | Audio (s) | Init (s) | First decode (s) | Warm p50 (s) | Warm RTF | Stable output |",
        "|---|---:|---:|---:|---:|---:|:---:|",
    ]
    for row in rows:
        lines.append(
            f"| {row['label']} | {row['audio_seconds']:.2f} | {row['init_seconds']:.3f} | "
            f"{row['first_decode_seconds']:.3f} | {row['warm_p50_seconds']:.3f} | "
            f"{row['warm_rtf']:.3f} | {'yes' if row['stable_text'] else 'NO'} |"
        )
    lines += ["", "## Recognized text", ""]
    for row in rows:
        lines += [f"### {row['label']}", "", row["text"] or "(empty result)", ""]
    args.output.write_text("\n".join(lines), encoding="utf-8")
    print("\n".join(lines))


if __name__ == "__main__":
    main()
