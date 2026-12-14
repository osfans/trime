#!/usr/bin/env python3
"""Smoke/latency test for VoxNexus Mandarin INT8 with Sherpa-ONNX.

Uses the same 16 kHz Chinese sample clip as the existing SenseVoice/Paraformer
comparison. Input is supplied in 100 ms chunks, matching Trime's AudioRecord
read size. This is a Linux CPU validation, not an Android device benchmark.
"""
from __future__ import annotations

import argparse
import re
import time
from pathlib import Path

import numpy as np
import soundfile as sf
import sherpa_onnx

SAMPLE_RATE = 16000
CHUNK_SAMPLES = SAMPLE_RATE // 10
REFERENCE = "开放时间早上9点至下午5点。"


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


def cer(reference: str, hypothesis: str) -> float:
    normalize = lambda s: re.sub(r"[^\w]", "", s, flags=re.UNICODE).replace("_", "")
    truth = list(normalize(reference))
    predicted = list(normalize(hypothesis))
    return edit_distance(truth, predicted) / max(1, len(truth))


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--model-dir", type=Path, required=True)
    parser.add_argument("--wav", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--threads", type=int, default=2)
    args = parser.parse_args()

    required = ("encoder.onnx", "decoder.onnx", "joiner.onnx", "tokens.txt")
    missing = [name for name in required if not (args.model_dir / name).is_file()]
    if missing:
        raise FileNotFoundError(f"Missing VoxNexus INT8 files: {', '.join(missing)}")

    audio, sample_rate = sf.read(str(args.wav), dtype="float32", always_2d=True)
    if sample_rate != SAMPLE_RATE:
        raise ValueError(f"Expected {SAMPLE_RATE} Hz audio, got {sample_rate}")
    audio = audio.mean(axis=1)
    if audio.size == 0:
        raise ValueError(f"Empty audio: {args.wav}")

    started = time.perf_counter()
    recognizer = sherpa_onnx.OnlineRecognizer.from_transducer(
        tokens=str(args.model_dir / "tokens.txt"),
        encoder=str(args.model_dir / "encoder.onnx"),
        decoder=str(args.model_dir / "decoder.onnx"),
        joiner=str(args.model_dir / "joiner.onnx"),
        sample_rate=SAMPLE_RATE,
        feature_dim=80,
        num_threads=args.threads,
        decoding_method="modified_beam_search",
        max_active_paths=4,
        blank_penalty=0.6,
        model_type="zipformer2",
        provider="cpu",
    )
    init_seconds = time.perf_counter() - started
    stream = recognizer.create_stream()

    started = time.perf_counter()
    first_partial_ms = None
    decode_seconds = 0.0
    decode_calls = 0
    observed_partial = ""

    def feed(samples: np.ndarray, deadline: float | None = None) -> None:
        nonlocal first_partial_ms, decode_seconds, decode_calls, observed_partial
        if deadline is not None:
            delay = deadline - time.perf_counter()
            if delay > 0:
                time.sleep(delay)
        stream.accept_waveform(SAMPLE_RATE, samples)
        while recognizer.is_ready(stream):
            t0 = time.perf_counter()
            recognizer.decode_stream(stream)
            decode_seconds += time.perf_counter() - t0
            decode_calls += 1
        text = recognizer.get_result(stream).strip()
        if text:
            observed_partial = text
            if first_partial_ms is None:
                first_partial_ms = (time.perf_counter() - started) * 1000

    # Pace microphone frames as they would arrive from Trime's 100 ms AudioRecord buffer.
    for index, offset in enumerate(range(0, len(audio), CHUNK_SAMPLES), start=1):
        chunk = audio[offset : offset + CHUNK_SAMPLES]
        deadline = started + index * 0.1
        feed(chunk, deadline)

    # The released VoxNexus streaming export uses chunked lookahead. Flush its final
    # words with 1.5 s of trailing silence before marking the input as finished.
    silence = np.zeros(CHUNK_SAMPLES, dtype=np.float32)
    total_chunks = int(1.5 / 0.1)
    base_chunks = int(np.ceil(len(audio) / CHUNK_SAMPLES))
    for index in range(1, total_chunks + 1):
        deadline = started + (base_chunks + index) * 0.1
        feed(silence, deadline)

    stream.input_finished()
    while recognizer.is_ready(stream):
        t0 = time.perf_counter()
        recognizer.decode_stream(stream)
        decode_seconds += time.perf_counter() - t0
        decode_calls += 1

    final_text = recognizer.get_result(stream).strip()
    elapsed_seconds = time.perf_counter() - started
    audio_seconds = len(audio) / SAMPLE_RATE
    error = cer(REFERENCE, final_text)
    report = [
        "# VoxNexus Mandarin INT8 streaming smoke test",
        "",
        "- Runtime: sherpa-onnx Python 1.13.8.",
        "- Platform: GitHub Actions Linux x86_64 CPU; not an Android device test.",
        "- Model: VoxNexus-ASR-zh-28M-v1 dynamic INT8 ONNX streaming export.",
        "- Decode: Zipformer2 transducer, modified beam search, 4 active paths, blank penalty 0.6.",
        "- Input: 16 kHz mono, paced in 100 ms chunks to match Trime's microphone read size.",
        "- Trailing silence: 1.5 s, following the model card's streaming EOF guidance.",
        "- CER reference is the published reference associated with the Sherpa sample clip; this single clip is only a smoke test, not a real-world accuracy estimate.",
        "",
        "| Metric | Value |",
        "|---|---:|",
        f"| Model initialization | {init_seconds:.3f} s |",
        f"| First partial | {'none' if first_partial_ms is None else f'{first_partial_ms:.0f} ms'} |",
        f"| Final result | {elapsed_seconds:.3f} s after input start |",
        f"| Audio duration | {audio_seconds:.3f} s |",
        f"| Accumulated inference wall time | {decode_seconds:.3f} s |",
        f"| Inference RTF | {decode_seconds / audio_seconds:.3f} |",
        f"| Decode calls | {decode_calls} |",
        f"| CER | {error:.3f} |",
        "",
        "## Final transcript",
        "",
        final_text or "(empty result)",
        "",
        "## Last partial observed",
        "",
        observed_partial or "(no partial result)",
        "",
    ]
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text("\n".join(report), encoding="utf-8")
    print("\n".join(report))


if __name__ == "__main__":
    main()
