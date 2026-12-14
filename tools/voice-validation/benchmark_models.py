#!/usr/bin/env python3
"""Isolated CPU benchmark for SenseVoiceSmall vs Trime's current streaming Paraformer.

This intentionally does not import Android/Trime code and does not modify the IME.
It measures model initialization, cold first decode, warm repeated decode latency
and RTF on identical official Sherpa sample WAVs. It computes CER/WER only for
the two clips with reference output published by Sherpa. This is not an Android
benchmark or a claim about real-world dictation accuracy.
"""
from __future__ import annotations

import argparse
import gc
import re
import statistics
import time
from pathlib import Path

import numpy as np
import soundfile as sf
import sherpa_onnx


REFERENCES = {
    "zh.wav": ("CER", "开放时间早上9点至下午5点。"),
    "en.wav": ("WER", "The tribal chieftain called for the boy and presented him with 50 pieces of gold."),
}


def edit_distance(a: list[str], b: list[str]) -> int:
    previous = list(range(len(b) + 1))
    for i, left in enumerate(a, 1):
        current = [i]
        for j, right in enumerate(b, 1):
            current.append(min(
                current[-1] + 1,
                previous[j] + 1,
                previous[j - 1] + (left != right),
            ))
        previous = current
    return previous[-1]


def score(wav_name: str, text: str):
    ref = REFERENCES.get(wav_name)
    if not ref:
        return "n/a", None
    metric, expected = ref
    if metric == "CER":
        normalize = lambda s: re.sub(r"[^\w]", "", s, flags=re.UNICODE).replace("_", "")
        hyp = list(normalize(text))
        truth = list(normalize(expected))
    else:
        normalize = lambda s: re.findall(r"[a-z]+|\d+", s.lower())
        hyp = normalize(text)
        truth = normalize(expected)
    if not truth:
        return metric, None
    return metric, edit_distance(truth, hyp) / len(truth)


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
        stream.accept_waveform(sample_rate, audio)
        recognizer.decode_stream(stream)
        return stream.result.text.strip()

    return recognizer, init_seconds, decode


def firered_runner(model: Path, tokens: Path, threads: int):
    started = time.perf_counter()
    recognizer = sherpa_onnx.OfflineRecognizer.from_fire_red_asr_ctc(
        model=str(model), tokens=str(tokens), num_threads=threads,
        decoding_method="greedy_search", debug=False, provider="cpu",
    )
    init_seconds = time.perf_counter() - started

    def decode(audio: np.ndarray, sample_rate: int) -> str:
        stream = recognizer.create_stream()
        stream.accept_waveform(sample_rate, audio)
        recognizer.decode_stream(stream)
        return stream.result.text.strip()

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
        stream.accept_waveform(sample_rate, audio)
        stream.accept_waveform(sample_rate, np.zeros(int(0.5 * sample_rate), dtype=np.float32))
        stream.input_finished()
        while recognizer.is_ready(stream):
            recognizer.decode_stream(stream)
        return recognizer.get_result(stream).strip()

    return recognizer, init_seconds, decode


def benchmark(label, wav_name, init_seconds, decode, audio, sample_rate, repeats):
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
    final_text = texts[-1]
    metric, error_rate = score(wav_name, final_text)
    return {
        "label": label,
        "audio_seconds": duration,
        "init_seconds": init_seconds,
        "first_decode_seconds": first_decode_seconds,
        "warm_p50_seconds": warm_p50,
        "warm_rtf": warm_p50 / duration,
        "text": final_text,
        "stable_text": len(set(texts)) == 1,
        "metric": metric,
        "error_rate": error_rate,
    }


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--sense-model", type=Path, required=True)
    parser.add_argument("--sense-tokens", type=Path, required=True)
    parser.add_argument("--para-encoder", type=Path, required=True)
    parser.add_argument("--para-decoder", type=Path, required=True)
    parser.add_argument("--para-tokens", type=Path, required=True)
    parser.add_argument("--fire-red-model", type=Path, required=True)
    parser.add_argument("--fire-red-tokens", type=Path, required=True)
    parser.add_argument("--wav-dir", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--repeats", type=int, default=2)
    args = parser.parse_args()

    rows = []
    for wav_name in ("zh.wav", "en.wav", "ja.wav", "ko.wav", "yue.wav"):
        audio, sample_rate = load_audio(args.wav_dir / wav_name)
        for threads in (1, 2, 4):
            recognizer, init_seconds, decode = sensevoice_runner(
                args.sense_model, args.sense_tokens, threads
            )
            rows.append(benchmark(
                f"SenseVoice INT8 / {threads} thread(s) / {wav_name}",
                wav_name, init_seconds, decode, audio, sample_rate, args.repeats,
            ))
            del decode, recognizer
            gc.collect()

        if wav_name in ("zh.wav", "en.wav"):
            for threads in (1, 2):
                recognizer, init_seconds, decode = firered_runner(
                    args.fire_red_model, args.fire_red_tokens, threads
                )
                rows.append(benchmark(
                    f"FireRedASR2 CTC INT8 / {threads} thread(s) / {wav_name}",
                    wav_name, init_seconds, decode, audio, sample_rate, args.repeats,
                ))
                del decode, recognizer
                gc.collect()

            recognizer, init_seconds, decode = paraformer_runner(
                args.para_encoder, args.para_decoder, args.para_tokens, 4
            )
            rows.append(benchmark(
                f"Current Paraformer INT8 / 4 threads / {wav_name}",
                wav_name, init_seconds, decode, audio, sample_rate, args.repeats,
            ))
            del decode, recognizer
            gc.collect()

    lines = [
        "# Isolated ASR model benchmark", "",
        "- Runtime: sherpa-onnx Python 1.13.8",
        "- Platform: GitHub Actions Linux x86_64 CPU (not Android)",
        "- Candidates: Sherpa SenseVoiceSmall INT8 (auto language, ITN) and FireRedASR2 CTC INT8",

        "- Baseline: Trime's current streaming bilingual Paraformer INT8, 4 threads",
        "- FireRedASR2 is run on the exact same SenseVoice zh.wav and en.wav audio; no FireRed-specific reference transcript is assumed, so its error metric is n/a.",

        "- Audio: official Sherpa model-package test clips, 16 kHz mono",
        "- CER/WER references for zh.wav and en.wav are taken from Sherpa's published 2024-07-17 sample output.",
        "- Warm RTF = median warm decode time / clip duration; lower is faster.",
        "- Model initialization and first decode are reported separately.",
        "- This report does not establish real-world accuracy or phone performance.",
        "",
        "| Test | Audio (s) | Init (s) | First decode (s) | Warm p50 (s) | Warm RTF | Error metric | Stable output |",
        "|---|---:|---:|---:|---:|---:|---:|:---:|",
    ]
    for row in rows:
        err = "n/a" if row["error_rate"] is None else f"{row['error_rate']:.3f}"
        metric = row["metric"] if row["error_rate"] is not None else "n/a"
        lines.append(
            f"| {row['label']} | {row['audio_seconds']:.2f} | {row['init_seconds']:.3f} | "
            f"{row['first_decode_seconds']:.3f} | {row['warm_p50_seconds']:.3f} | "
            f"{row['warm_rtf']:.3f} | {metric} {err} | {'yes' if row['stable_text'] else 'NO'} |"
        )
    lines += ["", "## Recognized text", ""]
    for row in rows:
        lines += [f"### {row['label']}", "", row["text"] or "(empty result)", ""]
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text("\n".join(lines), encoding="utf-8")
    print("\n".join(lines))


if __name__ == "__main__":
    main()
