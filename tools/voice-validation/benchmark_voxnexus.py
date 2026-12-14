#!/usr/bin/env python3
"""Measure VoxNexus streaming latency under several microphone delivery sizes.

The encoder's trained streaming chunk/lookahead is fixed by the exported model.
Changing --chunk-ms only changes how often the application hands audio to sherpa.
This is a Linux CPU harness, not an Android device benchmark.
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
    normalize = lambda s: re.sub(r"[^\\w]", "", s, flags=re.UNICODE).replace("_", "")
    truth = list(normalize(reference))
    predicted = list(normalize(hypothesis))
    return edit_distance(truth, predicted) / max(1, len(truth))


def run_once(model_dir: Path, audio: np.ndarray, threads: int, chunk_ms: int) -> dict:
    chunk_samples = SAMPLE_RATE * chunk_ms // 1000
    if chunk_samples <= 0:
        raise ValueError(f"Invalid chunk size: {chunk_ms} ms")

    init_started = time.perf_counter()
    recognizer = sherpa_onnx.OnlineRecognizer.from_transducer(
        tokens=str(model_dir / "tokens.txt"),
        encoder=str(model_dir / "encoder.onnx"),
        decoder=str(model_dir / "decoder.onnx"),
        joiner=str(model_dir / "joiner.onnx"),
        sample_rate=SAMPLE_RATE,
        feature_dim=80,
        num_threads=threads,
        decoding_method="modified_beam_search",
        max_active_paths=4,
        blank_penalty=0.6,
        model_type="zipformer2",
        provider="cpu",
    )
    init_seconds = time.perf_counter() - init_started
    stream = recognizer.create_stream()

    started = time.perf_counter()
    fed_samples = 0
    first_partial_wall_ms = None
    first_partial_audio_ms = None
    decode_seconds = 0.0
    decode_calls = 0
    last_text = ""
    partial_changes = 0
    trace: list[str] = []

    def feed(samples: np.ndarray) -> None:
        nonlocal fed_samples, first_partial_wall_ms, first_partial_audio_ms
        nonlocal decode_seconds, decode_calls, last_text, partial_changes
        target_samples = fed_samples + len(samples)
        deadline = started + target_samples / SAMPLE_RATE
        delay = deadline - time.perf_counter()
        if delay > 0:
            time.sleep(delay)
        stream.accept_waveform(SAMPLE_RATE, samples)
        fed_samples = target_samples

        while recognizer.is_ready(stream):
            t0 = time.perf_counter()
            recognizer.decode_stream(stream)
            spent = time.perf_counter() - t0
            decode_seconds += spent
            decode_calls += 1
            current = recognizer.get_result(stream).strip()
            if current:
                if first_partial_wall_ms is None:
                    first_partial_wall_ms = (time.perf_counter() - started) * 1000
                    first_partial_audio_ms = fed_samples * 1000 / SAMPLE_RATE
                if current != last_text:
                    partial_changes += 1
                    last_text = current
                trace.append(
                    f"{fed_samples * 1000 / SAMPLE_RATE:.0f} ms audio -> "
                    f"{(time.perf_counter() - started) * 1000:.0f} ms wall: {current}"
                )

    for offset in range(0, len(audio), chunk_samples):
        feed(audio[offset : offset + chunk_samples])

    # Model card requires 1.5 s trailing silence to flush chunked-lookahead output.
    silence = np.zeros(int(1.5 * SAMPLE_RATE), dtype=np.float32)
    for offset in range(0, len(silence), chunk_samples):
        feed(silence[offset : offset + chunk_samples])

    stream.input_finished()
    while recognizer.is_ready(stream):
        t0 = time.perf_counter()
        recognizer.decode_stream(stream)
        decode_seconds += time.perf_counter() - t0
        decode_calls += 1

    final_text = recognizer.get_result(stream).strip()
    elapsed_seconds = time.perf_counter() - started
    audio_seconds = len(audio) / SAMPLE_RATE
    return {
        "chunk_ms": chunk_ms,
        "init_seconds": init_seconds,
        "first_partial_wall_ms": first_partial_wall_ms,
        "first_partial_audio_ms": first_partial_audio_ms,
        "elapsed_seconds": elapsed_seconds,
        "audio_seconds": audio_seconds,
        "decode_seconds": decode_seconds,
        "decode_calls": decode_calls,
        "partial_changes": partial_changes,
        "cer": cer(REFERENCE, final_text),
        "final_text": final_text,
        "trace": trace,
    }


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--model-dir", type=Path, required=True)
    parser.add_argument("--wav", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--threads", type=int, default=2)
    parser.add_argument(
        "--chunk-ms", type=int, nargs="+", default=[100, 320, 640, 960],
        help="Application audio delivery sizes to compare (default: 100 320 640 960)",
    )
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

    results = [run_once(args.model_dir, audio, args.threads, size) for size in args.chunk_ms]
    lines = [
        "# VoxNexus Mandarin INT8 streaming latency sweep",
        "",
        "- Runtime: sherpa-onnx Python 1.13.8.",
        "- Platform: GitHub Actions Linux x86_64 CPU; not an Android device test.",
        "- Model: VoxNexus-ASR-zh-28M-v1 dynamic INT8 ONNX streaming export.",
        "- Decode: Zipformer2 transducer, modified beam search, 4 active paths, blank penalty 0.6.",
        "- The model card reports a trained 0.96 s streaming chunk/lookahead configuration. This test varies only application-to-runtime audio delivery size; it does not change the exported encoder's internal chunk configuration.",
        "- Input is paced in real time. Each run appends 1.5 s of trailing silence before input_finished(), as required by the model card.",
        "- First-partial audio time is how much audio had been handed to the recognizer when text first appeared. First-partial wall time is elapsed real time since the first sample was scheduled.",
        "- This is one reference clip and a latency diagnostic, not an accuracy benchmark.",
        "",
        "| Delivery chunk | Init (s) | First partial wall (ms) | Audio fed at first partial (ms) | Final (s) | Decode calls | Partial changes | Decode time (s) | CER |",
        "|---:|---:|---:|---:|---:|---:|---:|---:|---:|",
    ]
    for r in results:
        first_wall = "none" if r["first_partial_wall_ms"] is None else f'{r["first_partial_wall_ms"]:.0f}'
        first_audio = "none" if r["first_partial_audio_ms"] is None else f'{r["first_partial_audio_ms"]:.0f}'
        lines.append(
            f'| {r["chunk_ms"]} ms | {r["init_seconds"]:.3f} | {first_wall} | '
            f'{first_audio} | {r["elapsed_seconds"]:.3f} | {r["decode_calls"]} | '
            f'{r["partial_changes"]} | {r["decode_seconds"]:.3f} | {r["cer"]:.3f} |'
        )
    for r in results:
        lines += [
            "",
            f'## {r["chunk_ms"]} ms delivery',
            "",
            f'Final transcript: {r["final_text"] or "(empty result)"}',
            "",
            "Partial-output trace:",
            "",
        ]
        lines.extend([f"- {item}" for item in r["trace"]] or ["- (no partial output)"])
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text("\n".join(lines) + "\n", encoding="utf-8")
    print("\n".join(lines))


if __name__ == "__main__":
    main()
